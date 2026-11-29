package am.cyberhayq.chat.dialer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.util.AttributeSet
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import eu.siacs.conversations.R
import eu.siacs.conversations.services.CallIntegration
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Turning the gateway phone accounts on: the one-time chat list dialog and the settings rows (issue #9). */
object DialerSetup {
    private var showing = WeakReference<AlertDialog>(null)

    /** Whether the settings rows show: the phone has Telecom and a gateway account is registered. */
    fun available(context: Context): Boolean =
        CallIntegration.hasSystemFeature(context) && GatewayPhoneAccounts.registered(context).isNotEmpty()

    private const val PERMISSIONS_KEY = "tatrak_dialer_permissions"
    private val launchers = WeakHashMap<ComponentActivity, ActivityResultLauncher<Array<String>>>()

    /**
     * The permission launcher of [activity], registered once while it lives and as early as its
     * host is created (ChatListFragment.onCreate, PhoneAppCallsPreference), so an answer that comes
     * back to a recreated activity is delivered here and setup continues.
     */
    fun prepare(activity: ComponentActivity): ActivityResultLauncher<Array<String>> =
        launchers.getOrPut(activity) {
            // the callback needs no launcher: the registry may call it from inside register()
            val launcher =
                activity.activityResultRegistry.register(PERMISSIONS_KEY, ActivityResultContracts.RequestMultiplePermissions()) {
                    if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        openCallingAccounts(activity)
                    } else {
                        Toast.makeText(activity, activity.getString(R.string.no_microphone_permission, activity.getString(R.string.app_name)), Toast.LENGTH_LONG).show()
                    }
                }
            activity.lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_DESTROY) launchers.remove(activity)?.unregister()
                },
            )
            launcher
        }

    /**
     * The microphone (and Bluetooth headset) grant first, since the phone app's calls cannot ask for it,
     * then the system screen where the user enables the gateway accounts.
     */
    fun start(activity: ComponentActivity) {
        val wanted =
            listOfNotNull(
                Manifest.permission.RECORD_AUDIO,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_CONNECT else null,
            ).filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isEmpty()) return openCallingAccounts(activity)
        prepare(activity).launch(wanted.toTypedArray())
    }

    /**
     * The hidden screen that enables one account, under both known names (Android 17 moved it,
     * Cheogram ad98a0ce4), then the calling accounts list; a toast when the phone has neither (Cheogram 81bd50d7d).
     */
    private fun openCallingAccounts(activity: ComponentActivity) {
        val intents =
            listOf(
                Intent().setComponent(ComponentName("com.android.server.telecom", "com.android.server.telecom.settings.EnableAccountPreferenceActivity")),
                Intent().setComponent(ComponentName("com.google.android.telecomui", "com.android.server.telecomui.settings.EnableAccountPreferenceActivity")),
                Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS),
            )
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                // a non-exported screen on this build
                continue
            }
        }
        Toast.makeText(activity, R.string.tatrak_dialer_no_settings, Toast.LENGTH_LONG).show()
    }

    /**
     * The chat list's one-time dialog for a gateway found since the last one. Gateways known at the
     * first check are taken as offered, so an existing setup shows nothing.
     */
    fun offerIfNew(fragment: Fragment) {
        val activity = fragment.activity ?: return
        if (!CallIntegration.hasSystemFeature(activity)) return
        if (!fragment.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (showing.get()?.isShowing == true) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val registered = GatewayPhoneAccounts.registered(activity)
        val offered = prefs.getStringSet(GatewayPhoneAccounts.KEY_OFFERED, null)?.toSet()
        if (offered == null) {
            prefs.edit().putStringSet(GatewayPhoneAccounts.KEY_OFFERED, registered).apply()
            return
        }
        val id = nextOffer(registered, offered) ?: return
        val (account, gateway) = parseHandleId(id) ?: return
        prefs.edit().putStringSet(GatewayPhoneAccounts.KEY_OFFERED, offered + id).apply()
        showing =
            WeakReference(
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.tatrak_dialer_title)
                    .setMessage(activity.getString(R.string.tatrak_dialer_offer_text, gateway.toString(), account.toString()))
                    .setPositiveButton(R.string.tatrak_dialer_offer_set_up) { _, _ -> start(activity) }
                    .setNegativeButton(R.string.tatrak_dialer_offer_later, null)
                    .show(),
            )
    }
}

private tailrec fun Context.componentActivity(): ComponentActivity? =
    when (this) {
        is ComponentActivity -> this
        is ContextWrapper -> baseContext.componentActivity()
        else -> null
    }

/** Settings → Notifications: "Calls from the Phone app", which runs [DialerSetup.start]. */
class PhoneAppCallsPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    override fun onAttached() {
        super.onAttached()
        isVisible = DialerSetup.available(context)
        // the fragment is being created: early enough for an answer to a recreated screen
        context.componentActivity()?.let(DialerSetup::prepare)
    }

    override fun onClick() {
        context.componentActivity()?.let(DialerSetup::start)
    }
}

/** Settings → Notifications: the switch "Incoming calls through the Phone app" ([GatewayPhoneAccounts.KEY_INCOMING]). */
class PhoneAppIncomingPreference(context: Context, attrs: AttributeSet?) : SwitchPreferenceCompat(context, attrs) {
    override fun onAttached() {
        super.onAttached()
        isVisible = DialerSetup.available(context)
    }
}
