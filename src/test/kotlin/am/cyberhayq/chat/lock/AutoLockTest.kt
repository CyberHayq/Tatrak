package am.cyberhayq.chat.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Tatrak locks. No timer runs here: the state is computed when it is asked for. */
class AutoLockTest {
    private var now = 5_000_000L
    private var seconds = 60
    private fun process() = PlannedAutoLock({ now }, { seconds })
    private fun opened() = process().apply { started(); unlocked() }

    @Test fun aNewProcessIsLockedUntilUnlocked() {
        val lock = process()
        assertTrue(lock.locked)
        lock.started()
        assertTrue("opening a screen is not unlocking", lock.locked)
        lock.unlocked()
        assertFalse(lock.locked)
    }

    @Test fun locksWhenNoScreenWasOpenForTheAutoLockTime() {
        val lock = opened()
        now += 3_600_000
        assertFalse("a screen that is open does not lock", lock.locked)
        lock.stopped()
        now += 59_999
        assertFalse(lock.locked)
        now += 1
        assertTrue("without any timer", lock.locked)
        lock.started()
        assertTrue("coming back late does not open it", lock.locked)
    }

    @Test fun aLateReturnStaysLockedWhenNobodyAskedBefore() {
        val lock = opened()
        lock.stopped()
        now += 60_000
        lock.started()
        assertTrue(lock.locked)
    }

    @Test fun aReturnInTimeStartsTheTimeAgain() {
        val lock = opened()
        lock.stopped()
        now += 50_000
        lock.started()
        lock.stopped()
        now += 50_000
        assertFalse(lock.locked)
        now += 10_000
        assertTrue(lock.locked)
    }

    @Test fun atOnceLocksOnLeavingButNotBetweenTwoScreensOrInARotation() {
        seconds = 0
        val lock = opened()
        lock.started() // Android starts the next screen before it stops the last one
        lock.stopped()
        assertFalse(lock.locked)
        lock.stopped(rotating = true)
        assertFalse("rotating", lock.locked)
        lock.started()
        assertFalse(lock.locked)
        lock.stopped()
        assertTrue(lock.locked)
    }

    @Test fun aSlowRotationIsNotLeaving() {
        val lock = opened()
        lock.stopped(rotating = true)
        now += 61_000
        lock.started()
        assertFalse(lock.locked)
    }

    @Test fun aCallInFrontIsNotAnOpenScreen() {
        val lock = opened()
        lock.started(call = true)
        lock.stopped()
        now += 30_000
        assertFalse("a short call", lock.locked)
        now += 30_000
        assertTrue("a call longer than the auto-lock time", lock.locked)
        lock.stopped(call = true)
        lock.started()
        assertTrue(lock.locked)
    }

    @Test fun theEndOfACallDoesNotStartTheTimeAgain() {
        val lock = opened()
        lock.started(call = true)
        lock.stopped()
        now += 50_000
        lock.stopped(call = true)
        now += 10_000
        assertTrue(lock.locked)
    }
}
