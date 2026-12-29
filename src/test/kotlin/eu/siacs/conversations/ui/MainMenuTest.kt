package eu.siacs.conversations.ui

import am.cyberhayq.chat.activity.ActivityStore
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.ChatListViewModel
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.chatlist.NewChatFab
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.TatrakStyle
import android.Manifest
import android.os.Looper
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.ViewModelProvider
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.services.ChatListCacheTest
import eu.siacs.conversations.xmpp.Jid
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** With a bottom bar there is no side menu: its entries are on the Profile page (owner, 2026-12-26). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp-xhdpi",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, ReviewFlowsTest.SearchTaskShadow::class],
)
class MainMenuTest {
    @get:Rule val compose = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val preferences get() = PreferenceManager.getDefaultSharedPreferences(app)

    @Before
    fun prepare() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        AccountFilter.select(app, null)
        ReviewFlowsTest.Host.service = ReviewFlowsTest.TestService(app)
    }

    @After
    fun stop() {
        try {
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            preferences.edit().clear().commit()
            ReviewFlowsTest.Host.service = null
        }
    }

    private fun start(style: TatrakStyle = TatrakStyle.GLASS, floating: Boolean = true, vararg dock: MainTab = arrayOf(MainTab.CHATS, MainTab.CALLS, MainTab.PROFILE)) {
        TatrakStyle.set(app, style)
        FloatingBars.set(app, floating)
        DockItems.set(app, dock.toList())
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
        awaitList()
    }

    /** The list is built off the main thread; without it Profile has no archive and Activity no text. */
    private fun awaitList() {
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(controller.get(), "onBackendConnected") }
        val model = ViewModelProvider(checkNotNull(controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment)))[ChatListViewModel::class.java]
        val end = System.nanoTime() + 5_000 * 1_000_000L
        settle()
        while (!model.state.value.loaded && System.nanoTime() < end) {
            Thread.sleep(10)
            settle()
        }
        assertEquals("the chat list did not load", true, model.state.value.loaded)
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun openProfile() {
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(
                controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment), "selectTab", ClassParameter.from(MainTab::class.java, MainTab.PROFILE),
            )
        }
        settle()
    }

    private fun text(id: Int) = app.getString(id)

    private fun count(id: Int) = compose.onAllNodesWithText(text(id)).fetchSemanticsNodes().size

    /** The page is a lazy list: an entry below the window exists once it is scrolled to. */
    private fun offered(id: Int) = count(id) > 0 || runCatching {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text(id)))
    }.isSuccess

    private fun assertOffered(vararg ids: Int) =
        assertEquals("missing", emptyList<String>(), ids.filterNot(::offered).map(::text))

    private fun tap(id: Int) {
        assertOffered(id)
        compose.onNodeWithText(text(id)).performClick()
        settle()
    }

    @Test
    fun aBottomBarLeavesNoMenuButtonAndNoSwipe() {
        start()
        assertEquals(0, compose.onAllNodesWithContentDescription(text(R.string.tatrak_open_menu)).fetchSemanticsNodes().size)
        compose.onRoot().performTouchInput { swipeRight() }
        settle()
        assertEquals("the swipe opens a menu", 0, count(R.string.scan_qr_code))
    }

    @Test
    fun profileHasTheMenusEntries() {
        start()
        openProfile()
        assertOffered(
            R.string.tatrak_activity_title, R.string.contacts, R.string.tatrak_media_tab_media, R.string.tatrak_saved_messages,
            R.string.action_accounts, R.string.scan_qr_code, R.string.action_settings,
        )
    }

    /** What the bar holds is not repeated: the only "Calls" and "Settings" are the bar's. */
    @Test
    fun profileLeavesOutWhatTheBarHas() {
        start(dock = arrayOf(MainTab.CHATS, MainTab.CALLS, MainTab.SETTINGS, MainTab.PROFILE))
        openProfile()
        assertOffered(R.string.contacts)
        assertEquals(1, count(R.string.tatrak_calls))
        assertEquals(1, count(R.string.action_settings))
    }

    @Test
    fun activityOpensFromProfileSurvivesARestartAndGoesBackToIt() {
        start()
        openProfile()
        tap(R.string.tatrak_activity_title)
        compose.onNodeWithText(text(R.string.tatrak_activity_empty)).assertExists()
        controller.recreate()
        controller.get().supportFragmentManager.executePendingTransactions()
        awaitList()
        compose.onNodeWithText(text(R.string.tatrak_activity_empty)).assertExists()
        compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
        settle()
        assertOffered(R.string.scan_qr_code)
    }

    @Test
    fun theArchiveOpensFromProfile() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        service.chat(service.a, Jid.of("friend@example.com"))
        service.chat(service.a, Jid.of("oldproject@example.com")).tatrakArchivedAt = 1L
        start()
        openProfile()
        tap(R.string.tatrak_archive)
        compose.onNodeWithText("oldproject", substring = true, ignoreCase = true).assertExists()
        compose.onNodeWithText("friend", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    private fun back() {
        compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun openArchiveFromProfile() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        service.chat(service.a, Jid.of("friend@example.com"))
        service.chat(service.a, Jid.of("oldproject@example.com")).tatrakArchivedAt = 1L
        start()
        openProfile()
        tap(R.string.tatrak_archive)
    }

    /** As every other entry of the page. */
    @Test
    fun backFromTheArchiveReturnsToProfile() {
        openArchiveFromProfile()
        back()
        assertOffered(R.string.scan_qr_code)
    }

    @Test
    fun backFromTheArchiveReturnsToProfileAfterARestart() {
        openArchiveFromProfile()
        controller.recreate()
        controller.get().supportFragmentManager.executePendingTransactions()
        awaitList()
        compose.onNodeWithText("oldproject", substring = true, ignoreCase = true).assertExists()
        back()
        assertOffered(R.string.scan_qr_code)
    }

    @Test
    fun theArchivesArrowReturnsToProfile() {
        openArchiveFromProfile()
        compose.onNodeWithContentDescription(text(R.string.tatrak_close_search)).performClick()
        settle()
        assertOffered(R.string.scan_qr_code)
    }

    @Test
    fun theSwipeOutOfTheArchiveReturnsToProfile() {
        openArchiveFromProfile()
        compose.onNodeWithText("oldproject", substring = true, ignoreCase = true).performTouchInput { swipeRight() }
        settle()
        assertOffered(R.string.scan_qr_code)
    }

    /** Only the visit that began on Profile ends there. */
    @Test
    fun anArchiveOpenedFromTheListReturnsToTheList() {
        openArchiveFromProfile()
        back()
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(
                controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment), "selectTab", ClassParameter.from(MainTab::class.java, MainTab.CHATS),
            )
        }
        settle()
        compose.onNodeWithText("friend", substring = true, ignoreCase = true).assertExists()
        compose.onNodeWithText(text(R.string.tatrak_archive)).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.onNodeWithText("friend", substring = true, ignoreCase = true).assertDoesNotExist()
        back()
        compose.onNodeWithText("friend", substring = true, ignoreCase = true).assertExists()
    }

    @Test
    fun anEmptyArchiveIsNotOffered() {
        start()
        openProfile()
        assertOffered(R.string.scan_qr_code)
        assertEquals(false, offered(R.string.tatrak_archive))
    }

    /** Slate and Sea's bar without a Settings item: its Profile is the Settings page, which gets the entries. */
    @Test
    fun theClassicBarsProfileHasThemToo() {
        start(TatrakStyle.SLATE_SEA, floating = false)
        openProfile()
        assertOffered(R.string.tatrak_activity_title, R.string.action_accounts, R.string.scan_qr_code, R.string.tatrak_saved_messages)
    }

    @Test
    fun withoutTheNewChatButtonProfileOffersNewChat() {
        NewChatFab.set(app, false)
        start()
        openProfile()
        assertOffered(R.string.tatrak_new_chat)
    }

    /** Activity keeps swipes to itself; the Profile page it covered must get them back. */
    @Test
    fun theTabsSwipeAgainAfterActivityWasOpenedFromProfile() {
        start(dock = arrayOf(MainTab.CHATS, MainTab.PROFILE))
        openProfile()
        tap(R.string.tatrak_activity_title)
        compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
        settle()
        compose.onRoot().performTouchInput { swipeRight() }
        settle()
        assertEquals("still on Profile", 0, count(R.string.tatrak_my_profile))
    }

    private fun openActivityFromProfile() {
        start(dock = arrayOf(MainTab.CHATS, MainTab.PROFILE))
        openProfile()
        tap(R.string.tatrak_activity_title)
        assertActivityPage(R.string.tatrak_tab_all)
    }

    /** Its tabs tell Activity from the Profile page, which has an entry of the same name. */
    private fun assertActivityPage(tab: Int) {
        assertEquals("Activity is closed", 1, count(R.string.tatrak_activity_invitations))
        compose.onNodeWithText(text(tab)).assertIsSelected()
    }

    private fun assertBackOnProfile() {
        assertEquals("Activity is still open", 0, count(R.string.tatrak_activity_invitations))
        assertOffered(R.string.scan_qr_code)
    }

    /** A drag across the window at [y] of its height, from and to parts of its width. */
    private fun drag(from: Float, to: Float, y: Float = 0.5f, toY: Float = y, millis: Long = 200) {
        compose.onRoot().performTouchInput { swipe(Offset(width * from, height * y), Offset(width * to, height * toY), millis) }
        settle()
    }

    /** The main tabs stay where they were: the swipe is not theirs too. */
    @Test
    fun aSwipeOnActivitysFirstPageGoesBackToProfile() {
        openActivityFromProfile()
        drag(0.2f, 0.8f)
        assertBackOnProfile()
    }

    /** Nothing but Activity itself is under the finger there: its pager begins below the tabs. */
    @Test
    fun aSwipeOnActivitysTitleGoesBackToo() {
        openActivityFromProfile()
        val title = compose.onNodeWithText(text(R.string.tatrak_activity_title)).fetchSemanticsNode().boundsInRoot.center.y
        val height = compose.onRoot().fetchSemanticsNode().size.height
        drag(0.3f, 0.9f, y = title / height)
        assertBackOnProfile()
    }

    @Test
    @Config(sdk = [30])
    fun aSwipeOnActivitysFirstPageGoesBackOnAndroid11() = aSwipeOnActivitysFirstPageGoesBackToProfile()

    /** Without a bottom bar Activity opens over the chat list. */
    @Test
    fun aSwipeOutOfActivityReturnsToTheChatList() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        service.chat(service.a, Jid.of("friend@example.com"))
        start(TatrakStyle.TELEGRAM, floating = false)
        compose.onNodeWithContentDescription(text(R.string.tatrak_open_menu)).performClick()
        settle()
        tap(R.string.tatrak_activity_title)
        assertActivityPage(R.string.tatrak_tab_all)
        drag(0.2f, 0.8f)
        assertEquals("Activity is still open", 0, count(R.string.tatrak_activity_invitations))
        compose.onNodeWithText("friend", substring = true, ignoreCase = true).assertExists()
    }

    @Test
    fun onALaterPageOfActivityTheSwipeTurnsToThePreviousOne() {
        openActivityFromProfile()
        tap(R.string.tatrak_activity_contact_requests)
        assertActivityPage(R.string.tatrak_activity_contact_requests)
        drag(0.2f, 0.8f)
        assertActivityPage(R.string.tatrak_activity_invitations)
        drag(0.2f, 0.8f)
        assertActivityPage(R.string.tatrak_tab_all)
    }

    @Test
    fun aLeftwardSwipeTurnsActivitysPageOnly() {
        openActivityFromProfile()
        drag(0.8f, 0.2f)
        assertActivityPage(R.string.tatrak_activity_invitations)
    }

    @Test
    fun aShortOrVerticalDragLeavesActivityOpen() {
        openActivityFromProfile()
        drag(0.2f, 0.4f, millis = 2_000)
        assertActivityPage(R.string.tatrak_tab_all)
        drag(0.4f, 0.5f, y = 0.3f, toY = 0.8f)
        assertActivityPage(R.string.tatrak_tab_all)
    }

    /** As the system does when its own back gesture takes the finger: that back must stay the only one. */
    @Test
    fun aCancelledSwipeLeavesActivityOpen() {
        openActivityFromProfile()
        compose.onRoot().performTouchInput {
            down(Offset(width * 0.2f, centerY))
            repeat(12) { moveBy(Offset(width * 0.05f, 0f)) }
            cancel()
        }
        settle()
        assertActivityPage(R.string.tatrak_tab_all)
    }

    /** The four tabs are wider than a phone: a drag on them scrolls them back first. */
    @Test
    fun aSwipeOnActivitysScrolledTabsScrollsThem() {
        openActivityFromProfile()
        fun allTab() = compose.onNodeWithText(text(R.string.tatrak_tab_all)).fetchSemanticsNode()
        val tabs = allTab().boundsInRoot.center.y / compose.onRoot().fetchSemanticsNode().size.height
        val start = allTab().positionInRoot.x
        drag(0.8f, 0.2f, y = tabs)
        assertTrue("the tabs do not scroll", allTab().positionInRoot.x < start)
        drag(0.2f, 0.8f, y = tabs)
        assertActivityPage(R.string.tatrak_tab_all)
        assertEquals(start, allTab().positionInRoot.x, 1f)
    }

    /** Activity in the bar, between Calls and Profile, stored as the editor stores it. */
    private fun startWithActivityInTheBar(style: TatrakStyle = TatrakStyle.GLASS, floating: Boolean = true) {
        start(style, floating)
        compose.runOnIdle { preferences.edit().putString(DockItems.KEY, "CHATS,CALLS,ACTIVITY,PROFILE").commit() }
        settle()
    }

    /** A dock item: clickable and selectable, unlike a page title or a menu entry of the same text. */
    private fun dockItem(id: Int) =
        compose.onNode(hasText(text(id)) and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))

    private fun openActivityTab() {
        dockItem(R.string.tatrak_activity_title).performClick()
        settle()
        dockItem(R.string.tatrak_activity_title).assertIsSelected()
        assertActivityPage(R.string.tatrak_tab_all)
    }

    @Test
    fun activityInTheBarIsATabAndBackGoesToChats() {
        startWithActivityInTheBar()
        openActivityTab()
        back()
        dockItem(R.string.tatrak_dock_chats).assertIsSelected()
        assertEquals("Activity is still shown", 0, count(R.string.tatrak_activity_invitations))
    }

    @Test
    fun activityIsATabOfTheClassicBarToo() {
        startWithActivityInTheBar(TatrakStyle.SLATE_SEA, floating = false)
        openActivityTab()
        back()
        dockItem(R.string.tatrak_dock_chats).assertIsSelected()
    }

    /** As Calls and Blogs: its own filters first, the next tab only past the last one. */
    @Test
    fun aSwipePastActivitysLastFilterGoesToTheNextTab() {
        startWithActivityInTheBar()
        openActivityTab()
        for (filter in listOf(R.string.tatrak_activity_invitations, R.string.tatrak_activity_contact_requests, R.string.tatrak_activity_accounts)) {
            drag(0.8f, 0.2f)
            assertActivityPage(filter)
            dockItem(R.string.tatrak_activity_title).assertIsSelected()
        }
        drag(0.8f, 0.2f)
        dockItem(R.string.tatrak_tab_profile).assertIsSelected()
    }

    /** To the previous tab, not to Chats or Profile as the screen opened from the menu goes back. */
    @Test
    fun aSwipeBackOnActivitysFirstFilterGoesToThePreviousTab() {
        startWithActivityInTheBar()
        openActivityTab()
        drag(0.2f, 0.8f)
        dockItem(R.string.tatrak_calls).assertIsSelected()
    }

    @Test
    fun activityInTheBarIsNotRepeatedOnProfile() {
        startWithActivityInTheBar()
        dockItem(R.string.tatrak_activity_title).assertExists()
        openProfile()
        assertOffered(R.string.contacts)
        assertEquals(1, count(R.string.tatrak_activity_title))
    }

    private fun pendingRequests(vararg senders: String) {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        Shadow.extract<ChatListCacheTest.Feed>(service.activityStore).entries = senders.map { address ->
            val sender = Jid.of(address)
            ActivityStore.Entry(address, service.a.uuid, sender, false, sender, null, null, 1)
        }
    }

    /** The same number as "Activity · N", on Chats and on the other tabs' bars. */
    @Test
    @Config(shadows = [ChatListCacheTest.Feed::class])
    fun activitysItemCountsWhatIsPending() {
        pendingRequests("one@example.com", "two@example.com")
        startWithActivityInTheBar()
        dockItem(R.string.tatrak_activity_title).assert(hasText("2"))
        openProfile()
        dockItem(R.string.tatrak_activity_title).assert(hasText("2"))
        dockItem(R.string.tatrak_calls).assert(!hasText("2"))
    }

    @Test
    fun activitysItemHasNoCountWhenNothingIsPending() {
        startWithActivityInTheBar()
        dockItem(R.string.tatrak_activity_title).assert(!hasText("0"))
    }

    /** The row above the chats goes to the tab: a second Activity over Chats would hide the bar. */
    @Test
    @Config(shadows = [ChatListCacheTest.Feed::class])
    fun thePendingRowOpensTheActivityTab() {
        pendingRequests("stranger@example.com")
        startWithActivityInTheBar()
        compose.onNodeWithText(app.getString(R.string.tatrak_activity_pending, 1)).performClick()
        settle()
        assertActivityPage(R.string.tatrak_tab_all)
        dockItem(R.string.tatrak_activity_title).assertIsSelected()
    }

    @Test
    fun theActivityTabAndItsFilterSurviveARestart() {
        startWithActivityInTheBar()
        openActivityTab()
        tap(R.string.tatrak_activity_contact_requests)
        controller.recreate()
        controller.get().supportFragmentManager.executePendingTransactions()
        awaitList()
        dockItem(R.string.tatrak_activity_title).assertIsSelected()
        assertActivityPage(R.string.tatrak_activity_contact_requests)
    }

    /** A chat opened meanwhile (a notification) covers the tab; Back returns to it as it was. */
    @Test
    fun backFromAChatReturnsToTheActivityTab() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        val chat = service.chat(service.a, Jid.of("friend@example.com"))
        startWithActivityInTheBar()
        openActivityTab()
        tap(R.string.tatrak_activity_contact_requests)
        compose.runOnIdle { controller.get().switchToConversation(chat) }
        controller.get().supportFragmentManager.executePendingTransactions()
        settle()
        back()
        controller.get().supportFragmentManager.executePendingTransactions()
        settle()
        dockItem(R.string.tatrak_activity_title).assertIsSelected()
        assertActivityPage(R.string.tatrak_activity_contact_requests)
    }

    @Test
    fun activityTakenOffTheBarLeavesForChatsAndComesBackToProfile() {
        startWithActivityInTheBar()
        openActivityTab()
        compose.runOnIdle { DockItems.set(app, listOf(MainTab.CHATS, MainTab.CALLS, MainTab.PROFILE)) }
        settle()
        dockItem(R.string.tatrak_dock_chats).assertIsSelected()
        openProfile()
        assertOffered(R.string.tatrak_activity_title)
    }

    @Test
    fun theVersionIsProfilesLastLine() {
        start()
        openProfile()
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("${text(R.string.app_name)} $version".trim()))
    }

    @Test
    fun profileSwitchesDayAndNight() {
        start()
        openProfile()
        compose.onNodeWithContentDescription(text(R.string.tatrak_drawer_toggle_theme)).performClick()
        settle()
        assertNotNull(preferences.getString(AppSettings.THEME, null))
    }

    /** Telegram's style without floating bars has no bottom bar, so its menu stays. */
    @Test
    fun withoutABottomBarTheMenuStays() {
        start(TatrakStyle.TELEGRAM, floating = false)
        compose.onNodeWithContentDescription(text(R.string.tatrak_open_menu)).performClick()
        settle()
        for (id in listOf(R.string.tatrak_activity_title, R.string.contacts, R.string.tatrak_calls, R.string.scan_qr_code, R.string.action_settings)) {
            compose.onNodeWithText(text(id)).assertExists()
        }
    }
}
