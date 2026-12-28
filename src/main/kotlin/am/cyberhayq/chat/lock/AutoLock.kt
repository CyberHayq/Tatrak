package am.cyberhayq.chat.lock

/**
 * When Tatrak locks: no screen was open for [seconds]. Computed from [elapsed] (`SystemClock.elapsedRealtime`)
 * each time it is asked for, so neither a late timer nor a changed clock matters. A new process starts locked.
 * The call screen does not count as a screen, a rotation does not count as leaving.
 */
internal class AutoLock(private val elapsed: () -> Long, private val seconds: () -> Int) {
    private var isLocked = true
    private var screens = 0
    private var leftAt: Long? = null

    val locked: Boolean
        @Synchronized get() {
            leftAt?.let { if (elapsed() - it >= seconds() * 1000L) isLocked = true }
            return isLocked
        }

    @Synchronized fun unlocked() {
        isLocked = false
        leftAt = if (screens == 0) elapsed() else null
    }

    @Synchronized fun started(call: Boolean) {
        if (call) return
        locked // a return after the time stays locked
        screens++
        leftAt = null
    }

    @Synchronized fun stopped(call: Boolean, rotating: Boolean) {
        if (call) return
        screens--
        if (screens == 0 && !rotating) leftAt = elapsed()
    }
}
