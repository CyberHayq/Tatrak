---
type: UI Screen
title: Chat screen
description: Compose chat screen ChatFragment that renders background-built message snapshots in a lazy list and falls back to the legacy ConversationFragment as a classic view.
tags: [ui, compose, chat-screen, performance, telegram-ux]
status: draft
generated: { by: claude-code/claude-opus-5-5, at: 2026-10-28T21:03:16Z }
sources:
  - id: plan
    resource: ~/.claude/plans/ticklish-weaving-boole.md
    title: Approved implementation plan (local file, outside the repository)
  - id: conversation-fragment
    resource: ../../src/main/java/eu/siacs/conversations/ui/ConversationFragment.java
    title: Legacy ConversationFragment
  - id: message-adapter
    resource: ../../src/main/java/eu/siacs/conversations/ui/adapter/MessageAdapter.java
    title: Legacy MessageAdapter
---

# Status

Stage 3 of the [roadmap](../project/roadmap.md): implemented and wired into
`ConversationsActivity`, verified by screenshot tests only (no device yet).[^plan]

- Code: `src/main/kotlin/am/cyberhayq/chat/ui/chat/` (`ChatSnapshot`, `ChatViewModel`,
  `ChatScreen`, `MessageBubble`, `MessageText`, `Composer`, `AttachPanel`, `MessageMenu`,
  `VoicePlayer`, `ChatPalette`) and the host `src/main/kotlin/eu/siacs/conversations/ui/ChatFragment.kt`.
- `ConversationsActivity.showConversation` opens `ChatFragment` by default and the classic
  `ConversationFragment` when PGP is the next encryption, when the intent carries
  `EXTRA_NICK` / `EXTRA_IS_PRIVATE_MESSAGE` / `EXTRA_POST_INIT_ACTION`, or after the user
  chose "Classic view" for that chat in this session. Both fragments implement
  `ConversationHost`, which replaces the `instanceof ConversationFragment` checks used for
  navigation, archiving, rotation and the two-pane layout.
- Opening a chat by a tap plays Telegram's push (2026-11-21, `ActionBarLayout.startLayoutAnimation`,
  `21f7d10`): the chat fades in from 48 dp to the right in 150 ms, `DecelerateInterpolator(1.5f)`, and
  the list below does not move; Back without a gesture (back button, 3-button navigation, toolbar
  arrow, the system edge gesture on release) plays the reverse. The tabs slide a full width
  instead, so a deeper screen looks different, as in Telegram. Only the swipe back still slides a
  full width (see Swipe-back). The custom animations are the `res/animator/tatrak_*` ids; the
  classic chat screen keeps their XML fade (220 ms; the list's still animator lasts as long, so
  the list stays drawn under it).
- The open animation waits for the first messages (2026-11-19), as Telegram delays its chat open. Before,
  the slide started on an empty screen and the messages were composed mid-slide, which the owner
  saw as jerks on some phones. `showConversation` sets `ChatFragment.slideAfterLoad` only when it
  sets the slide animators (not in two panes, not classic to Compose); the fragment then postpones
  its enter transition, capped at 300 ms, until `ChatActions.listReady` (the list's initial scroll
  is done) plus two frames at alpha 0. A postponed fragment still reaches `onStart`, so `bind` and
  the snapshot build run, but it stays below RESUMED: `markRead` keeps the position and `onResume`
  sends it, so an unshown chat sends no read marker. `SwipeBackLayout` at alpha 0 passes touches to
  the list below.
- The phone layout uses `FragmentContainerView` so the outgoing chat list is drawn behind the
  entering chat. A plain `FrameLayout` drew the list on top until the end of the transition,
  hiding most of the chat and making it jump into view on API 37.
- The header uses the same Telegram-style colours as the chat list.
- A private chat's avatar shows the same presence dot as the chat list and the new-chat list
  (`PresenceDot`): filled when the contact has their app open now, a solid dot at half strength when they are only
  online. Groups have no dot. The rules, and what "in the app" is based on, are on the
  [last seen page](../protocol/last-seen.md#in-the-app-online-offline).
  The UI also displays typing from XEP-0085 `composing` when the other client sends it. Do not
  label XEP-0085 `active` as "in this chat": clients may not send it and the state can be stale.
  XEP-0352 client state is sent to the user's server and is not a general signal to contacts.
  The owner first decided against an app-open indicator and reversed that on 2026-12-24; there is
  still no chat-open indicator. References: [XEP-0085](https://xmpp.org/extensions/xep-0085.html)
  and [XEP-0352](https://xmpp.org/extensions/xep-0352.html).
  The last-seen subtitle uses `Contact.lastUserInteraction` and reads the owner's `last_activity`
  setting on each snapshot, including when an open chat resumes after Settings. It can display
  an idle time reported by a present resource or a [last-activity reply](../protocol/last-seen.md)
  when the contact has no presence. Typing takes precedence over the subtitle.
- With more than one account and "All accounts" chosen (as the chat list's rows; an account
  picked in the switcher hides it, 2026-11-29) the subtitle starts with the chat's account in the muted colour
  ("Work · online"; the account alone when there is no status), so a reply does not go out from
  the wrong account (owner, 2026-11-28). The account is capped at 120 dp and ellipsized apart
  from the status, so a long account name never hides "typing…". See the chat list page's
  account switcher section.
- Outgoing checks use Conversations' existing status: one check for sent, two normal checks
  for a delivery receipt and two coloured checks for a displayed marker: dark blue on a light
  bubble, white on a dark one (owner, 2026-11-28; it was light cyan), light cyan over media, where
  every other status is already white. The chat list keeps its blue read check (owner,
  2026-11-28). Telegram (DrKLO/Telegram `ThemeColors.java` at `55356b2` and the bundled
  `*.attheme` files): in the bubble Day `0xF5FFFFFF`, Arctic `0xC7FFFFFF`, Night `0xE1C9F0FF`,
  Dark Blue `0xFF87C7FF`, Classic green `0xFF5DB050`; in the list Day `0xFF1A9CEF`, Night
  `0xFF46ADF3`, Dark Blue `0xFF64B5EF` (Tatrak's dark list value), Classic `0xFF46AA36`. Telegram
  has no delivered state: its read check has the sent check's colour (`chat_outSentCheckRead`
  falls back to `chat_outSentCheck`). The icons have accessible descriptions. Group echoes and self-chat reflections
  show as sent, not proof of delivery to another participant. Receipts and markers depend on
  the other client and its privacy settings.
- The drawer's Contacts screen (layouts without tabs only, since 2026-12-08) reuses the new-chat
  roster and search but shows contacts only.
  Tapping a contact opens the chat, as in New message and in Telegram (until 2026-11-16 it opened
  the details screen, which has no way to the chat); the details screen is in the long-press menu;
  the call button uses `RtpCallStarter` and creates a conversation if necessary, as the existing
  call flow requires.
- All feed models are stable according to the Compose compiler report; every restartable
  composable in the app's Kotlin code is skippable (build with `-PcomposeReports`).
- Robustness (review of 2026-10-30): read markers are ignored while a snapshot of the
  previous chat is still on screen after `reInit` (an unknown uuid would make
  `Conversation.markRead` mark the whole chat), are held back until the initial scroll to the
  unread divider has finished, and the last one is sent again in `onResume` because the
  activity ignores reads while paused. Extras given to `reInit` before the fragment is added
  are processed in `onStart`; picker results that arrive before the service is bound (process
  death) are kept until `onBackendConnected`; a chat that no longer exists after a restore
  closes the screen like `ConversationFragment` does.
- Deferred work is bound to the chat it started in, by conversation UUID: picker, camera,
  contact, location and wallpaper results (`resultFor`, one UUID per launcher, set by `launchFor`
  before a permission request and checked again after it; one open request per launcher, which
  keeps its chat until its result or cancellation arrives, while a new tap opens nothing and
  shows "The previous selection has not finished yet"), the
  share's "Send N files?" question (`confirmFor`), the key-trust retries (`AfterTrust.chat`; the
  text retry also keeps the text, reply and edit it confirmed and refuses if previews appeared;
  one trust request at a time through its result and its replay after a bind, a second send that
  needs the trust screen meanwhile is not sent and says so),
  the device chooser's answer, sends queued until the service binds (`pendingFor`) and composer
  previews (restored ones and results that came before the chat was bound wait in
  `ChatViewModel.held` / `heldFor`). Everything held is saved with its UUID and run or dropped in
  `bind`, the path every binding takes; a trust approval that comes before the chat is bound
  waits there too. When it completes while another chat is shown (the fragment is rebound by a
  two-pane switch, an intent), it is dropped with "Not sent: the chat changed before it was
  ready", never sent to the shown chat; a view model that switches chats drops its previews.
  Telegram does the same by construction (a `ChatActivity` per dialog with a fixed `dialog_id`).
- `ChatFragment.commitAttachments` keeps the upload size check for individual files.
  Only two or more eligible attachments trigger the additional album check. This avoids
  decoding a video frame a second time just to rule out a one-file album.
- Video previews use the first frame, or the one at one second when at least 98 % of the first (shrunk to 32 by 32) is
  darker than 19 of 255 and the later one is not (`FileBackend.firstVisibleFrame`). File thumbnails and the viewer share
  `FileBackend.getFirstVideoFrame`, which releases the retriever and closes the media
  source even on setup failure. Square previews also release their URI retriever on
  failure. A missing frame yields a black preview with a play icon or no viewer image.
  The thumbnail copies a read-only bitmap before drawing the icon.
- A video that is compressed before sending is not a message yet, neither in the conversation nor in the database.
  `XmppConnectionService.compressingVideos` holds it, and `ChatSnapshot.build` puts it among the messages by its time
  (`MessageItem.compressing`), so it survives leaving the chat and a rotation. Its `Transferable` is the
  `AttachFileToConversationRunnable`: the ring and "Compressing 40%", "waiting…" while another video is compressed, and the
  X, which stops the transcoder and deletes its file. When the file is ready `sendMessage` adds the message at the
  place of its row, above what was written meanwhile, under the same UUID, so the list does not jump. OpenPGP chats have
  no such row. If Android ends the app during the compression, the video is not sent.
- File actions follow `ConversationFragment`: "Save" (`saveInternalToExternal`) for local
  files outside shared storage, under the sender's file name when known, "Cancel transmission" in the menu, on the file bubble's
  close icon and on the X in a photo's or video's ring while a transfer is cancelable.
- Voice: `VoicePlayer` opens and prepares a file on `Dispatchers.IO`; the tap shows "playing" at once,
  and a pause, another message or a close meanwhile wins over the file that is still loading. It holds
  transient audio focus while playing (pauses on loss); the
  progress bar of the loaded clip seeks on tap or drag and exposes `setProgress` to
  accessibility services. While a clip plays or is paused midway its bubble shows
  "position / total", as the voice bar does (`voiceTime`, issue #23); left-to-right marks keep
  the position on the left in right-to-left languages (`timePair`).
- Voice input: `VoiceRecorder` reuses `RecordingActivity`'s `MediaRecorder` setup. The mic
  button records while held (250 ms threshold, a tap shows a hint), release sends, slide left
  cancels, slide up locks (Cancel / Send). Recordings under 1 s are discarded; TalkBack's click
  starts a locked recording. The file goes through `commitAttachments` (trust check included).
  Leaving the screen discards a running recording, like `RecordingActivity.onStop`.
  While the mic is held a padlock pill floats above it (`LockHint`, a `Popup`), rising with the
  finger and closing at the lock distance. The text field stays composed at zero width under the
  recording row (2026-11-16), so an open keyboard stays open: before, removing the field dropped
  the focus and the keyboard, the composer fell under the held finger, and the finger's position
  relative to the moved mic read as a slide up to the lock. Typing into the hidden field is
  ignored, since it would turn the mic into Send and end the recording.
  Both recording screens share one `VoiceStream` session. With "Headset (if connected)" selected,
  `HeadsetMic` follows Bluetooth device and media-route changes until the session ends. The
  same recorder keeps writing the voice message while Android changes the input.
- Replies (XEP-0461): sending keeps the XEP-0393 quote in the body as the XEP-0428 fallback
  and adds `<reply>` (stanza-id in channels, message id otherwise, the `ReactionManager` rule).
  Bubbles show a header with the answered message's sender and first line instead of the quote;
  the parent is looked up only in the same conversation, and tapping the header scrolls to it.
  Without a parent the header shows the quote's first line.
  "Quote" in the text selection toolbar of a selected message (`MessageText`, `ChatActions.quote`) replies with only the selected
  part: the reference is the same, the fallback holds that part. The header shows it when the answered text or caption
  really contains it (`quotedPart`, ignoring spaces and styling marks), otherwise the first line, because the fallback is the
  sender's own text. The selection ends and the keyboard opens, as in Telegram. A tap on the header highlights the whole message.
  Edits keep the quote; copy and edit
  use `Message.getBodyWithoutReplyFallback`.
  For a received OMEMO reply, `ReplyTo.coversQuote` checks that the fallback starts at zero and
  covers complete quoted lines. It scans trailing line feeds directly and requires an actual
  line feed at the range end before allowing the client to hide the quote.
  A parent that is a local photo or video (`hasReplyThumbnail`: the chat list's
  `previewIsFileDescription` and `hasThumbnail`, stickers excluded as in Telegram) adds a square
  thumbnail left of the name, in the bubble header (33 dp, 4 dp corners, Telegram's
  `ChatMessageCell` formula with our 13 sp text) and in the reply panel above the composer
  (34 dp, 2 dp corners, Telegram's `ChatReplyContainer`). Each snapshot checks the current
  parent, including for an open composer. A finished download can add its thumbnail and a
  retraction or missing parent clears it. Switching targets clears the previous bitmap while
  the new one loads. `ChatActions.loadThumbnail` requests the photo bubble's size so both views
  can share the bitmap cache keyed by message UUID.
- Delete for everyone (XEP-0424): menu entry with a confirmation for our own sent messages
  (channels need occupant-ids and a stanza-id). `ModerationManager.retract` sends the retraction
  with a fallback body and erases the local copy (a hidden row without text stays, so an archive
  replay is recognised). Replies to a deleted message lose its quote, in earlier versions too, and
  their header shows "Message deleted" (`XmppConnectionService.forgetDeleted`). Incoming
  retractions are only applied for the same author (`handleUserRetraction`), also when the fallback body was
  OMEMO-encrypted (decrypted first so the session stays in step, never shown). A retraction
  whose message is not there yet (MAM paged newest-first) waits in `PendingRetractions` (memory,
  200 entries, 24 h, same sender rules); `MessageParser` asks `ModerationManager.isRetracted`
  before storing a new message and drops it on a match (stage 7a).
- Stickers: received webp/png files of at most 512 px render without a bubble
  (`isSticker`, a shape heuristic since nothing in the stanza says "sticker"). The emoji
  panel has a Stickers tab backed by `StickerStore` (`files/Stickers`): "+" imports pictures
  from the photo picker as webp ≤ 512 px with transparency, upright by their EXIF orientation, tap sends as a plain file (an image
  attachment would be re-encoded as JPEG), long press deletes. A received sticker's menu has
  "Add to my stickers". "Share my stickers" uploads the own set and a pack JSON
  (`tatrak-stickers.json`, the Cheogram / monocles format) over HTTP upload, to HTTPS addresses only (`HttpUploadManager.WithoutTls`), and puts the link into
  the composer; tapping such a link (or a `stickers.cheogram.com/*.json` one) asks and then adds
  the pack as its own section. Paths never come from the JSON (content hashes), at most 120
  stickers of 1 MiB, HTTPS only (the pack link and every image; no redirect down to HTTP; a plain
  `http:` link stays an ordinary link), each image downloaded and re-encoded before the next. A message whose whole
  body is such a link renders as a pack card (`MessageKind.STICKER_PACK`, "View and add").
- Files without TLS: a received `http://` file is never downloaded by itself, the chat offers it and a tap asks first
  (`DownloadQuestion`, both chat views; the gate is `HttpConnectionManager.createNewDownloadConnection`, whatever stanza named the
  link). `.onion` hosts are exempt from both, Tor protects the way. A download that starts over HTTPS fails on a redirect to plain HTTP; so
  does the check whether an uploaded file can be sent again by its link, and such a link is then not used again.
- Emoji panel: the composer's emoji button swaps the keyboard for `emoji2`'s
  `EmojiPickerView`, sized to the last keyboard height; picks insert at the cursor.
- Left to the classic view: PGP sending, choosing the encryption, calls, block/report,
  invites, moderation, edit history, retry decryption, camera capture, contact cards.

# Why the legacy screen janks

- `ConversationFragment` renders messages in a `ListView` backed by
  `MessageAdapter extends ArrayAdapter<Message>`.[^message-adapter]
- Service events (up to about twice per second) rebuild the message list and call
  `notifyDataSetChanged()`, rebinding every visible row.[^conversation-fragment]
- Message text (styling, links, quotes, emoticons) is formatted in `getView` on the main
  thread.
- Images have no reserved size, so rows jump when thumbnails arrive.

# Design

## Data

- `ChatViewModel` + `ChatSnapshot.build()` on the [SnapshotSource](snapshot-source.md)
  pattern; `conversation.populateWithMessages(copy)` is the thread-safe copy.
- Immutable `MessageItem` models: key, direction, group position (first/middle/last),
  sender name/colour, `AnnotatedString` text, kind (text, emoji, image, video, audio,
  file, location, call, unsupported), media size, file/transfer state, time, delivery
  status, edited flag, reactions, trust-warning flag; plus date chips and an unread divider.
- Text formatted in the background with the existing helpers (`StylingHelper`,
  `Linkify`, `QuoteHelper`, `Emoticons`) and converted from `Spanned` to
  `AnnotatedString`; results cached in an LRU keyed by uuid and the body. Its capacity is
  resized to at least the loaded message count before each snapshot, so a full sequential
  pass does not evict the entries needed by the next pass.
- History paging via `XmppConnectionService.loadMoreMessages`: database restoration starts with
  50 messages, paging prepends up to 50 at a time, and live messages append. Local reads include
  the oldest loaded millisecond and skip UUIDs already loaded at that time. From schema 68,
  both reads explicitly select message_conversation_index on (conversationUuid, timeSent DESC).
  This avoids a full chat sort when SQLite statistics favour the parent index. Schema 67 records
  the order of new messages with matching timestamps. A live or catchup message appends.
  Loading older archive pages prepends each page while retaining the order within it.
  An album file promoted to replace a retracted first file takes a new append position.
  The database retains the largest group magnitude per conversation across restarts.
  Rows from before the upgrade keep the previous reverse rowid display order since their
  original arrival order cannot be recovered. Archive requests retain their original timestamp.
  The Compose screen does not
  trim on exit, so 150 (`PAGE_SIZE * MAX_NUM_PAGES`) is not a continuous cap. The classic fragment
  calls `trim()` on reinitialization only when the conversation is read and it has extras.
- The trust warning uses `ChatSnapshot.validInSession`, the `Message.isValidInSession` predicate
  computed for the whole list in two passes; calling it per message walked neighbours each time
  and was the dominant cost in long chats (538 -> 55 ms per build at 3,050 messages); see
  risks.

## Rendering

- `LazyColumn(reverseLayout = true)` with `key = uuid`, `contentType` per bubble kind and
  `animateItem()`; Compose compiler stability reports must show all models stable.
- Telegram-style bubbles with tails on the last message of a group (grouping copies the
  legacy merge rule and `Config.MESSAGE_MERGE_WINDOW`), time and ticks inside the bubble.
- Images in boxes sized from the file parameters before the thumbnail loads.
- Floating date, scroll-to-bottom button with unread count, open at first unread.
- A new message while the list is at the very bottom is placed there in the same frame
  (`requestScrollToItem(0)` from a `SideEffect` in `FollowNewMessages`), so `animateItem` slides the
  older ones up; anchoring by key would put it below the screen and scroll after. The composer's
  text field animates its height with the same default spring, and after Send it keeps the sent
  text's height (`newest` key, 500 ms fallback for edits) until the message is in the list, so the
  field shrinks in the same frame the list starts moving.

## Actions

- A search result opens the chat at the matching message. If the message cannot be reached within
  the history loaded for the jump, the chat stays open and shows a short notice.
- Text send follows the legacy sequence exactly: trust check →
  `new Message(conversation, body, conversation.getNextEncryption())` →
  `Message.configurePrivateMessage` → `xmppConnectionService.sendMessage`. See
  [security stays untouched](../decisions/security-untouched.md).
- Attachments through the service's existing `attach*ToConversation` methods
  (encryption stays inside the service).
- Gallery, file and camera picks wait in a preview strip above the text field until Send; each has
  a remove button. Text typed with them is sent on the same tap as a message of its own
  (`sendAfter`), with the reply's quote, dated after the files. It waits for neither their
  preparation nor their upload. The service adds a file to the chat only when it is prepared, so
  `filesAbove` then moves the files of that send, and only them, to directly above it in the order
  they were picked (`Conversation.moveAbove`, one step under the message list's lock): a delayed
  incoming message keeps its place and stays unread, and so does an own one from another device. Text changed while the
  key-trust screen was open stays in the composer. If the chat no longer uses OMEMO when that screen
  returns, and the user did not turn it off there, nothing is sent and the files go back to the strip; so they do
  after Back on that screen, unless another chat was opened meanwhile. In an edit, a group private message, PGP or scheduling the files go alone.
- The strip (`PreviewStrip` in `Composer.kt`; owner, 2026-12-28): previews of 80 dp. A pencil stands on
  photos `PhotoDrawing.canDraw` accepts, a play mark on videos; both are only signs, the whole photo
  opens the drawing. The top right 36 dp remove it: Telegram's corner in its album preview. A larger area,
  Compose's default 48 dp included, covers the middle of the photo. When the number of
  attachments grows, the strip scrolls to the last one.
- A tap on a photo in the preview strip opens it for drawing with a finger (`PhotoDrawing`,
  `PhotoDrawingScreen`; owner, 2026-12-27): five colours, undo, done. The photo is decoded upright (all
  eight EXIF orientations) with a long side of at most 1920 px; beyond 21:9 (a long screenshot, sent
  uncompressed) it keeps its size up to 12 million pixels, so text stays readable. Done writes a new encrypted file of
  the media store from the pixels only, so no EXIF; JPEG, or PNG when it is transparent. The copy is a new
  preview with its own id (the thumbnail cache goes by it) and is deleted like a camera draft
  (`cameraDrafts`): when removed, redrawn or left. Sending compresses it like any
  photo (see the next item); a transparent PNG is adopted as the message's file. Lines are
  kept as fractions of the picture, so a rotation, the screen size and the saved state (at most 20,000
  points) do not matter. A copy that gets ready while the chat is in the background waits for its
  return (`ChatViewModel.started`): the saved state still names the old photo, which must exist if
  the process ends. Not offered for GIF, animated WebP, video and pictures attached as files.
  The strip's tap area lies beside the remove button, not around it: that button's 48 dp touch
  target reached the middle of the thumbnail and took its taps.
- A camera photo or a drawn-on copy waits as an encrypted draft in the media store. The compression
  (`FileBackend.copyImageToPrivateStorage`, `unusualBounds`) reads it decrypted through
  `openDecrypted`, writes the compressed picture without EXIF as a new store file and deletes the
  draft only after that commit; a failed write keeps it, and the photo goes back to the strip of its
  chat (`backIfNotWritten`, any picked photo); when another chat is open or the chat was left, it is
  dropped and its draft deleted. With compression off, for a picture longer
  or wider than 21:9 and for one with transparency, the draft itself becomes the message's file,
  EXIF included.
- Header: call buttons for one-to-one chats (`RtpCallStarter`; it asks first unless Interface, "Ask before calling",
  `tatrak_confirm_calls`, is off) and a menu with search, mute, pin,
  wallpaper, archive, clear history, block / unblock and the classic view. Long-press menu extras
  (edit history, error text, open with, delete file, copy link / URL, Forward) copy the classic
  `populateContextMenu` rules into `ChatSnapshot.actions`. Hardware keyboard: Enter sends when
  "Enter is send" is on, Ctrl+Enter always, Shift+Enter is a new line, Ctrl+Up edits the last own
  message.
- Call buttons (owner, 2026-11-30): Appearance → "Call buttons in a chat" (`CallButtons`, preference
  `tatrak_call_buttons`): audio (default, as in Telegram), video, or both on the bar. The call left
  off the bar is the first item of the three-dot menu; an ongoing call shows only its return button.
- Tap and long press (2026-11-17, owner, Telegram model; plan):
  a tap on a text bubble (not on a link) or on the row beside any bubble opens the message menu;
  media bubbles keep their tap (`primaryAction`); a long press selects the message and the same
  finger dragging over other rows selects them (`MessageSelection.kt`: `selectionGestures` in the
  list's Initial pass, `dragSelection`, `indexAt` for the reversed list, auto-scroll 56 dp / 12 dp
  per frame, cap 100, after Telegram's `RecyclerListView` / `ChatActivity` at `21f7d10`). While
  selecting a tap toggles, a check circle and a highlight mark the rows, swipe-to-reply and
  swipe-back (`BlockSwipeBack`, re-checked on each move by `SwipeBackLayout`) are off, and
  `SelectionBar` replaces the top bar: Copy (`selectionCopyText`, Telegram's format), Forward
  (one in-app picker; `ACTION_SEND_MULTIPLE` with the files plus the texts as a quote and
  `EXTRA_AS_QUOTE`, which `ShareWithActivity` passes on and `ChatFragment.processExtras` turns into
  a quote plus composer previews; one message still goes through `ShareUtil.forward`), Delete (one dialog, then the legacy `deleteLocal` /
  `retract` per message, oldest first; the selection stays until the dialog confirms).
- The menu (opened by a tap since 2026-11-17): reactions (existing `sendReactions` and restrictions) and a menu with
  reply, copy, edit (existing correction flow), retry, save/share. Failed outgoing rows also
  expose an inline Send again button, gated by `MessageActions.canRetry` and `DeliveryStatus.FAILED`;
  cancelled, incoming and pending messages do not get it, nor do messages without retry rights.
  It calls `ChatActions.retry` with the existing UUID. The bridge rejects stale taps once the
  message leaves its failed state and retains the legacy file checks and resend flow. Known
  safe failure text (currently File too large) stays in the message metadata; raw server details
  are not added. Selection mode and the menu's bubble copy offer no inline retry action.
  JVM/Compose tests cover the rendered button, snapshot eligibility and stale retry requests;
  live server failures and attachment retries on a device remain to be checked.
  The menu (`MessageMenu`)
  draws the bubble exactly where it was in the list and hides the original (`LocalMenuMessage`,
  read in a graphics layer, so no row recomposes); the actions and reactions go around it where
  there is room, the reactions always under the actions, near the thumb (2026-12-26, owner;
  `MenuPlacement`, in this order: both below, actions above and reactions below, both above).
  Rejected: reactions right under the message with the actions below them (farther from the
  thumb). Only when no side has room does the message move, animated, scrolling inside if still
  too tall. Before 2026-10-31 a copy was centred while the original stayed visible, which looked
  like a duplicate. A tap on the message in the menu only closes it (owner, 2026-12-31), also on a photo, a link
  or a voice message: a layer over the copy takes the touches, and a long one still scrolls. Telegram's popup closes at any touch outside it.
  One vibration only: `combinedClickable` vibrates on long press by itself
  (Compose foundation 1.7+), the extra manual one is gone.
- Message info (2026-11-17, owner): the long-press menu no longer starts with info lines; its last
  entry "Message info" (`tatrak_chat_message_info`, Material "info outline" icon, Apache-2.0) is shown
  when the time received is known or the message has an encryption line, and opens
  `MessageInfoSheet` (a `ModalBottomSheet` built like `WallpaperSheet`, its message key kept in
  `ChatScreen` with `rememberSaveable` like `reactingTo`). The menu is back to 200-260 dp wide.
- Group read markers (2026-11-19, owner chose both forms): in a private, non-anonymous group
  (`MucOptions.isPrivateAndNonAnonymous`, the only rooms where `DisplayedManager` stores
  `Message.readByMarkers`) `ChatSnapshot.Builder.readMarks` repeats the walk of
  `ConversationFragment.updateStatusMessages`, newest first: a `ServiceItem` ("Anya, Boris have read
  up to this point", upstream strings, "Everyone…" / "+N others" past four names) under the message
  where a member's marker first shows, members who wrote later left out, and the walk stops when
  every member is represented. The row splits the bubble run and carries the classic row's avatar
  (`AvatarService.get` on the same status message: the reader, or the readers combined; half
  transparent, decorative). Members typing are not left out as
  in the classic screen: typing shows in the header, not as a row. `MessageItem.readBy` lists, for
  each own message, every member whose marker is on it or a later message (markers only, not later
  senders); the info sheet shows them under "Read by" (`tatrak_chat_info_read_by`).
  Since 2026-11-29 Settings > Appearance > "Read marks in
  groups" (`ReadMarks`, key `tatrak_read_marks`, read into `SnapshotParams.readMarks` at every
  build) picks the form. `AVATARS` (default): the same rows become `ReadersItem`s (contentType 104),
  right-aligned pills of up to three stacked avatars (`StackedAvatars` in `ReadersRow.kt`, a ring
  cut with `BlendMode.Clear`) and "+N", one clickable node whose content description is the text
  row's sentence; a tap opens `ReadersSheet` with that row's readers. Each reader's avatar is
  resolved at build time (`AvatarService.get(user)`, the same occupant the name comes from), never
  stored; past the three stacked ones only from the cache, so the sheet may show letters for them. `TEXT`: the
  `ServiceItem` above. `MENU`: no rows (the bubble run is not split); own read messages carry
  `MessageItem.readByAvatars` (first three readers), and the long-press menu's first line shows an
  eye, "Read by N" or the one reader's name, and those avatars; a tap opens Message info.
  `ChatViewModel.missingAvatar` asks for the full pass when one of the stacked avatars is missing.
  In every mode an own group message shows the read check once any member's marker covers it,
  resolved to a current user or not (a reader who left read it too), in the chat and the chat list
  (`ChatListSnapshot.readByAnyMember`), as Telegram and Signal do; `DisplayedManager`, which waits
  for every member, is not touched. Markers on a message hidden with "delete for me" count for the
  visible message before it (`ChatSnapshot.carriedMarkers`).
- Sent / received times (2026-11-15, owner; in the sheet since 2026-11-17): for a received message whose time received is known
  (`Message.getTimeReceived()`, column `tatrak_time_received`), the sheet shows "Sent <date, time>"
  (`getTimeSent`) and "Received <date, time>" rows. `MessageItem.receivedAt` / `sentAt` carry the raw
  epoch ms (null / 0 for own messages and unknown times), so only the open sheet formats them
  (`receiptTime`: ICU skeleton `dMMM` + seconds via `DateFormat.getBestDateTimePattern`, the
  device's 12/24-hour setting, the year only when not the current one).
- Message key (2026-11-16, owner, option A; in the sheet since 2026-11-17): under the times (or first, when there are none) the
  sheet names the encryption, `MessageItem.encryptionKey` (`KeyInfo`): the method from
  `CryptoHelper.encryptionTypeToText` ("Clear text", "OpenPGP", "OMEMO", imported PQ history) and,
  for an OMEMO message with `Message.getFingerprint()`, the key's trust ("this device" for the own
  fingerprint, else from `AxolotlService.getFingerprintTrust`: verified ✓, trusted not verified, not
  trusted, compromised, unknown key) and the fingerprint without the `05` type byte as two lines of
  four 8-digit groups in monospace (14sp, selectable). The trust lookup is done once per message in the snapshot and
  also feeds the bubble's lock (`security`). The sheet's "Show this key in the key list" button calls
  `ChatActions.openMessageKey`: `ChatFragment` repeats `ConversationFragment.onContactPictureLongClicked`
  ("Contact details" / "Account details"; in a group the sender's real JID, as
  `MucDetailsContextMenuHelper`), so `ContactDetailsActivity` or `EditAccountActivity` opens with
  the key highlighted. PGP shows only the method, not tappable: the classic code keeps no
  per-message PGP key, and the contact's current one could be taken for it. `keyTrustLabel` and
  `fingerprintLines` are top-level functions so they are unit-tested without an account connection.
  Call records get no key line. In a one-to-one chat a tap on a call record calls back at once
  (`ChatActions.call(false)`, the header button's flow, whose `RtpCallStarter` asks for
  confirmation), or returns to the ongoing call: no message menu in between, since the record has
  no other action (`MessageActions.NONE`; owner, 2026-12-19: one dialog, not two). `MessageRow`
  routes the tap to `onMenu` by the record's kind (one-to-one chat, not while selecting), and
  `ChatScreen`'s `onMenu` starts the call. The record keeps no video flag, so it calls back with
  audio, not the same way Telegram does (owner, 2026-12-18).
  `ContactDetailsActivity` lists the message's key even when it is
  inactive and inactive devices are hidden (Tatrak edit).
- Retractions (XEP-0424) of OMEMO messages need proof: the retraction must be encrypted with the
  message's key (or come from one of our own trusted devices), else the message stays and the
  bubble shows "Unverified request to delete this message" (`MessageItem.retractUnverified`, from
  `Message.retractAttempt`).
- First chat opened after a start: the snapshot waited for the emoji library's table
  (`Message.bodyIsOnlyEmojis` → `Emoticons` → `EmojiManager`, loaded on first use), measured on
  2026-10-31 at 275 ms in a debug build on the x86 emulator and 80 ms in the optimised `benchmark`
  build; the whole first build of 50 messages was 315 ms against 95 ms. `EmojiWarmup` loads it on a
  background thread when the chat list is created. Debug builds are 3–4× slower than release, so
  judge smoothness on the `benchmark` build.
- Swipe to reply sends an XEP-0393 quote for now; XEP-0461 replies come in stage 5
  ([XEP support](../protocol/xep-support.md)).
- Mentions in groups (2026-11-13, `Mentions.kt`): a long press on a sender's avatar (a tap
  until 2026-11-21) runs the group branch of the classic `onContactPictureClicked` (participation check, "has left" toast) and
  inserts the nick with a pure port of `highlightInConference` ("nick: " at the start, ", nick"
  merged into an existing "a, b: " prefix, "nick " elsewhere; checked against the legacy method on
  3,000 random cases). Typing "@" at a word start offers the participants
  (`ChatActions.mentionCandidates`, built off the main thread from `mucOptions.users` without our
  own nick, as the classic Tab completion); a pick replaces "@query" with the same text, without
  the "@" (XMPP clients highlight the bare nick). An "@" button above "scroll down" jumps to the
  oldest unread message that matches our nick pattern (`NotificationService`'s highlight pattern)
  through the search-result jump. monocles' "@" completion needs a third-party library, not used.
- Contact mark (2026-12-31): a sender on the user's contact list has a 14 dp icon after the name in public channels, and a 16 dp one in
  the participants list of every group (`ContactMark`, `isKnownContact`). Not in the chat of private groups, where nearly everyone is a contact, nor for
  the user. Without the member's real address there is no mark, so a missing mark does not prove a stranger.
- Participant menu (2026-11-21): a tap on a sender's avatar in a group opens the classic participant
  menu, built as the group branch of `onContactPictureLongClicked` (`getUserOrStub`, the message's
  fingerprint or `"pgp"`, `muc_details_context` configured by `MucDetailsContextMenuHelper` and
  dispatched to its `onContextItemSelected`): contact details, start a chat, a private message in an
  anonymous room and remove from the room for admins. The PM action (owner, 2026-11-23) stays in the
  Compose chat: `privateMsgInMuc` reopens the chat with `EXTRA_NICK` + `EXTRA_IS_PRIVATE_MESSAGE`,
  which `wantsClassic` no longer sends to the classic screen (a nick alone, the mention, still
  does); `ChatFragment.processExtras` runs `privateMessageWith` as the classic one does (drops the
  typed text, sets `Conversation.nextCounterpart`). A group private message in the Compose chat is
  text only, plus a reply (owner, 2026-11-23, after the second Codex review). The target is
  `Conversation.nextCounterpart`; `ChatFragment` changes it together with `ChatViewModel.privateTo`
  on the main thread, and the composer draws the bar from that state. Ending a PM acts on that
  shared view model also from a detached older fragment (a late voice or camera callback after a
  rotation), and Send, the draft save and every refresh resync the bar with the target when they
  disagree, dropping the composer's content for the other side instead of sending it. Entering PM
  clears any correction, also one whose message is not loaded, and a PM send never edits; the
  permission continuations of the camera and contact pickers recheck PM mode; selecting the open
  chat again in the two-pane list ends PM mode. The bar sits over the field ("Send private message" / nick, the reply
  panel's look); its X is `setNextCounterpart(null)`. In PM mode there is no attach button, attach
  panel, mic or stickers tab (a disabled Send stands where the classic button shows Cancel), the
  hint is the classic `send_unencrypted_message`, and the attach, camera, location, contact and
  recording actions refuse. Anything that is not text and still arrives (a picker or camera result,
  a sticker, a share or forward, an attachment after the key-trust screen, a voice note) is for the
  room: the private message ends as with the X, with a toast, and the item goes to the room. A text
  waiting for the key-trust screen keeps its target and is not sent if the target changed.
  Pending content belongs to its recipient: a new target drops the typed text, the reply, the
  previews and a running edit; ending a private message (the X, an edit, an outside entry, content
  for the room) drops its text and reply and puts the room's stored draft back in the field. A
  private message's text is never stored as the room's draft. The target lasts only while the chat
  stays open: a configuration change (rotation, the same `Conversation` and view model) keeps it;
  every entry from outside ends it (opening the chat again from the list, a notification, an intent,
  a share or forward, switching chats in the two-pane layout, leaving the chat, process death, and a
  handoff to the classic screen, where `ConversationsActivity.showConversation` asks the outgoing
  `ChatFragment` to end it). Reply on a private message answers it privately (a received one to its
  sender, a sent one to its recipient), offered only with that full JID; Reply on a room message in
  PM mode is a private reply. Starting an edit ends the private message. `ChatActions.senderMenu` returns its visible items as `MenuEntry`s through
  `participantMenu` (`MucUsersCompose.kt`), the participants list's own conversion; the dropdown is
  `EntryMenuBox` (`TatrakList.kt`), the one `AvatarRow` draws. The participants list
  (`ParticipantsScreen`, `MucUsersActivity`) swaps the same way: a tap opens that menu, a long press
  is the classic row click (`highlightInMuc`, a mention back in the chat). On confirmation,
  Remove membership looks up the current participant by real JID and checks whether the
  legacy menu still allows the action. TalkBack: "show actions"
  on the tap, "Mention" on the long press. Upstream Conversations and monocles keep the tap as the
  mention and the menu on the long press, on the avatar and on the participants row alike; monocles
  also opens the private chat on a tap of a private message's avatar.
- `centerOn` (jump to a message) centres on where the item actually landed; the fixed
  half-viewport step pushed a message near the oldest loaded one off screen (fixed 2026-11-13,
  affected search results too).
- Selection formatting (2026-11-13, `TextStyling.kt`): Bold, Italic, Monospace and Strikethrough
  in the text field's system selection menu (`appendTextContextMenuComponents`, on by default in
  this Compose version) wrap the selection in XEP-0393 markers, per line, whitespace kept outside.
- Keyboard and panels (2026-11-13, `KeyboardSpace.kt`): the composer's bottom space is
  `max(ime, nav + panel) - panel`, read at layout time, so the keyboard slides under the
  panel instead of adding to it, and switching back keeps the panel until the keyboard has
  settled (`imeAnimationTarget` reached). Two panels take the keyboard's place (`KeyboardPanel`):
  emoji/stickers and, since 2026-11-19 (owner), the attach menu (`AttachPanel`, 3 + 3 grid, one
  row under a keyboard shorter than 200 dp; Contact added the same day, the classic
  `ATTACHMENT_CHOICE_CONTACT` flow through the shared `ConversationFragment.contactPickIntent`) instead of the modal attach sheet and its held
  keyboard space. The clip and the emoji button switch between them; tapped again, or the field
  tapped, the keyboard comes back; Back or a pick closes the panel without the keyboard. Both take
  the last settled keyboard height (280 dp before the first keyboard).
- "More reactions" (2026-11-13, `ReactionSheet.kt`) opens a bottom sheet with the composer's
  emoji2 picker instead of the classic `AddReactionDialog`; a pick runs
  `AddReactionActivity.addReaction`'s rule (an emoji already ours re-sends the same set) and
  `sendReactions`. The room's reaction allow-list is not applied to the picker; a disallowed pick
  is refused by `sendReactions` with its toast.
- Frequently used reactions (2026-11-20, owner): a second row under the menu's six suggestions
  shows up to seven emojis the user reacts with most, without the first row's, hidden while there
  are none (`FrequentReactions.kt`). `ChatFragment.toggleReaction` (only when adding) and
  `addReaction` count the emoji in the VS16 form `toggleReaction` sends; the counts live in the
  plain-text preference `tatrak_frequent_reactions`, 32 kept, most used first and the most recent
  first among equals, never decaying.
- Reaction chips show who reacted (2026-12-04, Telegram's `ReactionsLayoutInBubble` rule): instead
  of the count, up to three 20 dp avatars (`StackedAvatars`, a letter while there is no avatar) of
  that emoji's reactors, always in a one-to-one chat and a group private message, in a group only
  while the message has at most three reactions in all (`chipShowsReactors`). `ReactionChip.reactors`
  is filled in `ChatSnapshot.reactions` from the item's `reactorRows`; whose avatar
  (`reactorAvatarOwner`: the account, the contact or the room user, null for the letter) is shared
  with the sheet's `ChatFragment.reactorAvatar`. A cached-only snapshot with a missing chip avatar
  marks the chip `avatarsPending`, so the full pass follows (`missingAvatar`). TalkBack reads the
  names. Telegram also crossfades the avatars when they change; Tatrak does not.
- Who reacted (2026-11-28, public issue #10, `Reactors.kt`, `ReactorsSheet.kt`): a long press on a
  reaction chip opens a bottom sheet with "All N" and one tab per emoji (opened on the pressed one;
  no tabs for one emoji), a row per person: avatar, full name ("You" for own reactions), emoji.
  Rows are `MessageItem.reactors`, built with every snapshot (`ChatSnapshot`: `reactorRows`, names through
  `MucOptions.getUserOrStub` in a group, the contact in a one-to-one chat; a private message in a
  group stores only room/nick, so it shows that nick and, for a received message, the message's own
  avatar when it carries an occupant id or real JID, else a letter; a member who left without a real JID also gets a letter; deduplicated by person and VS16-normalised emoji). In a group a tap
  on another member's row opens the participant menu of the avatar tap over the sheet
  (`reactorMenu`, `MucDetailsContextMenuHelper`); choosing an entry closes the sheet first; own rows and one-to-one rows are inert. The sheet
  state is `rememberSaveable(conversationUuid)` in `ChatScreen`; it reads the item's rows, so a rename
  or a swap that keeps the chips equal still shows; it closes when the message or its reactions go (after the first load). While messages
  are selected the chips have no click or long press of their own: a tap or a hold on any part of a
  row, the chip included, toggles that row as on the bubble, TalkBack and the keyboard reach the
  bubble's select, and no sheet opens. A chip that cannot toggle (reaction limit, no
  rights) has no click: a short tap goes to the bubble's usual tap, TalkBack gets only the "Who
  reacted" long-click action, and the chip detects the long press itself (`chipPress`): only on a down
  nobody consumed (a touch that stops a fling opens nothing) while no other finger is on the bubble, cancelled by a release, a move past the
  slop, a second finger on the bubble, or a parent consuming its pointer (scroll, swipe). A chip's
  press marks the bubble's gesture (`ChipPress`, one per bubble) until the last finger on the bubble
  lifts; the bubble's own long press and `childLongPress` check the mark when they fire, so neither
  selects the message.

## Profile (stage 6d)

Tapping the header opens `ProfileActivity` (`src/main/kotlin/eu/siacs/conversations/ui/`,
Compose `ui/profile/ProfileScreen.kt`); the own chat still opens `EditAccountActivity`.
State is rebuilt on a `SnapshotSource` from the service's conversation / roster / MUC /
blocklist callbacks; the header reuses `ChatSnapshot.header`. Actions copy the classic code
1:1: mute (`toggleMute`, shared with `ChatFragment`), audio / video call and return to an
ongoing call (`ConversationFragment` call checks → `CallIntegrationConnectionService.placeCall`),
search, QR / share link (`getShareableUri` of the details screens), media browser, members
(first 20, all → `MucUsersActivity`), block (`BlockContactDialog`), clear history, delete /
leave (like the chat list's delete). Above the media row a strip shows the 12 newest photos and
videos (`getAttachments`, loaded once per opening; tap opens the file with `ViewUtil.view`). Keys, contact editing and room configuration are links to
the unchanged `ContactDetailsActivity` / `ConferenceDetailsActivity`.

The media browser (`ui/media/MediaBrowserScreen.kt`) shows its Media / Files / Audio tabs in a
`HorizontalPager`, as the Calls screen: a horizontal swipe changes the tab, a tab tap scrolls the
pager. "Select all" selects the current tab's items; the selection itself spans tabs.
Started without `account` / `jid` (the chat list drawer's Media) it shows the files of all chats:
`allChatsAttachments` (`ui/media/AllChatsMedia.kt`) is `getRelativeFilePaths` without the chat
filter, plus each file's chat uuid, run on its own thread like `getAttachments`. Its `+deleted`
keeps SQLite off the deleted index, which would walk every message without the chat filter (the
cause of monocles' "slow first load of the global media gallery"). File rows end with the chat's
name; `ViewUtil.view(…, allChats = true)` makes `MediaViewerActivity` load the same list, and its
top bar names the chat after the date when it differs from the sender's name. With an account
(a file opened from the chat list search under an account filter) both lists hold that account's files.
The viewer opens the tapped file first. The service callback prepares one chat's pages
on its dedicated thread. For all chats, a lifecycle coroutine reads and prepares the
pages and chat lookup on IO. Main installs the entries before the pager state and
discards results after close. A live all-chats viewer resolves the header lookup even
for a single page. A failed read leaves the original page with a filename header.


### Camera app selection

Settings → Attachments → Camera app lists compatible installed photo capture apps and starts
with System camera selected. Android 11 and later restrict implicit capture intents to system
apps. The manifest declares visibility for the photo capture action, and the picker checks
each visible package with a package-scoped intent. Both chat screens use the selection with
the existing capture URI and grants. The system route is used if the saved package is missing
or no longer handles capture. [Android camera intent behavior](https://developer.android.com/about/versions/11/behavior-changes-11#media-capture)

### Profile time zones

The account details menu can publish or remove the account's profile time zone. Saving reads
the current vCard4 and replaces only its `TZ` field. The editor shows the profile's visibility
before publishing. A new profile uses presence-based access. Existing profiles keep their access
model, and a failed publish precondition leaves that model alone. The mandatory formatted name
on a new card is the account's XMPP address.

Both one-to-one chat screens use a valid profile time zone first for the night-time hint when
local-time sharing is enabled and the contact has a mutual presence subscription. When the
profile is missing, unreadable or has no usable time zone, the chat uses the existing Entity Time
lookup. An answer to a device-time request uses the device's system time zone. Appearance has
independent controls for the night-time hint (on by default) and the all-day clock (off by
default). When the clock can be displayed, it replaces the night-time hint and updates once
a minute above the composer. Both controls can be turned off. The new display uses the same
contact time lookup and still requires the existing Share local time setting. It is limited
to direct chats with a known contact time, and does not request it through Tor. Chat previews
make no time queries. [XEP-0292](https://xmpp.org/extensions/xep-0292.html) ·
[XEP-0202](https://xmpp.org/extensions/xep-0202.html)

## Swipe-back (stage 6e)

`ChatFragment` wraps its view in `SwipeBackLayout` (`ui/chat/SwipeBack.kt`). A rightward drag
feeds predictive back (`dispatchOnBackStarted / Progressed / Cancelled`, `onBackPressed`) to the
activity's dispatcher; finishing past a third of the width or on a fling. The slide itself is
the fragments' `onCreateAnimator`: `slideAnimator` in `ChatFragment.kt` asks
`SwipeBackLayout.isDragging(window)` and makes `dragAnimator` for a swipe. The chat slides out
and the list comes in from −25 % over 300 ms using Telegram's `DecelerateInterpolator(1.5f)`.
A tap uses `pushAnimator`.

- **The layout moves the chat and the list with the finger itself** on every API level, from the
  point where the swipe started (as Telegram's `startedTrackingX`), so the chat does not leap over
  the 0.4 cm slop. A third of the width is counted from there too. A cancelled drag slides back in
  the layout (200 ms) and only then is back cancelled.
- **API 34+**: the FragmentManager also seeks the pop animators with the back progress, so they
  can carry on when the chat closes. The layout sends `seekProgress(p) = 1 − ∛(1 − p)`, the inverse of
  their `DecelerateInterpolator(1.5f)`, rounded up to the next millisecond. The seek alone is too
  coarse to follow a finger: whole milliseconds of a 300 ms animator are steps of up to 10 px at
  1080 px, and the reversed animators of a cancelled drag stood still for 400 ms.
- **Below API 34**: back-started already pops the fragment, but nothing seeks the animators.
  On finish `dragAnimator` starts from the current `translationX`.
- Once a child has taken the finger (the message list scrolls), the gesture stays the child's until
  it lifts: `requestDisallowInterceptTouchEvent` ends the tracking, as in Telegram.

The gesture owns the pop animators for its window until completion or cancellation. The
terminal event runs after FragmentManager's queued preparation. The activity resolves an
interrupted swipe before saving state. Teardown releases the window callback and velocity
tracker and cancels pending settling work.

**System edge back.** With gesture navigation the left system back zone (`systemGestures` inset)
is left to the system: our drag does not start there, so both gestures never run at once.
Before 2026-11-06 the system's predictive back (manifest `enableOnBackInvokedCallback`) reached the
same dispatcher, and on API 34+ the FragmentManager seeked the same full slide by the system's
progress: the system arrow plus the whole chat sliding with the finger, which looked like two
gestures at once. Now `SwipeBackLayout`, while attached and `swipeEnabled`, registers a plain
`OnBackInvokedCallback` on the window at priority 1 (above the dispatcher's input at
`PRIORITY_DEFAULT`, below `PRIORITY_OVERLAY`) that only calls `dispatcher.onBackPressed()` on
release. So during the edge gesture the system shows its arrow and the chat does not move; on
release the tap close plays (the 150 ms push since 2026-11-21, the 300 ms slide before); a cancelled gesture changes nothing. Compose BackHandlers
(emoji panel, recording discard, message menu) keep priority because the release still goes
through the dispatcher. The keyboard's own back callback sits at `PRIORITY_DEFAULT`, below ours,
so before 2026-11-16 a back gesture with the keyboard up closed the chat; the callback now hides
the keyboard first when the `ime` inset is visible. This is the owner's choice (as in Forkgram classic and monocles); a
Telegram-style 56 dp peek (capping the progress passed on to the FragmentManager) was built,
worked on the emulator and was dropped for it. Below API 34 the code path is off and system back
stays the plain dispatcher back.

Areas with their own horizontal drags opt out with `Modifier.swipeBackExclusion()`; the emoji
panel and recording block it entirely with `BlockSwipeBack(active)`.

## Swipe to reply: Telegram or Signal method

`MessageRow` (`ui/chat/MessageBubble.kt`) runs its own pointer loop instead of
`detectHorizontalDragGestures`, which claimed any drag whose horizontal part passed the touch
slop (up to about 45°) and so turned slightly diagonal scrolls into replies. The rule comes from
`SwipeMethod` (`ui/chat/SwipeMethod.kt`, preference `tatrak_swipe_method` in Interface settings),
read once per chat in `ChatFragment` and passed down as `LocalSwipeMethod`:

| | Telegram | Signal (default since 2026-12-28) |
|---|---|---|
| Source | `ChatActivity.java` (`21f7d10`) | `ConversationItemSwipeCallback`, `ConversationSwipeAnimationHelper` (`515db93`) |
| Direction | left | right |
| Starts after | 0.4 cm (25 dp) | touch slop (`ItemTouchHelper`) |
| Angle | `abs(dx) / 3 > abs(dy)` (about 18°) | `abs(dx) > abs(dy)` (45°) |
| Reply on release past / bubble max | 56 / 80 dp (Telegram: 50 / 80) | 64 / 96 dp |
| Swipe-back drag | on | off (`SwipeBackLayout.dragEnabled`); only the system back gesture |

Both give the gesture up once the vertical movement passes the touch slop, where the list claims
it (it sees the events after the row in the Main pass), and both leave it to a child that consumed
it first (voice seek bar). In the Signal method the system back callback stays registered, so the
edge gesture still plays the normal pop on release. Simplified: Signal's resistance curve past the
trigger (`BubblePositionInterpolator`) is linear here, and neither method checks that the list is
not still flinging (Telegram requires `SCROLL_STATE_IDLE`). Tests: `ChatScreenshotTest`
`telegram*` / `signal*` swipe cases; the default in `SwipeMethodTest`.

The owner made Signal the default on 2026-12-28; until 0.9.0 it was Telegram. An install that never stored a
method changes with the update. Opening the Interface settings stores the value shown there, so such an install
keeps Telegram, picked or not.

## Banners and status rows (2026-11-19)

Ported from the classic screen after a parity check against `ConversationFragment` /
`MessageAdapter` (owner: "fix all"; Claude Opus 5.5 subagent from the main session's plan):

- `ChatBanner` is the classic snackbar: each case carries its text and button, chosen
  by `ChatSnapshot.banner()` in `updateSnackBar`'s order (archived chat: none; disabled /
  logged out → Enable / Log in; blocked → Unblock; add back; allow; `CONNECTING` (Tatrak);
  a group not joined → the `MucOptions.Error` text and action (`mucBanner`); pending OpenPGP →
  Decrypt; message from a stranger → Block, a menu with "block entire domain" / "block
  stranger" as `showBlockSubmenu`). `ChatFragment.bannerAction` runs the classic listener of
  each case; the PGP result goes through `ConversationsActivity.onActivityResult` as before.
  The warning for an open non-anonymous room names the room type and tells the user that
  participants will see their XMPP address. The Join button uses the existing confirmation path.
  The old generic "not connected to the group" + Classic view banner is gone. `BlockMenu`
  (`showBlockSubmenu`): the stranger's Block button and a long press on Add back / Allow open
  "Reject request" (not for a stranger, `stopPresenceUpdatesTo`), "Block entire domain" and
  "Block stranger" (address with a local part); the long-pressable button is a `Text` styled as a
  `TextButton`, which takes no long press. The Compose and classic screens use the same
  current-session subscription check as Activity for request actions.
- Group typing: the header subtitle shows `contact_is_typing` / `contacts_are_typing` from
  `MucOptions.getUsersWithChatState(5)` (Composing only); `ChatStateManager` redraws the chat when a member's chat state changes
  (Tatrak change in `xmpp/`, owner-approved 2026-11-19).
- `LoadMoreItem` ("Load more messages") above the oldest item under `showLoadMoreMessages`'s
  condition; `ChatFragment.loadHistory` is a port of `MessageAdapter.loadMoreMessages`.
- One-to-one, not typing: a `ServiceItem` under the newest message for DND
  (`contact_has_paused_their_notifications`) or the contact's night time (`its_time_for_contact`),
  same conditions as the classic screen; the time zone answer is used only if already there. As
  in `MessageAdapter`, the row has the paused-bell / clock icon (`ServiceItem.icon`) and the time
  is bold (the classic `StyleSpan` through `toAnnotatedString`).
- The order of the checks after the account and roster ones (group error, OpenPGP, stranger,
  `CONNECTING`) is `laterBanner`, so a unit test can hold it without a connection.

## Classic view fallback

A "Classic view" menu entry opens the legacy `ConversationFragment` for everything not
ported (calls, encryption selection, blocking, invites, moderation, edit history, PGP).
PGP conversations always open in the classic view. Hosting follows the
[UI bridge decision](../decisions/ui-bridge-fragments.md) via the planned
`ConversationHost` interface.

## Trust check

Both screens use `ui/util/TrustKeysGate.java`, a verbatim extraction of
`ConversationFragment.trustKeysIfNeeded`; `ChatFragment` launches the returned intent with
the Activity Result API and retries the send on `RESULT_OK`.

## Scheduled messages (issue #31)

A long press on the send button offers "Schedule message" for plain text (no reply, edit,
attachments, recording or private message; `ComposerInfo.canSchedule` plus the composer's own
conditions). The menu (`SendMenu` in `MessageMenu.kt`, 2026-12-28) is drawn inside the chat's own
window, last in `ChatScreen`'s root box, and shares the message menu's scrim (black at 0.4),
animation and entries. The text field keeps focus, so an open keyboard stays up, as in Telegram.
It sits 10 dp above the button's 48 dp touch target (Telegram: 2 dp plus its popup's 8 dp shadow
padding, `ChatActivityEnterView.java:7128` at b96d8643b), its end edge on the button's, and
follows the button when the keyboard moves it (`SendMenuState.button`). With a tall draft it may
cover part of the text. The scrim takes every touch: a tap outside or Back only closes the menu,
which also closes when scheduling stops being possible. While it or the message menu is open the
chat's swipe back is off (`BlockSwipeBack` in the shared scrim). From Android 14 Back closes this menu
before the keyboard (`SwipeBackLayout.backBeforeKeyboard`).
`SchedulePicker.kt` shows a Material3 date picker, then a time picker. The rules for
the default time, the bounds and daylight-saving changes are in `ScheduleTime`. `ChatFragment`
passes the text through the same trust check as a send (`AfterTrust.Schedule`) and hands it to
`ScheduledDispatcher`. The composer is cleared only once the row is written.

`ChatState.scheduled` holds the chat's rows from the dispatcher's memory. The context panel above
the composer counts them and opens `ScheduledSheet.kt`, which offers Send now, Change time and
Delete. Each action passes the state the user saw, and a changed row shows a toast. The
clear-history, delete-chat and leave-group dialogs get an unticked "Also delete N scheduled
messages" checkbox.

## What moves (2026-12-30)

Changes inside a chat are animated with Telegram's times. The helpers are in `ui/common/Changes.kt`; those for list rows
cost only a `remember` until something in the row really changes, so scrolling pays nothing.

| What | How |
|---|---|
| Message menu and send menu | 250 ms in, 150 ms out (`MenuHost`); while closing it takes no touches and Back |
| Reply, edit and quote panels over the input | grow and shrink with the message list (`ContextPanels`) |
| Header: subtitle line and its text, chat bar and selection bar | 320 ms, crossfade, 200 ms crossfade (`BarFade`) |
| Delivery ticks | 150 ms crossfade (`ChangeFade`) |
| Selection mode | bubbles move aside and check marks grow in 200 ms, one animation for all rows (`selectProgress`) |
| Reactions | a new chip grows in 320 ms (`popIn`), the first and last one change the bubble's height gradually |
| Emoji and attachment panels | slide in 250 ms without a keyboard, at once when they take the keyboard's place (`panelProgress`) |
| Transfer ring, play mark, thumbnails | fade (`MediaMark`, `TransferRing`, `fadesIn`); a thumbnail from memory shows at once |
| Mentions, attachment previews, voice bar | grow and shrink with their last content (`ChangeVisibility`) |
| Jump to a quoted message | scrolls until the message is in the middle of the list (`animateToCenter`) |

The media viewer (`MediaViewerScreen.kt`): `Modifier.mediaPlace` registers a thumbnail while it is on screen (`MediaPlaces`). The
picture flies out of it and back in 200 ms (`flight`), also from where a drag left it; the thumbnail is not drawn meanwhile. With
no thumbnail on screen it fades, and a dragged one leaves the way it was dragged. A zoomed photo glides on after a pan, and a pinch
below the screen's size returns in 250 ms. A drag of 15 % of the height or a flick from 1000 dp/s away from the middle closes it,
as in Signal; otherwise it springs back with the finger's speed. `ViewerMotionTest` checks these.

A bubble gives up the check mark's width at once and then only moves, so its text is not laid out again on every frame. The
status bar's icon colour is set beside the two bars, not in them: while they fade both are composed.
`ChatMotionTest` checks the half-way states.

# Frame times (emulator)

Benchmark build (`assembleConversationsFreeBenchmark`: R8, baseline profile, debug-signed,
profileable) with `PerfDemoActivity` (300 generated chats / 2000 messages), Pixel 6 AVD,
API 35, host GPU, 48 flings per screen, `dumpsys gfxinfo`:

| Screen | Mode | Janky frames | Slow UI thread | p50 / p90 / p99 |
|---|---|---|---|---|
| Chat list | no AOT | 0.92 % | 2 | 16 / 24 / 32 ms |
| Chat feed | no AOT | 0.77 % | 3 | 16 / 17 / 31 ms |
| Chat list | baseline profile | 1.09 % | 0 | 16 / 23 / 27 ms |
| Chat feed | baseline profile | 0.66 % | 1 | 16 / 21 / 28 ms |

On the device the keyboard exposed a double IME inset (window panned and `imePadding`);
fixed with `adjustResize` on `ConversationsActivity`. Emulator numbers are indicative only.

# Tests

`ChatScreenshotTest` (12 screenshots: light/dark, group, media, reply, editing, menu,
empty, PGP banner, attach sheet) and `MessageTextTest` (7 span-conversion tests). `RecompositionTest`
proves that after a message arrives (snapshot rebuilt from scratch) only the new message and
its neighbour recompose in the feed, and only the bumped chat in the list; formatting costs
~0.13 ms per message on the JVM, once per message thanks to the cache. The whole
unit-test suite (127 tests) passes; Robolectric is pinned to SDK 35 in
`src/test/resources/robolectric.properties` because `includeAndroidResources` would otherwise
select SDK 37, which fails on JDK 25.

[^plan]: Approved implementation plan
[^message-adapter]: Legacy MessageAdapter
[^conversation-fragment]: Legacy ConversationFragment
