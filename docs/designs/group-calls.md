# Group voice calls (Muji)

* **Author:** TMelik
* **Date:** 2026-12-02

## Overview

Tatrak adds group voice calls for 3 to about 9 people inside a group chat. Each participant runs
one ordinary 1:1 Jingle call (DTLS-SRTP) to every other participant ("full mesh"), as XEP-0272
Muji 0.2.0 describes; no media server. Calls are offered only in members-only, non-anonymous group
chats, where every member sees every other member's real address. The goal is to call people in an
existing group the way Telegram does (a banner with Join, a call screen with the participants),
while keeping end-to-end encryption: each connection's DTLS fingerprint is sent encrypted with OMEMO
when the peer's OMEMO device is known. Video is a later stage.

Background: 
research on Muji clients and Telegram's group-call UX. 1:1 calls already
work between real phones (owner, 2026-12-02); between two emulators they do not connect, because
the test server has no TURN relay.

Terms: a **leg** is one 1:1 connection between two participants (a 9-person call has 8 legs on each
phone). The **room** is the group chat the call runs in. **Presence** is the status message each
client sends to the room; Muji says "I am in the call" by adding a `<muji>` element to it.

## Analysis

Round 1 of the Goldfish review, 2026-12-02. Reviewers and status:

| Reviewer | Instance, model, effort | Status |
|---|---|---|
| design | Claude, opus, high | done |
| codebase-details | Claude, opus, high | done |
| zoom-out | Claude, opus, high | done |
| comprehension | Claude, opus, medium | done |
| implementation-readiness | Claude, opus, high | done |
| structural | Claude, sonnet, medium | done |
| design | Codex, gpt-6.2-sol, high | done |
| codebase-details | Codex, gpt-6.2-sol, high | done |
| implementation-readiness | Codex, gpt-6.2-sol, high | done |

Findings below are merged across reviewers; the reviewers that raised each one are in brackets
(Claude unless marked "Codex"). Codex claims marked "checked" were confirmed in the code by the
main session.

### 1. The hard part is shared media, not "one PeerConnection" (Blocker)

The concept named the wrong obstacle. Each call connection already builds its own `WebRTCWrapper`
(`JingleRtpConnection.java:91`), so several legs can exist. What breaks is what each leg creates
for itself [codebase-details, design, zoom-out, implementation-readiness]:

- its own `PeerConnectionFactory`, audio device module (a microphone capture), EGL context and
  camera capturer (`WebRTCWrapper.java:244-320`); eight legs mean eight microphone captures;
- its own `CallIntegration` (`JingleRtpConnection.java:112-121`): a Telecom connection on Android
  8-14, its own `AppRTCAudioManager` on 15+; `AppRTCAudioManager.stop()` resets audio mode and
  focus (`:172-192`), so the first leg to end breaks audio for the rest; this also meets the new
  Bluetooth microphone setting (`9acdbbfe74`);
- a 1:1 conversation with the peer and a call-log entry (`JingleRtpConnection.java:129-136`), so a
  9-person call opens up to 8 new 1:1 chats with people who may be strangers, and retried legs show
  as missed calls;
- one-call-at-a-time state outside `isBusy()`: `XmppConnectionService.ongoingCall` is a single
  reference (`:236`), the incoming-call notification has one fixed id
  (`NotificationService.java:108`), `getOngoingRtpConnection()` returns the first match only.

Fix proposed by all: a **conference object** owns one media factory, one audio device and
microphone, one audio manager, one Telecom entry, one ongoing-call notification and one call-log
entry in the group chat. Legs become plain transports. Existing code helps: the 4-argument
`JingleRtpConnection(service, id, initiator, callIntegration)` constructor (`:123`) already lets a
leg share a `CallIntegration`.

Codex adds [Codex design, Codex codebase-details, Codex implementation-readiness]: the conference
reserves the device's single call slot atomically when the user starts or joins, also while alone
before any leg exists, so a 1:1 call cannot slip in; the conference's mute state is applied before a
new or retried leg sends audio (setup enables the microphone every time); teardown is safe to repeat
and ignores callbacks from old sessions.

### 2. The security exception is larger than the concept says, and must be a file list (Blocker)

The concept put the changes in `xmpp/jingle`. They also reach [all six]:

- `xmpp/manager/JingleManager.java` (not `xmpp/jingle`; the class "JingleConnectionManager" does not
  exist): incoming sessions are rejected by the busy, stranger and Tor checks (`:122-145`) or ring
  through Telecom;
- `xmpp/manager/MultiUserChatManager.java`: room presence is parsed in `handleAvailablePresence`
  (`:400-477`), and `MucOptions.User` drops unknown elements, so `<muji>` is lost today;
- `parser/MessageParser.java` for XEP-0482 invites (stanza parsers are protected);
- new XML element classes in `im/conversations/android/xmpp/model/`, which must be **Java**: they are
  registered by a Java annotation processor and the build has no kapt;
- `JingleRtpConnection`: there is no way to give a leg the peer's OMEMO device id (it comes only from
  the JMI `<proceed>`, `:1791-1802`; `setDeviceId` can be set once and the field is private);
- `services/CallIntegration*.java`, `NotificationService.java`, `XmppConnectionService.java`;
- `entities/MucOptions.java` or a new Muji roster beside it, because `User` keeps only the bare real
  JID [Codex implementation-readiness]. `OmemoVerification.java` itself needs no change if the
  expected device id is kept outside it (finding 4).

`AxolotlService` and `crypto/` can stay untouched: `AxolotlService.encrypt(rtpContentMap, jid,
deviceId)` already builds the OMEMO session (`AxolotlService.java:1689-1737`). That rules out
monocles' `omemo2Only` path, so the security claims must be scoped to what the 1:1 path gives.

Proposed: before the design, the owner approves a per-file list of small hooks, written like the
2026-11-08 attachment exception in `security-untouched.md`; everything else is new Kotlin.

### 3. Incoming legs need an admission rule, which is also the main new attack surface (Blocker)

Legs are accepted without a tap, with the microphone live. Today a leg from a group member who is
not a contact is rejected as a stranger or busy and logged as a missed call, or else rings like a
1:1 call [codebase-details, implementation-readiness, zoom-out, design]. Simply bypassing the
stranger check would let anyone listen in (a bug monocles shipped).

Proposed rule: route a session to the conference before the busy and stranger checks only when all
hold: we are in a call in that room; the sender is a real full JID the room currently lists; that
occupant advertises `<muji>`. Everything else goes through the 1:1 path unchanged. The existing
`PROCEED` auto-accept path (`JingleRtpConnection.java:1220-1246`) can carry it.

The exact full JID is not kept today: `MucOptions.User` stores the real JID as a bare JID
(`MucOptions.java:852`, checked) [Codex implementation-readiness], so matching an incoming
session to a room participant needs the resource kept in a Muji roster built from room presence.
monocles also puts `<muji room=...>` inside the Jingle `session-initiate`, which tells the receiver
which room a leg belongs to [Codex codebase-details]. Recheck admission after asynchronous setup and
before media flows; keep the block and Tor checks [Codex design]. Also play a sound and
show a notice when anyone joins, since whoever controls the room's membership controls who hears
you [design].

### 4. "Not verified" and "minimum status" do not mean what the concept wants (Major)

`isVerified()` is true only for a key the user checked by hand (`JingleRtpConnection.java:2249-2257`,
`FingerprintStatus.java:104-106`). The minimum over a 6-person call would almost always be "not
verified", so the mark says nothing [design, codebase-details, comprehension]. Also:

- the protection is opportunistic: a cleartext fingerprint is accepted for incoming sessions
  (`:1185`), and a direct session initiate (`JingleManager.java:806-816`) today never sets a device
  id, so it always sends the fingerprint in clear;
- the device id comes from room presence, which the room's server relays and can strip, silently
  downgrading a leg [design, implementation-readiness];
- whether OMEMO is used is decided by the 1:1 chat's setting (`:2465-2472`), not the group's;
- the 1:1 path cannot simply be seeded with the device id from presence: if the responder sets the
  device id before the encrypted offer arrives, `OmemoVerification.setOrEnsureEqual()` throws
  "No session fingerprint has been previously provided" (`OmemoVerification.java:51-55`, checked)
  [Codex design, Codex codebase-details, Codex implementation-readiness]. The advertised device id
  must be kept as an expected value and compared with the device that actually decrypted, before
  media opens; the two device-id forms (attribute and child element) disagreeing fails admission.

Proposed: three states per participant (fingerprint in clear / protected by OMEMO / key verified by
hand), shown on each participant row, plus the lowest for the call. A peer that advertised a device
id must send an encrypted fingerprint, else the leg ends. Whether to refuse cleartext legs in
OMEMO-enabled groups is a decision for the owner.

### 5. Interop with Dino is unverified and may deadlock (Major)

monocles uses "the greater nick initiates"; the XEP says "the joiner initiates"; Dino's rule was
never read. If Dino follows the XEP, a Tatrak joiner with the smaller nick and Dino both wait
forever [design, implementation-readiness, structural]. Dino also ends its call above 5 people, so
the 6th joiner silently drops every Dino user [all]. Dino's ad hoc rooms would be bookmarked and
left behind on every device after each call [design, comprehension].

Proposed: read Dino's `0272_muji.vala` and `call_state.vala` first. Whatever the rule, accept any
valid initiate from an admitted participant, and if nothing arrives in N seconds start the leg
anyway. Or drop Dino from the first version (zoom-out, design).

### 6. Presence without `<muji>` hangs up calls, and Tatrak sends such presence (Major)

Tatrak re-sends room presence without `<muji>` on avatar change (`XmppConnectionService.java:3313`)
and on rejoin (`MultiUserChatManager.java:266`). All room presence goes through one private method,
`MultiUserChatManager.available()` (`:1005-1017`), so adding `<muji>` there covers every case
[codebase-details, design]. On receive, a presence without `<muji>` should start a short grace
period; only "left the room" hangs up at once. Legs are keyed by real full JID, never by nick, and
the same account on two devices is two participants [design, implementation-readiness].

### 7. No state machines, staging or kill switch (Major)

[implementation-readiness, structural] The concept defines no conference or leg states. Needed:
conference states (idle, preparing, awaiting our presence echo, active, leaving, ended) and leg
states (discovered, initiating or awaiting, connecting, connected, retrying, gone), with decisions
for: room does not echo our presence in time; leg failure and retry with back-off and a limit;
reconnect without stream resumption (today it ends every leg, `JingleRtpConnection.java:165-185`);
network change; app killed; a 1:1 call arriving during a group call and the reverse; a cellular
call; kicked or room destroyed mid-call.

Proposed stages, each behind a setting that is off by default in betas (off also stops advertising
Muji and stops auto-accept):

- S0: test setup that can run a 3-party call (see 10).
- S1: read `<muji>` (both device-id forms), show a read-only banner.
- S2: join and leave signalling without media; nick, status and avatar changes keep `<muji>`.
- S3: two-party audio through the conference object, admission rule, one log entry.
- S4: three or more participants, retries, crossed initiates.
- S5: notifications; invites.
- S6: live interop with monocles and Dino.
- Video after that.

monocles' bug list (research page) becomes the acceptance tests.

### 8. The cap of 9 is copied, not measured (Major)

Estimated audio cost: about 45 kbit/s per stream, about 360 kbit/s up and down per phone at 9 people
[design, estimate]. Audio at 9 is plausible; video at 9 is not (about 4 Mbit/s up and 8 encoders on
the phone), so video needs its own lower cap, around 4 [design, zoom-out]. Dino's cap is 5. Proposed:
one constant, set after a test on real phones; start at 5 or 6 [implementation-readiness, design;
Codex design and implementation-readiness: pilot with 4-5].
The UI must say what a 10th person sees ("Call is full") and why someone dropped [comprehension].

### 9. Notifications: conflicts and scope (Major)

[comprehension, zoom-out, design]

- Precedence is unclear: the group is muted but the 1:1 chat with the inviter is not.
- "Banner only" and muted groups mean calls are missed without a chat-list indicator.
- No rule for re-ringing after dismiss or leave, the notification when the call ends, or the
  missed-call entry.
- Does Tatrak send XEP-0482 invites itself? If not, "a personal invite rings" applies only to calls
  from Dino and Movim users, and Tatrak-to-Tatrak calls always get the weaker alert.
- Invites need the same stranger rule as 1:1 calls, or anyone can make the phone ring.
- Notifications, banners and invites need a call identity, so an old Join cannot join a later call
  in the same room; invites need an expiry and de-duplication across archive, carbons and other
  devices; presence-based alerts only work while the phone is connected and joined to the room
  [Codex design, Codex codebase-details, Codex implementation-readiness].
- Zoom-out proposes no setting in the first version (notification with Join, banner for muted
  groups), adding the setting later.

### 10. Testing (Major)

1:1 calls work on real phones. Between emulators they do not connect: WebRTC offered only the
emulator's internal address and the test Prosody has no TURN . Options:
test group calls on real phones (three phones, or phones plus Dino or monocles on a computer, with
the owner present each time), or add coturn to `tools/test-server/` so agents can test on emulators.
Leg logs today carry no call id; each leg state change should log the conference id, peer, session
id, ICE candidate type and DTLS verification result [implementation-readiness, codebase-details,
Codex all]. Codex adds: keep raw SDP, IP addresses, JIDs and key material out of that trace, and
force a relay-only test to confirm TURN is used. A deterministic test for reordered presence and
IQs, crossed initiates and callbacks after leave can start from `CallStreamRacesTest.kt`
[Codex implementation-readiness].

### 11. Smaller points

- Code pointers to correct: `ChatFragment.kt` and `RtpCallStarter.kt` are in
  `src/main/kotlin/eu/siacs/conversations/ui/`; `ChatListState.kt:271` is an `ongoingCall` guard,
  not `canCall`; also affected: `ProfileActivity.kt:163`, `ConversationFragment.java:1888`,
  `GatewayConnectionService.kt:305`, redial from the Calls screen; `hasOngoingCall` and
  `returnToCall` look calls up by contact, which never matches a room.
- Reuse `RtpCallStarter` (confirm dialog, permission request, Tor and disabled-account checks).
- Group calls inherit the existing refusal on Tor and onion accounts (`JingleManager.java:122-123`).
- Call log: one entry per call in the group chat; decide its message type and how older versions and
  Conversations backup import show it (`CallsActivity.kt:155-186`, `ImportBackupWorker.java:1219`).
- The call screen in Compose, not an extension of `RtpSessionActivity`, whose mute, speaker and trust
  state come from one bound leg.
- In the first version, offer audio only and reject video contents and content-adds on legs.
- The UI shows the call action in every group and explains why it is disabled where calls are not
  possible.

## Goals vs. Non-Goals

* **In-Scope Goals:**
  * Group voice calls inside members-only, non-anonymous group chats, full mesh, with a participant
    cap set by measurement.
  * Each leg's DTLS fingerprint protected with OMEMO when the peer's device is known, through the
    existing `AxolotlService` API; honest per-participant trust states.
  * Interop with monocles (calls in existing groups). Dino: to be decided (see Key Decisions).
  * A banner in the group chat with Join; a Compose call screen with the participant list, mute,
    speaker and leave.
  * A design that keeps video possible: the conference owns media resources, the UI is built around
    participants, not legs.
* **Out-of-Scope Non-Goals:**
  * Video in the first version.
  * A media server (SFU), open or anonymous rooms, Tor and onion accounts.
  * Changes to `AxolotlService`, `crypto/`, OMEMO 2.
  * Per-group notification overrides, "end for everyone", raise hand, floating window.
  * More than the measured cap.

## Alternatives Weighed

* **Meeting link to the project's public Jitsi** (XEP-0482 `<external uri>` or a plain link): small,
  no `xmpp/` changes. Rejected by author: not an in-app call, the encryption is the service's not
  OMEMO-bound, and it does not reach Telegram-level smoothness. Zoom-out asks to state this in the
  design; it could still serve as a stopgap.
* **Native client for a Jitsi SFU**: rejected by author: streams are decrypted at the server, and it
  is a large client to build and keep up.
* **Jingle SFU (protoXEP av_conferences)**: rejected by author: no end-to-end encryption, only
  Movim's Galène wrapper implements it, needs a server to run.
* **Following only XEP-0272's "the joiner initiates"**: not taken, because monocles uses the greater
  nick; the leg-start rule must work with both (open).
* **Cap of 5 (Dino) or 6 (Signal)**: the author chose 9 like monocles; reviewers propose measuring
  first (open).

## Key Decisions & Staging for Next Steps

Decided by the owner (2026-12-01/02):

* Muji with XEP-0482, full mesh, members-only non-anonymous groups.
* Voice first; video is the second stage, kept possible by the design.
* Try to be compatible with both monocles and Dino.
* A participant whose fingerprint cannot be protected joins with a "not verified" mark; the call
  shows the lowest status.
* Notifications: one global setting (ring / notification with Join, the default / banner only);
  muted groups get the banner only; a personal invite rings like a 1:1 call unless the chat with the
  inviter is muted; no per-group override.
* Cap of 9 including yourself.

* Security exception (decision 1, 2026-12-02, option B): the owner allows edits in
  `JingleRtpConnection`, `WebRTCWrapper` (Stage 0, a refactor that keeps 1:1 calls as they are),
  `xmpp/manager/JingleManager.java` (the admission rule), `MultiUserChatManager.java` (one call
  from presence handling), `CallIntegration*`, `NotificationService`, `XmppConnectionService`, and
  new Java XML element classes. Not `MessageParser` and not `MucOptions`: the call's participant
  list with full real JIDs is new Kotlin fed from the presence hook. `MessageParser` (XEP-0482
  invites) comes with Dino support, which the owner wants later (backlog entry).

* Admission rule (decision 2, 2026-12-02, option C, checked against monocles
  `MujiConferenceManager.java:631-690` at eacb3d99b): an incoming leg is accepted, before the busy
  and stranger checks, only while we are in that room's call and not over Tor, from a non-blocked
  sender, when (1) its full JID equals the real full JID of an occupant whose presence carries
  `<muji>` in any state (`<preparing/>` included, since the initiate can overtake the ready
  presence), or (2) exactly one occupant has the same bare JID and the leg's fingerprint arrives
  OMEMO-encrypted from the device id that occupant advertised; a cleartext fingerprint never
  takes path (2). Everything else is rejected and the remesh retries.

* Cleartext legs (decision 3, 2026-12-02, option B): three states per participant (fingerprint
  in clear / protected by OMEMO / key verified by hand), the call shows the lowest. In a group whose
  own encryption setting is OMEMO, a leg whose fingerprint arrives in clear is refused and the
  participant is shown as "could not secure the connection"; a peer that advertised a device id
  and sends a cleartext fingerprint is refused in any group. Groups without OMEMO accept cleartext
  legs marked "in clear". Works with monocles (eacb3d99b): it puts its device id on every call
  presence (`Muji.java:51-56`, `MujiConferenceManager.java:169-171, 204-209`,
  `XmppConnectionService.java:6850-6861`) and encrypts the fingerprint whenever it knows ours
  (`JingleRtpConnection.java:1655-1694, 2174-2216`), so Tatrak must put its own device id on every
  call presence. monocles falls back to a cleartext fingerprint when encryption fails (no bundle,
  distrusted key); Tatrak then refuses the leg, and the screen must say why.

* Cap (decision 5, 2026-12-02, option A): 9 participants including yourself for voice, the same
  as monocles (`Config.MUJI_MAX_PEERS = 8` remote peers). Tatrak refuses to join a call that already
  has 9 participants ("call is full") and marks on the call screen each participant it has no leg
  with ("can't hear you"). The voice pilot measures CPU, battery, heat and upload on 4-5 real
  phones; the cap is one constant. The video cap (about 4) is set in stage 2.

* Notifications (decision 6, 2026-12-02, option A): the three-value setting ships in the first
  version (ring / notification with Join, the default / banner only; muted groups get the banner
  only). The first version neither sends nor receives XEP-0482 invites (Dino is deferred,
  `MessageParser` is not edited, monocles has no invites), so calls are learned only from room
  presence, as in monocles (`MujiConferenceManager.java:566-585`, which shows a CallStyle
  incoming-call notification and nothing for muted groups). The "a personal invite rings" rule moves
  to the Dino backlog entry. Because any occupant can toggle `<muji>` at will, the design must
  guard "ring": at most one alert per call identity, and a limit on repeated calls in one group;
  the ring stops when the room's call ends.

* Testing (decision 7, 2026-12-02, option A): group calls are tested on real phones only, with the
  owner present; no TURN is added to the test server, so agents do not test calls on emulators.
  Agents still run the deterministic unit tests (reordered presence and IQs, crossed initiates,
  callbacks after leave, the admission rule) and build the redacted per-leg trace, so that each of
  the owner's runs yields a log the main session can read. The pilot on 4-5 phones measures CPU,
  battery, heat and upload (decision 5).

Open, raised by round 1 (for the owner, one at a time):

1. ~~The per-file security exception list~~ decided above.
2. ~~The admission rule for incoming legs~~ decided above.
3. ~~Trust states and cleartext legs~~ decided above.
4. ~~Dino in the first version or later~~: later, recorded in the backlog (owner, 2026-12-02).
5. ~~The cap~~ decided above.
6. ~~Notifications~~ decided above.
7. ~~Testing~~ decided above.

Then `/egm:egm-draft` writes the design document with the state tables, stages and test plan.
