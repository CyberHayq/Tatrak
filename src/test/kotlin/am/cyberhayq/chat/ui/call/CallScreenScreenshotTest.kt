package am.cyberhayq.chat.ui.call

import android.app.Activity
import android.app.Application
import android.view.View
import androidx.core.view.drawToBitmap
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.databinding.ActivityRtpSessionBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The restyled XML call screen with the states the activity sets (ringing, in a call). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CallScreenScreenshotTest {

    private fun screen(): ActivityRtpSessionBinding {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.Theme_Conversations3)
        val binding = ActivityRtpSessionBinding.inflate(activity.layoutInflater)
        activity.setContentView(binding.root)
        binding.with.text = "Ani Petrosyan"
        binding.contactPhoto.visibility = View.VISIBLE
        binding.contactPhoto.setImageResource(R.drawable.ic_person_24dp)
        binding.verified.visibility = View.GONE
        binding.usingAccount.visibility = View.GONE
        return binding
    }

    @Test
    fun incoming() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_incoming_call)
        b.withJid.text = "ani@tatrak.am"
        b.endCall.visibility = View.INVISIBLE
        b.rejectCall.visibility = View.VISIBLE
        b.acceptCall.visibility = View.VISIBLE
        b.root.captureRoboImage("build/outputs/roborazzi/call_incoming.png")
        assertEquals(b.rejectCall.width, b.acceptCall.width)
        assertEquals(b.rejectCall.top, b.acceptCall.top)
    }

    @Test
    @Config(qualifiers = "+night")
    fun connected() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_connected)
        b.withJid.visibility = View.GONE
        b.duration.text = "01:23"
        b.duration.visibility = View.VISIBLE
        b.inCallActionLeft.setImageResource(R.drawable.ic_mic_24dp)
        b.inCallActionLeft.visibility = View.VISIBLE
        b.inCallActionRight.setImageResource(R.drawable.ic_volume_off_24dp)
        b.inCallActionRight.visibility = View.VISIBLE
        b.inCallActionFarLeft.visibility = View.VISIBLE // switch to video, next to the microphone
        b.root.captureRoboImage("build/outputs/roborazzi/call_connected.png")
        assertSameSize(b)
    }

    /** Outgoing ringing: Telegram shows speaker, video, microphone and hang-up in one row. */
    @Test
    fun outgoing() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_ringing)
        b.withJid.text = "ani@tatrak.am"
        b.inCallActionRight.setImageResource(R.drawable.ic_volume_off_24dp)
        b.inCallActionRight.visibility = View.VISIBLE
        b.inCallActionFarLeft.visibility = View.VISIBLE
        b.inCallActionLeft.setImageResource(R.drawable.ic_mic_24dp)
        b.inCallActionLeft.visibility = View.VISIBLE
        b.root.captureRoboImage("build/outputs/roborazzi/call_outgoing.png")
        assertSameSize(b)
    }

    /** A video call: the video toggle keeps the camera slot left of the microphone, flip first. */
    @Test
    fun connectedVideo() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_connected)
        b.withJid.visibility = View.GONE
        b.inCallActionFarLeft.setImageResource(R.drawable.ic_videocam_24dp)
        b.inCallActionFarLeft.visibility = View.VISIBLE
        b.inCallActionLeft.setImageResource(R.drawable.ic_mic_24dp)
        b.inCallActionLeft.visibility = View.VISIBLE
        b.inCallActionRight.setImageResource(R.drawable.ic_flip_camera_android_24dp)
        b.inCallActionRight.visibility = View.VISIBLE
        b.root.captureRoboImage("build/outputs/roborazzi/call_connected_video.png")
        assertSameSize(b)
    }

    /** The narrowest common phone: four buttons of one size still fit in one row. */
    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    fun connectedNarrow() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_connected)
        b.withJid.visibility = View.GONE
        b.inCallActionFarLeft.visibility = View.VISIBLE
        b.inCallActionLeft.setImageResource(R.drawable.ic_mic_24dp)
        b.inCallActionLeft.visibility = View.VISIBLE
        b.inCallActionRight.setImageResource(R.drawable.ic_volume_off_24dp)
        b.inCallActionRight.visibility = View.VISIBLE
        b.root.captureRoboImage("build/outputs/roborazzi/call_connected_narrow.png")
        assertSameSize(b)
    }

    /** The smallest phone, in Russian: the names under the 64 dp buttons keep to their own button. */
    @Test
    @Config(qualifiers = "ru-w320dp-h640dp-xhdpi")
    fun connectedSmallest() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_connected)
        b.withJid.visibility = View.GONE
        listOf(b.inCallActionRight to R.drawable.ic_headset_mic_24dp, b.inCallActionFarLeft to R.drawable.ic_videocam_off_24dp, b.inCallActionLeft to R.drawable.ic_mic_24dp)
            .forEach { (button, icon) -> button.setImageResource(icon); button.visibility = View.VISIBLE }
        b.callButtons.setLabel(b.inCallActionRight, R.string.tatrak_call_headset)
        b.root.captureRoboImage("build/outputs/roborazzi/call_connected_smallest.png")
        assertSameSize(b)
    }

    /** Hung-up alone (outgoing before the media is known): a single centred button. */
    @Test
    fun hangUpOnly() {
        val b = screen()
        b.tatrakCallState.setText(R.string.rtp_state_ringing)
        b.root.captureRoboImage("build/outputs/roborazzi/call_hangup_only.png")
        assertEquals(b.root.width / 2f, b.endCall.left + b.endCall.width / 2f, 1f)
    }

    /** One row: the visible buttons share size and top, none is squeezed, all fit on screen. */
    private fun assertSameSize(b: ActivityRtpSessionBinding) {
        val row = listOf(b.inCallActionRight, b.inCallActionFarLeft, b.inCallActionLeft, b.endCall)
        row.forEach {
            assertEquals(b.endCall.width, it.width)
            assertEquals(b.endCall.top, it.top)
        }
        assertEquals(b.endCall.height, b.endCall.width)
        assertEquals(64 * b.root.resources.displayMetrics.density, b.endCall.width.toFloat(), 1f)
        assertTrue(row.first().left >= 0 && row.last().right <= b.root.width)
        // each button's name is drawn under it
        val picture = b.callButtons.drawToBitmap()
        row.forEach { button ->
            assertTrue("${button.tag}", (button.left until button.right).any { x -> (button.bottom until picture.height).any { y -> picture.getPixel(x, y) != 0 } })
        }
    }
}
