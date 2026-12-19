package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.scheduled.ScheduledStore.BlockReason
import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.preference.PreferenceManager
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.manager.MultiUserChatManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Hands due scheduled messages to the ordinary send path, at most once on its own. Every row
 * operation runs on one thread, so none of them races a claim.
 */
class ScheduledDispatcher internal constructor(
    private val service: XmppConnectionService,
    val store: ScheduledStore,
    private val executor: ListeningExecutorService,
) {
    internal var clock: () -> Long = System::currentTimeMillis
    internal var fetchMembers: (Conversation) -> ListenableFuture<Void> = {
        it.account.xmppConnection.getManager(MultiUserChatManager::class.java).fetchMembers(it)
    }

    private var queuedRun: ListenableFuture<*>? = null

    init {
        executor.execute {
            guard("recovery") {
                service.restoredFromDatabaseLatch.await()
                store.load()
                for (row in store.recover()) notifyBlocked(row, service.findConversationByUuid(row.conversation))
            }
        }
    }

    /**
     * Hands over every pending row whose time has come, including rows that come due during the
     * run. Calls that arrive while a run waits in the queue share it, so a burst stays cheap.
     */
    @Synchronized
    fun runReady(): ListenableFuture<*> = queuedRun ?: executor.submit {
        synchronized(this) { queuedRun = null }
        val attempted = HashSet<String>()
        // Nothing ready: one indexed query and the alarm; the UI has nothing new to show.
        guard("run", ui = { attempted.isNotEmpty() }) { drain(attempted) }
    }.also { if (!it.isDone) queuedRun = it }

    private fun drain(attempted: MutableSet<String>) {
        while (true) {
            // Rows released or retried in this run are not tried again until the next run.
            val batch = store.ready(clock()).filter { it.uuid !in attempted }
            if (batch.isEmpty()) return
            for (row in batch) {
                attempted += row.uuid
                if (store.claim(row.uuid)) process(row)
            }
        }
    }

    /**
     * Writes a new row with the encryption, type and address the caller read on the UI thread when
     * the user confirmed; returns its uuid. Only plaintext and OMEMO can be scheduled.
     */
    fun schedule(conversation: String, body: String, due: Long, encryption: Int, mode: Int, address: String): ListenableFuture<String> {
        if (encryption != Message.ENCRYPTION_NONE && encryption != Message.ENCRYPTION_AXOLOTL) {
            return Futures.immediateFailedFuture(IllegalArgumentException("encryption $encryption cannot be scheduled"))
        }
        return guarded("schedule") { store.insert(conversation, mode, address, body, encryption, due, clock()).uuid }
    }

    /** Reads the chat's state now, on the caller's thread, and schedules with it. */
    fun schedule(conversation: Conversation, body: String, due: Long): ListenableFuture<String> =
        schedule(conversation.uuid, body, due, conversation.nextEncryption, conversation.mode, conversation.address.asBareJid().toString())

    /**
     * The operations carry the state and reason the user saw; a row that changed since is refused,
     * as is a row being handed over. The chat-screen checks ran before Send now.
     */
    fun sendNow(uuid: String, state: Int, reason: Int): ListenableFuture<Boolean> = guarded("send now") {
        store.sendNow(uuid, clock(), state, reason).also { done ->
            if (done) {
                // Cancelled first, so a notification about the new outcome stays.
                ScheduledNotifier.cancel(service, uuid)
                if (store.claim(uuid)) store.get(uuid)?.let(::process)
            }
        }
    }

    fun reschedule(uuid: String, due: Long, state: Int, reason: Int): ListenableFuture<Boolean> = guarded("reschedule") {
        store.reschedule(uuid, due, state, reason).also { if (it) ScheduledNotifier.cancel(service, uuid) }
    }

    fun delete(uuid: String, state: Int, reason: Int): ListenableFuture<Boolean> = guarded("delete") {
        store.delete(uuid, state, reason).also { if (it) ScheduledNotifier.cancel(service, uuid) }
    }

    fun deleteForConversation(conversation: String): ListenableFuture<*> = guarded("delete for chat") {
        store.deleteForConversation(conversation).forEach { ScheduledNotifier.cancel(service, it) }
    }

    /**
     * Runs [body] on the dispatcher thread; the alarm and the UI follow whatever happened. A claim
     * whose processing threw stays in state 1 and is blocked with reason 7 by the next dispatcher.
     */
    private fun <T> guarded(what: String, body: () -> T): ListenableFuture<T> = executor.submit<T> { guard(what, body = body) }

    private fun <T> guard(what: String, ui: () -> Boolean = { true }, body: () -> T): T {
        try {
            return body()
        } catch (e: Exception) {
            Log.e(Config.LOGTAG, "scheduled messages: $what failed", e)
            throw e
        } finally {
            finish(ui())
        }
    }

    private fun finish(ui: Boolean) {
        try {
            ScheduledAlarm.reconcile(service, store.nextAlarm(clock()))
        } catch (e: Exception) {
            Log.e(Config.LOGTAG, "scheduled messages: unable to reconcile the alarm", e)
        }
        if (ui) service.updateConversationUi()
    }

    private fun process(row: ScheduledStore.Row) {
        val conversation = service.findConversationByUuid(row.conversation)
        try {
            check(row, conversation)
        } catch (e: Exception) {
            Log.w(Config.LOGTAG, "scheduled message ${row.uuid} failed", e)
            block(row, conversation, BlockReason.HAND_OVER_UNCLEAR)
        }
    }

    // The checks of plan 4a to 4c, in order; the first that holds decides.
    private fun check(row: ScheduledStore.Row, found: Conversation?) {
        val group = row.mode == Conversation.MODE_MULTI
        val omemo = row.encryption == Message.ENCRYPTION_AXOLOTL
        // A group's default encryption needs the joined room, so it is compared once joined (fail closed meanwhile).
        changed(row, found, compareEncryption = !group)?.let { return block(row, found, it) }
        var conversation = checkNotNull(found)
        // Offline: wait for the connection, no attempt counted. A plaintext 1:1 waits in the send queue instead.
        if ((group || omemo) && !conversation.account.isOnlineAndConnected) return release(row)
        if (group) {
            if (!conversation.mucOptions.online()) return retry(row, conversation)
            roomChanged(row, conversation)?.let { return block(row, conversation, it) }
            if (omemo) {
                val fetched = membersFetched(conversation)
                // The wait may have taken 30 s: the chat as it is now, before the trust checks.
                val now = service.findConversationByUuid(row.conversation)
                changed(row, now, compareEncryption = true)?.let { return block(row, now, it) }
                conversation = checkNotNull(now)
                if (!conversation.account.isOnlineAndConnected) return release(row)
                if (!conversation.mucOptions.online()) return retry(row, conversation)
                roomChanged(row, conversation)?.let { return block(row, conversation, it) }
                if (!fetched) return retry(row, conversation)
            }
        }
        if (!omemo) return handOver(row, conversation, null)
        val axolotl = conversation.account.axolotlService
        val targets = axolotl.getCryptoTargets(conversation)
        if (!conversation.acceptedCryptoTargets.containsAll(targets)) return block(row, conversation, BlockReason.TRUST_NEEDED)
        // Only waiting on keys: the calls the chat screen makes, then a retry a minute later.
        val emptyLists = targets.filter { axolotl.hasEmptyDeviceList(it) && axolotl.getNumTrustedKeys(it) > 0 }
        if (emptyLists.isNotEmpty() || axolotl.findDevicesWithoutSession(conversation).isNotEmpty() || axolotl.hasPendingKeyFetches(targets)) {
            axolotl.createSessionsIfNeeded(conversation)
            emptyLists.forEach(axolotl::fetchDeviceIds)
            return retry(row, conversation)
        }
        if (axolotl.anyTargetHasNoTrustedKeys(targets)) return block(row, conversation, BlockReason.TRUST_NEEDED)
        val undecided = FingerprintStatus.createActiveUndecided()
        val contactKey = axolotl.getKeysWithTrust(undecided, targets).isNotEmpty()
        val ownKey = axolotl.getKeysWithTrust(undecided).isNotEmpty()
        if ((contactKey || ownKey) && askBeforeNewKeys(service)) return block(row, conversation, BlockReason.TRUST_NEEDED)
        // The send path encrypts for trusted devices only (decision 4); the notice tells the user.
        val target = conversation
        val notice = if (contactKey || ownKey) {
            { ScheduledNotifier.sentWithNewKey(service, row, target, targets, ownKey = !contactKey) }
        } else null
        handOver(row, conversation, notice)
    }

    /** 4a items 1 to 3: the block reason, or null when the chat is still the one the row was written for. */
    private fun changed(row: ScheduledStore.Row, conversation: Conversation?, compareEncryption: Boolean): Int? = when {
        conversation == null || conversation.status == Conversation.STATUS_ARCHIVED || !conversation.account.isEnabled ->
            BlockReason.UNAVAILABLE
        compareEncryption && conversation.nextEncryption != row.encryption -> BlockReason.ENCRYPTION_CHANGED
        conversation.mode != row.mode || conversation.address.asBareJid().toString() != row.address -> BlockReason.CHAT_CHANGED
        else -> null
    }

    /** A joined room: its encryption, then participation (4a items 2 and 4). */
    private fun roomChanged(row: ScheduledStore.Row, conversation: Conversation): Int? = when {
        conversation.nextEncryption != row.encryption -> BlockReason.ENCRYPTION_CHANGED
        !conversation.mucOptions.participating() -> BlockReason.NOT_PARTICIPANT
        else -> null
    }

    private fun release(row: ScheduledStore.Row) {
        store.release(row.uuid)
    }

    private fun handOver(row: ScheduledStore.Row, conversation: Conversation, newKey: (() -> Unit)?) {
        val message = Message(conversation, row.body, row.encryption)
        message.uuid = row.uuid
        try {
            service.encryptIfNeededAndSend(message).get(HAND_OVER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w(Config.LOGTAG, "scheduled message ${row.uuid}: send path failed", e)
        }
        // The send path writes the message before it returns; without it nobody can tell whether it went out.
        if (!service.databaseBackend.hasMessageWithUuid(row.uuid)) return block(row, conversation, BlockReason.HAND_OVER_UNCLEAR)
        store.handedOver(row.uuid)
        if (newKey != null) newKey() else ScheduledNotifier.cancel(service, row.uuid)
    }

    private fun membersFetched(conversation: Conversation): Boolean = try {
        fetchMembers(conversation).get(MEMBERS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        true
    } catch (e: Exception) {
        Log.d(Config.LOGTAG, "scheduled messages: members of ${conversation.address} not fetched", e)
        false
    }

    /** A wait made while online: retried a minute later, blocked after five. */
    private fun retry(row: ScheduledStore.Row, conversation: Conversation) {
        if (row.attempts + 1 >= MAX_ATTEMPTS) block(row, conversation, BlockReason.NETWORK_WAIT_RAN_OUT)
        else store.retry(row.uuid, clock() + RETRY_MS)
    }

    private fun block(row: ScheduledStore.Row, conversation: Conversation?, reason: Int) {
        store.block(row.uuid, reason)
        notifyBlocked(row, conversation)
    }

    private fun notifyBlocked(row: ScheduledStore.Row, conversation: Conversation?) =
        ScheduledNotifier.blocked(service, row, conversation?.name ?: row.address)

    companion object {
        const val MAX_ATTEMPTS = 5
        const val RETRY_MS = 60_000L
        private const val MEMBERS_TIMEOUT_SECONDS = 30L
        private const val HAND_OVER_TIMEOUT_SECONDS = 60L
        private const val ASK_NEW_KEYS = "tatrak_scheduled_ask_new_keys"

        private val executor: ListeningExecutorService by lazy {
            MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor { Thread(it, "tatrak-scheduled") })
        }
        @VisibleForTesting internal var instance: ScheduledDispatcher? = null

        /**
         * The exact-alarm permission was granted: re-arm on the dispatcher thread, so no run races it.
         * Not held with goAsync: a run or the restore can hold the thread past the broadcast limit,
         * and if the process dies first the inexact alarm already armed still fires.
         */
        @JvmStatic
        fun reconcileFromReceiver(context: Context) {
            val app = context.applicationContext
            executor.execute { ScheduledAlarm.reconcile(app) }
        }

        /** The dispatcher of this service instance; all instances share one thread. */
        @JvmStatic
        @Synchronized
        fun get(service: XmppConnectionService): ScheduledDispatcher =
            instance?.takeIf { it.service === service }
                ?: ScheduledDispatcher(service, ScheduledStore { service.databaseBackend.writableDatabase }, executor)
                    .also { instance = it }

        @JvmStatic
        fun askBeforeNewKeys(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(ASK_NEW_KEYS, context.resources.getBoolean(R.bool.tatrak_scheduled_ask_new_keys))
    }
}
