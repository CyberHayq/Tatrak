package am.cyberhayq.chat.dialer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.Config
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.services.AvatarService
import eu.siacs.conversations.services.CallIntegration
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.jingle.AbstractJingleConnection
import eu.siacs.conversations.xmpp.manager.DiscoManager
import im.conversations.android.xmpp.Entity
import im.conversations.android.xmpp.model.disco.info.InfoQuery
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The phone accounts of PSTN gateways (issue #9): one managed `CAPABILITY_CALL_PROVIDER` account
 * per (account, gateway), registered while the gateway is in the roster and says gateway/pstn.
 */
object GatewayPhoneAccounts {
    /** The registered phone account ids ([handleId]); persisted, never rename. */
    const val KEY_REGISTERED = "tatrak_dialer_gateways"
    /** Gateways the chat list has offered to set up; absent before the first check. */
    const val KEY_OFFERED = "tatrak_dialer_offered"
    /** The switch "Incoming calls through the Phone app". */
    const val KEY_INCOMING = "tatrak_dialer_incoming"

    /** Ids still registered in Telecom whose removal failed: retried at the next check; persisted, never rename. */
    private const val KEY_STALE = "tatrak_dialer_stale"

    internal const val EXTRA_WITH = "am.cyberhayq.chat.dialer.with"
    internal const val EXTRA_SESSION_ID = "am.cyberhayq.chat.dialer.sid"

    /** Disco queries per candidate that may fail on one XMPP stream (Cheogram af12ac91d). */
    private const val DISCO_ATTEMPTS = 3

    /** An incoming call's record matters only while it rings (30 s at most) or waits to be rejected. */
    private const val INCOMING_RECORD_MILLIS = 5 * 60_000L

    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var pending: ScheduledFuture<*>? = null
    // touched on [executor] only; disco state per (candidate id, XmppConnection.getStreamSession())
    private val outstanding = HashSet<Pair<String, Any>>()
    private val discoFailures = HashMap<Pair<String, Any>, Int>()
    private val registeredThisProcess = HashSet<String>()

    /** Who alerts for an incoming gateway call: decided once for JingleRtpConnection.startRinging and the phone app. */
    private class IncomingCall(val id: AbstractJingleConnection.Id, val handleId: String?) {
        val created = SystemClock.elapsedRealtime()
        // guarded by this
        var phoneApp = handleId != null
        var rejecting = false
        /** The live service of a startRinging that kept quiet: a hand-back posts its alert. */
        var quiet: XmppConnectionService? = null
    }

    /** Incoming gateway calls by (account bare JID, session id). */
    private val incomingCalls = ConcurrentHashMap<Pair<Jid, String>, IncomingCall>()

    /** Sessions of the calls the phone app holds: no ongoing-call notification of Tatrak's for them. */
    internal val phoneAppSessions: MutableSet<Pair<Jid, String>> = ConcurrentHashMap.newKeySet()

    /** Inner integrations of the calls the phone app holds: Telecom routes their audio, the app's audio manager stays off. */
    internal val audioOwners: MutableSet<CallIntegration> = ConcurrentHashMap.newKeySet()

    /** True on the thread of a GatewayConnection's proposal: the integration it creates and routes is that call's. */
    internal val proposing = ThreadLocal<Boolean>()

    internal fun key(account: Jid, sessionId: String) = account.asBareJid() to sessionId

    /** For CallIntegration.startAudioRouting: whether Telecom routes the audio of [integration]'s call. */
    @JvmStatic
    fun ownsAudio(integration: CallIntegration): Boolean {
        if (proposing.get() == true) audioOwners += integration
        return integration in audioOwners
    }

    /** For XmppConnectionService.toggleForegroundService: whether the phone app shows the call [id]. */
    @JvmStatic fun isPhoneAppSession(id: AbstractJingleConnection.Id): Boolean = key(id.account.jid, id.sessionId) in phoneAppSessions

    private fun prefs(context: Context): SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    /** The gateway phone accounts that are registered in Telecom and still wanted: the settings, the offer and incoming calls use these. */
    fun registered(context: Context): Set<String> = prefs(context).getStringSet(KEY_REGISTERED, null).orEmpty()

    private fun stale(context: Context): Set<String> = prefs(context).getStringSet(KEY_STALE, null).orEmpty()

    internal fun handle(context: Context, id: String) =
        PhoneAccountHandle(ComponentName(context, GatewayConnectionService::class.java), id)

    /** A roster or account change: checks the gateways once things settle (roster pushes come in bursts). */
    @JvmStatic
    fun refreshSoon(service: XmppConnectionService) {
        // The one Tatrak hook every account state change runs (updateAccountUi), before ONLINE reaches the blog.
        service.blogFeedCache.operations.accountsChanged()
        if (!CallIntegration.hasSystemFeature(service)) return
        synchronized(this) {
            pending?.cancel(false)
            pending = executor.schedule({ refresh(service) }, 2, TimeUnit.SECONDS)
        }
    }

    private fun refresh(service: XmppConnectionService) {
        val before = registered(service)
        val desired = HashSet<String>()
        val candidates = HashSet<Pair<String, Any>>()
        for (account in service.accounts) {
            val online = account.status == Account.State.ONLINE
            val accountJid = account.jid.asBareJid()
            val connection = account.xmppConnection
            val stream = connection?.streamSession
            val disco = connection?.getManager(DiscoManager::class.java)
            if (!online || disco == null || stream == null) {
                // offline, or a roster not synced yet: its gateways stay (unregistering forgets the user's "enabled")
                before.filterTo(desired) { parseHandleId(it)?.first == accountJid }
                continue
            }
            for (contact in account.roster.contacts) {
                val address = contact.address
                if (!isGatewayCandidate(address)) continue
                // a contact removed from the roster (subscription none, not asked) is no gateway any more
                if (!contact.showInRoster()) continue
                val id = handleId(accountJid, address)
                val key = id to stream
                candidates += key
                val info: InfoQuery? = disco.get(address)
                when {
                    info != null -> if (isPstnGateway(info)) desired += id
                    // not known yet: an earlier answer stands until a new one comes
                    else -> {
                        if (id in before) desired += id
                        if (key !in outstanding && discoFailures.getOrDefault(key, 0) < DISCO_ATTEMPTS) ask(service, disco, key, address)
                    }
                }
            }
        }
        // a new stream, or a candidate gone from the roster, starts its budget again; their late answers are ignored
        outstanding.retainAll(candidates)
        discoFailures.keys.retainAll(candidates)
        // ids of accounts that no longer exist are not desired: a delete that stopped half way is finished here
        sync(service, desired)
    }

    private fun ask(service: XmppConnectionService, disco: DiscoManager, key: Pair<String, Any>, address: Jid) {
        outstanding += key
        Futures.addCallback(
            disco.info(Entity.discoItem(address), null),
            object : FutureCallback<InfoQuery> {
                override fun onSuccess(result: InfoQuery) {
                    if (!outstanding.remove(key)) return
                    discoFailures -= key
                    refreshSoon(service)
                }

                override fun onFailure(t: Throwable) {
                    Log.d(Config.LOGTAG, "no disco info for gateway candidate $address", t)
                    // an older stream's answer, or the candidate left the roster meanwhile
                    if (!outstanding.remove(key)) return
                    discoFailures[key] = discoFailures.getOrDefault(key, 0) + 1
                    refreshSoon(service)
                }
            },
            executor,
        )
    }

    /** On [executor]: registers [desired], unregisters the rest, and keeps what Telecom really holds. */
    private fun sync(context: Context, desired: Set<String>) {
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return
        val usableBefore = registered(context)
        val staleBefore = stale(context)
        val before = usableBefore + staleBefore
        val added = HashSet<String>()
        val removed = HashSet<String>()
        // stale ones first: they count against Telecom's cap on accounts per app
        for (id in before - desired) {
            if (unregister(telecom, handle(context, id))) removed += id
        }
        for (id in desired) {
            if (id in registeredThisProcess) continue
            if (register(context, telecom, id)) {
                registeredThisProcess += id
                added += id
            }
        }
        registeredThisProcess.retainAll(desired)
        val after = reconcile(desired, before, added, removed)
        if (after.usable != usableBefore || after.stale != staleBefore) {
            prefs(context).edit().putStringSet(KEY_REGISTERED, after.usable).putStringSet(KEY_STALE, after.stale).apply()
        }
        if (context !is XmppConnectionService) return
        // the chat list offers a new gateway when it refreshes, and the refresh checks again; a slot freed alone needs its own check
        if (after.usable != usableBefore) ContextCompat.getMainExecutor(context).execute(context::updateAccountUi)
        else if (after.stale != staleBefore) refreshSoon(context)
    }

    private fun register(context: Context, telecom: TelecomManager, id: String): Boolean {
        val (account, gateway) = parseHandleId(id) ?: return false
        val builder =
            PhoneAccount.builder(handle(context, id), account.toString())
                .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL))
                .setShortDescription(gateway.toString())
        // the avatar only when it is cached; the first letter tile otherwise
        if (context is XmppConnectionService) {
            val contact = context.findAccountByJid(account)?.roster?.getContactFromContactList(gateway)
            val avatar = contact?.let { context.avatarService.get(it, AvatarService.getSystemUiAvatarSize(context), true) }
            if (avatar != null) builder.setIcon(Icon.createWithBitmap(avatar))
        }
        return try {
            telecom.registerPhoneAccount(builder.build())
            true
        } catch (e: RuntimeException) {
            // a cap on the number of accounts (IllegalArgumentException), or a SecurityException
            Log.w(Config.LOGTAG, "could not register phone account $id", e)
            false
        }
    }

    private fun unregister(telecom: TelecomManager, handle: PhoneAccountHandle): Boolean =
        try {
            telecom.unregisterPhoneAccount(handle)
            true
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not unregister phone account ${handle.id}", e)
            false
        }

    /** The account is being deleted: its gateways' phone accounts go with it (a failed removal is retried by the next check). */
    @JvmStatic
    fun unregisterAll(context: Context, account: Account) {
        val accountJid = account.jid.asBareJid()
        executor.execute { sync(context, registered(context).filterNot { parseHandleId(it)?.first == accountJid }.toSet()) }
    }

    /**
     * For JingleRtpConnection.startRinging: whether Tatrak's own alert stays quiet for the incoming
     * call [id], because the phone app rings it or a reject is pending. Decided once per call.
     */
    @JvmStatic
    fun ownsIncoming(context: Context, id: AbstractJingleConnection.Id): Boolean {
        val call = decide(context, id)
        synchronized(call) {
            if (!call.phoneApp && !call.rejecting) return false
            call.quiet = context as? XmppConnectionService
            return true
        }
    }

    private fun decide(context: Context, id: AbstractJingleConnection.Id): IncomingCall {
        val now = SystemClock.elapsedRealtime()
        incomingCalls.values.removeIf { now - it.created > INCOMING_RECORD_MILLIS }
        return incomingCalls.computeIfAbsent(key(id.account.jid, id.sessionId)) { IncomingCall(id, incomingHandle(context, id)) }
    }

    private fun incomingHandle(context: Context, id: AbstractJingleConnection.Id): String? {
        if (!CallIntegration.hasSystemFeature(context)) return null
        val microphone = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return incomingOwner(prefs(context).getBoolean(KEY_INCOMING, true), microphone, registered(context), id.account.jid, id.with)
    }

    /**
     * Rings an incoming call from a gateway number in the phone app; false when it should ring the
     * usual way (switch off, no microphone grant, not a registered gateway, the account not enabled
     * in the phone app). Called before Tatrak's own call integration (Cheogram 524fbd166).
     */
    @JvmStatic
    fun addNewIncomingCall(context: Context, id: AbstractJingleConnection.Id): Boolean {
        val handleId = decide(context, id).handleId ?: return false
        val extras =
            Bundle().apply {
                putString(EXTRA_WITH, id.with.toString())
                putString(EXTRA_SESSION_ID, id.sessionId)
            }
        val bundle =
            Bundle().apply {
                putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts(PhoneAccount.SCHEME_TEL, id.with.local, null))
                putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, extras)
            }
        try {
            context.getSystemService(TelecomManager::class.java).addNewIncomingCall(handle(context, handleId), bundle)
        } catch (e: RuntimeException) {
            // SecurityException: the user has not enabled this account in the phone app; a
            // self-managed setup then rings through CallIntegrationConnectionService.addNewIncomingCallDefault
            Log.d(Config.LOGTAG, "gateway call not added to the phone app: ${e.message}")
            release(id.account.jid, id.sessionId, ring = true)
            return false
        }
        return true
    }

    /**
     * The phone app no longer holds the incoming call (refused it, or closed): startRinging stops
     * keeping quiet for it, and a call that is over loses its record. With [ring], the alert a
     * startRinging held back is posted now, by the service of the live session, unless a reject is pending.
     */
    internal fun release(account: Jid, sessionId: String, ring: Boolean) {
        val key = key(account, sessionId)
        val call = incomingCalls[key] ?: return
        val quiet =
            synchronized(call) {
                call.phoneApp = false
                call.quiet.takeIf { ring && !call.rejecting }
            }
        // outside the record's lock: the session's monitor is taken under it by startRinging
        val rtp = GatewayConnectionService.findRtpConnection(call.id.account, call.id.with, sessionId)
        if (rtp == null || rtp.isTerminated) {
            incomingCalls.remove(key)
            return
        }
        if (quiet != null && rtp.state in RINGABLE) quiet.notificationService.startRinging(call.id, rtp.media)
    }

    /** The phone app gave up the call while its session-initiate is still verified: true for the first give-up, which rejects it once it can. */
    internal fun giveUp(account: Jid, sessionId: String): Boolean {
        val call = incomingCalls[key(account, sessionId)] ?: return true
        synchronized(call) {
            if (call.rejecting) return false
            call.rejecting = true
            return true
        }
    }

    /** The pending reject is done (or abandoned): a session still alive then rings the usual way. */
    internal fun rejectSettled(account: Jid, sessionId: String) {
        incomingCalls[key(account, sessionId)]?.let { synchronized(it) { it.rejecting = false } }
        release(account, sessionId, ring = false)
    }

    internal val RINGABLE = setOf(AbstractJingleConnection.State.PROPOSED, AbstractJingleConnection.State.SESSION_INITIALIZED)
}
