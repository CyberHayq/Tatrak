package am.cyberhayq.chat.lock

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.AbstractComposeView
import androidx.core.view.children
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import eu.siacs.conversations.services.XmppConnectionService
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/*
 * What step 1a of the app lock plan will add, called by name so that the
 * red tests compile before it exists. A missing class or method fails as "not implemented". The planned shape:
 *
 *   class LockFile(folder: File, elapsed: () -> Long, bootCount: () -> Int?) {   // a new one is a new process
 *       val kind: String?                 // null: no PIN; "digits4", "digits6", "own", "damaged"
 *       val passwordAllowed: Boolean      // the account password may open the lock
 *       val pinPauseMs: Long; val passwordPauseMs: Long        // what is left, 0 for none
 *       fun setCode(kind: String, code: String): Boolean       // false: refused or not saved
 *       fun setRecovery(recovery: String): Boolean             // "account", "none"; false: not saved
 *       fun tryCode(code: String): Attempt                     // RIGHT, WRONG, PAUSED, NOT_SAVED
 *       fun tryPassword(matches: () -> Boolean): Attempt
 *       companion object { fun folder(context: Context): File }
 *   }
 *   class AutoLock(elapsed: () -> Long, seconds: () -> Int) {  // a new one is a new process
 *       val locked: Boolean
 *       fun unlocked()
 *       fun started(call: Boolean)                             // a screen, or the call screen
 *       fun stopped(call: Boolean, rotating: Boolean)
 *   }
 *
 * What step 1b will add, called the same way:
 *
 *   object AppLock {                      // before the first start, and without a PIN, everything is admitted
 *       fun start(application: Application)       // from Conversations.onCreate. A second call is a new process: it
 *                                                 // forgets everything, reads the files again and registers once
 *       fun admits(activity: Activity): Boolean
 *       fun storageChanged()                      // from DatabaseStorage, on any thread
 *       fun setCode(kind: String, code: String): Boolean      // as LockFile.setCode; open screens change at once
 *       fun turnOff(): Boolean                    // removes the PIN; false: not saved
 *       fun tryCode(code: String): Attempt        // as LockFile.tryCode, and RIGHT unlocks. It takes as long as the
 *   }                                             // hash, so LockActivity calls it off the main thread
 *   class LockActivity : AppCompatActivity()      // no extras needed; its time is SystemClock.elapsedRealtime
 *
 * What step 2 will add, called the same way:
 *
 *   object AppLock {
 *       fun serviceStarted(service: XmppConnectionService)    // from its onCreate: told of every lock and unlock, and
 *       fun serviceStopped(service: XmppConnectionService)    // from its onDestroy. A newer service is not detached
 *   }
 *   class LockAlarm : BroadcastReceiver()     // not exported; the alarm for a phone that sleeps as the time ends
 *
 * The notification choice is the text preference `tatrak_notification_content`: "all", "name" or "none".
 * A refused reply says `tatrak_lock_not_sent` in the chat's notification.
 *
 * The cover lies inside the activity's own window (its decor view), so drawing that window shows what the user sees.
 * On the lock screen a key is a clickable node with its digit as text or label, delete is one labelled
 * `tatrak_lock_delete`, an own code is a text field sent with the keyboard's Done, and a damaged file shows
 * `tatrak_lock_damaged`.
 */

internal class PlannedLockFile(folder: File, elapsed: () -> Long, bootCount: () -> Int?) {
    private val real = create("LockFile", folder, elapsed, bootCount)
    val kind get() = real.call("getKind") as String?
    val passwordAllowed get() = real.call("getPasswordAllowed") as Boolean
    val pinPauseMs get() = real.call("getPinPauseMs") as Long
    val passwordPauseMs get() = real.call("getPasswordPauseMs") as Long
    fun setCode(kind: String, code: String) = real.call("setCode", kind, code) as Boolean
    fun setRecovery(recovery: String) = real.call("setRecovery", recovery) as Boolean
    fun tryCode(code: String) = real.call("tryCode", code).toString()
    fun tryPassword(matches: () -> Boolean) = real.call("tryPassword", matches).toString()

    companion object {
        fun folder(context: Context): File {
            val companion = runCatching { planned("LockFile").getField("Companion").get(null) }.getOrNull()
                ?: throw AssertionError("not implemented: LockFile.folder")
            return companion.call("folder", context) as File
        }
    }
}

internal class PlannedAutoLock(elapsed: () -> Long, seconds: () -> Int) {
    private val real = create("AutoLock", elapsed, seconds)
    val locked get() = real.call("getLocked") as Boolean
    fun unlocked() { real.call("unlocked") }
    fun started(call: Boolean = false) { real.call("started", call) }
    fun stopped(call: Boolean = false, rotating: Boolean = false) { real.call("stopped", call, rotating) }
}

internal object PlannedAppLock {
    private val real get() = runCatching { planned("AppLock").getField("INSTANCE").get(null) }.getOrNull()
        ?: throw AssertionError("not implemented: AppLock")
    val lockActivity: Class<out Activity> get() = planned("LockActivity").asSubclass(Activity::class.java)
    fun start(application: Application) { real.call("start", application) }
    fun admits(activity: Activity) = real.call("admits", activity) as Boolean
    fun setCode(kind: String, code: String) = real.call("setCode", kind, code) as Boolean
    fun turnOff() = real.call("turnOff") as Boolean
    fun tryCode(code: String) = real.call("tryCode", code).toString()
    fun serviceStarted(service: XmppConnectionService) { real.call("serviceStarted", service) }
    fun serviceStopped(service: XmppConnectionService) { real.call("serviceStopped", service) }
    val alarm: Class<out BroadcastReceiver> get() = planned("LockAlarm").asSubclass(BroadcastReceiver::class.java)
}

private fun planned(name: String): Class<*> = try {
    Class.forName("am.cyberhayq.chat.lock.$name")
} catch (_: ClassNotFoundException) {
    throw AssertionError("not implemented: $name")
}

private fun create(name: String, vararg args: Any): Any {
    val constructor: Constructor<*> = planned(name).declaredConstructors.firstOrNull { it.parameterTypes.accept(args) }
        ?: throw AssertionError("not implemented: the constructor of $name")
    constructor.isAccessible = true
    return unwrapped { constructor.newInstance(*args) }!!
}

private fun Any.call(name: String, vararg args: Any): Any? {
    val method = javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.accept(args) }
        ?: throw AssertionError("not implemented: ${javaClass.simpleName}.$name")
    method.isAccessible = true
    return unwrapped { method.invoke(this, *args) }
}

private fun Array<Class<*>>.accept(args: Array<out Any>) =
    size == args.size && zip(args).all { (type, arg) -> type.isPrimitive || type.isInstance(arg) }

private fun unwrapped(run: () -> Any?): Any? = try {
    run()
} catch (e: InvocationTargetException) {
    throw e.targetException
}

/** A PIN for the tests outside [LockScreensTest], which has its own. */
internal object TestPin {
    const val CODE = "482615"

    private fun file(app: Application) = File(app.noBackupFilesDir, "tatrak-app-lock")

    /** A PIN in the file, with other values in the named fields, null for none, and a new process that reads it: locked. */
    fun locked(app: Application, vararg fields: Pair<String, Any?>) {
        val file = PlannedLockFile(PlannedLockFile.folder(app), { SystemClock.elapsedRealtime() }, { 1 })
        assertTrue(file.setCode("digits6", CODE))
        val json = JSONObject(file(app).readText().substringAfter("\n"))
        fields.forEach { (name, value) -> json.put(name, value) }
        val hash = MessageDigest.getInstance("SHA-256").digest(json.toString().toByteArray())
        file(app).writeText(hash.joinToString("") { "%02x".format(it) } + "\n" + json)
        PlannedAppLock.start(app)
    }

    /** With no screen open it locks again when the auto-lock time, a minute here, has passed. */
    fun unlock() = assertEquals("RIGHT", PlannedAppLock.tryCode(CODE))

    /** The lock is static: the next test must find none. */
    fun remove(app: Application) {
        file(app).delete()
        PlannedAppLock.start(app)
    }
}

/** One that Compose draws; without it, Compose's waitForIdle waits two seconds of real time for it to appear. */
internal fun aScreenIsOpen() = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
    .any { activity -> activity.window.decorView.hasCompose() }

private fun View.hasCompose(): Boolean = this is AbstractComposeView || this is ViewGroup && children.any { it.hasCompose() }
