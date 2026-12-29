package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.chatlist.MainTab.BLOGS
import am.cyberhayq.chat.ui.chatlist.MainTab.CALLS
import am.cyberhayq.chat.ui.chatlist.MainTab.CHATS
import am.cyberhayq.chat.ui.chatlist.MainTab.CONTACTS
import am.cyberhayq.chat.ui.chatlist.MainTab.MEDIA
import am.cyberhayq.chat.ui.chatlist.MainTab.PROFILE
import am.cyberhayq.chat.ui.chatlist.MainTab.SAVED
import am.cyberhayq.chat.ui.chatlist.MainTab.SETTINGS
import org.junit.Assert.assertEquals
import org.junit.Test

/** The stored dock list ([DockItems]), the editor's edits ([DockEdits]) and what Profile stands for. */
class DockItemsTest {

    @Test
    fun nothingStoredIsTheDefault() = assertEquals(listOf(CHATS, CONTACTS, BLOGS, PROFILE), DockItems.parse(null))

    @Test
    fun anExistingFullLayoutKeepsCallsAndItsOrder() =
        assertEquals(listOf(CHATS, CALLS, MEDIA, SAVED, PROFILE), DockItems.parse("CHATS,CALLS,MEDIA,SAVED,PROFILE"))

    @Test
    fun activityCanBeInTheBar() =
        assertEquals("CHATS,ACTIVITY,PROFILE", DockItems.parse("CHATS,ACTIVITY,PROFILE").joinToString(",") { it.name })

    @Test
    fun unknownAndRepeatedNamesGo() = assertEquals(listOf(CHATS, SAVED, PROFILE), DockItems.parse("CHATS,STORIES,SAVED,SAVED,PROFILE"))

    @Test
    fun chatsAndProfileComeBack() = assertEquals(listOf(MEDIA, CHATS, PROFILE), DockItems.parse("MEDIA"))

    @Test
    fun anEmptyListKeepsChatsAndProfile() = assertEquals(listOf(CHATS, PROFILE), DockItems.parse(""))

    @Test
    fun atMostFiveWithChatsAndProfileKept() =
        assertEquals(listOf(CONTACTS, CALLS, SAVED, CHATS, PROFILE), DockItems.parse("CONTACTS,CALLS,SAVED,MEDIA,SETTINGS"))

    @Test
    fun anAddedItemGoesBeforeATrailingProfile() {
        assertEquals(listOf(CHATS, CALLS, MEDIA, PROFILE), DockEdits.added(listOf(CHATS, CALLS, PROFILE), MEDIA))
        assertEquals(listOf(PROFILE, CHATS, MEDIA), DockEdits.added(listOf(PROFILE, CHATS), MEDIA))
    }

    @Test
    fun theClassicBarsProfileIsSettingsOnlyWithoutASettingsItem() {
        assertEquals(true, profileIsSettings(floating = false, listOf(CHATS, PROFILE)))
        assertEquals(false, profileIsSettings(floating = false, listOf(CHATS, SETTINGS, PROFILE)))
        assertEquals(false, profileIsSettings(floating = true, listOf(CHATS, PROFILE)))
    }
}
