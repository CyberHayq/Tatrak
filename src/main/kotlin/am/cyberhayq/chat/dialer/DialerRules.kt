package am.cyberhayq.chat.dialer

import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telephony.PhoneNumberUtils
import android.util.Log
import eu.siacs.conversations.Config
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.jingle.RtpEndUserState
import im.conversations.android.xmpp.model.disco.info.InfoQuery

/*
 * Pure rules of the phone app integration for PSTN gateways (issue #9): the dialed number, the
 * phone account ids, the gateway check, the RTP state in Telecom terms. Tatrak's own code; the
 * flow and the fixes follow Cheogram's ConnectionService.
 */

/** A number dialed in the phone app: [e164] goes to the gateway, [postDial] is played as DTMF after connecting. */
internal data class DialedNumber(val e164: String, val postDial: String)

/**
 * The network part of [raw] in E.164, tried with each of [countries] (ISO 3166 codes, the network's
 * first, then the SIM's); null when no country makes it a valid number. A number without a known
 * country is never given one: Cheogram once turned such numbers into "+1…" (dd0378841, 2924ec071).
 */
internal fun dialedNumber(raw: String, countries: List<String?>): DialedNumber? {
    val network = PhoneNumberUtils.extractNetworkPortion(raw).orEmpty()
    if (network.isEmpty()) return null
    val postDial = PhoneNumberUtils.extractPostDialPortion(raw).orEmpty()
    // "ZZ" (unknown region) still parses a number that starts with "+"
    val e164 =
        (countries.filterNot { it.isNullOrBlank() }.map { it!!.uppercase() } + "ZZ")
            .firstNotNullOfOrNull { PhoneNumberUtils.formatNumberToE164(network, it) }
            ?: return null
    return DialedNumber(e164, postDial)
}

/** The phone account id of [gateway] for [account]: `<account bare jid>/<gateway domain>`. */
internal fun handleId(account: Jid, gateway: Jid): String = "${account.asBareJid()}/${gateway.domain}"

/** The account and gateway of a [handleId]; null for anything else. */
internal fun parseHandleId(id: String): Pair<Jid, Jid>? {
    val slash = id.indexOf('/')
    if (slash <= 0 || slash == id.lastIndex) return null
    return try {
        val account = Jid.of(id.substring(0, slash))
        val gateway = Jid.of(id.substring(slash + 1))
        if (account.isBareJid && isGatewayCandidate(gateway)) account to gateway else null
    } catch (e: IllegalArgumentException) {
        null
    }
}

/** Only a roster contact on a bare domain can be a gateway. */
internal fun isGatewayCandidate(address: Jid): Boolean = address.isDomainJid && address.isBareJid

/** Disco identity gateway/pstn and nothing weaker (not jabber:iq:gateway). */
internal fun isPstnGateway(info: InfoQuery): Boolean = info.hasIdentityWithCategoryAndType("gateway", "pstn")

/** The registered phone account an incoming call from [with] rings on, or null to ring the usual way. */
internal fun incomingHandleId(registered: Set<String>, account: Jid, with: Jid): String? {
    if (with.local.isNullOrEmpty()) return null
    return handleId(account, with).takeIf { it in registered }
}

/** The gateway that the chat list offers to set up next; first run: nothing, and every gateway known now counts as offered. */
internal fun nextOffer(registered: Set<String>, offered: Set<String>?): String? =
    if (offered == null) null else (registered - offered).minOrNull()

/** What a Telecom connection does for an RTP end-user state (Cheogram's table). */
internal sealed interface TelecomStep {
    data object Initialized : TelecomStep
    data object Dialing : TelecomStep
    data object Ringing : TelecomStep
    data object Connecting : TelecomStep
    data object Connected : TelecomStep
    data class Disconnect(val cause: Int) : TelecomStep
}

internal fun telecomStep(state: RtpEndUserState): TelecomStep? =
    when (state) {
        RtpEndUserState.FINDING_DEVICE -> TelecomStep.Initialized
        RtpEndUserState.RINGING -> TelecomStep.Dialing
        RtpEndUserState.INCOMING_CALL -> TelecomStep.Ringing
        RtpEndUserState.CONNECTING -> TelecomStep.Connecting
        RtpEndUserState.CONNECTED -> TelecomStep.Connected
        RtpEndUserState.DECLINED_OR_BUSY -> TelecomStep.Disconnect(DisconnectCause.BUSY)
        RtpEndUserState.ENDED -> TelecomStep.Disconnect(DisconnectCause.LOCAL)
        RtpEndUserState.RETRACTED -> TelecomStep.Disconnect(DisconnectCause.CANCELED)
        RtpEndUserState.APPLICATION_ERROR,
        RtpEndUserState.SECURITY_ERROR,
        RtpEndUserState.CONTACT_OFFLINE,
        RtpEndUserState.CONNECTIVITY_ERROR,
        RtpEndUserState.NO_INTERNET,
        RtpEndUserState.CONNECTIVITY_LOST_ERROR -> TelecomStep.Disconnect(DisconnectCause.ERROR)
        // reconnecting, accepting, ending, a content add: the Telecom state stays
        else -> null
    }

/**
 * Telecom states a connection must pass to reach [target] from [current], in order: a connection
 * that skips "initialized" or goes back from "active" confuses some phone apps (Cheogram
 * d375262dd, 3ee45952f, 3096f859a, 31c627135).
 */
internal fun statesTo(current: Int, target: Int): List<Int> {
    // an incoming call goes from ringing straight to active
    if (current == Connection.STATE_RINGING) return if (target == Connection.STATE_ACTIVE) listOf(target) else emptyList()
    val from = TELECOM_ORDER.indexOf(current)
    val to = TELECOM_ORDER.indexOf(target)
    if (from < 0 || to <= from) return emptyList()
    return TELECOM_ORDER.subList(from + 1, to + 1)
}

private val TELECOM_ORDER = listOf(Connection.STATE_INITIALIZING, Connection.STATE_NEW, Connection.STATE_DIALING, Connection.STATE_ACTIVE)

/** DTMF characters WebRTC sends, "," (a 2 s pause) and ";" (wait for the user), as Telecom's post-dial uses them. */
private const val DTMF = "0123456789*#ABCD,;"

/** How long one tone takes: WebRTC plays it for 200 ms with a 100 ms gap, and a little slack. */
internal const val DTMF_TONE_MILLIS = 350L

/** "," as WebRTC and the phone app play it. */
internal const val DTMF_PAUSE_MILLIS = 2000L

/** The characters of [raw] that the DTMF queue keeps; WebRTC refuses a whole string with one it cannot send. */
internal fun dtmfChars(raw: String): String = raw.uppercase().filter { it in DTMF }

/** How long a tone WebRTC did not take waits before it is tried again. */
internal const val DTMF_RETRY_MILLIS = 500L

/** Tries per tone before it is dropped. */
internal const val DTMF_TRIES = 3

/** One step of a call's DTMF queue: a tone, a pause, or a wait for the user with the [Wait.rest] still to come. */
internal sealed interface DtmfStep {
    data class Tone(val tone: String) : DtmfStep
    data object Pause : DtmfStep
    data class Wait(val rest: String) : DtmfStep
}

/**
 * The next step of [queue] and what is left after it; null when it is empty. One tone at a time:
 * WebRTC's insertDtmf replaces its own queue, so appending there could repeat a digit or cut a pause.
 */
internal fun nextDtmf(queue: String): Pair<DtmfStep, String>? {
    val c = queue.firstOrNull() ?: return null
    val rest = queue.substring(1)
    val step =
        when (c) {
            ',' -> DtmfStep.Pause
            ';' -> DtmfStep.Wait(rest)
            else -> DtmfStep.Tone(c.toString())
        }
    return step to rest
}

/**
 * The phone account an incoming call from [with] rings on, or null to ring the usual way: the switch
 * on, the microphone granted, a registered gateway.
 */
internal fun incomingOwner(incomingOn: Boolean, microphone: Boolean, registered: Set<String>, account: Jid, with: Jid): String? {
    if (!incomingOn || !microphone) return null
    return incomingHandleId(registered, account, with)
}

/** The gateway ids after a check: [usable] are in Telecom and wanted, [stale] are in Telecom and wait for removal. */
internal data class GatewaySets(val usable: Set<String>, val stale: Set<String>)

/**
 * What Telecom holds after a check: what it held [before], less the ids [unregistered] now, plus
 * the ids [registered] now. A failed registration is never advertised; a failed removal stays stale.
 */
internal fun reconcile(desired: Set<String>, before: Set<String>, registered: Set<String>, unregistered: Set<String>): GatewaySets {
    val inTelecom = before - unregistered + registered
    return GatewaySets(inTelecom intersect desired, inTelecom - desired)
}

/** What a call's DTMF queue asks of its caller: [step] again after [Later.millis], show a post-dial wait, or nothing until something changes. */
internal sealed interface DtmfAction {
    data class Later(val millis: Long) : DtmfAction
    data class Wait(val rest: String) : DtmfAction
    data object Idle : DtmfAction
}

/**
 * A call's DTMF queue: one step at a time, only while the media path is up. A tone leaves the queue
 * once WebRTC took it, or after [DTMF_TRIES] refusals; it is paced by time, as WebRTC's Java API
 * reports no completion.
 */
internal class DtmfQueue(postDial: String) {
    private var queue = dtmfChars(postDial)
    private var tries = 0
    /** A tone, pause or retry runs: its timer calls [done]. */
    private var running = false
    private var waiting = false
    private var closed = false

    fun add(c: Char) {
        if (!closed) queue += dtmfChars(c.toString())
    }

    /** The post-dial wait is over; false when there was none. */
    fun proceed(go: Boolean): Boolean {
        if (closed || !waiting) return false
        waiting = false
        if (!go) queue = ""
        return true
    }

    /** The timer of the last [DtmfAction.Later] fired. */
    fun done() {
        running = false
    }

    fun close() {
        closed = true
        queue = ""
    }

    /** The next step while [connected] (the RTP state is CONNECTED); [send] gives a tone to WebRTC. */
    fun step(connected: Boolean, send: (String) -> Boolean): DtmfAction {
        if (closed || running || waiting || !connected) return DtmfAction.Idle
        val (step, rest) = nextDtmf(queue) ?: return DtmfAction.Idle
        running = true
        when (step) {
            is DtmfStep.Tone -> {
                if (send(step.tone)) {
                    queue = rest
                    tries = 0
                    return DtmfAction.Later(DTMF_TONE_MILLIS)
                }
                if (++tries < DTMF_TRIES) return DtmfAction.Later(DTMF_RETRY_MILLIS)
                Log.w(Config.LOGTAG, "DTMF tone ${step.tone} dropped after $DTMF_TRIES tries")
                queue = rest
                tries = 0
                running = false
                return this.step(connected, send)
            }
            DtmfStep.Pause -> {
                queue = rest
                return DtmfAction.Later(DTMF_PAUSE_MILLIS)
            }
            is DtmfStep.Wait -> {
                queue = rest
                running = false
                waiting = true
                return DtmfAction.Wait(step.rest)
            }
        }
    }
}
