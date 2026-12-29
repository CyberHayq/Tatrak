package am.cyberhayq.chat.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage

/**
 * Key screens are compared with reference PNGs committed in `src/test/screenshots/`; every other screenshot
 * only records to `build/outputs/roborazzi/` (see `roborazzi.test.record` in build.gradle).
 * Update the references on purpose: `./gradlew testConversationsFreeDebugUnitTest -PtatrakUpdateScreenshots=true`.
 */
private val KEY_SCREENS = setOf(
    // the plain chat list shots (chat_list_light/dark) are left out: their row times follow the wall clock (ChatTimeFormatter
    // uses LocalDate.now()); the empty folder shows no rows, so it stands for the chat list
    "chat_folders_empty_light", "chat_folders_empty_dark",
    "chat_light", "chat_dark", "chat_group", "chat_group_dark", "chat_media", "chat_media_dark",
    "chat_menu_frequent", "chat_menu_frequent_dark", "chat_attach_panel",
    "profile_floating_light", "profile_floating_dark",
    "settings_home", "appearance_dark",
    "settings_language_light", "settings_language_dark",
    "lock_digits6", "lock_digits6_dark",
)

/**
 * Share of pixels that may differ before a key screen fails (0 until CI and a developer machine are measured). A pixel
 * counts as differing only past Roborazzi's default colour distance (0.007), so a one-step channel change passes.
 */
private const val CHANGE_THRESHOLD = 0f

private val updateReferences = System.getProperty("tatrak.screenshots.update") == "true"

/** A no-op unless [name] is a key screen. Plain Verify, never VerifyAndRecord: a difference must not overwrite the reference. */
@OptIn(ExperimentalRoborazziApi::class)
fun SemanticsNodeInteraction.verifyKeyScreen(name: String) {
    if (name !in KEY_SCREENS) return
    captureRoboImage(
        "src/test/screenshots/$name.png",
        RoborazziOptions(
            taskType = if (updateReferences) RoborazziTaskType.Record else RoborazziTaskType.Verify,
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = CHANGE_THRESHOLD),
        ),
    )
}
