package eu.siacs.conversations.ui.util;

import am.cyberhayq.chat.lock.AppLock;
import android.app.Activity;
import android.app.Application;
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

    public static void applyThemeSettings(final Application application) {
        AppCompatDelegate.setDefaultNightMode(new AppSettings(application).getDesiredNightMode());
        var dynamicColorsOptions =
                new DynamicColorsOptions.Builder()
                        .setPrecondition(
                                (activity, t) -> new AppSettings(activity).isDynamicColorsDesired())
                        .build();
        DynamicColors.applyToActivitiesIfAvailable(application, dynamicColorsOptions);
    }
}
