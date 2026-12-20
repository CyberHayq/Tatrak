package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.rememberPreference
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import androidx.preference.PreferenceManager
import eu.siacs.conversations.R
import eu.siacs.conversations.services.XmppConnectionService
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * One tab of the chat list: "All", a built-in filter (Personal, Groups, Unread) or a folder of
 * chats picked by hand (issue #14). [chats] holds the picked conversation uuids of an own folder.
 */
@Immutable
data class ChatFolder(val id: String, val name: String = "", val chats: List<String> = emptyList()) {
    val builtIn: Boolean get() = id == ALL || id in BUILT_INS

    fun matches(chat: ChatListItem): Boolean =
        when (id) {
            ALL -> true
            PERSONAL -> !chat.isGroup
            GROUPS -> chat.isGroup
            UNREAD -> chat.unreadCount > 0
            else -> chat.uuid in chats
        }

    /**
     * The folder's chats: a built-in filters the open chats; an own folder also shows its archived
     * chats (Telegram's `alwaysShow` comes before the archive check), in the list's order.
     */
    fun chatsIn(chats: List<ChatListItem>, archived: List<ChatListItem>): List<ChatListItem> {
        val open = chats.filter(::matches)
        if (builtIn) return open
        val old = archived.filter(::matches)
        return if (old.isEmpty()) open else (open + old).sortedWith(LIST_ORDER)
    }

    fun badgeCount(chats: List<ChatListItem>, archived: List<ChatListItem>): Int {
        fun counts(chat: ChatListItem) = chat.unreadCount > 0 && !chat.isMuted && matches(chat)
        return chats.count(::counts) + if (builtIn) 0 else archived.count(::counts)
    }

    @Composable
    fun label(): String =
        when (id) {
            ALL -> stringResource(R.string.tatrak_tab_all)
            PERSONAL -> stringResource(R.string.tatrak_tab_personal)
            GROUPS -> stringResource(R.string.tatrak_tab_groups)
            UNREAD -> stringResource(R.string.tatrak_tab_unread)
            else -> name
        }

    companion object {
        const val ALL = "all"
        const val PERSONAL = "personal"
        const val GROUPS = "groups"
        const val UNREAD = "unread"
        val BUILT_INS = listOf(PERSONAL, GROUPS, UNREAD)

        /** Telegram's MAX_NAME_LENGTH, in characters as the user sees them (an emoji is one). */
        const val MAX_NAME = 12

        fun nameFits(name: String): Boolean = name.isNotBlank() && name.trim().let { it.codePointCount(0, it.length) } <= MAX_NAME

        fun newId(): String = UUID.randomUUID().toString()

        // the chat list's own order (Conversation.compareTo): pinned first, then the newest
        private val LIST_ORDER = compareByDescending<ChatListItem> { it.isPinned }.thenByDescending { it.timestamp }
    }
}

/**
 * The folder setup kept in one preference: the tabs after "All" in order ([order]: built-in and own
 * folder ids), the built-ins the user hid, and the own folders. With the preference absent the tabs
 * are the built-ins as before.
 */
@Immutable
data class FolderSetup(
    val order: List<String> = ChatFolder.BUILT_INS,
    val hidden: List<String> = emptyList(),
    val folders: List<ChatFolder> = emptyList(),
) {
    /** "All", then the tabs in order. */
    val tabs: List<ChatFolder> by lazy { listOf(ChatFolder(ChatFolder.ALL)) + order.map { id -> folder(id) ?: ChatFolder(id) } }

    fun folder(id: String): ChatFolder? = folders.firstOrNull { it.id == id }

    fun hide(id: String) = if (id in ChatFolder.BUILT_INS) copy(order = order - id, hidden = hidden - id + id) else this

    /** A hidden built-in comes back as the last tab, as Telegram adds a recommended folder. */
    fun restore(id: String) = if (id in hidden) copy(order = order + id, hidden = hidden - id) else this

    fun moved(from: Int, to: Int) = copy(order = order.toMutableList().apply { add(to, removeAt(from)) })

    /** The tabs in the dragged order [ids]; tabs added or removed meanwhile keep or lose their place. */
    fun reordered(ids: List<String>) = copy(order = ids.filter { it in order } + order.filterNot { it in ids })

    /** A new folder goes last; an existing one keeps its place. */
    fun saved(folder: ChatFolder): FolderSetup {
        val clean = folder.copy(name = folder.name.trim(), chats = folder.chats.distinct())
        return if (folder(folder.id) != null) copy(folders = folders.map { if (it.id == folder.id) clean else it })
        else copy(order = order + folder.id, folders = folders + clean)
    }

    fun deleted(id: String) = copy(order = order - id, folders = folders.filterNot { it.id == id })

    /** Adds [uuids] to folder [id], or removes them when it already holds them all (the "Add to folder" check mark). */
    fun toggled(id: String, uuids: List<String>): FolderSetup {
        val folder = folder(id) ?: return this
        val all = folder.chats.containsAll(uuids)
        return saved(folder.copy(chats = if (all) folder.chats - uuids.toSet() else folder.chats + uuids))
    }

    /** Deleted chats leave every folder, so a chat started again later does not come back into old ones. */
    fun withoutChats(uuids: Collection<String>): FolderSetup {
        val gone = uuids.toSet()
        return copy(folders = folders.map { f -> if (f.chats.any { it in gone }) f.copy(chats = f.chats - gone) else f })
    }

    /** Only the chats that still exist (an account removed takes its chats away). */
    fun pruned(existing: Set<String>) = copy(folders = folders.map { f -> f.copy(chats = f.chats.filter { it in existing }) })

    fun toJson(): String =
        JSONObject()
            .put("order", JSONArray(order))
            .put("hidden", JSONArray(hidden))
            .put(
                "folders",
                JSONArray(folders.map { JSONObject().put("id", it.id).put("name", it.name).put("chats", JSONArray(it.chats)) }),
            )
            .toString()

    companion object {
        /**
         * Reads the stored value; unknown fields are ignored, so later builds can add folder rules.
         * Unknown or repeated ids are dropped, and a built-in neither placed nor hidden goes last.
         */
        fun parse(raw: String?): FolderSetup {
            if (raw.isNullOrBlank()) return FolderSetup()
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return FolderSetup()
            fun strings(key: String): List<String> {
                val array = json.optJSONArray(key) ?: return emptyList()
                return (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotEmpty) }
            }
            val folders =
                json.optJSONArray("folders")?.let { array ->
                    (0 until array.length()).mapNotNull { i ->
                        val f = array.optJSONObject(i) ?: return@mapNotNull null
                        val id = f.optString("id")
                        if (id.isEmpty() || id == ChatFolder.ALL || id in ChatFolder.BUILT_INS) return@mapNotNull null
                        val chats = f.optJSONArray("chats")
                        ChatFolder(id, f.optString("name"), (0 until (chats?.length() ?: 0)).map { chats!!.optString(it) }.filter(String::isNotEmpty).distinct())
                    }.distinctBy { it.id }
                } ?: emptyList()
            val hidden = strings("hidden").filter { it in ChatFolder.BUILT_INS }.distinct()
            val known = ChatFolder.BUILT_INS.filter { it !in hidden } + folders.map { it.id }
            val placed = strings("order").filter { it in known }.distinct()
            return FolderSetup(placed + (known - placed.toSet()), hidden, folders)
        }

        /** The tab to show once the tabs are [now]: [selected] if it is still there, else the one before it, else "All". */
        fun selectAfter(before: List<String>, now: List<String>, selected: String): String {
            if (selected in now) return selected
            val at = before.indexOf(selected)
            return before.take(at.coerceAtLeast(0)).lastOrNull { it in now } ?: ChatFolder.ALL
        }
    }
}

/** The stored [FolderSetup]: not in backups, like the other Tatrak settings. */
object ChatFolders {
    const val KEY = "tatrak_chat_folders"

    fun read(context: Context): FolderSetup = FolderSetup.parse(prefs(context).getString(KEY, null))

    /**
     * Applies [change] to the stored setup, not to one a screen drew earlier, so two quick actions
     * both land; then drops the chats that are gone (the service holds every chat of every account).
     */
    fun write(context: Context, change: (FolderSetup) -> FolderSetup, service: XmppConnectionService?) {
        val setup = change(read(context))
        // an empty list: not restored from the database yet, so nothing can be told gone
        val existing = service?.conversations?.mapTo(HashSet()) { it.uuid }.orEmpty()
        val kept = if (existing.isEmpty()) setup else setup.pruned(existing)
        prefs(context).edit().putString(KEY, kept.toJson()).apply()
    }

    /** A deleted chat leaves every folder; nothing is written while no folder was ever set up. */
    fun removeChats(context: Context, uuids: Collection<String>) {
        val raw = prefs(context).getString(KEY, null) ?: return
        val setup = FolderSetup.parse(raw)
        val without = setup.withoutChats(uuids)
        if (without != setup) prefs(context).edit().putString(KEY, without.toJson()).apply()
    }

    @Composable fun remember(): FolderSetup = rememberPreference(KEY) { FolderSetup.parse(it.getString(KEY, null)) }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
