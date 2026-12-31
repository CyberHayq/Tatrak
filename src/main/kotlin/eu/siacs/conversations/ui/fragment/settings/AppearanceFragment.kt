package eu.siacs.conversations.ui.fragment.settings

import am.cyberhayq.chat.ui.accounts.AccountMark
import am.cyberhayq.chat.ui.chat.CallButtons
import am.cyberhayq.chat.ui.chat.ReadMarks
import am.cyberhayq.chat.ui.chat.Wallpapers
import am.cyberhayq.chat.ui.settings.AppearanceScreen
import am.cyberhayq.chat.ui.settings.appLanguageContext
import am.cyberhayq.chat.ui.theme.AvatarShape
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.Corners
import am.cyberhayq.chat.ui.chatlist.NewChatFab
import am.cyberhayq.chat.ui.chatlist.SearchOnTop
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.settings.SettingsContent
import am.cyberhayq.chat.ui.settings.SettingsSearchTarget
import am.cyberhayq.chat.ui.settings.settingsPage
import am.cyberhayq.chat.ui.settings.settingsPageAnimator
import android.animation.Animator
import am.cyberhayq.chat.ui.theme.rememberAccent
import am.cyberhayq.chat.ui.theme.rememberStringPreference
import am.cyberhayq.chat.ui.chat.ContactLocalTime
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.DynamicColors
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.BaseActivity
import eu.siacs.conversations.ui.XmppActivity
import kotlinx.coroutines.launch

/** Theme mode, accent and the app-wide wallpaper; writes the same settings the classic pages use. */
class AppearanceFragment : Fragment() {

    private val photoPicker =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) return@registerForActivityResult
            val context = appLanguageContext(requireContext())
            lifecycleScope.launch {
                val spec = Wallpapers.importPhoto(context, uri)
                if (spec == null) {
                    Toast.makeText(context, R.string.tatrak_wallpaper_failed, Toast.LENGTH_SHORT).show()
                } else {
                    setWallpaper(context, spec)
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        settingsPage(this, ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                SettingsContent {
                    val settings = remember { AppSettings(requireContext()) }
                    val themes = remember {
                        resources.getStringArray(R.array.themes_values).zip(resources.getStringArray(R.array.themes))
                    }
                    val theme = rememberStringPreference(AppSettings.THEME) ?: getString(R.string.theme)
                    var dynamicColors by remember { mutableStateOf(settings.isDynamicColorsDesired) }
                    val style = TatrakStyle.remember()
                    // a search result's row; the argument goes once it is shown (as preferenceListView's)
                    val searchTarget = remember { arguments?.getString(SettingsSearchTarget)?.toIntOrNull() }
                    AppearanceScreen(
                        searchTarget = searchTarget,
                        onSearchTargetShown = { arguments?.remove(SettingsSearchTarget) },
                        style = style,
                        onStyle = { TatrakStyle.set(requireContext(), it); activity?.recreate() },
                        themes = themes,
                        theme = theme,
                        onTheme = { value ->
                            settings.setTheme(value)
                            (activity as? BaseActivity)?.setDesiredNightMode(settings.desiredNightMode)
                        },
                        dynamicColorsAvailable = DynamicColors.isDynamicColorAvailable(),
                        dynamicColors = dynamicColors,
                        onDynamicColors = { value ->
                            dynamicColors = value
                            settings.setDynamicColors(value)
                            (activity as? BaseActivity)?.setDynamicColors(value)
                        },
                        nightBackground = NightBackground.remember(),
                        onNightBackground = { NightBackground.set(requireContext(), it); activity?.recreate() },
                        accent = rememberAccent(),
                        // recreating recolours this activity's classic toolbar too
                        onAccent = { settings.accent = it.key; activity?.recreate() },
                        wallpaper = rememberStringPreference(AppSettings.WALLPAPER),
                        onWallpaper = { setWallpaper(requireContext().applicationContext, it) },
                        onWallpaperPhoto = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        avatarShape = AvatarShape.remember(style),
                        onAvatarShape = { AvatarShape.set(requireContext(), it) },
                        floatingBars = FloatingBars.remember(style),
                        onFloatingBars = { FloatingBars.set(requireContext(), it) },
                        corners = Corners.remember(),
                        onCorners = { Corners.set(requireContext(), it) },
                        searchOnTop = SearchOnTop.remember(),
                        onSearchOnTop = { SearchOnTop.set(requireContext(), it) },
                        newChatFab = NewChatFab.remember(),
                        onNewChatFab = { NewChatFab.set(requireContext(), it) },
                        barBlur = BarBlur.remember(),
                        accountMark = AccountMark.remember(),
                        onAccountMark = { AccountMark.set(requireContext(), it) },
                        readMarks = ReadMarks.remember(),
                        onReadMarks = { ReadMarks.set(requireContext(), it) },
                        callButtons = CallButtons.remember(),
                        onCallButtons = { CallButtons.set(requireContext(), it) },
                        onBarBlur = { BarBlur.set(requireContext(), it) },
                        showContactTime = ContactLocalTime.rememberAlways(),
                        onShowContactTime = { ContactLocalTime.set(requireContext(), ContactLocalTime.ALWAYS, it) },
                        showContactTimeAtNight = ContactLocalTime.rememberNight(),
                        onShowContactTimeAtNight = { ContactLocalTime.set(requireContext(), ContactLocalTime.NIGHT, it) },
                    )
                }
            }
        })

    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? = settingsPageAnimator(this, enter)

    private fun setWallpaper(context: Context, spec: String) {
        AppSettings(context).wallpaper = spec
        val service = (activity as? XmppActivity)?.xmppConnectionService ?: return
        lifecycleScope.launch { Wallpapers.deleteUnused(context, service) }
    }

    override fun onStart() {
        super.onStart()
        requireActivity().setTitle(R.string.tatrak_appearance)
    }
}
