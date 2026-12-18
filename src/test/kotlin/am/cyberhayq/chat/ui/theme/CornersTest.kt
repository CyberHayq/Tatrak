package am.cyberhayq.chat.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Corners" (issue #20): never set keeps the design as it was; stored values outside 0..100 are clamped. */
class CornersTest {
    @Test
    fun storedValues() {
        assertEquals(100, Corners.of(null))
        assertEquals(0, Corners.of(-10))
        assertEquals(100, Corners.of(250))
        assertEquals(40, Corners.of(40))
    }

    @Test
    fun barShapes() {
        assertEquals(CircleShape, barShapeOf(1f))
        assertEquals(RoundedCornerShape(percent = 25), barShapeOf(0.5f))
        assertEquals(RoundedCornerShape(percent = 0), barShapeOf(0f))
    }
}
