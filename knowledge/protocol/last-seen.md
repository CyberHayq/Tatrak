---
type: Concept
title: Offline last seen (XEP-0012)
description: How Tatrak shows when an offline contact was last online, what the server must support and how to check it.
tags: [protocol, xep-0012, last-seen, privacy, prosody]
status: draft
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-08T19:00:00Z }
sources:
  - id: manager
    resource: ../../src/main/java/eu/siacs/conversations/xmpp/manager/LastActivityManager.java
    title: LastActivityManager
  - id: snapshot
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chat/ChatSnapshot.kt
    title: Chat header (subtitle)
  - id: xep0012
    resource: https://xmpp.org/extensions/xep-0012.html
    title: XEP-0012 Last Activity
  - id: xep0319
    resource: https://xmpp.org/extensions/xep-0319.html
    title: XEP-0319 Last User Interaction in Presence
  - id: prosody
    resource: https://hg.prosody.im/trunk/file/50f60840ba7b/plugins/mod_lastactivity.lua
    title: Prosody mod_lastactivity (trunk 50f60840ba7b)
  - id: ejabberd
    resource: https://github.com/processone/ejabberd/blob/a7736c6de9/src/mod_last.erl
    title: ejabberd mod_last (a7736c6de9)
---

# Behaviour

The chat header subtitle is, in order: typing, "online" / idle time from the contact's presence
(XEP-0319, existing), and, when the contact has **no presence**, the answer to an XEP-0012
`jabber:iq:last` query sent to the contact's bare address ("last seen 5 min ago").

- Only for contacts we are subscribed to (`Contact.Options.TO`), account connected, not over Tor.
- One query per contact per 10 minutes, per connection; a failed query is not retried for that time.
- Any error, a missing or negative `seconds`, or `seconds="0"` shows nothing.
- A contact who has presence with Away or Do Not Disturb stays on the presence path, including
  when their client omits an idle timestamp.
- Still gated by the existing "broadcast last activity" setting (see monocles' `last_activity`):
  you see others' last seen if you share your own.
- The contact is not told about the query: the contact's server answers by itself and applies its
  own rule (Prosody: only to subscribers).
- Tatrak does not publish anything new; the server alone decides what it reveals.

# Is my server supporting it?

1. Ask the server: a disco#info on the **domain** lists `jabber:iq:last` only when the module is
   loaded (Prosody `mod_lastactivity`, ejabberd `mod_last`). Prosody's `mod_uptime` also advertises
   it for the domain itself, so this check alone is weak.
2. Ask for a **user**: from a second account that is subscribed to the contact, send
   `<iq type='get' to='contact@domain'><query xmlns='jabber:iq:last'/></iq>`. Expected: `seconds`
   with a plausible number after the contact logged out. `service-unavailable` = module missing
   for users; `forbidden` = not subscribed. `seconds="0"` for an offline contact = server does not
   record the logout (Prosody stock module only records an explicit `unavailable`).
3. In the app: with the setting on and a contact in the roster, open the offline contact's chat;
   the subtitle should appear within a second. The debug log line `no last activity from <jid>: …`
   gives the error.

The test server script `/q.py` (see `tools/test-server`) is not kept; use any XMPP client that can send
raw IQs, or the app.

# Test server

`tools/test-server/prosody.cfg.lua` enables `lastactivity`. `lastlog2` is not shipped in the
container image (Prosody 13.0.1) and was not used.

# Reciprocity (owner's decision, 2026-12-08)

Tatrak keeps Conversations' rule: with "Show last seen" off you see no one's time, neither the
XEP-0319 idle time nor the XEP-0012 answer (the query is not even sent). Other options weighed:
Telegram's approximate "recently / within a week" without sharing (its `CustomHelp` string), and
no reciprocity at all (rejected: you would see the time of those who share while hiding yours).
The online dot in the list and chat header is independent of this setting. The current chat
and profile subtitles hide the online text as well as the last-seen time with the setting off.
The open chat rereads the setting when its snapshot refreshes after returning from Settings.

Current online indicators are shown only while the local account is connected. The presence
cache remains available for XMPP stream resumption.

What the setting does and does not cover:

- It only decides whether **this client** adds `<idle since=…>` to its presence when it goes to
  the background (`XmppConnectionService.switchToBackground`, `PresenceManager.available`).
- Incoming idle times arrive and are parsed whatever the setting (`Presence.getLastUserInteraction`);
  the reciprocity is only in what the UI shows (`ChatViewModel`, `ProfileActivity`).
- It cannot stop **the user's own server** from answering XEP-0012 queries about the last logout:
  no server surveyed below has a per-user switch. The setting's summary ("Let your contacts see
  the time you were last active in the app") is therefore narrower than it may read; rewording it
  is an open question for the owner.

# What servers do (survey, 2026-12-08)

Read from source, not tested on live servers.

| Server | Module, default | Who may ask | Per-user opt-out |
|---|---|---|---|
| Prosody (trunk `50f60840ba7b`) | `mod_lastactivity`, **not** in the default `prosody.cfg.lua.dist` | subscription `from`/`both` (`is_contact_subscribed`); blocked JIDs bounced earlier by `mod_blocklist` | none; prosody-modules has none either |
| ejabberd (`a7736c6de9`) | `mod_last`, **on** in `ejabberd.yml.example` | `from`/`both`, then the privacy-list check (blocking applies) | none; only removing the module |
| MongooseIM, Tigase, Openfire | `mod_last` / `LastActivity` / `IQLastActivityHandler` | `from`/`both` or "can probe presence" | none found |

- Prosody keeps the logout time in memory only (lost on restart) and answers `seconds="0"` when it
  has none, hence the "0 is unknown" rule above. On trunk, `mod_presence` sends a synthetic
  `unavailable` when a session closes, so a dropped connection is recorded too; the 13.0.1 test
  server's behaviour noted above was observed before this survey and was not re-checked.
- ejabberd stores the time in its database and answers `seconds="0"` while any resource is
  online, `service-unavailable` when it has no entry.

# Why the standards never solved it

- XEP-0012 (2002, Final 2008) treats the last logout as part of presence: whoever may see your
  presence may see it, narrowed only by privacy lists (XEP-0016) or blocking (XEP-0191). Its only
  "MUST let the user disable" covers the reply from the client's full JID, not the server's answer
  for the bare JID.
- Client-side idle (XEP-0256, then XEP-0319) was added as a separate signal the client controls and
  described as revealing nothing new. XEP-0319 says the "last online" case "is handled by XEP-0312",
  but XEP-0312 was repurposed ("PubSub Since", Deferred), so that case has no owner.
- XEP-0016, the only tool that could hide the IQ alone, is deprecated; XEP-0191 blocks a JID
  entirely. No proposal for user control of the server's answer was found in `xsf/xeps` issues and
  pull requests; the standards@ archive search returned nothing, which is weak evidence (the
  archive search is unreliable), and the wiki and summit notes were not read.
- In practice a user can hide the logout time from a contact only by blocking them or removing
  their `from` subscription, both of which also hide presence. Conversations, Gajim and Dino do not
  send XEP-0012 queries to contacts at all; Tatrak does, under the reciprocity rule above.
