---
type: UI Screen
title: Chat list
description: Compose chat list hosted by ChatListFragment that replaces ConversationsOverviewFragment in ConversationsActivity, with Telegram-style archive, folder tabs, multi-select, swipe actions and the chat preview on avatar long press.
resource: ../../src/main/kotlin/eu/siacs/conversations/ui/ChatListFragment.kt
tags: [ui, compose, chat-list, telegram-ux]
status: draft
generated: { by: claude-code/claude-opus-5-5, at: 2026-10-28T20:35:34Z }
sources:
  - id: fragment
    resource: ../../src/main/kotlin/eu/siacs/conversations/ui/ChatListFragment.kt
    title: ChatListFragment.kt
  - id: screen
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListScreen.kt
    title: ChatListScreen.kt
  - id: state
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListState.kt
    title: ChatListState.kt
  - id: test
    resource: ../../src/test/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListScreenshotTest.kt
    title: ChatListScreenshotTest.kt
  - id: conversation
    resource: ../../src/main/java/eu/siacs/conversations/entities/Conversation.java
    title: Conversation entity (tatrak_archived_at attribute)
  - id: rows
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatRows.kt
    title: ChatRows.kt
  - id: preview
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chat/ChatPreview.kt
    title: ChatPreview.kt
  - id: tabs
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/MainTabs.kt
    title: MainTabs.kt
  - id: flows
    resource: ../../src/main/java/eu/siacs/conversations/ui/ContactFlows.java
    title: ContactFlows.java (StartConversationActivity's contact flows, moved)
  - id: tabstest
    resource: ../../src/test/kotlin/am/cyberhayq/chat/ui/chatlist/MainTabsTest.kt
    title: MainTabsTest.kt
  - id: telegram
    resource: https://github.com/DrKLO/Telegram/blob/21f7d109da6ab3506c9e9577f98c6a38771ab335/TMessagesProj/src/main/java/org/telegram/ui/MainTabsActivity.java
    title: Telegram MainTabsActivity (commit 21f7d10)
  - id: filter
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/accounts/AccountFilter.kt
    title: AccountFilter.kt
  - id: switcher
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/AccountSwitcher.kt
    title: AccountSwitcher.kt
  - id: filtertest
    resource: ../../src/test/kotlin/eu/siacs/conversations/ui/AccountFilterTest.kt
    title: AccountFilterTest.kt
  - id: folders
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatFolders.kt
    title: ChatFolders.kt (ChatFolder, FolderSetup, the stored preference)
  - id: folderscreen
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatFoldersScreen.kt
    title: ChatFoldersScreen.kt and ChatFoldersActivity.kt (Settings → Chat folders, editor, picker)
  - id: folderstest
    resource: ../../src/test/kotlin/am/cyberhayq/chat/ui/chatlist/ChatFoldersTest.kt
    title: ChatFoldersTest.kt
  - id: foldersplan
    resource: ../project/chat-folders-plan.md
    title: Own chat folders, implementation plan (issue #14)
  - id: plan
    resource: ~/.claude/plans/ticklish-weaving-boole.md
    title: Approved implementation plan (local file, outside the repository)
---

# Files

| File | Role |
|------|------|
| `src/main/kotlin/eu/siacs/conversations/ui/ChatListFragment.kt` | `XmppFragment` + `ChatListActions`; hosts a `ComposeView`; forwards `refresh()` / `onBackendConnected()` to `viewModel.invalidate(service)` |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListViewModel.kt` | Owns the [SnapshotSource](snapshot-source.md) |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListState.kt` | `ChatListItem`, `AccountHeader`, `ChatListState`, `OutgoingStatus`, `ChatListSnapshot.build` |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListScreen.kt` | `ChatListScreen` scaffold: top bars (normal / search / archive / selection), folder tabs + pager, drawer, mute and delete dialogs, snackbar |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatRows.kt` | `ChatRow`, `ArchiveRow`, avatars with online/selected marks, unread badges |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/MainTabs.kt` | `MainTab`, `MainTabs`, `DockItems`, `DockLabels`: the dock's items as tabs of the list pane (see "Main tabs") |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/DockEditor.kt` | `DockEditorSheet`: the dock's item editor (see "Editable dock") |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatListDock.kt` | The docks (floating bar, Slate and Sea bar), `TabDock`, the floating top bar pieces |
| `src/main/java/eu/siacs/conversations/ui/ContactFlows.java` | `StartConversationActivity`'s contact flows, shared with the Contacts tab |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatSuggestions.kt` | First non-archived chat for the tablet second pane |
| `src/main/kotlin/am/cyberhayq/chat/ui/theme/SystemBars.kt` | `StatusBarIcons`: dark/light status bar icons per screen; the last screen out restores the classic screens' value (`Activities.setStatusAndNavigationBarColors`: dark icons in light mode), a late dispose does not overwrite a newer screen's choice |
| `src/main/kotlin/am/cyberhayq/chat/ui/chatlist/ChatTime.kt` | Row timestamp formatting |
| `src/main/kotlin/am/cyberhayq/chat/ui/theme/Theme.kt` | `TatrakTheme` |

Why the fragment lives in `eu.siacs.conversations.ui`: see the
[UI bridge decision](../decisions/ui-bridge-fragments.md).

# Snapshot model
During restore, `DatabaseBackend.getConversations(status)` collects valid rows in
a local `ArrayList` and constructs one `CopyOnWriteArrayList` when the cursor closes.
The query still orders by creation time descending. The service binds available
chats to their accounts in its existing shared list. Archive callers still receive
independent lists with snapshot iterators. No schema or data changes are needed.


`ChatListItem` (all `@Immutable`) carries: `uuid`, `title`, `isGroup`, `preview`,
`previewSender` (first name in groups, "You" for own messages), `isDraft`,
`isServicePreview` (status/call messages, italic), `isTyping`, `timestamp`, `unreadCount`,
`styledTitle` (2026-11-19: `IrregularUnicodeDetector` marks when the name is the bare address; the chat header, profile, share picker and new-chat addresses use the same `styledAddress`), `isMuted`, `ongoingCall`, `mentionsOnly` (one icon after the title, `ConversationAdapter`'s order: call, muted, mentions only), `isPinned`, `outgoingStatus` (sending / sent / delivered / read / failed),
`isOnline`, `avatar`.[^state] `ChatListState` adds `loaded`, `account` (drawer header) and
`connecting` (title shows "Connecting…" while a connection-enabled account within the selected
account filter is in a state that passes by itself, `Account.State.isTransient`: connecting, no
internet, airplane mode). The snapshot's `connections` records the actual actionable
`Account.State` across enabled accounts. The chat list filters those rows to the selected account.
Ordinary reconnecting stays in the title so that the list does not move. A row stays
through the next attempt (`connectionProblems`: connecting or offline after an error) until the
account connects, fails otherwise, or the network goes away; it is held in the previous snapshot only. `AccountConnections` renders the existing localized state
message beside the account label below the top bar in every style. A tap opens that account
through `XmppActivity.switchToAccount`; errors use the error colour, missing permissions neutral
text. Multiple statuses scroll within a bounded area. Disabled and logged-out accounts are
excluded; a healthy selected account does not inherit another account's failure.
The connection rows and search account labels have JVM/Compose coverage; device checks of live
network transitions, large-font layouts and TalkBack remain pending.

Avatars come in passes (`ChatListViewModel`): first only cached ones, with a missing avatar kept
from the previous snapshot (`keepAvatars`) so a row never flashes grey; then avatars are loaded
for the top 20 chats and published; then for the rest. `AvatarService`'s cache is bounded by
32 MiB instead of 256 entries (shared by all avatar sizes), which a long list exceeded on every
refresh. Only the folder page on screen is composed, and a row draws its swipe background only
while it is being swiped.
The chat list builds each pass on IO. On Main it checks the service binding and the
selected account immediately before publishing. A mismatch ends the old refresh and
queues one for the latest binding. Cancellation stops subsequent passes and publication.
A lock in the ViewModel would not cover account changes in preferences. Using Main
orders the final check and publication with the UI action that selects an account.

Activity looks up photos in the receiving account's roster. A cache miss for a known
requester or direct inviter triggers the second pass even if the list is warm. This
miss alone never starts a third pass. Unknown senders and room-attributed invitations
keep their initials without requesting a photo.


# UI (stage 1, implemented)

- **Menu entries** (`menuSections` in `DockPages.kt`). Since 2026-12-26 (owner) a layout with a bottom
  bar (`hasMainTabs`) has no side menu, no menu button and no swipe for one: the Profile page shows
  the entries under the account, the classic bar's Settings page above the settings. The day / night
  button is in that page's bar and the version is its last line. Entries the bar holds are left out.
  Activity opens inside the Profile page (`activityOn` in `ChatListFragment`), so Back returns there;
  Archive switches to Chats and opens the archive, and leaving it (Back, the arrow, the swipe) returns
  to Profile (`archiveFromProfile`); Back from Blogs outside the bar returns to Profile too. Telegram 13 has no side menu either.
- Telegram's style without floating bars has no bottom bar and keeps the side menu (`DrawerHost`)
  with account header and the same items: New chat (only with the new chat button
  hidden), Contacts (only in layouts without tabs, 2026-12-08), Activity, Archive, Calls, Media
  (files of all chats, 2026-12-03), Saved messages, Accounts, Scan QR
  code, Invite to server (2026-11-19; shown when `AccountPickerDialog.EasyInvite.hasAnyAccounts()`,
  opens `EasyOnboardingInviteActivity` as the classic overview menu did), Settings. The day / night toggle in the header recreates
  the activity; the open state is saved (`rememberDrawerController`), so the menu stays open. The
  drawer width is 80% of the window width, capped at 320 dp; the items scroll above the pinned
  version line when the window is too short for them (2026-12-08).[^screen]
- Activity opens from the menu entry or the pending-events row. It filters invitation, contact request
  and current account problem rows across all accounts. Back restores the chat list's saved state.
  Its tabs support horizontal swipes and use the same bar styles as Calls; a rightward swipe on the first
  tab goes back (2026-12-28, see [theming](theming.md)).
  A contact request waiting for server redelivery can be dismissed locally. Room-mediated
  invitations show the reported inviter's address and initials.
  Activity feed.
- A left-to-right drag opens the side menu, where there is one, only on the first folder. A drag that starts on the folder
  row while the row can still scroll back scrolls the row instead (2026-12-03; Telegram's
  `ActionBarLayout.findScrollingChild`): the row marks a finger held on it in the Initial pass and
  `canOpenByDrag` checks the row's `ScrollState.canScrollBackward`.
- Top bar with menu and search; search filters the list and is closed by Back. Message search
  retains previous results while a new term is pending; the no-results text appears only when
  completed search terms match the current query, including across the input debounce.
  Global message results across multiple accounts include a separate account-label line, using
  the chat list's account naming convention (bare JID for duplicate or blank names). The label
  participates in the accessible row text; message UUIDs still drive opening and menu actions.
  One-account scopes and in-chat search omit the account line.
- Search tabs (2026-12-17): while searching, the folder row is Chats / Media / Files / Audio
  (`PagerTabs`, shared with the media browser) over a pager. The file tabs use `allChatsAttachments`
  within the account filter (`SearchMedia.kt`), loaded on the way from Chats to a file tab and again when
  the screen resumes, not between the file tabs. Moving to one ends a chat selection. The text filters by file name; with no text all files show. A tap opens the file; there
  is no selection here, the media browser has it.
  Search reads announced names in batches of up to 500 absolute file paths. As before, the
  selected account scopes the file list. The newest matching message represents a forwarded
  file, while its first non-null announced name by rowid can come from an older copy.
  Missing names still use the media provider’s fallback.
  Search indexes attachments by item key during the same IO pass. Main replaces the
  lookup before publishing the items. An account switch cancels the old load and clears both.
- `LazyColumn` with `key = uuid` and a fixed `contentType`, pencil FAB for a new chat,
  empty state ("No chats yet" / "Nothing found"). Settings → Appearance → "New chat button"
  (`NewChatFab`, key `tatrak_new_chat_fab`, on by default; 2026-11-29) hides the compose button in
  every layout: the FAB, the floating bars' FAB and Slate's 48 dp FAB above its dock (and the
  list's room for either, `FabClearance`). Until 2026-12-16 Slate's button was a row of the bottom
  bar, which cut the list off above it over the whole width. With it off the
  menu gets a New chat item (`actions.newChat`, the full screen), so groups and channels stay
  reachable in every layout (the Contacts tab's `ContactsTab` model has no group rows), and the
  empty list's hint names that item and its place (`tatrak_no_chats_hint_menu`, `_profile`, `_settings`). Until 2026-12-08 the drawer's
  Contacts opened the full screen instead; the owner chose to drop that item where the dock has a
  Contacts tab, and Codex's consultation (`gpt-6.2-sol`, high) found that the full screen then
  needed its own way in.
- Tapping a row calls `OnConversationSelected.onConversationSelected(conversation)` on the
  activity, so the existing navigation and two-pane logic open the chat.[^fragment]

# Stage 2 (implemented, not yet verified on a device)

- **Telegram-style archive.** `Conversation.Attributes` field `tatrak_archived_at` with
  `getTatrakArchivedAt()` / `setTatrakArchivedAt(Long)`.[^conversation] `ChatListState` splits
  `chats` and `archived`; archived chats stay active (group chats are not left). An "Archive"
  row heads the All tab and opens the archive mode of the same screen. A non-muted archived
  chat with an incoming message newer than the archive time returns to the main list
  (Telegram behaviour); `hasReceivedSince` walks back from the newest message, so a reply sent
  before the list refreshes does not hide it. `ChatListFragment.refresh()` clears the flag on
  the main thread before invalidating, so the snapshot build only reads entities.
  Deleting a chat clears the flag first, so a chat started again later is not archived.[^fragment]
- **Horizontal swipe** does what `ChatSwipe` says (preference `tatrak_chat_swipe`, Settings →
  Interface; owner, 2026-12-27). `FOLDERS` is the default and the value for an unknown key: it changes
  the folder (the pager below) and the rows have no swipe of their own, as since 2026-11-05. Archive,
  pin, read, mute and delete belong to the row: `SwipeableRow` moves it left (right in a right-to-left
  layout) over a coloured strip with the action's icon. The numbers are Telegram's (2026-12-27,
  reference sources): the action runs past 45 % of the width or on a
  fling of 3500 px/s, with a haptic tap each time the finger crosses the 45 %. For the archive the row
  slides out in 120 ms and the rows below close up in 180 ms (`listChange`, the timing of every row
  change in the list); a row that stays in the list, as in a folder with archived chats, comes back.
  For the other actions the row returns in 200 ms. The actions are the selection bar's, with its Undo, mute
  durations and delete question. The pager and the dock's page swipe from Chats are off then, so
  folders change by a tap on their tabs. The row claims a drag to either side, otherwise a drag that
  moves nothing would end as a tap and open the chat. Search results do not swipe, and nothing moves
  while chats are selected. Archive and unarchive are also in the selection bar, with an Undo
  snackbar.[^rows]
- **Folder tabs.** "All", then the built-ins Personal / Groups / Unread and the user's own
  folders in the stored order, in a `FillingTabRow` (`ui/common/FillingTabs.kt`: tabs that fit share the leftover
  width, others scroll; `PagerTabRow` is the same for Blogs, Calls and Activity) driving a `HorizontalPager`; each
  tab shows the number of unread, unmuted chats, counted directly with the page’s `ChatFolder.matches`
  rule. Only custom folders include archived chats. The badge skips sorting. With only "All", the tab row stays hidden. The
  indicator and the active title follow the pager's position while the finger moves (Telegram's
  tabs do the same); the selected tab still changes only on the settled page.[^screen]
  When the tabs fit, each gets an equal share of the leftover width, as in Telegram's
  `FilterTabsView.onMeasure` (`additionalTabWidth`), so a few folders fill the row; when they do
  not fit, the row scrolls. A `SubcomposeLayout` measures the labels' natural widths first (that
  pass is hidden from semantics); the indicator stays under the label, without the extra width.
  Tabs are the label plus 12 dp a side (Telegram's `TAB_PADDING_WIDTH` 24), with no minimum width.
- **Multi-select.** Long press toggles selection (check mark on the avatar); the top bar
  offers pin/unpin, mute (durations from `R.array.mute_options_durations`, as in the classic
  screen) / unmute, archive/unarchive, and in the overflow menu mark read
  (`sendReadMarker`, which honours the read-receipts setting, as when opening the chat) and delete (confirmation; calls
  upstream `archiveConversation`, which leaves group chats).[^fragment]
- **Edge-to-edge.** `ConversationsActivity` no longer fits system windows; the Compose top
  bar extends under the status bar, lists pad for the navigation bar, and the classic
  `ConversationFragment` pads itself for system bars and the keyboard.
- **Media in previews (2026-11-13).** When the last message is a downloaded photo, video or
  image sticker, a 20 dp thumbnail sits inline before the preview text (`InlineTextContent`, row
  height unchanged). It comes from `FileBackend.getPreviewForUri`, the media browser's path, which
  decrypts through the media store and keeps the bitmap in the app's in-memory cache; it is made in
  the snapshot build with the avatars' three passes (cached only, top 20 rows, the rest). A voice
  message shows its length ("audio, 0:12", the preview text is upstream's). The self-chat ("Saved
  messages") has a bookmark on the accent colour; the chat header, search and share picker still
  draw it with the letter avatar. monocles shows a static file-type icon instead of a thumbnail.
- **Chat preview (2026-11-20, public issue #2).** As Telegram's `DialogsActivity.onItemLongClick`
  (`showChatPreview` only when `isPointInsideAvatar`): a long press on a row's avatar opens the
  chat in a card (92 % × 75 % of the safe area, over the dimmed list); a long press elsewhere on
  the row still selects it. While chats are selected the avatar has no gesture of its own (its long
  press toggles the row) and the row no preview action. Otherwise the avatar has a
  nested `combinedClickable` sharing the row's `MutableInteractionSource` (the row still ripples)
  and `clearAndSetSemantics {}`; TalkBack gets a "Preview chat" custom action on the row.[^rows]
  `ChatListFragment.previewChat` binds a second `ChatViewModel` (key `"preview"`) and draws the
  card in the list's own `ComposeView`, in the same window as the chat that replaces it:
  Telegram's `0x2e` dim (about 18 %), the card centred in the safe area, appearing in 190 ms (scale
  0.7→1, overshoot 1.02) and closing in 150 ms (scale →0.9, `EASE_OUT_QUINT`), as `ActionBarLayout`;
  Back or an outside tap closes it (twice is one close). While it shows, the list under it is out
  of TalkBack's and the keyboard's reach (`PreviewCovered`): the card takes the focus (the search
  field stops taking text) and gives it back when it closes in place; Enter or the D-pad's centre
  opens it, and nothing inside it takes focus. TalkBack gets the card's "Open chat" and "Close
  preview" (dismiss) actions and reads each message as one node built from what the row draws
  (`previewSpeech`: trust warning, sender, quoted reply, the text or the attachment's kind and
  name, a sticker pack's host instead of its link, caption, edited, time or status text, delivery,
  reactions); the bubbles, links and reactions announce no actions there, and the preview has no
  "Load more" row. Inside,
  `ChatScreen(preview = true)`: no composer, no header buttons, no message menu or selection,
  classic layout (`LocalFloatingBars provides false`). Its actions are `NoChatActions` with only
  the thumbnails wired (`loadMessageThumbnail`, shared with `ChatFragment`), and `MessageList`
  skips `markRead` in preview mode, so the preview sends no read marker and leaves the unread
  badge; `setOpenConversation` / `messagesLoaded` are never called. Its snapshots
  (`SnapshotParams.preview`) ask nothing of the contact: no XEP-0202 entity time, no XEP-0012 last
  activity. A tap on the card (a single finger lifted within the touch slop before the long-press
  timeout, not cancelled, seen at `PointerEventPass.Initial` and consumed; a drag is left to the
  list) or TalkBack's "Open chat" **expands** it as Telegram's `expandPreviewFragment`: the card
  takes the whole window at once and pulses (scale 1→1.05→1, 200 ms, ease-both, haptic
  `KEYBOARD_TAP`), showing the full chat (header buttons, the user's bar style, the draft in the
  composer) but inert (every touch eaten, `markRead` still a no-op, Back ignored). When the pulse
  ends, `openFromPreview` sets a `PreviewHandOff` (uuid and the card list's `ScrollAnchor`) and
  calls `openChat` as a row tap does; `ChatFragment.reInit` takes it, so the chat opens at the
  card's place (`InitialScroll`'s `startAt`; a read chat keeps its loaded pages for this entry
  instead of being trimmed, so an older anchor is still there) with a zero-length enter
  (`chatAnimator`; the back-stack entry keeps its pop animations), waits for `listReady` as usual
  and then replaces the list view, card included, in one step; the next ordinary open of that chat
  trims it as upstream does. `PreviewHandOffs` (the list's
  side) runs no pending transactions itself (that would start the chat's postponed enter before
  its messages): the tap begins a request (`PreviewHandOff`), and its back-stack listener ends it
  and removes the card when any other fragment takes the container (a notification's chat during
  the pulse, even one Back has left again) or when the list is back after the card's chat (Back
  before or right after the swap, where the FragmentManager may bring the same list view back
  without `onDestroyView`). At the pulse end the open is posted after the work already committed,
  runs only if the request stands, and the chat fragment made for it records itself as the taker;
  `ConversationsActivity.openConversation` gives way (`ChatFragment.previewOpenCancelled`) when the
  pending transactions it runs first were a newer navigation that ended the request (a
  notification committed behind the posted open); if nothing took the container once the open's
  own transaction has run, the card goes. Read
  markers and `setOpenConversation` come from the real chat, as after a row tap. In two panes (`ConversationsActivity.isTabletView`) there is no preview:
  `ChatListScreen(canPreview = false)` leaves the avatar without a gesture of its own, so its long
  press selects the row (Telegram: `DialogsActivity.onItemLongClick` previews only on phones).
  Not done: Telegram's menu under the preview (mark read, mute, pin, delete) and the blur behind
  it.[^preview]
- **Colours** follow Telegram's default day theme (white header, `#229AF0` unread badges,
  `#46AA36` checks); night values are approximate.

# Own chat folders (issue #14, 2026-11-29, not yet verified on a device)

The owner's decisions and what was taken from Telegram are in the plan.[^foldersplan]

- **Model.** `ChatFolder` is a tab: "all", a built-in id (`personal`, `groups`, `unread`) or an own
  folder (random UUID id, a name of at most 12 characters as the user sees them, duplicates
  allowed, conversation uuids picked by hand). `FolderSetup` holds the order of the tabs after
  "All", the hidden built-ins and the own folders, and is kept as one JSON value in the default
  preferences under `tatrak_chat_folders` (`{"order":[],"hidden":[],"folders":[{"id","name","chats"}]}`).
  Key absent means the built-in tabs as before. Unknown fields are ignored on read, so later
  builds can add folder rules; unknown ids are dropped and a built-in that is neither placed nor
  hidden goes last. Not in Tatrak's own backup (the database export); Android's cloud backup and
  device transfer carry every preference, this one too.[^folders]
- **Chats.** A built-in filters the open chats; an own folder also shows its archived chats
  (Telegram's `alwaysShow`), in the list's order. Uuids of chats that are gone are ignored on read
  and dropped on every save (`ChatFolders.write` prunes against every account's conversations, and
  skips pruning while the service has none loaded). Every write applies its change to the stored
  setup, not to the one a screen drew, so two quick actions both land. Deleting a chat (list
  multi-select, profile), closing it with "Clear history" and leaving a group from the chat's
  banner remove it from every folder (`ChatFolders.removeChats`).[^folders]
- **Selection.** The pager is keyed by folder id and the selected tab is kept by id
  (`rememberSaveable`). When the tabs change, `FolderSetup.selectAfter` keeps the selected tab, or
  takes the nearest earlier tab that is still there, else "All". The tab follows the page the
  pager comes to rest on (`settledPage`), and only once the pager's pages match the current tabs,
  so a page moved by the tabs changing is not taken as a choice. The pager's `key` and page
  content read the tabs through `rememberUpdatedState` in the screen's own composition, like its
  page count: the `Scaffold` content is a subcomposition applied later, and a key reading its own
  captured list ran past the old tabs when a folder was added (crash in 0.6.0-beta.5). The drawer swipe still works on the first tab
  only.[^screen]
- **Tab menu.** A long press on a tab other than "All" opens Edit (own) or Hide (built-in),
  Reorder (opens the folder settings) and Delete (own, confirmation saying the chats stay). A long
  press on "All" opens the folder settings. An empty own folder shows "No chats in this folder"
  with "Add chats", which opens its editor.[^screen]
- **Add to folder.** The multi-select overflow menu lists the own folders with a check mark when
  the folder holds every selected chat; a tap adds the selection, or removes it when checked, and
  the menu stays open. "Create folder" opens the editor with the selection picked.[^screen]
- **Settings → Chat folders** (`ChatFoldersActivity`, an `XmppActivity` hosting
  `ChatFoldersScreen`, not exported): "All" fixed on top, the tabs in order (long press and drag;
  the gesture sits on the column, the row follows the finger by `graphicsLayer`, a row is exactly
  `FolderRowHeight` with its divider, a finger near the top or bottom scrolls the list, the order
  is saved when the finger lifts and dropped when the drag is cancelled), a hide button on the built-ins, "Create folder", and a
  "Recommended" section with the hidden built-ins and Add. The editor: name (12 characters, a
  counter), the picked chats with Remove ("In the archive" under archived ones), "Add chats" (a
  picker of every chat with check marks and search, refreshed when the screen starts; it does not
  listen for conversation updates, which would silence incoming messages), Save in the top bar (disabled without a
  name, without a chat, or for an existing folder without a change), Back with changes asks to
  save or discard, Delete folder for an existing one. The editor is always an
  activity of its own, over the list or the chat list (`ChatFoldersActivity.launch(context, folder,
  chats)`), so Back and the swipe back close it (2026-12-17).[^folderscreen]
- **Tests.** `ChatFoldersTest` (parse, defaults, order, hide and restore, delete selecting the
  previous tab, pruning, chat delete, name length); `ChatListScreenshotTest` `chat_folders_*`
  screenshots light and dark (tabs, tab menu, empty folder, Add to folder, settings, editor,
  picker) and behaviour tests for deleting the open folder and the Save button.[^folderstest]

# Main tabs (2026-11-21, not yet verified on a device)

Chats, Contacts, Calls and Profile are one level, as in Telegram's `MainTabsActivity`:[^telegram]
tabs of the list pane of `ConversationsActivity` (also in two panes, where the chat stays in the
second pane). Only the dock styles have tabs (floating bars in any style; Slate and Sea's classic
bar), both with the user's list of items (below, by default Chats, Contacts, Calls, Profile; a build with the blogs has Blogs in place of Calls, which
the classic bar shows as Settings); Telegram's style
without floating bars has no dock and stays on Chats.[^tabs] Sizes in the floating style follow Telegram 13
(`21f7d10`): the folder tab pill is 36 dp (`DialogsActivity.FILTER_TABS_HEIGHT`) with 14 sp titles
and, since 2026-12-31 (owner), Telegram's count: 17.33 dp high, 11 sp digits, 5 dp after a title without letter
spacing, so the four built-in folders with counts fit a 380 dp screen,
the tab bar 56 dp (`MAIN_TABS_HEIGHT`: a 48 dp tab, its 12 sp label from 28 dp down as in
`GlassTabView`), the header pieces 46 dp (`ActionBar`'s glass buttons); Slate and Sea keep their
own.

- **Switch.** A tap on another tab slides the old and the new page side by side a full width,
  the new one from the side its tab lies on, 320 ms `EaseOutQuint` (Telegram's
  `ViewPagerActivity.getManualScrollDuration`). Since 2026-12-08 a sideways swipe on a page
  switches too (owner), as Telegram's `ViewPagerFixed`: `MainTabs` claims a mostly horizontal
  drag past the touch slop (`claimHorizontalDrag`, the drawer's), the next page follows the
  finger, and a fling or a third of the width switches (`drawerOpensOnRelease`, Telegram's
  `width / 3`), else it springs back. Since 2026-12-19 every dock item but Saved messages is a
  page (`PAGES`); the swipe passes over Saved, and `nextPage` picks the page a swipe brings in.
  A page decides whether a swipe may leave it (`SwipeGate`, Telegram's
  `canParentTabsSlide`): Chats only forward and only from the last folder, with no search,
  archive, selection or open menu (back stays the menu's and the folders'); Calls only from its
  first or last tab and not while its tab strip can scroll under the finger; Blogs the same with its
  sections (since 2026-12-28), where a section shown only by a swipe loads nothing and marks nothing
  read until the swipe settles on it; Contacts unless
  searching; Media while no file is selected (its first Back clears the selection). A tap on the dock during a swipe, or during the slide after it, continues from where
  the pages are: a tap on one of the two sliding turns them round if needed, a third tab waits until
  the slide under way ends. When the tab being swiped in leaves the bar, the pages spring back. Back
  on Chats aborts an active swipe and keeps Chats open.
  A cancelled touch springs back, and
  until the swipe settles its target is only drawn (CREATED, no semantics), so Back and TalkBack
  stay with the selected tab. Nothing else claims the drag first: with a row action
  chosen (`ChatSwipe`) Chats gives up its forward swipe, and edge swipes are the system's back gesture. During the switch the
  pages' own tab bars hide and `MainTabs` draws one dock over both, in place, blurring both
  pages (`backdropSource` on the pages' box), so only the selection moves. What else the dock
  carries on Chats (the floating search button, Slate's compose button, the
  floating compose button) belongs to the Chats page and slides with it. Since 2026-12-08 the
  floating search button sits above the bar, under the compose button (owner), so the pill fills
  the row on every tab; "Search at the top" in Appearance moves it to the top bar.[^tabs]
- **State.** The tab lives in `ChatListFragment` and is saved in its instance state. The host
  reuses the restored list fragment in both pane layouts. A page once shown stays composed, as
  Telegram keeps a visited tab's fragment (`ViewPagerActivity.fragmentsArr`): a return costs no
  first composition (before, a switch composed the new page and its rows on its first frame,
  24-34 ms per switch on the emulator's benchmark build, now 7-10 ms). Off screen a page is
  neither measured, drawn nor in the semantics tree, and its lifecycle is held at CREATED, so its
  Back handlers, lifecycle-aware collection and `ScrollToTopOn` rest; a switch clears focus, so a
  field on the page left does not keep the keyboard. `selectTab` re-filters Contacts on every
  visit, since its first-composition search no longer runs then. A `SaveableStateHolder` still
  keeps each page's scroll, search and call filter across a recreation.
- **Archive from a chat.** The chat applies the local archive before closing. Its result tells
  the tab host to offer Undo on the selected page, including Contacts and Calls.
- **Back** on a tab other than Chats returns to Chats, after the page's own Back (closing the
  Contacts search). A tap on the current tab scrolls it to the top (`ScrollToTopOn`).
- **Contacts** is `NewChatScreen` in contacts-only mode driven by `ContactsTab`
  (`NewChatCompose.kt`, sharing `NewChatModel` with the "New message" screen). The flows it
  needs from `StartConversationActivity` were moved unchanged into `ContactFlows` (owner's
  decision, 2026-11-21): the contact filter, "Add contact" (`EnterJidDialog`), the delete
  dialog, "hide offline" and the contact-list permission request with its result (forwarded by
  `ConversationsActivity.onRequestPermissionsResult`); the activity's methods delegate to it.
  Details, QR, block and call call the same `XmppActivity` methods the activity's menu calls.
  Opening a chat uses `switchToConversation`, which `ConversationsActivity` overrides to open in
  place; it now also overrides `switchToConversationDoNotAppend` (the "Add contact" result),
  which `XmppActivity` would answer by restarting the activity.[^flows]
- **Add contact** restores the dialog's inputs and binds submission to the current activity.
  The list activity serializes the Contacts and notification permission requests. An interrupted
  Contacts request can be retried by returning to or tapping Contacts.
- **Calls** is `CallsScreen` over `CallList` (moved out of `CallsActivity`, which uses it too).
  Under All accounts, with more than one account, each row shows its account by the label the chat search uses
  (`ChatListSnapshot.accountLabel`).
- **Dock pages (2026-12-19, owner; not yet verified on a device).** Settings, Media and Profile
  are pages with the dock under them, as Telegram's Settings and Profile tabs (`DockPages.kt`, each a `TatrakScaffold` with the dock as its bottom
  bar and no back arrow):
  - **Settings** (`SettingsPage`): the settings home's rows (`settingsSections`) under the chat
    list's account (`AccountHeaderRow`, shared with the settings home; "All accounts" shows the
    switcher's icon). A row opens its page as the first of a `SettingsActivity`
    (`SettingsActivity.EXTRA_PAGE`, an `R.string` id read through `SettingsHomeFragment.page`),
    with the window animation every screen has; the page is placed once the service is bound,
    since its preferences call the service on a change. The drawer's Settings still opens the
    whole `SettingsActivity`.
  - **Media** (`MediaBrowserScreen` with a dock): the chat-list search's files
    (`SearchMedia`, filtered by the account switcher), reloaded on every return and with the
    account. The page stays composed off screen, so the switcher's choice empties `SearchMedia`
    at once (`reset`), the page renders files only when `MediaState.account` matches the account
    it shows, and another account starts a new selection. A selection survives a recreation: the
    keys of deleted files are dropped only once the files are loaded. Share, save and delete run
    through `MediaActionsHelper`, shared with
    `MediaBrowserActivity`. The drawer's Media still opens the activity, unfiltered.
  - **Profile** (`ProfilePage`, "My profile"): the account row with the connection line the
    Accounts screen shows (`ChatListState.profile`, built with `accountEntry`) and "Edit
    account", which opens the account's own profile with `XmppActivity.switchToAccount` (as
    upstream's `AccountUtils.launchManageAccount`) for the account the page shows; just after a
    switch, before the page shows the new account, the tap opens nothing. Under "All accounts"
    with several, or with no account, the page shows the "All accounts" header and a "Choose account" row
    that opens the account list (`manageAccounts()`). The classic bar's Profile is the Settings page while the bar has no
    Settings item (`profileIsSettings`), else My profile.
  - **Activity** (`ActivityFeedScreen` with a dock, 2026-12-29; optional, not in the default bar): the feed as a tab, with
    Calls' swipe rule (its own filters first) and no back button. While it is in the bar the "Activity · N" row selects the
    tab and Profile has no Activity entry; otherwise the feed opens over Chats or Profile (`activityOn`). The item's badge
    (`LocalActivityCount`) is that row's number: pending invitations and contact requests, not account problems.
    Labels in the floating bar keep 8 dp to each side (Telegram's `GlassTabView`), so the selection's round ends cut none.
  - **Saved messages** stays the chat itself; a tap opens it as the drawer does.
- Without tabs the drawer's Contacts opens
  `StartConversationActivity` in contacts-only mode (`EXTRA_CONTACTS`), as Telegram's
  `ContactsActivity` is one screen with a New message and a Contacts mode. Since the dock became
  editable the menu entries repeat nothing the dock holds (owner): Contacts, Calls, Media, Saved
  messages, and Settings when the dock has Settings (or, in the classic bar, Profile shown as
  Settings). A long press on the floating bar's Profile opens the account switcher (below).
- **Editable dock (2026-12-08, owner, not yet verified on a device).** `DockItems`
  (`tatrak_dock_items`, a comma list of `MainTab` names; `MainTabs.kt`) holds one list for both
  bars: Chats and Profile always, plus any of Contacts, Calls, Settings, Saved messages and Media,
  five at most, in any order (Chats and Profile move too). `parse` drops unknown and repeated
  names, adds a missing Chats or Profile back at the end and cuts the rest to five. Both bars show
  the whole list (owner: nothing hidden, so no edit drops an unseen item): the classic bar's Profile
  stands for Settings only while the list has no Settings item (`profileIsSettings`); with one it is
  My profile, as on the floating bar. Saved messages is the one item without a page: `selectTab`
  opens the chat as the drawer does. `DockLabels`
  (`tatrak_dock_labels`, on by default) hides the labels; the item's name stays its content
  description. Labels shrink from 12 sp (11 sp classic) to 9 sp before they are cut
  (`TextAutoSize`). The editor, `DockEditorSheet` (`DockEditor.kt`), is a bottom sheet opened from
  Appearance → Bottom bar and from a dock item's long press: "Remove from bar" (not for Chats) and
  "Customize bar…"; the long press of Chats, and of the classic bar's Profile (or the Settings it stands for),
  opens the editor at once; the floating bar's Profile keeps the account switcher. In the sheet rows reorder by long press and drag (the folder list's gesture), TalkBack
  gets Move up / Move down actions, "−" removes and "+" adds before a trailing Profile. A drag near the
  top or bottom edge scrolls the sheet, as in the folder editor. A removed
  item that is the shown tab sends the list back to Chats, and a restored state does not bring it
  back (`onStart` would ask for the contacts permission behind Chats). Classic Slate users see Contacts and
  Calls swap places after the update (one default for both bars). Telegram 13 only offers hiding
  its Calls tab; monocles has a show/hide toggle for its bottom bar; neither has an editor.

| Old action of the screen | Where it is now |
|---|---|
| Contacts: open a contact's chat, search, "done" on one result | Contacts tab, `ContactsTab` (same calls) |
| Contacts: "Add contact" row | `ContactFlows.showCreateContactDialog` |
| Contacts menu: details, call, QR, block/unblock, delete | `switchToContactDetails`, `RtpCallStarter`, `showQrCode`, `BlockContactDialog.show`, `ContactFlows.deleteContact` |
| Contacts: "Hide offline", contact-list permission | `ContactFlows.setHideOfflineContacts`, `ContactFlows.askForContactsPermissions` (tab shown, fragment start) |
| Calls: open chat, call back, filter tabs | Calls tab over `CallList` |
| Settings: account header (manage accounts), each page, About | Classic bar Settings and the menu's Settings; pages in `SettingsActivity` |
| "Note to self" (search suggestion: `AccountPickerDialog.Enabled`, then `findOrCreateConversation` of the self contact) | The menu's "Saved messages" (`SavedMessages.open`; the account filter's writable account first) |

# Account switcher and account filter (2026-11-21, checked on the emulator 2026-12-14)

Tatrak has no current account: every enabled account is online and their chats share one list.
The owner's decision (2026-11-21) is an app-wide filter instead of Telegram's account switch.

- **Profile item.** The floating bar's Profile shows the filtered account's avatar; under "All
  accounts" (more than one account, no filter) it shows the switcher's "All accounts" icon
  (`AllAccountsIcon`: a group icon on the accent in the avatars' shape), not the first account's
  avatar (owner, 2026-11-28). The drawer header still names the first account.
- **Switcher.** A long press on the floating bar's Profile item opens Telegram's account selector
  (`MainTabsActivity.openAccountSelector` with `ItemOptions` and `accountView`):[^switcher] the
  screen behind dims (`0x66` over a light window, `0x33` over a dark one) and blurs (12 dp, only when
  "Blur under bars" is on, so API 31+), the Profile item is drawn again above the dim on a plate with
  28 dp corners and a soft shadow, and a 230 dp menu grows from above it: "Add account", a gap, then
  "All accounts" (only with more than one account) and every account with a 32 dp
  avatar (shrunk inside a 1.33 dp accent ring when selected), its name in up to two lines and its
  unread chats. A disabled account is listed too (owner, 2026-11-24): its name in `onSurfaceVariant`
  (at least 4.5:1 on the menu in every style, accent and night background, unit-tested), its avatar
  at alpha 0.38, "Disabled" (`tatrak_account_disabled`) under the name; TalkBack reads the row as
  name plus "Disabled". The account rows scroll inside the space above the dock item (landscape, a
  short window). With a single account its row only closes the menu and saves nothing. Telegram has no
  disabled accounts; Cheogram's drawer account header also lists every account from
  `getAccounts()`, disabled ones included. Back or a tap outside closes it. Only the floating dock has the item: Slate and
  Sea's classic bar has Settings in that slot, and Telegram's style without floating bars has no
  dock; a Glass style with "Floating bars" turned off has no dock either (not the classic one).
  The overlay lives in `ChatListFragment`'s composition; the dock item reports its bounds through
  `LocalAccountSwitcher`.
- **Switcher in one gesture** (owner, 2026-12-14). The finger that held Profile slides onto the menu
  without lifting: the row under it is highlighted, lifting there is a tap on it. As in Telegram
  (`ItemOptions.installHoverReleaseListener`, there since 12.7.3, commit `9fea7264`): no haptic on a
  row change, no scrolling at the edges, and lifting anywhere but on a row (the item, the dim, the
  gap) or a cancelled touch does nothing and leaves the menu open. The dock item keeps receiving that
  finger's events, so it passes them in root coordinates to `SwitcherSlide` (`LocalSwitcherSlide`,
  one per list composition); the rows register there. The hit test takes each row's clipped bounds at
  that moment, so it fits the opening scale and never picks a row scrolled out of view; only the
  highlighted row is state, read while drawing, so a moving finger recomposes nothing.
  Lifting picks the highlighted row without a new hit test, and a row belongs to one account for good
  (`key`), so a list changing under a still finger cannot swap the account. Once the menu is open the
  tabs' swipe and the drawer leave that finger alone (a firm press opens it before the long-press timeout). A gesture that
  began with the menu open (on the lifted Profile item) does not slide, and a menu closed meanwhile
  (Back) picks nothing.
- **One place.** `AccountFilter` holds the choice in the `tatrak_account_filter` preference (the
  account's uuid; persisted, renaming the key resets existing choices) and answers `selected`
  (null: all accounts; also when the stored account was removed, only one account
  exists (the stored choice is then cleared, so a new second account does not bring it back), or
  the style has no floating dock, where nothing would show or clear the filter; the stored choice
  comes back with the dock) and `shows`.[^filter] Every screen asks it: the chat list snapshot (chats, archive,
  folder counters, the "Connecting…" title, the header and dock avatar), message search of all
  chats (the SQL applies the account before the result limit), the tablet's suggested chat, `ContactFlows.filterContacts` (Contacts tab and New chat), New chat's groups and the
  accounts its dialogs offer (`StartConversationActivity.mActivatedAccounts`, the Contacts tab's
  "Add contact"), the Calls list (`callChats`, and in its query before the 300-call limit), the Profile tab and the settings home header
  (`settingsAccount`), and the share picker (`ShareCompose`). The share picker's + passes its
  scope to the contact chooser, including the account options. Notifications ignore the filter.
- **Which account a chat belongs to** (owner, 2026-11-28, not yet verified on a device). Under
  "All accounts" with more than one account `ChatListSnapshot.build` sets `ChatListItem.account`
  (`ChatAccount`: uuid, name from `accountLabel`, the account's avatar bitmap, read once per
  snapshot and shared with the switcher's `AccountChoice`); a filtered list or a single account
  leaves it null. `accountLabel` is the account's name, or its bare address when another account
  has the same name (`me@a.org` and `me@b.org` would both read "me"). The row shows it as Appearance's `tatrak_account_mark` setting says
  (`AccountMark`: `badge`, the default; `name`; `both`; `off`; persisted values): a 22 dp
  account avatar with a 2 dp surface ring on the chat avatar's bottom-left corner (the online dot
  and the selection check sit bottom-right) and/or the account name in grey, at most 96 dp, before
  the time. TalkBack hears "Account: X" under every value but `off`: from the name text, or with
  the badge alone from the time text (the avatar's semantics are cleared, and Compose leaves a
  node with an empty area out of Android's accessibility tree, so an empty carrier would be
  silent; a test checks the describing node has an area).
  `ChatListFragment` reads the setting once and provides it as `LocalAccountMark`, not one
  preference listener per row. Inside the chat the top bar's subtitle starts with the account
  (`ChatHeader.account`, muted, then " · " and the status) whenever more than one account exists,
  whatever the setting and the filter. Seen elsewhere: monocles draws an account colour bar on the
  row, Cheogram tints the chat with a per-account colour, Telegram has no shared list.
- **A disabled account as the filter** (owner's option A, 2026-11-24). Viewing follows it: its
  chats, archive, search, both Contacts screens (the tab and the drawer's contacts-only
  `StartConversationActivity`; `ContactFlows.filterContacts` takes the filter from its caller and
  lists the filtered account's contacts when it is disabled; under "All accounts" a disabled
  account's contacts stay hidden, as upstream), Calls, Profile, the tablet suggestion and
  `follow`. What sends or creates asks `AccountFilter.writable` (the filter while it is enabled,
  otherwise null): New chat's contacts and groups and the accounts its dialogs offer
  (`enabledAccounts`, also both Contacts screens' "Add contact"), the share picker's + (contact
  chooser scope).
- **No new chat on a disabled account.** A contact of a disabled account
  (`ContactFlows.openDisabledContact`, both Contacts screens and their search "done") opens its
  existing chat, or the contact details when there is none; its menu has no Call. A closed group
  of a disabled account opened from the chat list's search is reopened without joining. The share
  picker lists only enabled accounts' chats (also under "All accounts"), and a Direct Share
  shortcut is checked after the service binds: a disabled account's chat falls back to the picker.
  An open chat of a disabled account keeps the classic behaviour: `ConversationFragment` lets you
  write and queues the message, with the "account disabled / Enable" snackbar; the Compose chat
  shows the same banner (`ChatBanner.ACCOUNT_DISABLED`) and its call buttons the same Enable
  dialog (`RtpCallStarter.isAccountInsufficientState`).
- **Unread per account** counts unmuted chats with unread messages outside the archive, as the
  folder tabs count; "All accounts" shows the sum.
- **Choosing** writes the preference and refreshes the list and every tab's data. On a tablet,
  a chat from another account gives way to an eligible suggestion or an empty pane. Calls clears
  rows from the previous scope and checks the current account before opening a chat or placing
  a call. Inline search reruns the same query for the new account and discards previous results.
  "Add account" opens `EditAccountActivity` via the same route as the Accounts screen.
- **From outside.** `ConversationsActivity.processViewIntent` (notification, shortcut, `xmpp:` link,
  the other screens' `switchToConversation`) calls `AccountFilter.follow`: a filter set to another
  account switches to the opened chat's account; "All accounts" stays.
- monocles keeps a drawer account filter in the activity's instance state and passes it to New
  chat as an intent extra; Tatrak needs one persisted value read by every screen, so nothing of it
  fits (and it is AGPL).

# Tests

`ChatListScreenshotTest` (Robolectric, `sdk = [35]`, `w411dp-h891dp-xxhdpi`,
`@ConscryptMode(OFF)`) records `chat_list_light.png`, `chat_list_dark.png` and
`chat_list_empty.png`, `chat_list_selection.png` and `chat_list_archive.png` into `build/outputs/roborazzi/`.[^test]
`avatarLongPressPreviewsTheChat` covers the avatar / row long press split and the custom action;
`ChatScreenshotTest` records `chat_preview_light.png` / `chat_preview_dark.png` (whole screen with
the dialog) and checks that a drag scrolls without opening, a tap opens, and `markRead` is never
called.
`MainTabsTest` covers the selected tab, Back to Chats, a mid-switch frame with both pages
(`main_tabs_switching.png`), the direction, a tap on the current tab, a page's kept state, a
hidden page that takes no Back and no scroll-to-top and is not composed anew, and
records every tab of both docks by day and night (`main_tabs_<floating|slate>_<tab>_<light|dark>.png`).[^tabstest]
`ChatListScreenshotTest` opens the account switcher with a long press and records
`account_switcher_light.png` and `account_switcher_dark.png`, checks that a pick reports the account
and closes it, and that one account shows no "All accounts"; `account_switcher_disabled_light.png` /
`_dark.png` show one enabled and one disabled account (both rows, "All accounts", the muted row
read as name plus "Disabled", picked like any other); `accountSwitcherMutedNameContrast` and
`accountSwitcherScrollsItsRows` cover the contrast and the scrolling rows. The `accountSwitcherSlide…`
tests and their neighbours hold Profile and slide (pick, right-to-left, release on the item and
outside, cancel, closed meanwhile, scrolled-out rows, a second finger, one account;
`account_switcher_slide.png` shows the highlighted row). `DisabledAccountFlowsTest`
runs the real New chat, drawer Contacts, Contacts tab and share picker (with Direct Share) under a
disabled filter. `AccountFilterTest` (fake service and
connection-less accounts) covers chats, archive and counters, contacts, calls, search, New chat's
accounts, `pick`, the fallback when the account is removed (a disabled one stays the filter), the
choice cleared at one account, a
disabled account filtering chats, contacts and calls while New chat offers the enabled one, and the switch
on an outside open, and the pause without the floating dock.[^filtertest] See
[build setup](../build/build-setup.md).

[^state]: ChatListState.kt
[^screen]: ChatListScreen.kt
[^fragment]: ChatListFragment.kt
[^plan]: Approved implementation plan
[^conversation]: Conversation entity
[^rows]: ChatRows.kt
[^test]: ChatListScreenshotTest.kt
[^preview]: ChatPreview.kt
[^tabs]: MainTabs.kt
[^flows]: ContactFlows.java
[^tabstest]: MainTabsTest.kt
[^telegram]: Telegram MainTabsActivity
[^filter]: AccountFilter.kt
[^switcher]: AccountSwitcher.kt
[^filtertest]: AccountFilterTest.kt
[^folders]: ChatFolders.kt
[^folderscreen]: ChatFoldersScreen.kt and ChatFoldersActivity.kt
[^folderstest]: ChatFoldersTest.kt
[^foldersplan]: Own chat folders, implementation plan (issue #14)

# What moves (2026-12-30)

- The list, search and selection bars, the tabs under them and the results fade into each other in 200 ms (`BarFade`;
  the tabs, whose heights differ, `SizedBarFade`, so the list moves along with the fade). The
  query and the results stay until the next search opens (`openSearch`), as they are still drawn while the search goes.
- The folder pages keep their scroll behind the search and the archive (`SaveableStateProvider("folders")`).
- In a row, the unread badge, pin, ticks, online dot, check mark and the selected background fade (`ChangeFade`,
  `changeProgress`), without a cost for rows that do not change.
- The bottom bar fades the tab's colour and mark in 320 ms. A tap on a third tab during a slide is ignored (`acceptTap`).
- The last chat's row fades under the empty screen; in the contact chooser the chips push the list down gradually.
- Folders and dock items slide to their new place while one is dragged (`reorderShift`, 350 ms).

# Saved messages always reachable (2026-11-27, public issue #6, not yet verified on a device)

- A permanent "Saved messages" item in the side menu (after Calls, Telegram's order) and a first
  section in the Profile tab, which went away with that tab on 2026-12-03 (the dock's Profile
  is the Settings or My profile page now, see "Dock pages"). The drawer item calls `ChatListActions.openSavedMessages`, which `ChatListFragment` implements as upstream's
  "Note to self" (`ConversationsOverviewFragment`): `AccountFilter.writable` if the app is filtered
  to an enabled account, otherwise `AccountPickerDialog.Enabled` (it asks only with several
  enabled accounts); then `findOrCreateConversation(self.account, self.address, false, true)` and
  `OnConversationSelected`. The picker's answer opens nothing if the list fragment is no longer
  added, the service is gone, or the chosen account was removed or disabled while the dialog
  showed (its list is a snapshot); with no enabled account the picker opens nothing, as upstream.
- Pinned once per account: `BindProcessor.run()` calls `SavedMessages.pinOnFirstSignIn` inside its
  `loggedInSuccessfully` branch (one upstream line, owner-approved 2026-11-27).
  `Account.setOption(OPTION_LOGGED_IN_SUCCESSFULLY, true)` is true only when the flag was unset, so
  it runs at the account's first successful bind; the flag is saved with the account, so later
  binds, a reconnect after unpinning and a restored account that had signed in do not pin again.
  A self-chat in Tatrak's own archive folder (`tatrakArchivedAt`) is taken out of it with the pin,
  otherwise the pinned chat would stay hidden there.
- `XmppConnection.finalizeBind` runs the bind on two paths: on the connection's thread (at once
  without stream management, or when disco completes), and from the service when disco takes too
  long (its wake-up calls `XmppConnection.sendDiscoTimeout`). Upstream already calls
  `findOrCreateConversation` from the connection's thread (`MessageParser`, `BookmarkManager`); the
  method locks `conversations` itself.
- Archive query of the chat: `findOrCreateConversation(..., async = true)` queries MAM for a new
  chat in `postProcessConversation` only when `MessageArchiveManager.hasFeature()` (account disco)
  is known. With stream management the bind waits for disco (`mWaitForDisco`); without it, or after
  the disco timeout, it may not, and the chat gets no query of its own. The account catch-up does
  not make up for it: on a fresh install it has no message to start from (timestamp 0) and returns.
  So `ChatFragment.bind` calls `SavedMessages.fetchHistoryIfEmpty`: for the self-chat with no
  messages it queues on `DATABASE_READER` (behind the chat's own post-processing, so its DB load
  and query come first) and calls `MessageArchiveManager.query(c)` with the checks of
  `postProcessConversation` and `loadMoreMessages`: online, contact not blocked, MAM known, no
  query running for the chat, and `hasMessagesLeftOnServer()` (false after a clear, so the clear
  boundary holds, and after a query reached the archive's end, so it asks once). `query(c)` starts
  at `getLastMessageTransmitted()`, which includes the clear date. Every way into the chat goes
  through it (pinned row, drawer, notification).
- Tests: `SavedMessagesTest` (pin creates and pins, pins an existing archived chat, account
  choice), `SavedMessagesFlowsTest` (the real `BindProcessor` pins at the first bind and not at
  the second; the picker with 0, 1 and 2 enabled accounts, a late answer after the list left, an
  account disabled while the picker shows; the dock's Profile as a page and My profile's Edit account; the empty
  self-chat's MAM query once MAM is known, not twice, not after a clear),
  `ChatListScreenshotTest.drawerSavedMessages` and the drawer shots.
