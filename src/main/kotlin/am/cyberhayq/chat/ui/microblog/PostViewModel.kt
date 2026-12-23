package am.cyberhayq.chat.ui.microblog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import am.cyberhayq.chat.microblog.BlogFeedCache
import androidx.lifecycle.viewModelScope
import eu.siacs.conversations.entities.Account
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PostViewModel(private val saved: SavedStateHandle) : ViewModel() {
    data class Reader(val uuid: String, val address: String)
    enum class Phase { Binding, Confirm, NoAccounts, Loading, AccountUnavailable, Offline, Result }

    data class State(
        val phase: Phase = Phase.Binding,
        val readers: List<Reader> = emptyList(),
        val selected: Reader? = null,
        val result: PostResult? = null,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private var resolve: ((String) -> Account?)? = null
    private var cache: BlogFeedCache? = null

    fun bound(
        link: PostLink.Item,
        sourceAccount: String?,
        openAutomatically: Boolean,
        accounts: List<Account>,
        cache: BlogFeedCache? = null,
        findAccount: (String) -> Account?,
    ) {
        resolve = findAccount
        this.cache = cache
        val readers = accounts.filter(Account::isEnabled).map { it.reader() }
        if (saved.get<Boolean>(INITIALIZED) != true) {
            saved[INITIALIZED] = true
            saved[SELECTED] = sourceAccount ?: readers.singleOrNull()?.uuid
            saved[CONFIRMED] = sourceAccount != null || (openAutomatically && readers.size == 1)
        }
        val uuid = saved.get<String>(SELECTED)
        val account = uuid?.let(findAccount)
        val selected = account?.reader()
        if (saved.get<Boolean>(CONFIRMED) == true) {
            if (account?.isEnabled != true) {
                cancel()
                mutableState.value = State(Phase.AccountUnavailable, selected = selected ?: state.value.selected)
            } else {
                mutableState.update { it.copy(selected = selected) }
                when (state.value.phase) {
                    Phase.Binding, Phase.AccountUnavailable -> load(link)
                    // An offline reader has not sent an IQ yet.
                    Phase.Offline -> if (account.isOnlineAndConnected && account.xmppConnection != null) load(link)
                    else -> Unit
                }
            }
        } else {
            mutableState.value = State(
                phase = if (readers.isEmpty()) Phase.NoAccounts else Phase.Confirm,
                readers = readers,
                selected = readers.firstOrNull { it.uuid == uuid },
            )
        }
    }

    fun select(uuid: String) {
        if (state.value.phase != Phase.Confirm) return
        val reader = state.value.readers.firstOrNull { it.uuid == uuid } ?: return
        saved[SELECTED] = uuid
        mutableState.update { it.copy(selected = reader) }
    }

    fun confirm(link: PostLink.Item) {
        if (state.value.phase != Phase.Confirm || state.value.selected == null) return
        saved[CONFIRMED] = true
        load(link)
    }

    fun retry(link: PostLink.Item) {
        val snapshot = state.value
        if (snapshot.phase == Phase.Offline || snapshot.result == PostResult.Failure.Connection) load(link)
    }

    fun cancel() {
        request?.cancel()
    }

    private fun load(link: PostLink.Item) {
        val uuid = saved.get<String>(SELECTED) ?: return
        val account = resolve?.invoke(uuid)
        val reader = account?.reader() ?: state.value.selected
        if (account?.isEnabled != true) {
            mutableState.value = State(Phase.AccountUnavailable, selected = reader)
            return
        }
        val connection = account.xmppConnection
        if (!account.isOnlineAndConnected || connection == null) {
            mutableState.value = State(Phase.Offline, selected = reader)
            return
        }

        mutableState.value = State(Phase.Loading, selected = reader)
        val cache = cache
        val publisher = link.publisher.toString()
        request = viewModelScope.launch {
            var denied = false
            // Before the try: a viewer cancelled while its mark waits still undoes exactly that mark.
            val token = cache?.token()
            try {
                // The Contacts feed may hold this item: a denial below must not leave it restorable. Without
                // the mark the read is not sent; the mark's database error shows as a connection failure.
                if (cache != null && token != null && !cache.prepare(uuid, publisher, token, link.id)) {
                    if (isActive) mutableState.value = State(Phase.Result, selected = reader, result = PostResult.Failure.Connection)
                    return@launch
                }
                val result = PostReader.read(connection, link)
                // The server's denial holds even if the account changed meanwhile: removing the copy shows nothing.
                denied = result == PostResult.Failure.Denied || result == PostResult.Failure.Unavailable
                val current = resolve?.invoke(uuid)
                // A cancelled read can still return its answer (to apply a denial); a newer load owns the state.
                if (isActive) mutableState.value = when {
                    current?.isEnabled != true -> State(Phase.AccountUnavailable, selected = reader)
                    !current.isOnlineAndConnected || current.xmppConnection !== connection ->
                        State(Phase.Result, selected = current.reader(), result = PostResult.Failure.Connection)
                    else -> State(Phase.Result, selected = current.reader(), result = result)
                }
                if (denied) cache?.deny(uuid, publisher, link.id)
            } finally {
                if (!denied && token != null) withContext(NonCancellable) { cache?.refinalize(uuid, publisher, token, link.id) }
            }
        }
    }

    private fun Account.reader() = Reader(uuid, jid.asBareJid().toString())

    private companion object {
        const val INITIALIZED = "initialized"
        const val SELECTED = "reader"
        const val CONFIRMED = "confirmed"
    }
}
