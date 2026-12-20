package am.cyberhayq.chat.ui.chatlist

import android.app.Application
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The folder model of issue #14: the stored value, the tab order and which tab stays selected. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class ChatFoldersTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val work = ChatFolder("f1", "Work", listOf("a", "b"))
    private val home = ChatFolder("f2", "Home", listOf("c"))
    private val setup = FolderSetup(ChatFolder.BUILT_INS + listOf("f1", "f2"), emptyList(), listOf(work, home))

    @Test
    fun absentOrBrokenValueGivesTodaysTabs() {
        val today = listOf(ChatFolder.ALL, ChatFolder.PERSONAL, ChatFolder.GROUPS, ChatFolder.UNREAD)
        assertEquals(today, FolderSetup.parse(null).tabs.map { it.id })
        assertEquals(today, FolderSetup.parse("not json").tabs.map { it.id })
        assertEquals(today, FolderSetup.parse("{}").tabs.map { it.id })
    }

    @Test
    fun roundTripKeepsOrderHiddenAndFolders() {
        val stored = setup.hide(ChatFolder.GROUPS).moved(3, 0)
        assertEquals(stored, FolderSetup.parse(stored.toJson()))
        assertEquals(listOf(ChatFolder.ALL, "f2", ChatFolder.PERSONAL, ChatFolder.UNREAD, "f1"), stored.tabs.map { it.id })
    }

    @Test
    fun parseIsLenient() {
        val raw =
            """{"order":["f1","nope","f1","unread"],"hidden":["groups","all","f1"],"extra":1,
               "folders":[{"id":"f1","name":"Work","chats":["a","a",""],"rule":"x"},{"id":"personal","name":"Fake"},
               {"id":"","name":"Empty"},{"id":"f1","name":"Again"}]}"""
        val parsed = FolderSetup.parse(raw)
        assertEquals(listOf(ChatFolder("f1", "Work", listOf("a"))), parsed.folders)
        assertEquals(listOf(ChatFolder.GROUPS), parsed.hidden)
        // placed ids first; Personal, neither placed nor hidden, goes last
        assertEquals(listOf("f1", ChatFolder.UNREAD, ChatFolder.PERSONAL), parsed.order)
    }

    @Test
    fun hideAndRestoreBuiltInsOnly() {
        val hidden = setup.hide(ChatFolder.PERSONAL)
        assertFalse(ChatFolder.PERSONAL in hidden.order)
        assertEquals(listOf(ChatFolder.PERSONAL), hidden.hidden)
        assertEquals(setup, setup.hide("f1"))
        assertEquals(setup, setup.hide(ChatFolder.ALL))
        val back = hidden.restore(ChatFolder.PERSONAL)
        assertEquals(ChatFolder.PERSONAL, back.order.last())
        assertTrue(back.hidden.isEmpty())
    }

    @Test
    fun savedTrimsAppendsNewAndKeepsPlaceOfOld() {
        val renamed = setup.saved(work.copy(name = "  Job ", chats = listOf("a", "a", "d")))
        assertEquals(setup.order, renamed.order)
        assertEquals(ChatFolder("f1", "Job", listOf("a", "d")), renamed.folder("f1"))
        val added = setup.saved(ChatFolder("f3", "New", listOf("x")))
        assertEquals("f3", added.order.last())
        assertEquals(3, added.folders.size)
    }

    @Test
    fun deletedLeavesOrderAndFolders() {
        val without = setup.deleted("f1")
        assertNull(without.folder("f1"))
        assertFalse("f1" in without.order)
    }

    @Test
    fun deletingTheSelectedTabSelectsThePreviousOne() {
        val before = setup.tabs.map { it.id }
        val after = setup.deleted("f1").tabs.map { it.id }
        assertEquals(ChatFolder.UNREAD, FolderSetup.selectAfter(before, after, "f1"))
        // another tab stays selected
        assertEquals("f2", FolderSetup.selectAfter(before, after, "f2"))
        // nothing before it is left: All
        assertEquals(ChatFolder.ALL, FolderSetup.selectAfter(listOf(ChatFolder.ALL, "x"), listOf(ChatFolder.ALL), "x"))
        assertEquals(ChatFolder.ALL, FolderSetup.selectAfter(emptyList(), listOf(ChatFolder.ALL), "unknown"))
    }

    @Test
    fun toggledAddsOrRemovesTheSelection() {
        val added = setup.toggled("f1", listOf("b", "c"))
        assertEquals(listOf("a", "b", "c"), added.folder("f1")!!.chats)
        val removed = added.toggled("f1", listOf("b", "c"))
        assertEquals(listOf("a"), removed.folder("f1")!!.chats)
        assertEquals(setup, setup.toggled("missing", listOf("a")))
    }

    @Test
    fun goneChatsLeaveEveryFolder() {
        assertEquals(listOf("b"), setup.withoutChats(listOf("a", "c")).folder("f1")!!.chats)
        assertEquals(emptyList<String>(), setup.withoutChats(listOf("c")).folder("f2")!!.chats)
        val pruned = setup.pruned(setOf("b"))
        assertEquals(listOf("b"), pruned.folder("f1")!!.chats)
        assertEquals(emptyList<String>(), pruned.folder("f2")!!.chats)
    }

    @Test
    fun nameFitsCountsWhatTheUserSees() {
        assertTrue(ChatFolder.nameFits("Twelve chars"))
        assertFalse(ChatFolder.nameFits("Thirteen char"))
        assertFalse(ChatFolder.nameFits("   "))
        // twelve emoji are twelve characters, not twenty-four chars
        assertTrue(ChatFolder.nameFits("😀".repeat(12)))
        assertTrue(ChatFolder.nameFits("  Work  "))
    }

    @Test
    fun ownFoldersShowTheirArchivedChatsInListOrder() {
        fun item(uuid: String, time: Long, pinned: Boolean = false, group: Boolean = false, archived: Boolean = false) =
            ChatListItem(uuid, uuid, group, "", null, false, false, false, time, 0, false, pinned, null, false, archived, null)
        val open = listOf(item("a", 10, pinned = true), item("b", 30, group = true))
        val archived = listOf(item("c", 20, archived = true))
        assertEquals(listOf("a", "c"), ChatFolder("f", "F", listOf("a", "c")).chatsIn(open, archived).map { it.uuid })
        assertEquals(listOf("b"), ChatFolder(ChatFolder.GROUPS).chatsIn(open, archived).map { it.uuid })
        assertEquals(listOf("a", "b"), ChatFolder(ChatFolder.ALL).chatsIn(open, archived).map { it.uuid })
    }

    @Test
    fun badgesCountOnlyUnmutedUnreadChatsInEachPage() {
        val a = ChatListItem("a", "a", false, "", null, false, false, false, 10, 5, false, true, null, false, false, null)
        val group = a.copy(uuid = "g", isGroup = true, isPinned = false)
        val open = listOf(a, group, a.copy(uuid = "m", isMuted = true), a.copy(uuid = "r", unreadCount = 0))
        val old = group.copy(uuid = "b", isArchived = true, timestamp = 20)
        val archived = listOf(old, old.copy(uuid = "c"), old.copy(uuid = "d", isMuted = true), old.copy(uuid = "e", unreadCount = 0))
        val mixed = work.copy(chats = listOf("a", "b", "m", "r", "d", "e", "missing"))
        val tabs = FolderSetup().tabs + listOf(mixed, home, ChatFolder("empty"))

        assertEquals(listOf(2, 1, 1, 2, 2, 1, 0), tabs.map { it.badgeCount(open, archived) })
        for (folder in tabs) {
            val displayed = folder.chatsIn(open, archived)
            assertEquals(folder.id, displayed.count { it.unreadCount > 0 && !it.isMuted }, folder.badgeCount(open, archived))
            assertEquals(0, folder.badgeCount(emptyList(), emptyList()))
        }
    }

    @Test
    fun removeChatsWritesNothingWithoutFolders() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().clear().commit()
        ChatFolders.removeChats(context, listOf("a"))
        assertFalse(prefs.contains(ChatFolders.KEY))
        ChatFolders.write(context, { setup }, null)
        ChatFolders.removeChats(context, listOf("a"))
        assertEquals(listOf("b"), ChatFolders.read(context).folder("f1")!!.chats)
    }

    /** Two actions from one drawn setup (a double tap in "Add to folder") both land. */
    @Test
    fun eachWriteStartsFromTheStoredSetup() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ChatFolders.write(context, { setup }, null)
        ChatFolders.write(context, { it.toggled("f1", listOf("x")) }, null)
        ChatFolders.write(context, { it.toggled("f2", listOf("x")) }, null)
        val stored = ChatFolders.read(context)
        assertEquals(listOf("a", "b", "x"), stored.folder("f1")!!.chats)
        assertEquals(listOf("c", "x"), stored.folder("f2")!!.chats)
    }

    /** A drag's order keeps a folder added and drops one deleted while the finger was down. */
    @Test
    fun reorderedKeepsTabsChangedMeanwhile() {
        val dragged = listOf("f2", ChatFolder.PERSONAL, ChatFolder.GROUPS, ChatFolder.UNREAD, "f1")
        val now = setup.deleted("f1").saved(ChatFolder("f3", "New", listOf("d")))
        assertEquals(listOf("f2", ChatFolder.PERSONAL, ChatFolder.GROUPS, ChatFolder.UNREAD, "f3"), now.reordered(dragged).order)
    }
}
