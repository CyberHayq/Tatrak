package eu.siacs.conversations.ui

import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.robolectric.Shadows.shadowOf

/** Rounds of 2 ms without work before the app counts as quiet: a worker needs a moment to wake up for a task handed to it. */
private const val CALM_ROUNDS = 10

/** Frames in which a thread of the app waits for its next task, not for a result. */
private val nextTask = setOf("take", "poll", "next")

/**
 * Runs [idle] until no thread of the app works any more, [maxMs] at most: before a check that something did not happen.
 * A thread works while app code is on its stack, unless it only waits for its next task.
 * shortcut: a timer that has not fired and a task a test holds back are not seen; where a wrong pass would hide an open lock, wait the full time.
 */
internal fun untilQuiet(maxMs: Long = 300, idle: () -> Unit) {
    val end = System.nanoTime() + maxMs * 1_000_000
    var calm = 0
    while (calm < CALM_ROUNDS && System.nanoTime() < end) {
        idle()
        Thread.sleep(2)
        calm = if (queuesPassed(end) && !working() && shadowOf(Looper.getMainLooper()).isIdle) calm + 1 else 0
    }
    idle()
}

/** What waited in the dispatchers' queues before this call has started; false when that took until [end]. */
private fun queuesPassed(end: Long): Boolean = runBlocking {
    withTimeoutOrNull((end - System.nanoTime()) / 1_000_000) {
        withContext(Dispatchers.IO) {}
        withContext(Dispatchers.Default) {}
        true
    } ?: false
}

/** Whether a thread of the app is at work, this one aside. */
private fun working(): Boolean = Thread.getAllStackTraces().any { (thread, stack) ->
    val app = stack.indexOfFirst { it.className.startsWith("eu.siacs.conversations.") || it.className.startsWith("am.cyberhayq.") }
    val waitsForATask = thread.state != Thread.State.RUNNABLE &&
        stack.take(maxOf(app, 0)).any { it.methodName in nextTask && ("Queue" in it.className || "Deque" in it.className) }
    app >= 0 && thread !== Thread.currentThread() && !waitsForATask
}
