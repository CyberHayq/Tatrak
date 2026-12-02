@file:JvmName("UnifiedPushApps")

package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.common.confirmAction
import android.content.Context
import android.content.pm.PackageManager
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import eu.siacs.conversations.R
import eu.siacs.conversations.persistance.UnifiedPushDatabase
import eu.siacs.conversations.services.XmppConnectionService

/** A row whose icon is another app's own: [PreferenceList] draws it in its colours, not tinted. */
class AppIconPreference(context: Context) : Preference(context)

private const val KEY = "tatrak_up_apps"

/**
 * The apps registered with this UnifiedPush distributor (issue #15), below the settings of [fragment];
 * call again after a change. A disabled distributor shows none: disabling it deletes them all.
 */
fun showUnifiedPushApps(fragment: PreferenceFragmentCompat, service: XmppConnectionService) {
    val screen = fragment.preferenceScreen ?: return
    val broker = service.unifiedPushBroker
    // shortcut: read on the main thread, the table holds one row per registered app; move off it if it ever grows
    val registrations = broker.transport.orNull()?.let { UnifiedPushDatabase.getInstance(service).getRegistrations(it) }
    addUnifiedPushApps(screen, registrations) { registration ->
        broker.unregister(UnifiedPushDatabase.PushTarget(registration.application, registration.instance))
        if (fragment.isAdded) showUnifiedPushApps(fragment, service)
    }
}

/** Replaces the list in [screen]; null [registrations] removes it. A tap asks before [unregister]. */
fun addUnifiedPushApps(
    screen: PreferenceGroup,
    registrations: List<UnifiedPushDatabase.Registration>?,
    unregister: (UnifiedPushDatabase.Registration) -> Unit,
) {
    screen.findPreference<Preference>(KEY)?.let(screen::removePreference)
    if (registrations == null) return
    val context = screen.context
    val category = PreferenceCategory(context).apply { key = KEY; title = context.getString(R.string.tatrak_up_apps) }
    screen.addPreference(category)
    if (registrations.isEmpty()) {
        category.addPreference(Preference(context).apply { summary = context.getString(R.string.tatrak_up_apps_none) })
    }
    val pm = context.packageManager
    for (registration in registrations) {
        // visible to us through the <queries> entry for the UnifiedPush MESSAGE action
        val info = try { pm.getApplicationInfo(registration.application, 0) } catch (e: PackageManager.NameNotFoundException) { null }
        val label = info?.loadLabel(pm)?.toString() ?: registration.application
        val status =
            when {
                info == null -> R.string.tatrak_up_app_not_installed
                registration.connected -> R.string.tatrak_up_app_connected
                else -> R.string.tatrak_up_app_pending
            }
        category.addPreference(
            AppIconPreference(context).apply {
                isPersistent = false
                title = label
                summary =
                    listOfNotNull(
                        registration.application.takeIf { info != null },
                        context.getString(status),
                        context.resources.getQuantityString(R.plurals.tatrak_up_app_messages, registration.messages, registration.messages),
                    ).joinToString(" · ")
                icon = info?.loadIcon(pm) ?: pm.defaultActivityIcon
                setOnPreferenceClickListener {
                    confirmAction(
                        context,
                        context.getString(R.string.tatrak_up_app_unregister_title, label),
                        context.getString(R.string.tatrak_up_app_unregister_text),
                        R.string.tatrak_up_app_unregister,
                    ) { unregister(registration) }
                    true
                }
            }
        )
    }
}
