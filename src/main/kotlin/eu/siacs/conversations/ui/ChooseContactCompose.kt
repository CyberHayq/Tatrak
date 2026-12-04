package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.chatlist.styledAddress
import am.cyberhayq.chat.ui.choosecontact.ChooseContactActions
import am.cyberhayq.chat.ui.choosecontact.ChooseContactEntry
import am.cyberhayq.chat.ui.choosecontact.ChooseContactScreen
import am.cyberhayq.chat.ui.choosecontact.ChooseContactState
import am.cyberhayq.chat.ui.choosecontact.ChosenContact
import android.content.res.Resources
import android.graphics.Bitmap
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.ListItem
import eu.siacs.conversations.ui.util.SoftKeyboardUtils
import eu.siacs.conversations.xmpp.Jid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Tatrak: the Compose contact chooser of [ChooseContactActivity]. The activity keeps its logic (the
 * list in `filterContacts`, the selection set it saves as `selected_contacts`, the result intents,
 * the enter-address dialog) and its classic layout (inflated, hidden); this class draws what the
 * activity publishes and calls its methods back.
 */
internal class ChooseContactCompose(private val activity: ChooseContactActivity) : ChooseContactActions {

    val state =
        MutableStateFlow(
            ChooseContactState(
                title =
                    // the classic onStart's fallback for a title id that does not resolve
                    try {
                        activity.getString(activity.titleFromIntent)
                    } catch (e: Resources.NotFoundException) {
                        activity.getString(R.string.title_activity_choose_contact)
                    },
                multiple = activity.multiple,
                showEnterJid = activity.showEnterJid,
            )
        )

    /** Read by the activity when the service connects, so the list keeps the search. */
    var needle: String = ""
        private set

    // what the rows stand for, by key; replaced with each publish
    private var rows: Map<String, Contact> = emptyMap()

    // the contact each chip was picked from, so a JID two accounts name differently keeps its row's name
    // shortcut: lost on rotation (the chip falls back to the first account knowing the JID), save the keys if that shows
    private val pickedFrom = HashMap<String, Contact>()

    fun attach(classic: View) {
        // the start_searching preference opens the search at once, as the classic expanded its search view
        val initialSearch = if (activity.startSearching) "" else null
        activity.composeOver(classic) {
            val current by state.collectAsStateWithLifecycle()
            ChooseContactScreen(current, this, initialSearch)
        }
        publishSelection()
    }

    /** The list `filterContacts` hands the classic adapter; called on the main thread. */
    fun publish(list: List<ListItem>) {
        val byKey = LinkedHashMap<String, Contact>()
        for (item in list) if (item is Contact) byKey[item.account.uuid + "/" + item.address] = item
        rows = byKey
        state.update { s ->
            s.copy(
                contacts =
                    byKey.map { (key, contact) ->
                        ChooseContactEntry(key, contact.address.toString(), contact.displayName, styledAddress(activity, contact.address))
                    },
                loaded = true,
            )
        }
        // the chips' names, once the service knows the contacts restored from the saved state
        publishSelection()
    }

    private fun publishSelection() {
        state.update { s -> s.copy(selected = activity.selected.map { ChosenContact(it, contact(it)?.displayName ?: it) }) }
    }

    /** A picked address's contact: from the list, or from an eligible account's roster while the search hides it. */
    private fun contact(jid: String): Contact? {
        pickedFrom[jid]?.let { return it }
        rows.values.firstOrNull { it.address.toString() == jid }?.let { return it }
        val service = activity.xmppConnectionService ?: return null
        val address =
            try {
                Jid.of(jid)
            } catch (e: IllegalArgumentException) {
                return null
            }
        return service.accounts.filter(activity::isEligibleAccount).firstNotNullOfOrNull { it.roster.getContactFromContactList(address) }
    }

    // --- actions ------------------------------------------------------------------------------

    override fun back() {
        SoftKeyboardUtils.hideSoftKeyboard(activity)
        activity.finish()
    }

    override fun search(needle: String) {
        this.needle = needle
        activity.filterContacts(needle)
    }

    override fun searchDone() {
        activity.onEditorAction(null, EditorInfo.IME_ACTION_SEARCH, null)
    }

    override fun pick(key: String) {
        val contact = rows[key] ?: return
        // as the classic onItemClick: the keyboard goes first
        SoftKeyboardUtils.hideSoftKeyboard(activity)
        activity.onListItemClicked(contact)
    }

    // as the classic onItemCheckedStateChanged, on the same set
    override fun toggle(jid: String, key: String?) {
        if (activity.selected.remove(jid)) {
            pickedFrom.remove(jid)
        } else {
            activity.selected.add(jid)
            key?.let(rows::get)?.let { pickedFrom[jid] = it }
        }
        publishSelection()
    }

    // as the classic onDestroyActionMode
    override fun clearSelection() {
        activity.selected.clear()
        pickedFrom.clear()
        publishSelection()
    }

    override fun fab() = activity.onFabClicked(null)

    private fun item(key: String): Contact? = rows[key] ?: contact(key)

    override fun cachedAvatar(key: String, sizePx: Int): Bitmap? {
        val item = item(key) ?: return null
        return activity.xmppConnectionService?.avatarService?.get(item, sizePx, true)
    }

    /** As the classic row's AvatarWorkerTask: loaded per visible row, off the main thread. */
    override suspend fun avatar(key: String, sizePx: Int): Bitmap? {
        val item = item(key) ?: return null
        val service = activity.xmppConnectionService ?: return null
        return withContext(Dispatchers.IO) { service.avatarService.get(item, sizePx, false) }
    }
}
