package am.cyberhayq.chat.ui.profile

import im.conversations.android.xmpp.ExtensionFactory
import im.conversations.android.xmpp.model.vcard4.VCard4
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTimeZoneTest {
    @Test
    fun `editing a profile replaces only its time zone`() {
        val profile = ExtensionFactory.create(ExtensionFactory.Id("vcard", VCard4.NAMESPACE)) as VCard4
        val name = profile.addChild("fn", VCard4.NAMESPACE)
        name.addChild("text", VCard4.NAMESPACE).setContent("Test User")
        profile.addChild("tz", VCard4.NAMESPACE)
            .addChild("text", VCard4.NAMESPACE).setContent("Europe/Berlin")
        val yerevan = ZoneId.of("Asia/Yerevan")

        val updated = profile.withTimeZone(yerevan)
        assertEquals(yerevan, updated.timeZone())
        assertSame(name, updated.findChild("fn", VCard4.NAMESPACE))
        assertEquals(ZoneId.of("Europe/Berlin"), profile.timeZone())

        val removed = updated.withTimeZone(null)
        assertNull(removed.timeZone())
        assertTrue(removed.children.none { it.name == "tz" })
        assertSame(name, removed.findChild("fn", VCard4.NAMESPACE))
    }

    @Test
    fun `unknown zones are treated as absent`() {
        val profile = VCard4()
        profile.addChild("tz", VCard4.NAMESPACE)
            .addChild("text", VCard4.NAMESPACE).setContent("Unknown/Place")
        assertNull(profile.timeZone())
    }
}
