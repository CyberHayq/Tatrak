package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.accounts.AccountChooserScreen
import am.cyberhayq.chat.ui.accounts.AccountEntry
import am.cyberhayq.chat.ui.accounts.AccountStatus
import am.cyberhayq.chat.ui.common.AVATAR_SIZE
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import java.util.function.Consumer
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tatrak: the Compose list of [ChooseAccountForProfilePictureActivity] and ShareViaAccountActivity
 * over their hidden classic one. A tap hands the account to the activity's own item-click code.
 */
internal class AccountChooserCompose(
    private val activity: XmppActivity,
    private val upNavigation: Boolean,
    private val onPick: Consumer<Account>,
) {

    private val state = MutableStateFlow(emptyList<AccountEntry>())
    private var accounts: Map<String, Account> = emptyMap()
    private var avatars: Job? = null

    fun attach(classic: View) {
        val title = activity.title.toString()
        val back = if (upNavigation) activity::finish else null
        // ShareViaAccountActivity sets no bar colours of its own
        activity.enableEdgeToEdge()
        activity.composeOver(classic) {
            val list by state.collectAsStateWithLifecycle()
            AccountChooserScreen(title, list, back, onPick = { key -> accounts[key]?.let(onPick::accept) })
        }
    }

    /** Called on the main thread with the list the classic adapter shows. */
    fun publish(list: List<Account>) {
        accounts = list.associateBy { it.uuid }
        val previous = state.value.associate { it.key to it.avatar }
        state.value = list.map { accountEntry(activity, it).copy(avatar = previous[it.uuid]) }
        avatars?.cancel()
        avatars = activity.loadAccountAvatars(list) { loaded ->
            state.update { rows -> rows.map { if (it.key in loaded) it.copy(avatar = loaded[it.key]) else it } }
        }
    }
}

/** An account's row: address, connection state and its colour, as the account list shows it. */
internal fun accountEntry(context: Context, account: Account): AccountEntry {
    val status = account.status
    val text =
        if (account.isServiceOutage) {
            val planned = account.serviceOutageStatus?.isPlanned == true
            context.getString(
                if (planned) R.string.account_status_service_outage_scheduled
                else R.string.account_status_service_outage_known
            )
        } else {
            context.getString(status.readableId)
        }
    return AccountEntry(
        key = account.uuid,
        address = account.jid.asBareJid().toString(),
        status = text,
        statusKind =
            when (status) {
                Account.State.ONLINE -> AccountStatus.CONNECTED
                Account.State.DISABLED, Account.State.LOGGED_OUT, Account.State.CONNECTING -> AccountStatus.QUIET
                else -> AccountStatus.ERROR
            },
        enabled = status != Account.State.DISABLED,
    )
}

/** Reads the accounts' avatars off the main thread and hands them, by account uuid, to [apply] on the main thread. */
internal fun XmppActivity.loadAccountAvatars(list: List<Account>, apply: (Map<String, Bitmap?>) -> Unit): Job? {
    val service = xmppConnectionService ?: return null
    val size = (AVATAR_SIZE * resources.displayMetrics.density).roundToInt()
    // a copy: the activity refills its own list when the service rebinds
    val accounts = list.toList()
    return lifecycleScope.launch {
        // a cancelled job drops what it read instead of handing over stale avatars
        val loaded = withContext(Dispatchers.IO) { accounts.associate { ensureActive(); it.uuid to service.avatarService.get(it, size, false) } }
        apply(loaded)
    }
}
