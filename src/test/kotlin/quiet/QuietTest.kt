package quiet // outside the app's packages: untilQuiet does not see this code on the stacks

import eu.siacs.conversations.ui.untilQuiet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = android.app.Application::class)
class QuietTest {
    @Volatile private var done = false

    @Test
    fun aTaskThatHasNoThreadYetIsWaitedFor() {
        val io = CoroutineScope(Dispatchers.IO)
        repeat(64) { io.launch { Thread.sleep(200) } } // every thread of the dispatcher
        io.launch { done = true }
        untilQuiet(5_000) {}
        assertTrue(done)
    }
}
