package am.cyberhayq.chat.lock

import am.cyberhayq.chat.microblog.BlogAlerts
import am.cyberhayq.chat.notifications.NotificationContent
import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.storage.DatabaseStorageActivity
import am.cyberhayq.chat.ui.chat.VoiceSession
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.core.content.IntentCompat
import androidx.preference.PreferenceManager
import com.google.android.material.color.MaterialColors
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config
import eu.siacs.conversations.services.NotificationService
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.ImportBackupActivity
import eu.siacs.conversations.ui.OAuthRedirectActivity
import eu.siacs.conversations.ui.RtpSessionActivity
import eu.siacs.conversations.ui.UnifiedPushDistributor
import eu.siacs.conversations.ui.XmppActivity
import eu.siacs.conversations.ui.YuriLauncherActivity
import eu.siacs.conversations.ui.util.SettingsUtils
import javax.crypto.Cipher

/**
 * The one gate of the app lock. While Tatrak is locked every screen that is not [alwaysFree] is covered, its dialogs
 * are hidden, it gets no connection to the service, and [LockActivity] opens over it once it is resumed.
 *
 * Decided from the activity callbacks, so a screen nobody thought of is locked too. No error is caught into "open".
 */
internal object AppLock : Application.ActivityLifecycleCallbacks {
    private class Screen {
        var started = false
        var resumed = false
        /** Started while locked, so it has no service yet. */
        var heldBack = false
        var lockOpened = false
        var cover: View? = null
        val hidden = LinkedHashSet<View>()
        /** Dialogs that were made secure here and not by their own code. */
        val secured = LinkedHashSet<View>()
    }

    /** The camera or a file picker Tatrak opened itself. */
    private class Picker {
        var leftAt: Long? = null
        var returned = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var registered: Application? = null
    @Volatile private var file: LockFile? = null
    @Volatile private var auto = AutoLock({ 0 }, { 0 })

    // main thread only
    private val screens = LinkedHashMap<Activity, Screen>()
    private val waitingForStorage = LinkedHashSet<Activity>()
    /** What a free screen asked the code for; dropped when the user goes elsewhere without it. */
    private var wanted: Pair<Activity, Runnable>? = null
    private var picker: Picker? = null

    private var service: XmppConnectionService? = null
    /** Whether the notifications were last drawn for a locked Tatrak. */
    private var drawnLocked = false
    /** By this process: one that an earlier process set has its notifications to hide and stays. */
    private var alarmSet = false
    private val timeUp = Runnable(::follow)
    // held here: the preferences keep only a weak reference
    private val choiceChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AppSettings.NOTIFICATION_CONTENT) main.post { redraw(choice = true) }
    }

    /** The restore screen was reached from storage recovery: it stays usable until it is left. */
    private var restoreFree = false

    /** Reads the lock file on the calling thread: it must be known before the first screen. */
    @JvmStatic fun start(app: Application) {
        screens.clear()
        wanted = null
        waitingForStorage.clear()
        picker = null
        restoreFree = false
        val lockFile = LockFile(LockFile.folder(app), SystemClock::elapsedRealtime) {
            try { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT) } catch (_: Settings.SettingNotFoundException) { null }
        }
        file = lockFile
        auto = AutoLock(SystemClock::elapsedRealtime) { lockFile.autoLockSeconds }
        if (registered !== app) {
            app.registerActivityLifecycleCallbacks(this)
            registered = app
        }
        main.removeCallbacks(timeUp)
        alarmSet = false
        drawnLocked = locked()
        // an earlier process may have ended unlocked and without an alarm; the service posts the unread messages again
        if (drawnLocked) {
            NotificationContent.removeStale(app, NotificationService.NOTIFICATION_ID)
            BlogAlerts.redraw(app)
        }
    }

    // What may be shown

    val kind: String? get() = file?.kind
    val pinPauseShownMs: Long get() = file?.pinPauseShownMs ?: 0

    /** Off the main thread. */
    fun pinPauseMs(): Long = file?.pinPauseMs ?: 0

    private fun isOpen() = kind == null || !auto.locked

    /** Any thread. */
    @JvmStatic fun locked() = !isOpen()

    /** Whether notifications may show message text now. */
    @JvmStatic fun admitsText() = isOpen() || file?.showText == true

    private fun alwaysFree(activity: Activity) =
        activity is LockActivity || activity is DatabaseStorageActivity || activity is RtpSessionActivity ||
            // these three show nothing and only pass a link on to a screen that locks
            activity is YuriLauncherActivity || activity is OAuthRedirectActivity || activity is UnifiedPushDistributor

    /** Whether this screen may show its content and use the service now. */
    @JvmStatic fun admits(activity: Activity): Boolean =
        isOpen() || alwaysFree(activity) ||
            activity is ImportBackupActivity && (restoreFree || DatabaseStorage.state() == DatabaseStorage.State.RECOVERY_REQUIRED)

    /** Before Android 13 only FLAG_SECURE keeps a screen out of the recent apps list. */
    @JvmStatic fun hidesScreens(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && kind != null

    // The code. Off the main thread: each takes up to a second.

    /** Sets or changes the code. False: it does not fit [kind] or was not saved, and the old state stays. */
    fun setCode(kind: String, code: String): Boolean {
        val lock = file ?: return false
        if (lock.kind == null) auto.unlocked() // whoever sets the first code is in already
        return lock.setCode(kind, code).also { if (it) main.post(::pinChanged) }
    }

    fun turnOff(): Boolean {
        if (!(file ?: return false).remove()) return false
        main.post(::pinChanged)
        FingerprintKey.delete()
        return true
    }

    fun tryCode(code: String): Attempt {
        val attempt = (file ?: return Attempt.WRONG).tryCode(code)
        if (attempt == Attempt.RIGHT) {
            auto.unlocked()
            main.post { closeLocks(ask = true) }
        }
        return attempt
    }

    /** See [LockFile.shuffleDigits]. */
    val shuffleDigits: Boolean get() = file?.shuffleDigits == true

    /** Off the main thread. False: not saved. */
    fun setShuffleDigits(on: Boolean): Boolean = file?.setShuffleDigits(on) == true

    // The fingerprint. Off the main thread too, except the state and [openedByFinger].

    /** See [LockFile.fingerprint]. */
    val fingerprint: String get() = file?.fingerprint ?: "off"

    /** For the next touch. Null: the code only, and [fingerprint] tells whether the phone's fingerprints have changed. */
    fun fingerprintCipher(): Cipher? {
        val lock = file ?: return null
        if (lock.fingerprint != "on") return null
        val state = try {
            FingerprintKey.cipher()?.let { return it }
            "off"
        } catch (_: KeyPermanentlyInvalidatedException) {
            "question"
        } catch (e: Exception) { // never a new key without asking: whose fingers it would take is not known
            Log.w(Config.LOGTAG, "fingerprint key not usable", e)
            "off"
        }
        lock.setFingerprint(state)
        return null
    }

    /** Whether a finger has opened this [cipher]: the word of the prompt alone does not count. Clears the counters. */
    fun fingerprintCounts(cipher: Cipher): Boolean {
        try {
            cipher.doFinal(ByteArray(1))
        } catch (e: Exception) {
            Log.w(Config.LOGTAG, "fingerprint not proven", e)
            return false
        }
        file?.clearCounters()
        return true
    }

    /** After [fingerprintCounts], with the lock screen still in front. */
    fun openedByFinger() {
        auto.unlocked()
        closeLocks()
    }

    /** For the fingers the phone knows now. False: it stays off. */
    @Synchronized fun turnFingerprintOn(): Boolean {
        val done = try {
            FingerprintKey.make()
            file?.setFingerprint("on") == true
        } catch (e: Exception) {
            Log.w(Config.LOGTAG, "fingerprint key not made", e)
            false
        }
        if (!done) turnFingerprintOff()
        return done
    }

    /** Without the key it stays off even when the file cannot be saved. False: neither worked, so it is back after a restart. */
    @Synchronized fun turnFingerprintOff(): Boolean {
        val deleted = FingerprintKey.delete()
        return file?.setFingerprint("off") == true || deleted
    }

    /** [ask]: a lock screen in front first asks about changed fingerprints and calls again with the answer. */
    fun closeLocks(ask: Boolean = false) {
        if (!isOpen()) return
        if (ask && fingerprint == "question") {
            val front = screens.entries.firstOrNull { (activity, screen) -> activity is LockActivity && screen.started }?.key
            if ((front as LockActivity?)?.askAboutFingerprints() == true) return follow()
        }
        for ((activity, screen) in screens.toList()) {
            if (activity is LockActivity) activity.finish()
            // the lock came and went before this one was stopped: only a new start gives it its content
            else if (screen.started && screen.heldBack) activity.recreate()
        }
        val then = wanted?.second
        wanted = null
        then?.run()
        follow()
    }

    private fun pinChanged() {
        for ((activity, screen) in screens.toList()) {
            protect(activity, screen)
            if (screen.started) update(activity) else if (kind != null && !alwaysFree(activity)) cover(activity, screen)
        }
        follow()
    }

    // Notifications, the service and voice messages follow the lock

    @JvmStatic fun serviceStarted(service: XmppConnectionService) {
        this.service = service
        PreferenceManager.getDefaultSharedPreferences(service).registerOnSharedPreferenceChangeListener(choiceChanged)
    }

    @JvmStatic fun serviceStopped(service: XmppConnectionService) {
        if (this.service !== service) return // a newer one is there already
        this.service = null
        PreferenceManager.getDefaultSharedPreferences(service).unregisterOnSharedPreferenceChangeListener(choiceChanged)
    }

    /** From [LockAlarm]: the phone slept as the time ended, or the process that set the alarm is gone. */
    fun alarm() {
        if (locked()) redraw()
        follow()
    }

    /** After everything that may lock or unlock: sets the clock for the next lock and redraws after a change. */
    private fun follow() {
        val app = registered ?: return
        main.removeCallbacks(timeUp)
        val locksAt = if (kind == null) null else auto.locksAt
        // stands still while the phone sleeps, so there is the alarm too
        if (locksAt != null) main.postDelayed(timeUp, maxOf(0, locksAt - SystemClock.elapsedRealtime()))
        if (locksAt == null && !alarmSet) return changed()
        val alarms = app.getSystemService(AlarmManager::class.java)
        val alarm = PendingIntent.getBroadcast(
            app, 0, Intent(app, LockAlarm::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        alarmSet = locksAt != null
        if (locksAt != null) alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, locksAt, alarm)
        else alarms.cancel(alarm)
        changed()
    }

    private fun changed() {
        if (locked() != drawnLocked) redraw()
    }

    private fun redraw(choice: Boolean = false) {
        val locked = locked()
        drawnLocked = locked
        val app = registered ?: return
        val service = service
        if (service != null) {
            service.toggleForegroundService() // first: Android drops the updates beyond a few a second
            service.notificationService.redraw(locked, choice)
            BlogAlerts.redraw(service)
        } else if (locked) { // nobody can draw them again without their text
            NotificationService.removeMessages(app, emptySet())
            BlogAlerts.retain(app) { emptySet() }
        }
        VoiceSession.lockChanged()
    }

    // Links and the restore screen opened before the storage is ready

    /** For the screens that pass a link on: true while they have to wait, they are created again afterwards. */
    @JvmStatic fun waitsForStorage(activity: Activity): Boolean {
        when (DatabaseStorage.state()) {
            DatabaseStorage.State.READY -> return false
            DatabaseStorage.State.RECOVERY_REQUIRED -> {
                activity.startActivity(Intent(activity, DatabaseStorageActivity::class.java))
                activity.finish()
            }
            else -> waitingForStorage += activity
        }
        return true
    }

    /** From any thread, after the storage state has changed. */
    @JvmStatic fun storageChanged() {
        main.post {
            val state = DatabaseStorage.state()
            if (state != DatabaseStorage.State.READY && state != DatabaseStorage.State.RECOVERY_REQUIRED) return@post
            val waiting = waitingForStorage.filterNot { it.isFinishing }
            waitingForStorage.clear()
            waiting.forEach { it.recreate() }
            for ((activity, screen) in screens.toList()) {
                if (activity !in waiting && screen.resumed && !admits(activity)) openLock(activity, screen)
            }
        }
    }

    // The camera and file pickers: coming back from one is not coming back to Tatrak

    @JvmStatic fun launching(intent: Intent?) {
        // never while locked: the restore screen is free in storage recovery and must not open the rest
        picker = if (kind != null && !auto.locked && isPicker(intent)) Picker() else null
    }

    @JvmStatic fun pickerReturned() { picker?.returned = true }

    /** Tatrak was opened anew, so the picker is not what brought the user back. */
    @JvmStatic fun newIntent() { picker = null }

    private fun isPicker(intent: Intent?): Boolean = when (intent?.action) {
        MediaStore.ACTION_IMAGE_CAPTURE, MediaStore.ACTION_VIDEO_CAPTURE, MediaStore.ACTION_PICK_IMAGES,
        Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT_TREE -> true
        Intent.ACTION_PICK -> intent.type.orEmpty().let { it.startsWith("image/") || it.startsWith("video/") }
        Intent.ACTION_CHOOSER -> isPicker(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java))
        else -> false
    }

    private fun judgePicker() {
        val back = picker ?: return
        picker = null
        val leftAt = back.leftAt ?: return
        if (!back.returned) return
        val lock = file ?: return
        val inTime = when (lock.pickerReturn) {
            "never" -> true
            "always" -> false
            else -> SystemClock.elapsedRealtime() - leftAt < maxOf(60, lock.autoLockSeconds) * 1000L
        }
        if (inTime) auto.unlocked()
    }

    // Activity callbacks

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        val screen = screenOf(activity)
        if (kind == null) return
        protect(activity, screen)
        if (!admits(activity)) cover(activity, screen)
    }

    /** Runs inside `super.onStart()` of the activity, before its fragments start and before it asks for the service. */
    override fun onActivityStarted(activity: Activity) {
        val screen = screenOf(activity)
        screen.started = true
        auto.started(call = activity is RtpSessionActivity)
        if (activity is LockActivity) {
            if (isOpen()) activity.finish()
            return
        }
        val storage = DatabaseStorage.state()
        if (activity is ImportBackupActivity && storage == DatabaseStorage.State.RECOVERY_REQUIRED) restoreFree = true
        if (!admits(activity)) {
            screen.heldBack = true
            (activity as? XmppActivity)?.xmppConnectionService = null
            // not held by the storage gate itself
            if (activity is ImportBackupActivity && storage != DatabaseStorage.State.READY) waitingForStorage += activity
        }
        update(activity)
        follow()
    }

    override fun onActivityResumed(activity: Activity) {
        val screen = screenOf(activity)
        screen.resumed = true
        if (wanted?.first === activity) wanted = null
        judgePicker()
        if (kind != null) protect(activity, screen)
        update(activity)
        // once more before the first frame, for a dialog the activity opens later in its onResume
        if (kind != null) main.sendMessageAtFrontOfQueue(
            Message.obtain(main) { screens[activity]?.let { protect(activity, it); update(activity) } }.apply { isAsynchronous = true },
        )
        if (admits(activity)) {
            if (screen.heldBack) { // a picker return: started locked, open now
                screen.heldBack = false
                (activity as? XmppActivity)?.connectToBackend()
            }
        } else if (DatabaseStorage.isReady()) {
            openLock(activity, screen)
        } else {
            DatabaseStorage.showGate(activity) // for a screen that does not open it itself
        }
        follow()
    }

    override fun onActivityPaused(activity: Activity) {
        val screen = screenOf(activity)
        screen.resumed = false
        screen.lockOpened = false
    }

    override fun onActivityStopped(activity: Activity) {
        val screen = screenOf(activity)
        screen.started = false
        screen.heldBack = false
        if (activity is LockActivity && !activity.isChangingConfigurations) wanted = null
        auto.stopped(call = activity is RtpSessionActivity, rotating = activity.isChangingConfigurations)
        if (activity is ImportBackupActivity && !activity.isChangingConfigurations) restoreFree = false
        picker?.let { if (it.leftAt == null) it.leftAt = SystemClock.elapsedRealtime() }
        // now and not at the return: Android may draw the first frame before onStart
        if (kind != null && !alwaysFree(activity)) cover(activity, screen)
        follow()
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        screens.remove(activity)
        waitingForStorage.remove(activity)
        if (wanted?.first === activity) wanted = null
    }

    private fun screenOf(activity: Activity) = screens.getOrPut(activity) { Screen() }

    /**
     * For a screen that is free itself but starts something that is not: [then] runs once the code is in. The screen may
     * be stopped by then; the call screen is in a task of its own, which does not come back when the lock closes.
     */
    @JvmStatic fun openLock(activity: Activity, then: Runnable) {
        wanted = activity to then
        openLock(activity, screenOf(activity))
    }

    private fun openLock(activity: Activity, screen: Screen) {
        if (screen.lockOpened || activity.isFinishing) return
        screen.lockOpened = true
        activity.startActivity(Intent(activity, LockActivity::class.java).addFlags(
            // the user does not leave: the call screen ends a call then
            Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
    }

    // The cover, the dialogs and the recent apps list

    private fun update(activity: Activity) {
        val screen = screens[activity] ?: return
        if (admits(activity)) uncover(screen) else cover(activity, screen)
    }

    private fun cover(activity: Activity, screen: Screen) {
        if (screen.cover == null) {
            val color = MaterialColors.getColor(activity, android.R.attr.colorBackground, Color.BLACK)
            screen.cover = View(activity).apply {
                setBackgroundColor(color or Color.BLACK)
                isClickable = true // takes the touches
            }.also {
                val match = ViewGroup.LayoutParams.MATCH_PARENT
                (activity.window.decorView as ViewGroup).addView(it, ViewGroup.LayoutParams(match, match))
            }
        }
        for (window in windowsOver(activity)) {
            if (window.visibility != View.VISIBLE) continue // hidden by its own code: stays so
            window.visibility = View.GONE
            screen.hidden += window
        }
    }

    private fun uncover(screen: Screen) {
        screen.cover?.let { (it.parent as? ViewGroup)?.removeView(it) }
        screen.cover = null
        screen.hidden.forEach { it.visibility = View.VISIBLE }
        screen.hidden.clear()
    }

    private fun protect(activity: Activity, screen: Screen) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(kind == null)
            return
        }
        SettingsUtils.applyScreenshotSetting(activity)
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        if (kind == null) {
            screen.secured.filter { it.isAttachedToWindow }.forEach { window ->
                val params = window.layoutParams as WindowManager.LayoutParams
                params.flags = params.flags and secure.inv()
                activity.windowManager.updateViewLayout(window, params)
            }
            screen.secured.clear()
        } else {
            for (window in windowsOver(activity)) {
                val params = window.layoutParams as WindowManager.LayoutParams
                if (params.flags and secure != 0) continue
                params.flags = params.flags or secure
                activity.windowManager.updateViewLayout(window, params)
                screen.secured += window
            }
        }
    }

    /** Dialogs, sheets, menus and popups of [activity], also those opened from one another. */
    private fun windowsOver(activity: Activity): List<View> {
        val own = activity.window.decorView
        val tokens = setOfNotNull(activity.window.attributes.token, own.windowToken).toMutableSet()
        return allWindows().filter { window ->
            val token = (window.layoutParams as? WindowManager.LayoutParams)?.token
            (window !== own && token != null && token in tokens).also { if (it) window.windowToken?.let(tokens::add) }
        }
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun allWindows(): List<View> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return WindowInspector.getGlobalWindowViews()
        return try { // the same list, before it was public
            val type = Class.forName("android.view.WindowManagerGlobal")
            val views = type.getDeclaredField("mViews").apply { isAccessible = true }.get(type.getMethod("getInstance").invoke(null))
            (views as List<*>).filterIsInstance<View>()
        } catch (e: ReflectiveOperationException) {
            Log.w(Config.LOGTAG, "open dialogs not found", e)
            emptyList()
        }
    }
}
