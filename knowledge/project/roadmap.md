---
type: Roadmap
title: Tatrak roadmap
description: Current implementation status, validation priorities and exploratory ideas for Tatrak.
tags: [roadmap, planning]
status: stable
generated: { by: claude, at: 2026-12-31 }
x-tatrak-previous-generated: { by: claude, at: 2026-12-25 }
sources:
  - id: plan
    resource: ~/.claude/plans/ticklish-weaving-boole.md
    title: Approved implementation plan (local file, outside the repository)
  - id: worktree
    resource: git status of the repository working tree on 2026-10-29
    title: Staged and modified files observed when this concept was written
---

# Stages

| # | Stage | Status | Scope |
|---|-------|--------|-------|
| 0 | Setup | Done | Rebrand (`am.cyberhayq.chat`, "Tatrak"), Kotlin + Compose in Gradle, Robolectric/Roborazzi screenshot tests. See [build setup](../build/build-setup.md). |
| 1 | State layer + chat list | Done | [SnapshotSource](../architecture/snapshot-source.md); Compose [chat list](../architecture/chat-list.md) (`ChatListFragment`) replaces `ConversationsOverviewFragment`. |
| 2 | Chat list extras | Done (screenshot-verified) | Telegram-style archive (`tatrak_archived_at`), swipe to archive, built-in folder tabs (All / Personal / Groups / Unread), multi-select actions, edge-to-edge status bar, two-pane chat suggestion fix (`ChatSuggestions`). |
| 3 | Chat screen | Done v1 (screenshot-verified) | Compose [chat screen](../architecture/chat-screen.md) (`ChatFragment`) with "classic view" fallback to `ConversationFragment`; verbatim extraction of the OMEMO trust check into `TrustKeysGate`. |
| 4 | Input | Done (emulator-verified) | Hold-to-record voice messages, attachment sheet, emoji panel. |
| 5 | Protocol | Replies, retractions, stickers and sticker-pack import/sharing implemented; validation remains | XEP-0461, XEP-0424 and XEP-0447 support. See [XEP support](../protocol/xep-support.md); real third-party pack import remains unchecked. |
| 6 | Polish | In progress: 6a accents, 6b wallpapers, 6c settings, 6d profile done; 6e swipe-back working on API 31 and 37, gating checks left | Profiles, settings, swipe-back navigation, themes, chat wallpapers. |
| 7 | Remaining screens and fixes | Implemented; full end-to-end validation pending | Historical scope in backlog; current checks and priorities below. |

Implementation status describes the current state of the repository (committed work plus the working tree); validation status is listed separately below. Commits are signed by the owner with a hardware key.

# Stage 2 details

- **Archive.** New `Conversation.Attributes` field `tatrak_archived_at` (epoch millis)
  with `getTatrakArchivedAt()` / `setTatrakArchivedAt()`. Unlike upstream
  `XmppConnectionService.archiveConversation`, which ends the chat and leaves MUCs,
  archived chats stay active. Per the plan, an unmuted chat with a new incoming message
  newer than `archived_at` returns to the main list, as in Telegram.[^plan]
- **Tabs.** Built-in folders only; user-defined folders are deferred.[^plan]
- **Multi-select.** Pin/unpin, mute, mark read, archive, delete (delete = upstream
  `archiveConversation` behind a confirmation). "Mark as unread" is not offered because
  the core has no such operation.[^plan]
- **Edge-to-edge.** `ConversationsActivity` calls
  `WindowCompat.setDecorFitsSystemWindows(window, false)`; Compose screens consume insets
  themselves and the legacy `ConversationFragment` pads its root by system bars, cutout and IME.

# Stage 3 details

See [chat screen](../architecture/chat-screen.md).

# Current status and priorities

Implementation is largely complete; successful builds and Roborazzi checks do not mean every flow is verified. Available API 31 and API 37 emulators support end-to-end checks, and real-device performance still needs measurement. Local encryption is implemented and committed: media at rest (phase 3; attachments, voice and camera captures, wallpapers, sticker packs and avatars are stored in the encrypted format, `4ad570736`, checked on the emulators 2026-11-13; design, review 2) and the history and UnifiedPush databases (SQLCipher with an Android Keystore-wrapped random key, `dd2a9bb5f`; see [implementation and verification details](../build/local-db-encryption.md)). This is not a released or hardware-certified claim, and the speed budgets of the media store still need the real-phone benchmark run. Offline last seen is done as an XEP-0012 query (`a11fd5e0f`, [last seen](../protocol/last-seen.md)).

Current priorities:

- 0.10.0-beta.2 follows beta.1 (2026-12-31) with a fix of the tour; the stable 0.10.0 follows once the update from 0.9.0 was tried on a phone and the audit's
  points 7 and 9 are fixed (backlog).
- App lock with a PIN and fingerprint: steps 1 to 3 of the plan are built and only debug
  builds show it; recovery, the action after wrong PINs and the guarded actions are left.
- Finish remaining UI and gesture polish, including scoped gaps in risks.
- Complete end-to-end checks on both available emulators, including XMPP flows and two-client cases.
- Measure performance on real hardware with the benchmark build.

Planned for the project goals (owner, 2026-11-23; listed as "Planned" in the README, no dates):

- Simple sign-up: a provider suggested for the user, no jargon on the way.
- "Invite a friend" where people look for it (contacts and profile); today "Invite to server" is
  only on the Profile page and only when the provider supports XEP-0401 invitations.
- Plain words on the main screens ("address" instead of "JID").
- A clear warning before a message goes out without end-to-end encryption.

Blogs are on in every build since 0.9.0-beta.7.

Tatrak can open shared XMPP blog items as text. The reader uses the chat’s
account for in-chat links and asks before opening links from other apps by default.
The Blogs screen opens from the bottom bar or Profile. The default
bar places Blogs in the third slot. Saved layouts keep their current order.
The Contacts feed loads recent text posts from visible roster
contacts and open them under the account that can read them.
Reading, publishing, editing and deleting were checked on an emulator with Prosody 13.0.1 and
ejabberd 26.9.0, and posts were exchanged with Movim v0.35.5 and monocles chat 2.3.2, on 2026-12-27 and
2026-12-28. Real keyboards, TalkBack and speed on long articles are not checked yet.
The database has account-scoped reader tables. Contacts persists recent text
pages through a service-owned cache and restores fresh copies while offline.
When a contact publishes, edits or deletes a post, the account that holds a
recent copy of that contact's page reads it again, and a reconnecting account
rereads its recent pages.
A reader can follow or unfollow an author from the post viewer, per account and
on the device only. The Blogs screen now opens on Subscriptions, which shows the
followed authors' posts, including authors outside the roster. My blog shows the
account's own posts. A reconnect also rereads followed authors without a presence
subscription.
Posts that appear after an author's first read are unread, marked with a dot or a
bold first line, and the Blogs tab and Profile show their number. A post counts
as read after its card stays visible for two seconds (the default), when the feed
is opened, or when the post is opened, as chosen in Settings → Interface. The read
state stays on the device.
New posts from followed authors can raise a notification. The global switch in
Settings → Notifications is off by default; the bell in the post viewer turns an
author on or off, per account and on the device only.
From the post viewer, readers can open all posts of one author, up to the newest
100, 20 at a time; older posts stay only in memory while the list is open. Posts
published while the account was offline count as unread.
Authors can write, edit and delete posts with formatted text, and long articles, from My blog and the post viewer, for
Everyone or for people who see their status. Drafts and unsent edits stay on the
device. Tatrak reads the blog settings before each publication, warns when the
server keeps only a few posts, and keeps an unconfirmed publication locked until it
is checked again. Posts with formatting Tatrak cannot write back are not offered for
editing.

The first Blogs release is a basic one (owner, 2026-12-27): reading and following, notifications,
text posts with formatting, and long articles. Photos in posts and the check of the editor on real
keyboards come after 0.9.0-beta.7. Video, files, blog profiles, choosing readers and sync
between devices follow in later releases. The rest of this section describes the full plan.

The **Blogs** feed opens on **Subscriptions**. Readers can switch to **Contacts**
to discover accessible posts from contacts or **My blog** to view their own posts.
All three views combine accounts by default and support filtering by account as in Chats.
Subscriptions, read status and per-author notification preferences will sync across
Tatrak devices signed in to the same XMPP account.
The first Blogs release keeps drafts and attachments on the current device until publication.
End-to-end encrypted draft sync and trusted-device transfer are deferred.
When several accounts can read the same post, one card shows their small avatars.
New post notifications will default to off, with a global setting and per-author overrides.
The Blogs tab shows the unread count even when notifications are off.
Authors with multiple accounts choose which one to publish from.
For posts with several photos, authors can choose a gallery grid (default) or a swipeable carousel.
Short posts will appear in full. Long articles will open from a preview card in a separate reader.
The editor will suggest Article above 500 visible characters. Authors can override the suggestion.
The first image will serve as the default article cover. Authors can replace or remove it.
The editor will switch between visual and Markdown modes. Authors can edit and delete
posts. Changes will carry an edited label without a revision history. Muted video autoplay
will default to Wi-Fi only, with Never and Always options. Files will appear as cards.
Blog profiles will include a cover, subscription and notification controls, Posts, Media
and Files tabs, plus pinned posts and follower counts where supported.
The first release of Blogs will show posts without comments or reactions. Future work includes checking
interoperability for comments, replies, reactions and author controls for closing comments.

Personal blogs (XEP-0277) will offer **Everyone**, **My contacts** (default),
**Selected contacts** and **By contact group (experimental)**. Authors choose individual
readers in Selected contacts. In group mode the server updates access as membership changes.
Tatrak will detect existing blogs and preserve their settings. Before the first publication
from Tatrak, authors can review and change the current audience. Release requires testing
on both Prosody and ejabberd.

Exploratory ideas, not accepted implementation commitments:

- Next encryption step: the password mode (phase 2). The PIN and fingerprint lock (in development, above) and a separate random key for backups (not built) come before it (owner, 2026-12-27).
- Standard OMEMO 2 is planned (owner, 2026-11-13: listed as "Planned" in the README); a post-quantum OMEMO profile (such as monocles' custom PQ profile) remains under assessment; no post-quantum session implementation is included. See backlog and [OMEMO 2 feasibility](../protocol/omemo2-feasibility.md).

# Compose coverage: 34/54 screens

Owner, 2026-11-13: track the move to Compose as X/Y, X screens drawn in Compose out of Y in
total; update the count whenever a screen moves. A screen is an activity, a main fragment of
`ConversationsActivity`, or a settings page that the user sees in the `conversations` /
`conversationsFree` flavours. Not counted: dialogs, the Quicksy-only and benchmark activities,
the third-party `CropImageActivity`, activities without UI (`ConversationActivity`,
`YuriLauncherActivity`), the replaced `MainSettingsFragment`, and the legacy `ConversationFragment`
kept as the chat's "classic view" fallback. An XML-only restyle (call screen, onboarding
screens) does not count as Compose.

In Compose (34): chat list, chat, settings home, Appearance, profile (`ProfileActivity`), new chat
(`StartConversationActivity`), message search, shared media (`MediaBrowserActivity`), media viewer,
accounts (`ManageAccountActivity`), share target (`ShareWithActivity`), call list, first-run
security choice (`SetupModeActivity`), group participants (`MucUsersActivity`, 2026-11-13); the ten
settings pages Attachments, Availability, Backup, Connection, Interface, Interface bubbles,
Notifications, Privacy, Security, UnifiedPush (2026-11-19, one renderer over their preference tree,
see the plan; their dialogs stay classic); block list
(`BlocklistActivity`), profile picture (`ViewProfilePictureActivity`), changing a picture
(`PublishProfilePictureActivity`, `PublishGroupChatProfilePictureActivity`) and edit history
(`EditHistoryActivity`), 2026-11-20; the contact chooser (`ChooseContactActivity`), the two
account choosers (`ChooseAccountForProfilePictureActivity`, `ShareViaAccountActivity`) and the
classic chat's reaction picker (`AddReactionActivity`), 2026-12-04; the tour before the first login
(`OnboardingActivity`), 2026-12-14, with the choice of the look and the swipes since 2026-12-30.

Classic (20):
- Onboarding, Compose redesign postponed, XML restyle done 2026-11-13: `WelcomeActivity`,
  `MagicCreateActivity`, `PickServerActivity`, `EasyOnboardingInviteActivity`,
  `EditAccountActivity`, `ImportBackupActivity`.
- Kept classic on purpose (security): `TrustKeysActivity`, `MemorizingActivity`.
- Others: `RtpSessionActivity` (XML restyled), `ContactDetailsActivity`,
  `ConferenceDetailsActivity`, `ChannelDiscoveryActivity`, `ShowLocationActivity`,
  `ShareLocationActivity`, `ScanQrCodeActivity`, `AboutActivity`, `ChangePasswordActivity`,
  `RecordingActivity`, `ShortcutActivity`, `DatabaseStorageActivity` (views built in code).

[^plan]: Approved implementation plan
