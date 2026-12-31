package eu.siacs.conversations.ui.util;

import am.cyberhayq.chat.lock.AppLock;
import android.app.Activity;
import android.app.Application;
import android.app.UiModeManager;
import android.os.Build;
import android.view.Window;
import android.view.WindowManager;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import eu.siacs.conversations.AppSettings;

public class SettingsUtils {
    public static void applyScreenshotSetting(final Activity activity) {
        final var appSettings = new AppSettings(activity);
        final Window activityWindow = activity.getWindow();
        // Tatrak: with a PIN, Android before 13 needs the flag to keep the screen out of recent apps
        if (appSettings.isAllowScreenshots() && !AppLock.hidesScreens()) {
            activityWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            activityWindow.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    /**
     * Tatrak: Android draws the start screen before the app runs, in this theme. Not told while a screen is shown: Android then
     * builds it a second time, with a black flash and without the fade.
     */
    public static void tellNightMode(final Application application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        application.getSystemService(UiModeManager.class)
                .setApplicationNightMode(
                        switch (new AppSettings(application).getDesiredNightMode()) {
                            case AppCompatDelegate.MODE_NIGHT_YES -> UiModeManager.MODE_NIGHT_YES;
                            case AppCompatDelegate.MODE_NIGHT_NO -> UiModeManager.MODE_NIGHT_NO;
                            default -> UiModeManager.MODE_NIGHT_AUTO; // for an app: as the phone
                        });
    }

    public static void applyThemeSettings(final Application application) {
        AppCompatDelegate.setDefaultNightMode(new AppSettings(application).getDesiredNightMode());
        tellNightMode(application);
        var dynamicColorsOptions =
                new DynamicColorsOptions.Builder()
                        .setPrecondition(
                                (activity, t) -> new AppSettings(activity).isDynamicColorsDesired())
                        .build();
        DynamicColors.applyToActivitiesIfAvailable(application, dynamicColorsOptions);
    }
}
