package am.cyberhayq.chat.dialer

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.StatusHints
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.services.CallIntegration
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.jingle.AbstractJingleConnection
import eu.siacs.conversations.xmpp.jingle.JingleRtpConnection
import eu.siacs.conversations.xmpp.jingle.Media
import eu.siacs.conversations.xmpp.jingle.RtpEndUserState
import eu.siacs.conversations.xmpp.manager.JingleManager
import java.util.concurrent.TimeUnit

/**
 * The phone app's calls through a PSTN gateway (issue #9): a managed ConnectionService whose
 * connections drive an ordinary Jingle audio call to `<number>@<gateway>`. Tatrak's own code; the
 * flow and the fixes come from Cheogram's ConnectionService.
 */
class GatewayConnectionService : ConnectionService() {
    private val bound = SettableFuture.create<XmppConnectionService>()
    private val binding =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                (binder as? XmppConnectionService.XmppConnectionBinder)?.let { bound.set(it.service) }
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }

    override fun onCreate() {
        super.onCreate()
        // as CallIntegrationConnectionService.ServiceConnectionService.bindService
        val intent = Intent(this, XmppConnectionService::class.java).setAction(XmppConnectionService.ACTION_CALL_INTEGRATION_SERVICE_STARTED)
        bindService(intent, binding, BIND_AUTO_CREATE)
    }

    override fun onDestroy() {
        super.onDestroy()
        unbindService(binding)
    }

    /**
     * [block] on the main thread once the service is bound: Telecom calls in on the main thread,
     * where the binding is delivered too, so waiting for it there (as the legacy service does) only times out.
     */
    private fun withService(connection: GatewayConnection, block: (XmppConnectionService) -> Unit) {
        val service = Futures.withTimeout(Futures.nonCancellationPropagating(bound), 5, TimeUnit.SECONDS, JingleManager.SCHEDULED_EXECUTOR_SERVICE)
        Futures.addCallback(
            service,
            object : FutureCallback<XmppConnectionService> {
                override fun onSuccess(result: XmppConnectionService) = block(result)

                override fun onFailure(t: Throwable) = connection.close(DisconnectCause.ERROR, "service connection not found")
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    override fun onCreateOutgoingConnection(manager: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val handleId = request.accountHandle?.id
        // a stale handle of a gateway that is gone (its removal failed) places nothing
        if (handleId == null || handleId !in GatewayPhoneAccounts.registered(this)) return failed(DisconnectCause.ERROR, "unknown phone account")
        val (accountJid, gateway) = parseHandleId(handleId) ?: return failed(DisconnectCause.ERROR, "unknown phone account")
        val number = request.address?.schemeSpecificPart?.let { dialedNumber(it, countries()) } ?: return failed(DisconnectCause.ERROR, "invalid number")
        val with = Jid.ofLocalAndDomain(number.e164, gateway.toString())
        val connection = GatewayConnection(this, accountJid, with, null, number.postDial, incoming = false)
        connection.setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, number.e164, null), TelecomManager.PRESENTATION_ALLOWED)
        // the legacy integration plays the ringback itself unless it is self-managed
        connection.setRingbackRequested(CallIntegration.selfManaged(this))
        connection.setInitializing()
        withService(connection) { connection.startOutgoing(it) }
        return connection
    }

    override fun onCreateIncomingConnection(manager: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val accountJid = request.accountHandle?.id?.let(::parseHandleId)?.first
        val extras = request.extras?.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS)
        val with = extras?.getString(GatewayPhoneAccounts.EXTRA_WITH)?.let(::jidOrNull)
        val sessionId = extras?.getString(GatewayPhoneAccounts.EXTRA_SESSION_ID)
        if (accountJid == null || with == null || sessionId == null) return failed(DisconnectCause.ERROR, "connection request is missing required information")
        val connection = GatewayConnection(this, accountJid, with, sessionId, "", incoming = true)
        // the caller's number, not ours (Cheogram f1f08c7aa)
        connection.setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, with.local, null), TelecomManager.PRESENTATION_ALLOWED)
        connection.setInitializing()
        withService(connection) { connection.startIncoming(it) }
        return connection
    }

    override fun onCreateIncomingConnectionFailed(manager: PhoneAccountHandle?, request: ConnectionRequest) {
        val accountJid = request.accountHandle?.id?.let(::parseHandleId)?.first ?: return
        val extras = request.extras?.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS) ?: return
        val with = extras.getString(GatewayPhoneAccounts.EXTRA_WITH)?.let(::jidOrNull) ?: return
        val sessionId = extras.getString(GatewayPhoneAccounts.EXTRA_SESSION_ID) ?: return
        Futures.addCallback(
            Futures.withTimeout(Futures.nonCancellationPropagating(bound), 5, TimeUnit.SECONDS, JingleManager.SCHEDULED_EXECUTOR_SERVICE),
            object : FutureCallback<XmppConnectionService> {
                override fun onSuccess(service: XmppConnectionService) {
                    // Telecom refused it for now (an emergency call, say): no ringing elsewhere, no second
                    // submission; the legacy reject ends it and logs it as missed
                    val account = service.findAccountByJid(accountJid) ?: return
                    Log.d(Config.LOGTAG, "the phone app refused the gateway call, rejecting it")
                    rejectIncoming(service, account, with, sessionId)
                }

                override fun onFailure(t: Throwable) = Unit
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    /** ISO codes to read a national number with: the network's, then the SIM's. */
    private fun countries(): List<String?> {
        val telephony = getSystemService(TelephonyManager::class.java) ?: return emptyList()
        return listOf(telephony.networkCountryIso, telephony.simCountryIso)
    }

    private fun failed(cause: Int, reason: String) = Connection.createFailedConnection(DisconnectCause(cause, reason))

    internal companion object {
        fun jidOrNull(value: String): Jid? =
            try {
                Jid.of(value)
            } catch (e: IllegalArgumentException) {
                null
            }

        fun findRtpConnection(account: Account?, with: Jid, sessionId: String): JingleRtpConnection? =
            account?.xmppConnection?.getManager(JingleManager::class.java)?.findJingleRtpConnection(with, sessionId)?.get()

        /**
         * The phone app gave up an incoming call (declined, hung up, refused, timed out): the legacy
         * reject (CallIntegration.onReject), now or, while the session-initiate is still verified
         * (state NULL), once it can take it.
         */
        fun rejectIncoming(service: XmppConnectionService, account: Account, with: Jid, sessionId: String) {
            val rtp = findRtpConnection(account, with, sessionId) ?: return
            if (rtp.state != AbstractJingleConnection.State.NULL) return rtp.onCallIntegrationReject()
            if (GatewayPhoneAccounts.giveUp(account.jid, sessionId)) PendingReject(service, account, with, sessionId).start()
        }

        /** The session's call, also once proceed turned the proposal to the bare [with] into it (RtpSessionActivity.endCall). */
        fun findCall(account: Account?, with: Jid, sessionId: String): JingleRtpConnection? =
            findRtpConnection(account, with, sessionId)
                ?: account?.xmppConnection?.getManager(JingleManager::class.java)?.findPromotedRtpConnection(with, sessionId)
    }
}

/**
 * The reject of an incoming call the phone app gave up while its session-initiate was still being
 * verified: applied by the transition that makes it answerable, or given up after [SETTLE_MILLIS].
 * On the main thread; listens like a phone app call, so the accounts stay in the background.
 */
private class PendingReject(
    private val service: XmppConnectionService,
    private val account: Account,
    private val with: Jid,
    private val sessionId: String,
) : XmppConnectionService.OnJingleRtpConnectionUpdate {
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    fun start() =
        handler.post {
            service.addPhoneAppCall(this)
            handler.postDelayed({ finish("not answerable in time") }, SETTLE_MILLIS)
            check()
        }

    override fun onJingleRtpConnectionUpdate(account: Account, with: Jid, sessionId: String, state: RtpEndUserState) {
        if (account == this.account && sessionId == this.sessionId) handler.post { check() }
    }

    override fun onAudioDeviceChanged(selectedAudioDevice: CallIntegration.AudioDevice, availableAudioDevices: Set<CallIntegration.AudioDevice>) = Unit

    private fun check() {
        if (done) return
        val rtp = GatewayConnectionService.findRtpConnection(account, with, sessionId) ?: return finish("gone")
        when {
            rtp.isTerminated -> finish("over")
            rtp.state != AbstractJingleConnection.State.NULL -> {
                rtp.onCallIntegrationReject()
                finish("rejected")
            }
        }
    }

    private fun finish(reason: String) {
        if (done) return
        done = true
        Log.d(Config.LOGTAG, "pending reject of the gateway call $sessionId: $reason")
        handler.removeCallbacksAndMessages(null)
        service.removePhoneAppCall(this)
        GatewayPhoneAccounts.rejectSettled(account.jid, sessionId)
    }

    companion object {
        const val SETTLE_MILLIS = 60_000L
    }
}

/** How long an incoming call waits for its session-initiate to be verified before the phone app gives it up. */
private const val READY_MILLIS = 10_000L

/** How long an outgoing call waits for the gateway's first answer (ringing or more) to its proposal. */
private const val ANSWER_MILLIS = 60_000L

/**
 * One call in the phone app. Telecom calls in on the main thread, and RTP updates are moved
 * there, so the fields need no lock.
 */
internal class GatewayConnection(
    private val context: GatewayConnectionService,
    private val accountJid: Jid,
    /** The bare number JID until the session starts, then the full JID of the session. */
    private var with: Jid,
    private var sessionId: String?,
    postDial: String,
    private val incoming: Boolean,
) : Connection(), XmppConnectionService.OnJingleRtpConnectionUpdate {
    private val main = ContextCompat.getMainExecutor(context)
    private val handler = Handler(Looper.getMainLooper())
    private var service: XmppConnectionService? = null
    private var account: Account? = null
    private var closed = false
    /** The RTP state is CONNECTED now: the DTMF queue runs only then. */
    private var connected = false
    /** The phone app gave the call up and the reject is sent or pending: no legacy alert when it closes. */
    private var rejected = false
    /** The inner integration whose audio Telecom routes ([GatewayPhoneAccounts.ownsAudio]). */
    private var ownedAudio: CallIntegration? = null

    /** Keypad tones and post-dial digits not sent yet. */
    private val dtmf = DtmfQueue(postDial)
    private val dtmfNext =
        Runnable {
            dtmf.done()
            pumpDtmf()
        }

    private var muted = false

    /** Telecom answered before the session could be (state NULL): answered once it can. */
    private var pendingAnswer = false
    private val notReady = Runnable { giveUp(DisconnectCause.ERROR, "session not ready in time") }
    private val noAnswer = Runnable { hangUp(DisconnectCause.ERROR, "no answer from the gateway") }

    init {
        audioModeIsVoip = true
        connectionCapabilities = CAPABILITY_MUTE
    }

    private fun rtp(): JingleRtpConnection? = sessionId?.let { GatewayConnectionService.findCall(account, with, it) }

    private fun jingle(): JingleManager? = account?.xmppConnection?.getManager(JingleManager::class.java)

    /** Listening before any state is read, so no update is missed. Not a UI listener: the accounts stay in the background. */
    private fun attach(service: XmppConnectionService, account: Account) {
        this.service = service
        this.account = account
        // also the microphone foreground type until this call closes (Cheogram 827e7bf59)
        service.addPhoneAppCall(this)
        sessionId?.let { GatewayPhoneAccounts.phoneAppSessions += GatewayPhoneAccounts.key(accountJid, it) }
    }

    /** RtpCallStarter's checks in its order (account state, permission, busy, soft disable), then the proposal. */
    fun startOutgoing(service: XmppConnectionService) {
        if (closed) return
        val account = service.findAccountByJid(accountJid) ?: return close(DisconnectCause.ERROR, "account not found")
        // isAccountInsufficientState: the phone app cannot show the legacy dialog that enables the account
        if (!account.isConnectionEnabled || AppSettings(service).isUseTor || account.isOnion) return close(DisconnectCause.ERROR, "account not usable for calls")
        // no session: a proposal would wait with no timeout
        if (account.status != Account.State.ONLINE) return close(DisconnectCause.ERROR, "account offline")
        // a gateway removed since the last check of the phone accounts
        if (account.roster.getContactFromContactList(with.domain)?.showInRoster() != true) return close(DisconnectCause.ERROR, "gateway not in the roster")
        if (ContextCompat.checkSelfPermission(service, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return close(DisconnectCause.ERROR, "no microphone permission")
        }
        if (JingleManager.isBusy(service.accounts)) return close(DisconnectCause.BUSY, "only one call at a time")
        if (account.setOption(Account.OPTION_SOFT_DISABLED, false)) service.updateAccount(account)
        // listening first: the proposal sends its first update (finding device) from inside
        attach(service, account)
        // the proposal starts the audio routing of the integration it creates, which then stays with Telecom
        GatewayPhoneAccounts.proposing.set(true)
        val proposal =
            try {
                account.xmppConnection.getManager(JingleManager::class.java).proposeJingleRtpSession(with, setOf(Media.AUDIO))
            } catch (e: IllegalStateException) {
                return close(DisconnectCause.BUSY, "phone is busy")
            } finally {
                GatewayPhoneAccounts.proposing.remove()
            } ?: return close(DisconnectCause.ERROR, "a call is already in progress")
        // not an earlier proposal to the same number, which another screen holds
        ownedAudio = proposal.callIntegration.takeIf { it in GatewayPhoneAccounts.audioOwners }
        sessionId = proposal.sessionId
        GatewayPhoneAccounts.phoneAppSessions += GatewayPhoneAccounts.key(accountJid, proposal.sessionId)
        // a gateway without presence subscription gets no discovery timeout from Jingle
        handler.postDelayed(noAnswer, ANSWER_MILLIS)
        setInitialized()
    }

    fun startIncoming(service: XmppConnectionService) {
        if (closed) return
        val account = service.findAccountByJid(accountJid) ?: return close(DisconnectCause.ERROR, "account not found")
        account.roster.getContactFromContactList(with)?.let { setCallerDisplayName(it.displayName, TelecomManager.PRESENTATION_ALLOWED) }
        attach(service, account)
        handler.postDelayed(notReady, READY_MILLIS)
        reconcileIncoming()
    }

    /** Rings once the session can be answered; a session that ended before the listener came closes here. */
    private fun reconcileIncoming() {
        if (closed || state == STATE_RINGING) return
        val rtp = rtp() ?: return close(DisconnectCause.CANCELED, "no incoming call")
        when {
            rtp.isTerminated -> close(DisconnectCause.CANCELED, "call over")
            rtp.state in GatewayPhoneAccounts.RINGABLE -> {
                handler.removeCallbacks(notReady)
                // before the accept starts the audio routing, which then stays with Telecom
                ownedAudio = rtp.callIntegration.also { GatewayPhoneAccounts.audioOwners += it }
                setRinging()
                if (pendingAnswer) onAnswer()
            }
            // a session-initiate still being verified: its transition to SESSION_INITIALIZED sends INCOMING_CALL
            rtp.state == AbstractJingleConnection.State.NULL -> Unit
            else -> close(DisconnectCause.CANCELED, "not answerable: ${rtp.state}")
        }
    }

    override fun onJingleRtpConnectionUpdate(account: Account, with: Jid, sessionId: String, state: RtpEndUserState) {
        if (account.jid.asBareJid() != accountJid) return
        main.execute {
            if (closed) return@execute
            if (sessionId != this.sessionId) return@execute
            // the session's full JID replaces the bare one of the proposal
            if (!with.isBareJid) this.with = with
            apply(state)
        }
    }

    private fun apply(state: RtpEndUserState) {
        val wasConnected = connected
        // RECONNECTING included: the DTMF queue waits for the media path
        connected = state == RtpEndUserState.CONNECTED
        if (state != RtpEndUserState.FINDING_DEVICE) handler.removeCallbacks(noAnswer)
        when (val step = telecomStep(state)) {
            TelecomStep.Initialized -> advance(STATE_NEW)
            TelecomStep.Dialing -> advance(STATE_DIALING)
            TelecomStep.Ringing -> if (incoming) reconcileIncoming()
            null -> Unit
            TelecomStep.Connecting -> {
                advance(STATE_ACTIVE)
                statusHints = StatusHints(context.getString(R.string.rtp_state_connecting), null, null)
            }
            TelecomStep.Connected -> {
                advance(STATE_ACTIVE)
                statusHints = null
                if (!wasConnected) pumpDtmf()
            }
            is TelecomStep.Disconnect -> return close(step.cause, state.name)
        }
        // the audio track and the app's audio manager come with the session: retried on each update
        applyAudio()
    }

    /** Telecom states in order, never backwards (Cheogram d375262dd, 3ee45952f, 3096f859a, 31c627135). */
    private fun advance(target: Int) {
        for (next in statesTo(state, target)) {
            when (next) {
                STATE_NEW -> setInitialized()
                STATE_DIALING -> setDialing()
                STATE_ACTIVE -> setActive()
            }
        }
    }

    /** Runs the next step of the DTMF queue. */
    private fun pumpDtmf() {
        if (closed) return
        when (val action = dtmf.step(connected) { rtp()?.applyDtmfTone(it) == true }) {
            is DtmfAction.Later -> handler.postDelayed(dtmfNext, action.millis)
            is DtmfAction.Wait -> setPostDialWait(action.rest)
            DtmfAction.Idle -> Unit
        }
    }

    override fun onPlayDtmfTone(c: Char) {
        if (closed) return
        dtmf.add(c)
        pumpDtmf()
    }

    override fun onPostDialContinue(proceed: Boolean) {
        if (!closed && dtmf.proceed(proceed)) pumpDtmf()
    }

    override fun onAnswer() {
        if (closed) return
        // Telecom can ring and answer before the session-initiate is verified
        if (state != STATE_RINGING) {
            pendingAnswer = incoming
            return
        }
        val rtp = rtp() ?: return close(DisconnectCause.CANCELED, "call gone")
        try {
            rtp.acceptCall()
        } catch (e: IllegalStateException) {
            close(DisconnectCause.CANCELED, "call gone")
        }
    }

    // audio only: a video answer is answered as audio
    override fun onAnswer(videoState: Int) = onAnswer()

    override fun onReject() = giveUp(DisconnectCause.REJECTED, "rejected")

    override fun onReject(rejectReason: Int) = onReject()

    /** An incoming call the phone app ends before it is answered: the Jingle side ends too ([GatewayConnectionService.rejectIncoming]). */
    private fun giveUp(cause: Int, reason: String) {
        if (closed) return
        val service = service
        val account = account
        val sessionId = sessionId
        if (service != null && account != null && sessionId != null) {
            rejected = true
            GatewayConnectionService.rejectIncoming(service, account, with, sessionId)
        }
        close(cause, reason)
    }

    override fun onDisconnect() = hangUp(DisconnectCause.LOCAL, "hung up")

    private fun hangUp(cause: Int, reason: String) {
        // a call that is over sends nothing (Cheogram bc05f1f24, 38450896d, 3d6b3e5c8)
        if (closed) return
        if (incoming && rtp()?.state == AbstractJingleConnection.State.NULL) return giveUp(cause, reason)
        val sessionId = sessionId
        try {
            val rtp = rtp()
            if (rtp != null) {
                rtp.endCall()
            } else if (sessionId != null) {
                // RtpSessionActivity.endCall: retract, then end the call proceed may have made of it meanwhile
                val jingle = jingle()
                jingle?.retractSessionProposal(with.asBareJid(), sessionId)
                jingle?.findPromotedRtpConnection(with, sessionId)?.endCall()
            }
        } catch (e: IllegalStateException) {
            // a session-initiate still being prepared
            Log.d(Config.LOGTAG, "gateway call could not be ended", e)
        }
        close(cause, reason)
    }

    override fun onAbort() = onDisconnect()

    override fun onCallAudioStateChanged(state: CallAudioState) {
        muted = state.isMuted
        applyAudio()
    }

    override fun onMuteStateChanged(isMuted: Boolean) {
        muted = isMuted
        applyAudio()
    }

    /** Telecom owns the route and mute; the app's audio manager never starts for this call, only the microphone follows the mute. */
    private fun applyAudio() {
        if (closed) return
        val rtp = rtp() ?: return
        try {
            // false or no track yet: again at the next RTP update (Cheogram 9f7a9498f, fc522ca38)
            if (!rtp.setMicrophoneEnabled(!muted)) Log.d(Config.LOGTAG, "microphone not set yet")
        } catch (e: IllegalStateException) {
            Log.d(Config.LOGTAG, "no audio track yet")
        }
    }

    // the app's audio manager does not run for this call (CallIntegration.startAudioRouting): no device changes come
    override fun onAudioDeviceChanged(selectedAudioDevice: CallIntegration.AudioDevice, availableAudioDevices: Set<CallIntegration.AudioDevice>) = Unit

    /** Never from onStateChanged: destroy() there deadlocks Telecom. */
    fun close(cause: Int, reason: String) {
        if (closed) return
        closed = true
        handler.removeCallbacksAndMessages(null)
        dtmf.close()
        setDisconnected(DisconnectCause(cause, reason))
        destroy()
        ownedAudio?.let { GatewayPhoneAccounts.audioOwners -= it }
        service?.removePhoneAppCall(this)
        sessionId?.let {
            GatewayPhoneAccounts.phoneAppSessions -= GatewayPhoneAccounts.key(accountJid, it)
            // a call the phone app drops while it still rings is handed back to the usual alert
            if (incoming) GatewayPhoneAccounts.release(accountJid, it, ring = !rejected)
        }
    }
}
