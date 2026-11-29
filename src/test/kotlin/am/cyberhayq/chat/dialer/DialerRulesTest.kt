package am.cyberhayq.chat.dialer

import android.app.Application
import android.telecom.Connection
import android.telecom.DisconnectCause
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.jingle.RtpEndUserState
import im.conversations.android.xmpp.model.disco.info.Identity
import im.conversations.android.xmpp.model.disco.info.InfoQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

// Robolectric for PhoneNumberUtils; the other rules are plain Kotlin
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@ConscryptMode(ConscryptMode.Mode.OFF)
class DialerRulesTest {
    private val account = Jid.of("tester@example.org")
    private val gateway = Jid.of("cheogram.example")

    @Test
    fun internationalNumberWithPostDial() {
        val number = dialedNumber("+1 (202) 555-0143,,12;34#", emptyList())
        assertEquals(DialedNumber("+12025550143", ",,12;34#"), number)
    }

    @Test
    fun nationalNumberTakesTheFirstKnownCountry() {
        assertEquals("+12025550143", dialedNumber("(202) 555-0143", listOf(null, "", "us"))?.e164)
        assertEquals("+12025550143", dialedNumber("202 555 0143", listOf("US", "DE"))?.e164)
    }

    @Test
    fun nationalNumberWithoutCountryIsNotGuessed() {
        assertNull(dialedNumber("202 555 0143", emptyList()))
        assertNull(dialedNumber("202 555 0143", listOf(null, "")))
    }

    @Test
    fun invalidNumber() {
        assertNull(dialedNumber("", listOf("US")))
        assertNull(dialedNumber("abc", listOf("US")))
    }

    @Test
    fun handleIdRoundTrip() {
        val id = handleId(Jid.of("tester@example.org/phone"), Jid.of("cheogram.example"))
        assertEquals("tester@example.org/cheogram.example", id)
        assertEquals(account to gateway, parseHandleId(id))
    }

    @Test
    fun handleIdOfANumberJidNamesTheGatewayDomain() {
        assertEquals("tester@example.org/cheogram.example", handleId(account, Jid.of("+12025550143@cheogram.example/phone")))
    }

    @Test
    fun foreignHandleIds() {
        assertNull(parseHandleId(""))
        assertNull(parseHandleId("tester@example.org"))
        assertNull(parseHandleId("/cheogram.example"))
        assertNull(parseHandleId("tester@example.org/"))
        // the gateway part must be a domain
        assertNull(parseHandleId("tester@example.org/user@cheogram.example"))
        assertNull(parseHandleId("tester@example.org/cheogram.example/phone"))
    }

    @Test
    fun gatewayCandidates() {
        assertTrue(isGatewayCandidate(gateway))
        assertFalse(isGatewayCandidate(Jid.of("friend@example.org")))
        assertFalse(isGatewayCandidate(Jid.of("cheogram.example/resource")))
    }

    @Test
    fun onlyGatewayPstnIdentity() {
        assertTrue(isPstnGateway(info("gateway" to "pstn")))
        assertTrue(isPstnGateway(info("conference" to "text", "gateway" to "pstn")))
        assertFalse(isPstnGateway(info("gateway" to "sms")))
        assertFalse(isPstnGateway(info("server" to "im")))
        assertFalse(isPstnGateway(info()))
    }

    @Test
    fun incomingCallRingsOnARegisteredGateway() {
        val registered = setOf("tester@example.org/cheogram.example")
        val caller = Jid.of("+12025550143@cheogram.example/phone")
        assertEquals("tester@example.org/cheogram.example", incomingHandleId(registered, Jid.of("tester@example.org/phone"), caller))
        assertNull(incomingHandleId(registered, Jid.of("other@example.org"), caller))
        assertNull(incomingHandleId(registered, account, Jid.of("+12025550143@other.example/phone")))
        // the gateway itself calling has no number
        assertNull(incomingHandleId(registered, account, Jid.of("cheogram.example/phone")))
        assertNull(incomingHandleId(emptySet(), account, caller))
    }

    @Test
    fun offers() {
        assertNull(nextOffer(setOf("a/b.example"), null))
        assertNull(nextOffer(setOf("a/b.example"), setOf("a/b.example")))
        assertEquals("a/b.example", nextOffer(setOf("a/c.example", "a/b.example"), emptySet()))
        assertEquals("a/c.example", nextOffer(setOf("a/c.example", "a/b.example"), setOf("a/b.example")))
        assertNull(nextOffer(emptySet(), setOf("a/b.example")))
    }

    @Test
    fun telecomSteps() {
        assertEquals(TelecomStep.Initialized, telecomStep(RtpEndUserState.FINDING_DEVICE))
        assertEquals(TelecomStep.Dialing, telecomStep(RtpEndUserState.RINGING))
        assertEquals(TelecomStep.Ringing, telecomStep(RtpEndUserState.INCOMING_CALL))
        assertEquals(TelecomStep.Connecting, telecomStep(RtpEndUserState.CONNECTING))
        assertEquals(TelecomStep.Connected, telecomStep(RtpEndUserState.CONNECTED))
        assertEquals(TelecomStep.Disconnect(DisconnectCause.BUSY), telecomStep(RtpEndUserState.DECLINED_OR_BUSY))
        assertEquals(TelecomStep.Disconnect(DisconnectCause.LOCAL), telecomStep(RtpEndUserState.ENDED))
        assertEquals(TelecomStep.Disconnect(DisconnectCause.CANCELED), telecomStep(RtpEndUserState.RETRACTED))
        for (state in listOf(RtpEndUserState.APPLICATION_ERROR, RtpEndUserState.CONNECTIVITY_ERROR, RtpEndUserState.CONTACT_OFFLINE)) {
            assertEquals(TelecomStep.Disconnect(DisconnectCause.ERROR), telecomStep(state))
        }
        assertNull(telecomStep(RtpEndUserState.RECONNECTING))
    }

    @Test
    fun telecomStatesMoveForwardInOrder() {
        val (init, new, dialing, active, ringing) =
            listOf(Connection.STATE_INITIALIZING, Connection.STATE_NEW, Connection.STATE_DIALING, Connection.STATE_ACTIVE, Connection.STATE_RINGING)
        assertEquals(listOf(new), statesTo(init, new))
        assertEquals(listOf(new, dialing), statesTo(init, dialing))
        assertEquals(listOf(new, dialing, active), statesTo(init, active))
        assertEquals(listOf(active), statesTo(dialing, active))
        assertEquals(emptyList<Int>(), statesTo(active, dialing))
        assertEquals(emptyList<Int>(), statesTo(active, active))
        assertEquals(emptyList<Int>(), statesTo(dialing, new))
        assertEquals(listOf(active), statesTo(ringing, active))
        assertEquals(emptyList<Int>(), statesTo(ringing, dialing))
        assertEquals(emptyList<Int>(), statesTo(Connection.STATE_DISCONNECTED, active))
    }

    /** The steps a DTMF queue plays, in order, with the queue left at each wait. */
    private fun plan(queue: String): List<DtmfStep> {
        var rest = queue
        val steps = mutableListOf<DtmfStep>()
        while (true) {
            val (step, next) = nextDtmf(rest) ?: return steps
            steps += step
            rest = next
        }
    }

    @Test
    fun dtmfQueuePlaysOneStepAtATime() {
        assertEquals(emptyList<DtmfStep>(), plan(""))
        assertEquals(",,12;34#", dtmfChars(",,12;34#"))
        assertEquals("1A*", dtmfChars("1a-x*"))
        assertEquals(
            listOf(DtmfStep.Pause, DtmfStep.Tone("1"), DtmfStep.Wait("3#"), DtmfStep.Tone("3"), DtmfStep.Tone("#")),
            plan(",1;3#"),
        )
        // a wait shows what is still to come; the queue itself goes on after it
        assertEquals(DtmfStep.Wait("5;6") to "5;6", nextDtmf(";5;6"))
    }

    @Test
    fun incomingOwnerNeedsSwitchMicrophoneAndRegisteredGateway() {
        val registered = setOf(handleId(account, gateway))
        val caller = Jid.of("+12025550143@cheogram.example/phone")
        assertEquals(handleId(account, gateway), incomingOwner(true, true, registered, account, caller))
        assertNull(incomingOwner(false, true, registered, account, caller))
        assertNull(incomingOwner(true, false, registered, account, caller))
        assertNull(incomingOwner(true, true, emptySet(), account, caller))
        assertNull(incomingOwner(true, true, registered, account, Jid.of("cheogram.example")))
    }

    /** A call's DTMF queue on a fake clock: the pending timer fires as time moves on. */
    private class FakeCall(postDial: String) {
        val queue = DtmfQueue(postDial)
        var now = 0L
        var connected = false
        var accept: (String) -> Boolean = { true }
        val sent = mutableListOf<Pair<Long, String>>()
        val waits = mutableListOf<String>()
        private var timer: Long? = null

        fun pump() {
            when (val action = queue.step(connected) { tone -> accept(tone).also { if (it) sent += now to tone } }) {
                is DtmfAction.Later -> timer = now + action.millis
                is DtmfAction.Wait -> waits += action.rest
                DtmfAction.Idle -> Unit
            }
        }

        fun advanceTo(time: Long) {
            while (true) {
                val at = timer ?: break
                if (at > time) break
                now = at
                timer = null
                queue.done()
                pump()
            }
            now = time
        }
    }

    @Test
    fun dtmfWaitsForTheMediaPath() {
        val call = FakeCall("12")
        call.queue.add('3')
        call.pump()
        assertTrue(call.sent.isEmpty())
        call.connected = true
        call.pump()
        // reconnecting at 100 ms: the timer at 350 ms finds no media path
        call.advanceTo(100)
        call.connected = false
        call.advanceTo(1000)
        assertEquals(listOf(0L to "1"), call.sent)
        call.connected = true
        call.pump()
        call.advanceTo(5000)
        assertEquals(listOf(0L to "1", 1000L to "2", 1350L to "3"), call.sent)
    }

    @Test
    fun dtmfRetriesARefusedToneThenDropsIt() {
        val refusals = mutableMapOf("1" to 2)
        val call = FakeCall("12")
        call.connected = true
        call.accept = { tone -> (refusals[tone] ?: 0).let { left -> refusals[tone] = left - 1; left <= 0 } }
        call.pump()
        call.advanceTo(5000)
        assertEquals(listOf(2 * DTMF_RETRY_MILLIS to "1", 2 * DTMF_RETRY_MILLIS + DTMF_TONE_MILLIS to "2"), call.sent)

        val never = FakeCall("12")
        never.connected = true
        never.accept = { it != "1" }
        never.pump()
        never.advanceTo(5000)
        assertEquals(listOf((DTMF_TRIES - 1) * DTMF_RETRY_MILLIS to "2"), never.sent)
    }

    @Test
    fun dtmfWaitFollowsTheToneBeforeIt() {
        val call = FakeCall("1;2")
        call.connected = true
        call.pump()
        call.advanceTo(DTMF_TONE_MILLIS - 1)
        assertTrue(call.waits.isEmpty())
        call.advanceTo(5000)
        assertEquals(listOf("2"), call.waits)
        assertEquals(listOf(0L to "1"), call.sent)
        assertTrue(call.queue.proceed(true))
        call.pump()
        assertEquals(listOf(0L to "1", 5000L to "2"), call.sent)
    }

    @Test
    fun dtmfStopsWhenClosed() {
        val call = FakeCall("1,2")
        call.connected = true
        call.pump()
        call.advanceTo(100)
        call.queue.close()
        call.queue.add('3')
        call.advanceTo(10_000)
        call.pump()
        assertEquals(listOf(0L to "1"), call.sent)
        assertFalse(call.queue.proceed(true))
    }

    @Test
    fun reconcileAdvertisesOnlyWhatTelecomHolds() {
        // a and b were in Telecom; c and d wanted now; c registers, d fails; b goes, a stays wanted
        val sets = reconcile(desired = setOf("a", "c", "d"), before = setOf("a", "b"), registered = setOf("c"), unregistered = setOf("b"))
        assertEquals(GatewaySets(usable = setOf("a", "c"), stale = emptySet()), sets)
        // b's removal failed: kept as stale, not usable
        assertEquals(GatewaySets(usable = setOf("a"), stale = setOf("b")), reconcile(setOf("a"), setOf("a", "b"), emptySet(), emptySet()))
        // a stale id that is wanted again becomes usable without a new registration
        assertEquals(GatewaySets(usable = setOf("b"), stale = emptySet()), reconcile(setOf("b"), setOf("b"), emptySet(), emptySet()))
    }

    private fun info(vararg identities: Pair<String, String>): InfoQuery {
        val query = InfoQuery()
        for ((category, type) in identities) {
            query.addExtension(
                Identity().apply {
                    setCategory(category)
                    setType(type)
                },
            )
        }
        return query
    }
}
