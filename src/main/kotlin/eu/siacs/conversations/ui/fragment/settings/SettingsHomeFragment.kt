package eu.siacs.conversations.ui.fragment.settings

import am.cyberhayq.chat.dialer.DialerSetup
import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.ChatFoldersActivity
import am.cyberhayq.chat.ui.common.BarSearchField
import am.cyberhayq.chat.ui.common.TopBarSearch
import am.cyberhayq.chat.ui.onboarding.OnboardingTour
import am.cyberhayq.chat.ui.settings.AccountHeader
import am.cyberhayq.chat.ui.settings.LanguageFragment
import am.cyberhayq.chat.ui.settings.SettingsHomeScreen
import am.cyberhayq.chat.ui.settings.SettingsRow
import am.cyberhayq.chat.ui.settings.SettingsSearchEntry
import am.cyberhayq.chat.ui.settings.SettingsSearchTarget
import am.cyberhayq.chat.ui.settings.SettingsSearchable
import am.cyberhayq.chat.ui.settings.appearanceRows
import am.cyberhayq.chat.ui.settings.appLanguageSummary
import am.cyberhayq.chat.ui.settings.SettingsContent
import am.cyberhayq.chat.ui.settings.settingsPageAnimator
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.animation.Animator
import android.content.Context
import android.content.Intent
import android.app.NotificationManager
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.ActionBar
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.core.os.bundleOf
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import com.google.android.material.color.DynamicColors
import com.google.common.base.Strings
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.BuildConfig
import eu.siacs.conversations.R
import eu.siacs.conversations.services.CallIntegration
import eu.siacs.conversations.services.QuickConversationsService
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.AboutActivity
import eu.siacs.conversations.ui.OnboardingActivity
import eu.siacs.conversations.ui.XmppActivity
import eu.siacs.conversations.ui.interfaces.OnBackendConnected
import eu.siacs.conversations.utils.AccountUtils
import eu.siacs.conversations.utils.Compatibility
import eu.siacs.conversations.utils.UIHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Start page of the settings: replaces the plain [MainSettingsFragment] list with a
 * Telegram-style one; every row opens the existing preference page the old list linked to.
 */
class SettingsHomeFragment : Fragment(), OnBackendConnected {

    private var account by mutableStateOf<AccountHeader?>(null)

    /** Re-read on resume: choosing the language already in effect recreates nothing, but its row shows the choice. */
    private var sections by mutableStateOf<List<List<SettingsRow>>>(emptyList())

    /** What the bar's search field holds; null: no search. Change it with [search]. */
    private var query by mutableStateOf<String?>(null)

    /** Counts the openings: each one focuses the field again. */
    private var searches by mutableIntStateOf(0)

    private val closeSearch =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = search(null)
        }

    /** The field in the activity's bar; it lives as long as the fragment, so coming back from a page does not raise the keyboard. */
    private val searchField by lazy {
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycle))
            setContent {
                TatrakTheme {
                    val focus = LocalFocusManager.current
                    BarSearchField(
                        // text the keyboard still commits after the search was closed does not open it again
                        TopBarSearch(query.orEmpty(), stringResource(R.string.search), { if (query != null) query = it }, onDone = focus::clearFocus, focusRequest = searches),
                        onBar = MaterialTheme.colorScheme.onSurface,
                        muted = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString(QUERY)
        closeSearch.isEnabled = query != null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(QUERY, query)
    }

    private fun search(text: String?) {
        query = text
        closeSearch.isEnabled = text != null
        showSearchField(text != null)
        requireActivity().invalidateMenu()
    }

    private fun showSearchField(shown: Boolean) {
        val bar = (requireActivity() as AppCompatActivity).supportActionBar ?: return
        if (shown) bar.setCustomView(searchField, ActionBar.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        bar.setDisplayShowCustomEnabled(shown)
        bar.setDisplayShowTitleEnabled(!shown)
    }

    private val searchButton =
        object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                if (query != null) return
                menu.add(R.string.search).setIcon(R.drawable.ic_search_24dp).setOnMenuItemClickListener { searches++; search(""); true }
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            }

            override fun onMenuItemSelected(menuItem: MenuItem) = false
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().addMenuProvider(searchButton, viewLifecycleOwner)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, closeSearch)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        sections = sections()
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                SettingsContent {
                    val list = rememberLazyListState()
                    SettingsSearchable(query, sections, { settingsSearchIndex(requireContext(), it, open = ::open) }) {
                        SettingsHomeScreen(account, { AccountUtils.launchManageAccounts(requireActivity()) }, sections, list = list)
                    }
                }
            }
        }
    }

    private fun sections() = settingsSections(requireContext()) { open(it, null) }

    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? = settingsPageAnimator(this, enter)

    override fun onStart() {
        super.onStart()
        requireActivity().setTitle(R.string.title_activity_settings)
        showSearchField(query != null)
        loadAccount()
    }

    override fun onStop() {
        showSearchField(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        sections = sections()
    }

    override fun onBackendConnected() = loadAccount()

    private fun loadAccount() {
        val service = (activity as? XmppActivity)?.xmppConnectionService ?: return
        viewLifecycleOwnerLiveData.value?.lifecycleScope?.launch { account = settingsAccount(service, resources) ?: return@launch }
    }

    private fun open(page: Int, target: String?) {
        // the page slides in under its own title
        showSearchField(false)
        parentFragmentManager
            .beginTransaction()
            .setReorderingAllowed(true)
            .replace(R.id.fragment_container, page(page, target)!!)
            .addToBackStack(null)
            .commit()
    }

    companion object {
        private const val QUERY = "query"

        /**
         * The page a row opens, by the row's title; null for anything else (the extra comes from outside too). [target] is
         * the row a search result opens it at ([SettingsSearchTarget]).
         */
        @JvmStatic
        @JvmOverloads
        fun page(title: Int, target: String? = null): Fragment? =
            when (title) {
                R.string.tatrak_appearance -> AppearanceFragment()
                R.string.pref_title_interface -> InterfaceSettingsFragment()
                R.string.pref_chat_bubbles -> InterfaceBubblesSettingsFragment()
                R.string.tatrak_language -> LanguageFragment()
                R.string.notifications -> NotificationsSettingsFragment()
                R.string.pref_privacy -> PrivacySettingsFragment()
                R.string.pref_title_security -> SecuritySettingsFragment()
                R.string.pref_presence_settings -> AvailabilitySettingsFragment()
                R.string.pref_attachments -> AttachmentsSettingsFragment()
                R.string.pref_connection_options -> ConnectionSettingsFragment()
                R.string.backup_and_restore -> BackupSettingsFragment()
                R.string.unified_push_distributor -> UpSettingsFragment()
                R.string.tatrak_updates -> if (BuildConfig.IN_APP_UPDATES) UpdatesSettingsFragment() else null
                else -> null
            }?.apply { if (target != null) arguments = bundleOf(SettingsSearchTarget to target) }
    }
}

/**
 * The settings home's header: the account the app is filtered to, else the first, as [SettingsHomeFragment] and the chat
 * list's Profile tab show it.
 */
internal suspend fun settingsAccount(service: XmppConnectionService, resources: Resources): AccountHeader? {
    val first = AccountFilter.selected(service) ?: service.accounts.firstOrNull() ?: return null
    val size = (64 * resources.displayMetrics.density).toInt()
    val avatar = withContext(Dispatchers.IO) { service.avatarService.get(first, size, false) }
    val name = first.displayName ?: first.jid.local ?: first.jid.toString()
    return AccountHeader(name, first.jid.asBareJid().toString(), avatar, UIHelper.getColorForName(name))
}

/** The settings home's rows; [open] gets the row's title, which [SettingsHomeFragment.page] turns into its page. */
internal fun settingsSections(context: Context, open: (Int) -> Unit): List<List<SettingsRow>> {
    fun row(icon: Int, title: Int, summary: Int?, tint: Long) =
        SettingsRow(icon, context.getString(title), summary?.let(context::getString), Color(tint)) { open(title) }
    val showPush = !Strings.isNullOrEmpty(context.getString(R.string.default_push_server))
    return listOf(
        listOf(
            row(R.drawable.ic_palette_24dp, R.string.tatrak_appearance, R.string.tatrak_appearance_summary, 0xFF3E88F7),
            row(R.drawable.ic_touch_app_24dp, R.string.pref_title_interface, R.string.pref_summary_appearance, 0xFF4AA6E0),
            SettingsRow(R.drawable.ic_folder_open_24dp, context.getString(R.string.tatrak_folders), context.getString(R.string.tatrak_folders_summary), Color(0xFF5AC8FA)) {
                ChatFoldersActivity.launch(context)
            },
            SettingsRow(R.drawable.ic_public_24dp, context.getString(R.string.tatrak_language), appLanguageSummary(context), Color(0xFFA36CD9)) {
                open(R.string.tatrak_language)
            },
        ),
        listOf(
            row(R.drawable.ic_notifications_24dp, R.string.notifications, R.string.pref_notifications_summary, 0xFFEB5545),
            row(R.drawable.ic_privacy_tip_24dp, R.string.pref_privacy, R.string.pref_privacy_summary, 0xFF8E8E93),
            row(R.drawable.ic_security_24dp, R.string.pref_title_security, R.string.pref_summary_security, 0xFF5BB45B),
            row(R.drawable.ic_lightbulb_24dp, R.string.pref_presence_settings, R.string.pref_presence_settings_summary, 0xFFF0A030),
        ),
        listOfNotNull(
            row(R.drawable.ic_attachment_24dp, R.string.pref_attachments, R.string.pref_attachments_summary, 0xFF2CB4C5),
            row(
                R.drawable.ic_settings_ethernet_24dp,
                R.string.pref_connection_options,
                if (ConnectionSettingsFragment.hideChannelDiscovery()) R.string.pref_connection_summary
                else R.string.pref_connection_summary_w_cd,
                0xFF7C6CEB,
            ),
            row(R.drawable.ic_archive_24dp, R.string.backup_and_restore, R.string.pref_backup_summary, 0xFFE57A3C),
            if (showPush) row(R.drawable.ic_cloud_sync_24dp, R.string.unified_push_distributor, R.string.unified_push_summary, 0xFF5E9BD6) else null,
        ),
        listOfNotNull(
            if (BuildConfig.IN_APP_UPDATES) SettingsRow(
                R.drawable.ic_new_releases_24dp,
                context.getString(R.string.tatrak_updates),
                context.getString(R.string.tatrak_update_current_version, BuildConfig.VERSION_NAME),
                Color(0xFF34A853),
            ) {
                open(R.string.tatrak_updates)
            } else null,
            SettingsRow(R.drawable.ic_play_circle_24dp, context.getString(R.string.tatrak_onboarding), null, Color(0xFFA36CD9)) {
                context.startActivity(OnboardingActivity.intent(context, OnboardingTour.SETTINGS))
            },
            SettingsRow(
                R.drawable.ic_help_24dp,
                context.getString(R.string.title_activity_about_x, BuildConfig.APP_NAME),
                null,
                Color(0xFF8E8E93),
            ) {
                context.startActivity(Intent(context, AboutActivity::class.java))
            },
        ),
    )
}

/**
 * What the settings search finds: the settings home's rows ([sections]) and, by what [open] needs to open their page, the
 * rows of every page, read from the page's XML in the app's language and from [appearanceRows]. What a page hides on this
 * phone is left out ([hiddenRows]). [appLock]: the app lock's row is shown.
 */
internal fun settingsSearchIndex(
    context: Context,
    sections: List<List<SettingsRow>>,
    appLock: Boolean = BuildConfig.DEBUG,
    open: (page: Int, target: String?) -> Unit,
): List<SettingsSearchEntry> {
    val home = sections.flatten()
    val entries = home.mapTo(mutableListOf()) { SettingsSearchEntry(it.title, it.summary, null, it.icon, it.tint, it.onClick) }
    val hidden = hiddenRows(context, appLock)
    val settings = AppSettings(context)
    val stored = PreferenceManager.getDefaultSharedPreferences(context)
    // UnifiedPush without a push server has no row on the home, and so no page
    fun tile(page: Int) = home.firstOrNull { it.title == context.getString(page) }

    fun addPage(page: Int, xml: Int, tile: SettingsRow, path: String) {
        // an inflated preference stores its XML default when it has none yet: here nothing is stored
        val screen = PreferenceManager(context).apply { preferenceDataStore = NoStore }.inflateFromResource(context, xml, null)
        fun add(group: PreferenceGroup) {
            for (preference in (0 until group.preferenceCount).map(group::getPreference)) {
                if (!preference.isVisible || preference.key in hidden) continue
                if (preference is PreferenceCategory) {
                    add(preference)
                    continue
                }
                // the choice in force, for the descriptions that name it
                if (preference is ListPreference) {
                    if (preference.key == AppSettings.NOTIFICATION_CONTENT) preference.value = settings.notificationContent
                    else stored.getString(preference.key, null)?.let { preference.value = it }
                }
                val title = preference.title?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val summary =
                    when (preference.key) {
                        // the pages write these in code
                        AppSettings.SHOW_AVATARS_11 -> context.getString(if (settings.isAlignStart) R.string.pref_show_11_chats_summary else R.string.pref_show_11_sender_chats_summary)
                        AppSettings.BACKUP_LOCATION -> context.getString(R.string.pref_create_backup_summary, settings.backupLocationAsPath)
                        "tatrak_update_check_now" -> context.getString(R.string.tatrak_update_current_version, BuildConfig.VERSION_NAME)
                        // only the chosen value, no description; so are the lists' (summaryProvider)
                        AppSettings.OMEMO, AppSettings.AUTOMATIC_MESSAGE_DELETION -> null
                        else -> preference.summary?.toString()?.takeIf { it.isNotBlank() && preference.summaryProvider == null }
                    }
                entries += SettingsSearchEntry(title, summary, path, tile.icon, tile.tint) { open(page, preference.key ?: title) }
            }
        }
        add(screen)
    }

    tile(R.string.tatrak_appearance)?.let { tile ->
        val style = TatrakStyle.read(context)
        val rows = appearanceRows(style, FloatingBars.read(context, style), DynamicColors.isDynamicColorAvailable(), settings.isDynamicColorsDesired)
        for ((title, summary) in rows) {
            entries += SettingsSearchEntry(context.getString(title), summary?.let(context::getString), tile.title, tile.icon, tile.tint) {
                open(R.string.tatrak_appearance, title.toString())
            }
        }
    }
    for ((page, xml) in SearchedPages) {
        val tile = tile(page) ?: continue
        addPage(page, xml, tile, tile.title)
        if (page == R.string.pref_title_interface) {
            addPage(R.string.pref_chat_bubbles, R.xml.preferences_interface_bubbles, tile, tile.title + " › " + context.getString(R.string.pref_chat_bubbles))
        }
    }
    return entries
}

private val SearchedPages =
    listOf(
        R.string.pref_title_interface to R.xml.preferences_interface,
        R.string.notifications to R.xml.preferences_notifications,
        R.string.pref_privacy to R.xml.preferences_privacy,
        R.string.pref_title_security to R.xml.preferences_security,
        R.string.pref_presence_settings to R.xml.preferences_availability,
        R.string.pref_attachments to R.xml.preferences_attachments,
        R.string.pref_connection_options to R.xml.preferences_connection,
        R.string.backup_and_restore to R.xml.preferences_backup,
        R.string.unified_push_distributor to R.xml.preferences_up,
        R.string.tatrak_updates to R.xml.tatrak_preferences_updates,
    )

private object NoStore : PreferenceDataStore() {
    override fun putString(key: String, value: String?) = Unit

    override fun putStringSet(key: String, values: Set<String>?) = Unit

    override fun putInt(key: String, value: Int) = Unit

    override fun putLong(key: String, value: Long) = Unit

    override fun putFloat(key: String, value: Float) = Unit

    override fun putBoolean(key: String, value: Boolean) = Unit
}

/** The rows the pages hide on this phone, by the conditions of their onCreatePreferences; SettingsSearchPagesTest compares the two. */
private fun hiddenRows(context: Context, appLock: Boolean): Set<String> = buildSet {
    if (!appLock) add("tatrak_app_lock")
    if (!Blogs.enabled) addAll(listOf("tatrak_blogs", "tatrak_blog_alerts", "tatrak_open_microblog_links_automatically"))
    if (!DynamicColors.isDynamicColorAvailable()) add(AppSettings.DYNAMIC_COLORS)
    if (Compatibility.twentySix()) {
        addAll(
            listOf(
                AppSettings.NOTIFICATION_RINGTONE,
                AppSettings.NOTIFICATION_HEADS_UP,
                AppSettings.NOTIFICATION_VIBRATE,
                AppSettings.NOTIFICATION_LED,
                AppSettings.KEEP_FOREGROUND_SERVICE,
            )
        )
    } else {
        add("message_notification_settings")
    }
    if (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    ) {
        add("fullscreen_notification")
    }
    if (!CallIntegration.selfManagedAvailable(context)) add(AppSettings.CALL_INTEGRATION)
    if (!DialerSetup.available(context)) addAll(listOf("tatrak_dialer_setup", "tatrak_dialer_incoming"))
    if (QuickConversationsService.isQuicksy()) addAll(listOf(AppSettings.SHOW_CONNECTION_OPTIONS, "server_connection"))
    if (ConnectionSettingsFragment.hideChannelDiscovery()) addAll(listOf("groups_and_conferences", AppSettings.CHANNEL_DISCOVERY_METHOD))
}
