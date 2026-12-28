---
type: Reference
title: XEP support compared with other clients and the latest XEP versions
description: Tatrak's declared XEPs next to the latest XSF versions and the DOAP files of Conversations, monocles chat, Cheogram, Gajim, Dino, Monal, Profanity and Movim, with the plan for each and the priorities for updates.
tags: [protocol, xmpp, xep, reference, doap, monocles]
status: stable
generated: { by: claude, at: 2026-12-25 }
x-tatrak-previous-generated: { by: claude, at: 2026-12-23 }
sources:
  - id: tatrak-doap
    resource: ../../tatrak.doap
    title: Tatrak DOAP (xmpp:SupportedXep entries)
  - id: xeplist
    resource: https://xmpp.org/extensions/xeplist.xml
    title: XSF list of XEPs with their last revision (fetched 2026-12-05)
  - id: client-doaps
    resource: https://xmpp.org/software/
    title: DOAP files of the eight clients, fetched from their repositories on 2026-12-05 (Conversations and monocles on Codeberg, Cheogram on sr.ht, Gajim on dev.gajim.org, Dino, Monal, Profanity and Movim on GitHub)
---

# Summary

Checked on 2026-12-05 against the XSF list and the current DOAP files of eight clients.

| Client | XEPs declared |
|--------|---------------|
| **Tatrak** | **98** since 2026-12-18 (93 after this check, 78 before it) |
| Conversations | 76 |
| monocles chat | 112 |
| Cheogram | 63 |
| Gajim | 98 |
| Dino | 78 |
| Monal | 91 |
| Profanity | 40 |
| Movim | 88 |

The 2026-12-05 check changed only the DOAP, not code:

- **34 versions raised** where the code already does what the newer version asks. The deciding
  lines were read for each one, for example XEP-0402 1.2.0 (a bookmark with `autojoin=false`
  closes the room), XEP-0490 1.1.0 and XEP-0223 1.1.1 (PEP events are accepted only from the
  account itself), XEP-0440 1.0.0 (all three channel-binding types).
- **15 XEPs declared** that the code already used without declaring them: 0059, 0060, 0066, 0077,
  0203, 0297, 0300, 0317, 0334, 0343, 0359, 0379, 0380, 0401 and 0455. 0317 and 0455 had been
  declared by Conversations and were lost when the DOAP was rewritten.
- **XEP-0215** was 1.0.0 `partial` (a service without a port was ignored); fixed and declared
  `complete` on 2026-12-05.
- **XEP-0410** raised to 1.1.0 on 2026-12-05: `remote-server-not-found` and
  `remote-server-timeout` are now "undecided" (no rejoin), as in 1.1.0.
- **XEP-0393** 1.1.1 is declared `complete` since 2026-12-07. The
  `urn:xmpp:styling:0` feature is advertised. Both chat views parse quotations and preformatted
  blocks in source order, before trimming the display body or inserting a private-message label.
  A quote removes one whitespace character after each marker. Inline spans use Unicode whitespace
  and match lazily within each plain line. `<unstyled/>` uses the existing `tatrak_unstyled` column
  for the current body and the existing edit JSON for earlier versions. Old edit records without
  a flag render styled.
- **Not declared:** XEP-0157, which Gajim, Monal, Profanity and Movim declare. Tatrak does not
  read contact addresses.

Marked ↑ in the table: Tatrak declares an older version than the latest. XEP-0384 (OMEMO) stays at
0.3.0, because encryption code is not changed (see
[security stays untouched](../decisions/security-untouched.md)).

# Priorities

1. **XEP-0424 Message Retraction 0.4.2 → 0.6.0.** Three gaps:
   - our retraction stanzas carry no id;
   - a retraction that names a correction's id is never applied;
   - the body of a retraction that is not applied is shown as text.
   All three are fixed (2026-12-05); the DOAP declares 0.6.0 `partial` (owner's choice). One deviation stays on purpose: an OMEMO message with an outer
   `<retract/>` whose encrypted content is not a retraction is shown, although the XEP says a
   message with `<retract/>` MUST NOT be displayed; otherwise anyone on the path could hide an
   encrypted message by adding an unencrypted `<retract/>`.
2. **XEP-0447 / XEP-0446 receiving.** Sending one file works. Receiving one file per unencrypted
   message works since 2026-12-05 (source, size, the sender's file name, `<desc>` as the caption); several files (up to 10) in one bubble since
   the same day. Since 2026-12-07 several picked files go out as albums of up to ten in
   unencrypted 1:1 chats with HTTP upload, in the shape of XEP-0447 example 7 (Dino): a body-less
   announce, then one message per file attached to it (XEP-0367) with its source; that shape is
   also received, in chats and rooms.
   In one-to-one legacy OMEMO chats, photo and video albums instead use separate encrypted
   file messages and XEP-0367 links from the later files to the first file. The links are
   visible to the server.
3. **XEP-0313 fetch by id.** Since 2026-12-07 a tap on a quote whose original is not loaded pages
   back through local and archived history (as a search result does), like monocles and Telegram;
   the owner chose that over a `urn:xmpp:mam:2#extended` `ids` query, which would change
   `MessageArchiveManager` in `xmpp/` and store one message in the middle of history. An `ids`
   query for rooms stays open for very old quotes.
4. **XEP-0353 0.8.0.** Checked 2026-12-07 (Codex read-only report): Tatrak already sends proceed,
   reject, ringing and its own finish to the right full JID. Missing for 0.8.0: handling a received
   `<finish>`, reconciling calls from MAM catch-up, `<reason>` in reject/retract, the `expired`
   tie-break, `<migrated>`, dropping the legacy own-bare `accept`, directed presence; about
   400-800 lines in `xmpp/`. Owner decision: keep declaring complete 0.3.0; the gaps are in the
   backlog.
Features other clients have that Tatrak does not, declared by at least three of the eight:

| XEP | Declared by | Note |
|-----|-------------|------|
| 0157 Contact Addresses | Gajim, Monal, Profanity, Movim | Server admin and abuse contacts |
| 0357 Push Notifications | Conversations, monocles, Cheogram, Monal | Needs Google services (FCM); the public build has none, UnifiedPush is used instead |
| 0070 Verifying HTTP Requests | Gajim, Monal, Movim | |
| 0071 XHTML-IM | monocles, Gajim, Movim | Deprecated by the XSF |
| 0100 Gateway Interaction | monocles, Cheogram, Movim | Adding contacts through transports |
| 0107 / 0118 User Mood / Tune | Gajim, Monal, Movim / monocles, Gajim, Movim | |
| 0221 Data Forms Media | monocles, Cheogram, Gajim | Images in command forms; already used for registration CAPTCHA |
| 0224 Attention | monocles, Cheogram, Gajim | "Buzz" a contact |
| 0272 Muji | monocles, Dino, Movim | Group calls |
| 0292 vCard4 | monocles, Gajim, Movim | |
| 0374 OpenPGP for XMPP | Gajim, Monal, Profanity | Encryption: out of scope |
| 0385 SIMS | monocles, Cheogram, Movim | Deferred by the XSF; superseded by XEP-0447 |

# Full table

Rows: every XEP that Tatrak, Conversations or monocles declares, plus any XEP declared by at
least three of the eight clients. "Latest" is the XSF status and last version; client cells are
`status version` as declared ("—": not declared). Other clients are listed by name only, to keep
the table narrow; their versions are in their DOAP files.

| XEP | Latest | Tatrak | Conversations | monocles | Other clients | Tatrak plan |
|-----|--------|--------|---------------|----------|---------------|-------------|
| [XEP-0004](https://xmpp.org/extensions/xep-0004.html) Data Forms | Final 2.13.2 | partial 2.13.2 | — | partial 2.13.2 | Cheogram, Gajim, Dino, Monal, Movim | Done: forms of ad-hoc commands (issue #8) |
| [XEP-0013](https://xmpp.org/extensions/xep-0013.html) Flexible Offline Message Retrieval | Deprecated 1.3 | partial 1.3 | — | — | not rechecked | Declared 2026-12-18 (already used: the offline store is purged after MAM catch-up) |
| [XEP-0027](https://xmpp.org/extensions/xep-0027.html) Current Jabber OpenPGP Usage | Obsolete 1.4 | complete 1.4 | complete 1.4 | complete 1.4 | Cheogram, Gajim, Dino, Monal, Profanity | Inherited |
| [XEP-0030](https://xmpp.org/extensions/xep-0030.html) Service Discovery | Final 2.5.0 | complete 2.5rc3 | complete 2.5rc3 | complete 2.5.0 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0045](https://xmpp.org/extensions/xep-0045.html) Multi-User Chat | Draft 1.35.6 | complete 1.35.6 | complete 1.32.0 | complete 1.35.5 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0047](https://xmpp.org/extensions/xep-0047.html) In-Band Bytestreams | Final 2.0.1 | complete 2.0.1 | complete 2.0.1 | complete 2.0.1 | Gajim, Dino, Monal | Inherited |
| [XEP-0048](https://xmpp.org/extensions/xep-0048.html) Bookmarks | Deprecated 1.2 | complete 1.2 | complete 1.1 | complete 1.2 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0049](https://xmpp.org/extensions/xep-0049.html) Private XML Storage | Active 1.2 | complete 1.2 | complete 1.2 | complete 1.2 | Cheogram, Gajim, Dino, Monal, Profanity | Inherited |
| [XEP-0050](https://xmpp.org/extensions/xep-0050.html) Ad-Hoc Commands | Draft 1.3.0 | partial 1.3.0 | — | complete 1.3.0 | Cheogram, Gajim, Profanity, Movim | Done: Commands button, list and form screen (issue #8) |
| [XEP-0054](https://xmpp.org/extensions/xep-0054.html) vcard-temp | Active 1.3.0 | partial 1.3.0 | partial 1.2 | partial 1.3.0 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0059](https://xmpp.org/extensions/xep-0059.html) Result Set Management | Draft 1.0 | complete 1.0 | — | partial 1.0 | Gajim, Dino, Monal, Profanity, Movim | Declared 2026-12-05 (already used) |
| [XEP-0060](https://xmpp.org/extensions/xep-0060.html) Publish-Subscribe | Draft 1.30.0 | partial 1.30.0 | — | partial 1.30.0 | Gajim, Dino, Monal, Profanity, Movim | Declared 2026-12-05 (already used) |
| [XEP-0065](https://xmpp.org/extensions/xep-0065.html) SOCKS5 Bytestreams | Draft 1.8.2 | complete 1.8.2 | complete 1.8.2 | complete 1.8.2 | Gajim, Dino, Monal | Inherited |
| [XEP-0066](https://xmpp.org/extensions/xep-0066.html) Out of Band Data | Draft 1.6 | complete 1.6 | — | partial 1.6 | Gajim, Dino, Monal | Declared 2026-12-05 (already used) |
| [XEP-0070](https://xmpp.org/extensions/xep-0070.html) Verifying HTTP Requests via XMPP | Draft 1.0.3 | — | — | — | Gajim, Monal, Movim | Not planned yet |
| [XEP-0071](https://xmpp.org/extensions/xep-0071.html) XHTML-IM | Deprecated 1.5.4 | — | — | partial 1.5.4 | Gajim, Movim | Not planned yet |
| [XEP-0077](https://xmpp.org/extensions/xep-0077.html) In-Band Registration | Final 2.4 | complete 2.4 | — | partial 2.4 | Gajim, Dino, Monal, Profanity, Movim | Declared 2026-12-05 (already used) |
| [XEP-0084](https://xmpp.org/extensions/xep-0084.html) User Avatar | Draft 1.1.5 | complete 1.1.5 | complete 1.1.3 | complete 1.1.5 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0085](https://xmpp.org/extensions/xep-0085.html) Chat State Notifications | Final 2.1 | complete 2.1 | complete 2.1 | complete 2.1 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0086](https://xmpp.org/extensions/xep-0086.html) Error Condition Mappings | Deprecated 1.0 | complete 1.0 | complete 1.0 | complete 1.0 | — | Inherited |
| [XEP-0092](https://xmpp.org/extensions/xep-0092.html) Software Version | Draft 1.1 | complete 1.1 | complete 1.1 | complete 1.1 | Cheogram, Gajim, Monal, Profanity, Movim | Inherited |
| [XEP-0100](https://xmpp.org/extensions/xep-0100.html) Gateway Interaction | Active 1.0 | — | — | partial 1.0 | Cheogram, Movim | Not planned yet |
| [XEP-0103](https://xmpp.org/extensions/xep-0103.html) URL Address Information | Deferred 0.4.1 | complete 0.4.1 | complete 0.4.1 | partial 0.4.1 | — | Not planned yet |
| [XEP-0107](https://xmpp.org/extensions/xep-0107.html) User Mood | Draft 1.2.2 | — | — | — | Gajim, Monal, Movim | Not planned yet |
| [XEP-0115](https://xmpp.org/extensions/xep-0115.html) Entity Capabilities | Draft 1.6.0 | complete 1.6.0 | complete 1.5.1 | complete 1.6.0 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0118](https://xmpp.org/extensions/xep-0118.html) User Tune | Draft 1.3.0 | — | — | complete 1.3.0 | Gajim, Movim | Not planned yet |
| [XEP-0122](https://xmpp.org/extensions/xep-0122.html) Data Forms Validation | Draft 1.0.2 | partial 1.0.2 | — | partial 1.0.2 | Cheogram | Done: keyboard by datatype, `<open/>` lists (with XEP-0050) |
| [XEP-0153](https://xmpp.org/extensions/xep-0153.html) vCard-Based Avatars | Active 1.1.1 | partial 1.1.1 | partial 1.1 | partial 1.1.1 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0157](https://xmpp.org/extensions/xep-0157.html) Contact Addresses for XMPP Services | Active 1.1.1 | — | — | — | Gajim, Monal, Profanity, Movim | Not planned yet |
| [XEP-0158](https://xmpp.org/extensions/xep-0158.html) CAPTCHA Forms | Draft 1.0.1 | partial 1.0.1 | — | — | not rechecked | Declared 2026-12-18 (already used: CAPTCHA during in-band registration) |
| [XEP-0163](https://xmpp.org/extensions/xep-0163.html) Personal Eventing Protocol | Draft 1.2.2 | complete 1.2.2 | complete 1.2.1 | complete 1.2.2 | Cheogram, Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0166](https://xmpp.org/extensions/xep-0166.html) Jingle | Draft 1.1.2 | complete 1.1.2 | complete 1.1.2 | complete 1.1.2 | Cheogram, Dino | Inherited |
| [XEP-0167](https://xmpp.org/extensions/xep-0167.html) Jingle RTP Sessions | Draft 1.2.3 | complete 1.2.3 | complete 1.2.1 | complete 1.2.3 | Cheogram, Dino, Monal, Movim | Inherited |
| [XEP-0172](https://xmpp.org/extensions/xep-0172.html) User Nickname | Draft 1.1 | complete 1.1 | complete 1.1 | complete 1.1 | Cheogram, Gajim, Monal, Movim | Inherited |
| [XEP-0176](https://xmpp.org/extensions/xep-0176.html) Jingle ICE-UDP Transport Method | Draft 1.1.1 | complete 1.1.1 | complete 1.1 | complete 1.1.1 | Cheogram, Dino, Monal, Movim | Inherited |
| [XEP-0178](https://xmpp.org/extensions/xep-0178.html) Best Practices for Use of SASL EXTERNAL with Certificates | Active 1.2 | complete 1.2 | — | — | not rechecked | Declared 2026-12-18 (already used: accounts with a client certificate; the new onboarding has no certificate option) |
| [XEP-0184](https://xmpp.org/extensions/xep-0184.html) Message Delivery Receipts | Draft 1.4.0 | complete 1.4.0 | complete 1.4.0 | complete 1.4.0 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0191](https://xmpp.org/extensions/xep-0191.html) Blocking Command | Draft 1.3 | complete 1.3 | complete 1.3 | complete 1.3 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0198](https://xmpp.org/extensions/xep-0198.html) Stream Management | Draft 1.6.3 | complete 1.6.3 | complete 1.6 | complete 1.6.3 | Cheogram, Gajim, Dino, Monal, Profanity | Inherited |
| [XEP-0199](https://xmpp.org/extensions/xep-0199.html) XMPP Ping | Final 2.0.1 | complete 2.0.1 | complete 2.0.1 | complete 2.0.1 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0202](https://xmpp.org/extensions/xep-0202.html) Entity Time | Final 2.0 | complete 2.0 | complete 2.0 | complete 2.0 | Gajim, Dino | Inherited |
| [XEP-0203](https://xmpp.org/extensions/xep-0203.html) Delayed Delivery | Final 2.0 | complete 2.0 | — | complete 2.0 | Gajim, Dino, Profanity, Movim | Declared 2026-12-05 (already used) |
| [XEP-0215](https://xmpp.org/extensions/xep-0215.html) External Service Discovery | Draft 1.0.0 | complete 1.0.0 | complete 0.7 | complete 1.0.0 | Cheogram, Dino, Monal, Movim | Inherited; a service without a port is used with the default port (2026-12-05) |
| [XEP-0221](https://xmpp.org/extensions/xep-0221.html) Data Forms Media Element | Draft 1.0 | — | — | partial 1.0 | Cheogram, Gajim | Not planned yet |
| [XEP-0223](https://xmpp.org/extensions/xep-0223.html) Persistent Storage of Private Data via PubSub | Active 1.1.1 | complete 1.1.1 | complete 1.1 | complete 1.1.1 | Cheogram, Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0224](https://xmpp.org/extensions/xep-0224.html) Attention | Draft 1.0 | — | — | partial 1.0 | Cheogram, Gajim | Not planned yet |
| [XEP-0231](https://xmpp.org/extensions/xep-0231.html) Bits of Binary | Draft 1.1 | partial 1.1 | — | partial 1.1 | Gajim, Movim | Declared 2026-12-18 (already used: the registration CAPTCHA image) |
| [XEP-0234](https://xmpp.org/extensions/xep-0234.html) Jingle File Transfer | Deferred 0.19.1 | complete 0.19.1 | complete 0.19.1 | complete 0.19.1 | Cheogram, Gajim, Dino, Monal | Inherited |
| [XEP-0237](https://xmpp.org/extensions/xep-0237.html) Roster Versioning | Obsolete 1.3 | complete 1.3 | complete 1.3 | complete 1.3 | Cheogram, Gajim, Monal | Inherited |
| [XEP-0245](https://xmpp.org/extensions/xep-0245.html) The /me Command | Active 1.0 | complete 1.0 | complete 1.0 | complete 1.0 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0249](https://xmpp.org/extensions/xep-0249.html) Direct MUC Invitations | Draft 1.2 | complete 1.2 | complete 1.2 | complete 1.2 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0260](https://xmpp.org/extensions/xep-0260.html) Jingle SOCKS5 Bytestreams Transport Method | Draft 1.0.3 | complete 1.0.3 | complete 1.0.3 | complete 1.0.3 | Cheogram, Dino, Monal | Inherited |
| [XEP-0261](https://xmpp.org/extensions/xep-0261.html) Jingle In-Band Bytestreams Transport Method | Draft 1.0 | complete 1.0 | complete 1.0 | complete 1.0 | Cheogram, Gajim, Dino, Monal | Inherited |
| [XEP-0264](https://xmpp.org/extensions/xep-0264.html) Jingle Content Thumbnails | Experimental 0.4.2 | — | — | partial 0.4.1 | — | Not planned yet |
| [XEP-0272](https://xmpp.org/extensions/xep-0272.html) Multiparty Jingle (Muji) | Experimental 0.2.0 | — | — | partial 0.2.0 | Dino, Movim | Not planned yet |
| [XEP-0277](https://xmpp.org/extensions/xep-0277.html) Microblogging over XMPP | Deferred 0.6.5 | — | — | partial 0.6.5 | Movim | Direct text item retrieval, local follows, and recent Subscriptions, Contacts and My blog posts, updated through PEP notifications, and publishing, editing and deleting own posts with formatted text (XHTML and Markdown content), from 0.9.0-beta.7. [Personal blogs roadmap](../project/roadmap.md#current-status-and-priorities) |
| [XEP-0280](https://xmpp.org/extensions/xep-0280.html) Message Carbons | Draft 1.0.1 | complete 1.0.1 | complete 0.13.1 | complete 1.0.1 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0292](https://xmpp.org/extensions/xep-0292.html) vCard4 Over XMPP | Experimental 0.12.2 | — | — | partial 0.12.0 | Gajim, Movim | Partial: fetches profiles and updates the time-zone field via PEP (issue #17) |
| [XEP-0293](https://xmpp.org/extensions/xep-0293.html) Jingle RTP Feedback Negotiation | Draft 1.0.2 | complete 1.0.2 | complete 1.0.1 | complete 1.0.2 | Cheogram, Dino, Monal, Movim | Inherited |
| [XEP-0294](https://xmpp.org/extensions/xep-0294.html) Jingle RTP Header Extensions Negotiation | Draft 1.1.2 | complete 1.1.2 | complete 1.0 | complete 1.1.2 | Cheogram, Dino, Monal, Movim | Inherited |
| [XEP-0297](https://xmpp.org/extensions/xep-0297.html) Stanza Forwarding | Draft 1.0 | complete 1.0 | — | complete 1.0 | Gajim, Dino, Movim | Declared 2026-12-05 (already used) |
| [XEP-0300](https://xmpp.org/extensions/xep-0300.html) Use of Cryptographic Hash Functions in XMPP | Draft 1.0.0 | partial 1.0.0 | — | partial 1.0.0 | Gajim, Movim | Declared 2026-12-05 (already used) |
| [XEP-0308](https://xmpp.org/extensions/xep-0308.html) Last Message Correction | Draft 1.2.1 | complete 1.2.1 | complete 1.2.0 | complete 1.2.1 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0313](https://xmpp.org/extensions/xep-0313.html) Message Archive Management | Draft 1.1.3 | complete 0.6.3 ↑ | complete 0.6.3 | complete 1.1.3 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited; a quote tap pages back to an unloaded message (2026-12-07); an `ids` query stays open (priority 3) |
| [XEP-0317](https://xmpp.org/extensions/xep-0317.html) Hats | Experimental 0.3.1 | partial 0.3.1 | partial 0.3.1 | partial 0.3.1 | Gajim, Movim | Declared again 2026-12-05 (shown in the member list) |
| [XEP-0319](https://xmpp.org/extensions/xep-0319.html) Last User Interaction in Presence | Draft 1.0.2 | complete 1.0.2 | complete 1.0.2 | complete 1.0.2 | Cheogram, Gajim, Monal, Movim | Inherited |
| [XEP-0320](https://xmpp.org/extensions/xep-0320.html) Use of DTLS-SRTP in Jingle Sessions | Draft 1.0.0 | complete 1.0.0 | complete 1.0.0 | complete 1.0.0 | Cheogram, Dino, Monal, Movim | Inherited |
| [XEP-0333](https://xmpp.org/extensions/xep-0333.html) Displayed Markers | Draft 1.0.0 | complete 1.0.0 | complete 0.3 | complete 1.0.0 | Cheogram, Gajim, Dino, Monal, Movim | Inherited; 1.0.0 verified 2026-12-05 |
| [XEP-0334](https://xmpp.org/extensions/xep-0334.html) Message Processing Hints | Draft 1.0.0 | partial 1.0.0 | — | complete 1.0.0 | Gajim, Dino, Movim | Declared 2026-12-05 (already used) |
| [XEP-0335](https://xmpp.org/extensions/xep-0335.html) JSON Containers | Deferred 0.1.1 | — | — | partial 0.1.1 | — | Not planned yet |
| [XEP-0338](https://xmpp.org/extensions/xep-0338.html) Jingle Grouping Framework | Draft 1.1.1 | complete 1.1.1 | complete 1.0.0 | complete 1.0.0 | Cheogram, Monal, Movim | Inherited |
| [XEP-0339](https://xmpp.org/extensions/xep-0339.html) Source-Specific Media Attributes in Jingle | Draft 1.0.1 | complete 1.0.1 | complete 1.0.0 | complete 1.0.1 | Cheogram, Monal, Movim | Inherited |
| [XEP-0343](https://xmpp.org/extensions/xep-0343.html) Signaling WebRTC datachannels in Jingle | Deferred 0.3.1 | partial 0.3.1 | — | partial 0.3.1 | — | Declared 2026-12-05 (already used) |
| [XEP-0352](https://xmpp.org/extensions/xep-0352.html) Client State Indication | Draft 1.0.0 | complete 1.0.0 | complete 0.3.0 | complete 1.0.0 | Cheogram, Monal | Inherited |
| [XEP-0353](https://xmpp.org/extensions/xep-0353.html) Jingle Message Initiation | Experimental 0.8.0 | complete 0.3.0 ↑ | complete 0.3.0 | complete 0.8.0 | Cheogram, Dino, Monal, Movim | Inherited; 0.8.0 gaps in the backlog (owner, 2026-12-07) |
| [XEP-0357](https://xmpp.org/extensions/xep-0357.html) Push Notifications | Deferred 0.4.1 | — | complete 0.4.0 | complete 0.4.1 | Cheogram, Monal | Inherited |
| [XEP-0359](https://xmpp.org/extensions/xep-0359.html) Unique and Stable Stanza IDs | Experimental 0.7.0 | complete 0.7.0 | — | complete 0.7.0 | Gajim, Dino, Monal, Profanity, Movim | Declared 2026-12-05 (already used) |
| [XEP-0363](https://xmpp.org/extensions/xep-0363.html) HTTP File Upload | Draft 1.2.0 | complete 1.2.0 | complete 1.0.0 | complete 1.1.0 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0364](https://xmpp.org/extensions/xep-0364.html) Current Off-the-Record Messaging Usage | Deferred 0.3.2 | — | — | partial 0.3.2 | Profanity | Not planned yet |
| [XEP-0367](https://xmpp.org/extensions/xep-0367.html) Message Attaching | Deferred 0.3 | partial 0.3 | — | — | Dino | Declared 2026-12-07: XEP-0447 album sources attached to the announce, and legacy OMEMO photo and video parts attached to the first file in one-to-one chats |
| [XEP-0368](https://xmpp.org/extensions/xep-0368.html) SRV records for XMPP over TLS | Draft 1.1.0 | complete 1.1.0 | complete 1.1.0 | complete 1.1.0 | Cheogram, Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0372](https://xmpp.org/extensions/xep-0372.html) References | Experimental 0.5.0 | — | — | partial 0.5.0 | Movim | Not planned yet |
| [XEP-0374](https://xmpp.org/extensions/xep-0374.html) OpenPGP for XMPP Instant Messaging | Deferred 0.2.0 | — | — | — | Gajim, Monal, Profanity | Not planned yet |
| [XEP-0377](https://xmpp.org/extensions/xep-0377.html) Blocking Command Reports | Proposed 0.4.1 | complete 0.4.1 | complete 0.3.1 | complete 0.4.1 | Cheogram, Gajim, Monal, Profanity | Inherited |
| [XEP-0379](https://xmpp.org/extensions/xep-0379.html) Pre-Authenticated Roster Subscription | Proposed 0.3.3 | complete 0.3.3 | — | partial 0.3.3 | Monal | Declared 2026-12-05 (already used) |
| [XEP-0380](https://xmpp.org/extensions/xep-0380.html) Explicit Message Encryption | Deferred 0.4.0 | partial 0.4.0 | — | partial 0.4.0 | Gajim, Dino, Monal, Movim | Declared 2026-12-05 (already used) |
| [XEP-0384](https://xmpp.org/extensions/xep-0384.html) OMEMO Encryption | Experimental 0.9.1 | complete 0.3.0 ↑ | complete 0.3.0 | complete 0.3.0 | Cheogram, Gajim, Dino, Monal, Profanity | Inherited; OMEMO code stays untouched ([security](../decisions/security-untouched.md)) |
| [XEP-0385](https://xmpp.org/extensions/xep-0385.html) Stateless Inline Media Sharing (SIMS) | Deferred 0.2.1 | — | — | partial 0.2.1 | Cheogram, Movim | Not planned yet |
| [XEP-0386](https://xmpp.org/extensions/xep-0386.html) Bind 2 | Draft 1.1.0 | complete 1.1.0 | complete 0.4.0 | complete 1.1.0 | Dino, Monal, Movim | Inherited |
| [XEP-0388](https://xmpp.org/extensions/xep-0388.html) Extensible SASL Profile | Draft 1.0.4 | complete 1.0.4 | complete 0.4.0 | complete 1.0.4 | Dino, Monal, Movim | Inherited |
| [XEP-0390](https://xmpp.org/extensions/xep-0390.html) Entity Capabilities 2.0 | Deferred 0.3.2 | complete 0.3.2 | complete 0.3.2 | complete 0.3.2 | Monal, Movim | Inherited |
| [XEP-0391](https://xmpp.org/extensions/xep-0391.html) Jingle Encrypted Transports | Deferred 0.1.2 | complete 0.1.2 | complete 0.1.2 | complete 0.1.2 | Cheogram, Dino | Inherited |
| [XEP-0392](https://xmpp.org/extensions/xep-0392.html) Consistent Color Generation | Draft 1.0.1 | complete 1.0.1 | complete 0.6.0 | complete 1.0.1 | Cheogram, Gajim, Dino, Monal, Profanity, Movim | Inherited |
| [XEP-0393](https://xmpp.org/extensions/xep-0393.html) Message Styling | Stable 1.1.1 | complete 1.1.1 | complete 0.1.4 | complete 1.1.1 | Cheogram, Gajim, Dino, Movim | Shared quotation and code-block parsing; per-version `<unstyled/>` |
| [XEP-0396](https://xmpp.org/extensions/xep-0396.html) Jingle Encrypted Transports - OMEMO | Deferred 0.2.0 | complete 0.2.0 | complete 0.1 | complete 0.2.0 | Cheogram, Dino, Monal | Inherited |
| [XEP-0398](https://xmpp.org/extensions/xep-0398.html) User Avatar to vCard-Based Avatars Conversion | Draft 1.0.0 | complete 1.0.0 | complete 0.2.1 | complete 1.0.0 | Cheogram, Gajim, Dino, Monal | Inherited |
| [XEP-0401](https://xmpp.org/extensions/xep-0401.html) Ad-hoc Account Invitation Generation | Experimental 0.6.0 | partial 0.6.0 | — | partial 0.6.0 | Monal | Declared 2026-12-05 (already used) |
| [XEP-0402](https://xmpp.org/extensions/xep-0402.html) PEP Native Bookmarks | Draft 1.2.0 | complete 1.2.0 | complete 1.1.3 | complete 1.2.0 | Cheogram, Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0410](https://xmpp.org/extensions/xep-0410.html) MUC Self-Ping (Schrödinger's Chat) | Draft 1.1.0 | complete 1.1.0 | complete 1.0.1 | complete 1.1.0 | Cheogram, Dino, Monal, Profanity, Movim | Inherited; remote-server-not-found and remote-server-timeout no longer trigger a rejoin (2026-12-05) |
| [XEP-0411](https://xmpp.org/extensions/xep-0411.html) Bookmarks Conversion | Deprecated 1.1.0 | complete 1.1.0 | complete 0.2.0 | complete 1.1.0 | Cheogram, Gajim | Inherited |
| [XEP-0420](https://xmpp.org/extensions/xep-0420.html) Stanza Content Encryption | Experimental 0.5.0 | — | — | partial 0.5.0 | Monal | Not planned yet |
| [XEP-0421](https://xmpp.org/extensions/xep-0421.html) Occupant identifiers for semi-anonymous MUCs | Draft 1.0.1 | complete 1.0.1 | complete 0.2.0 | complete 1.0.1 | Gajim, Dino, Monal | Inherited |
| [XEP-0422](https://xmpp.org/extensions/xep-0422.html) Message Fastening | Deferred 0.2.0 | — | — | partial 0.2.0 | Movim | Not planned yet |
| [XEP-0424](https://xmpp.org/extensions/xep-0424.html) Message Retraction | Proposed 0.6.0 | partial 0.6.0 | — | complete 0.5.0 | Gajim, Monal, Movim | The three 0.6.0 gaps fixed; `partial` because of the OMEMO deviation kept on purpose; reason and max-age not supported |
| [XEP-0425](https://xmpp.org/extensions/xep-0425.html) Moderated Message Retraction | Experimental 0.3.2 | complete 0.3.0 ↑ | complete 0.3.0 | complete 0.3.0 | Cheogram, Gajim, Monal, Movim | Inherited |
| [XEP-0428](https://xmpp.org/extensions/xep-0428.html) Fallback Indication | Experimental 0.2.1 | complete 0.2.1 | complete 0.2.1 | partial 0.2.1 | Cheogram, Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0440](https://xmpp.org/extensions/xep-0440.html) SASL Channel-Binding Type Capability | Draft 1.0.0 | complete 1.0.0 | complete 0.4.0 | complete 1.0.0 | Monal | Inherited |
| [XEP-0444](https://xmpp.org/extensions/xep-0444.html) Message Reactions | Experimental 0.2.1 | complete 0.2.1 | complete 0.2.1 | partial 0.2.1 | Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0446](https://xmpp.org/extensions/xep-0446.html) File metadata element | Experimental 0.2.0 | partial 0.2.0 | partial 0.2.0 | complete 0.2.0 | Dino | Sent: name, type, size, dimensions; read: name, size, description |
| [XEP-0447](https://xmpp.org/extensions/xep-0447.html) Stateless file sharing | Experimental 0.3.1 | partial 0.3.1 | partial 0.3.1 | partial 0.3.1 | Dino | Up to 10 files per album sent in unencrypted 1:1 chats (announce plus attached sources, as Dino); up to 10 files per unencrypted message, or per announce, received (one bubble) |
| [XEP-0454](https://xmpp.org/extensions/xep-0454.html) OMEMO Media sharing | Experimental 0.1.0 | complete 0.1.0 | complete 0.1.0 | complete 0.1.0 | Cheogram, Gajim, Dino, Monal, Profanity | Inherited |
| [XEP-0455](https://xmpp.org/extensions/xep-0455.html) Service Outage Status | Experimental 0.4.0 | complete 0.4.0 | complete 0.3.0 | — | — | Declared again 2026-12-05 (account list indicator) |
| [XEP-0461](https://xmpp.org/extensions/xep-0461.html) Message Replies | Experimental 0.2.1 | complete 0.2.1 | — | complete 0.2.1 | Gajim, Dino, Movim | **Done** (stage 5): written fresh; `replyTo` column (DB 56) with id, author and XEP-0428 fallback range; the body keeps the quote (OMEMO encrypts it as is), hidden on display; parent looked up in the same conversation only |
| [XEP-0466](https://xmpp.org/extensions/xep-0466.html) Ephemeral Messages | Experimental 0.1.0 | — | — | complete 0.1.0 | — | Not planned yet |
| [XEP-0472](https://xmpp.org/extensions/xep-0472.html) Pubsub Social Feed | Experimental 0.2.1 | — | — | partial 0.2.1 | Movim | Not planned yet |
| [XEP-0474](https://xmpp.org/extensions/xep-0474.html) SASL SCRAM Downgrade Protection | Experimental 0.5.0 | complete 0.5.0 | complete 0.4.0 | complete 0.5.0 | Monal, Movim | Inherited |
| [XEP-0484](https://xmpp.org/extensions/xep-0484.html) Fast Authentication Streamlining Tokens | Proposed 0.2.0 | complete 0.2.0 | complete 0.1.0 | complete 0.2.0 | Monal | Inherited |
| [XEP-0486](https://xmpp.org/extensions/xep-0486.html) MUC Avatars | Experimental 0.1.0 | complete 0.1.0 | complete 0.1.0 | complete 0.1.0 | Gajim, Dino, Monal | Inherited |
| [XEP-0490](https://xmpp.org/extensions/xep-0490.html) Message Displayed Synchronization | Draft 1.1.0 | complete 1.1.0 | complete 0.1.0 | complete 1.1.0 | Gajim, Dino, Monal, Movim | Inherited |
| [XEP-0491](https://xmpp.org/extensions/xep-0491.html) WebXDC | Experimental 0.1.4 | — | — | partial 0.1.3 | — | Not planned yet |
| [XEP-0493](https://xmpp.org/extensions/xep-0493.html) OAuth Client Login | Experimental 0.1.1 | complete 0.2.0 | complete 0.2.0 | — | — | Inherited |
| [XEP-0501](https://xmpp.org/extensions/xep-0501.html) Pubsub Stories | Experimental 0.2.0 | — | — | complete 0.2.0 | Movim | Not planned yet |
