# Changelog

## 0.10.0-beta.3

### Privacy
- Photos and videos sent without compression no longer carry the place, the phone, the time, previews and the hidden video of a
  motion photo. The picture and the sound stay as they are, nothing is encoded again. Documents, music and GIFs are not changed.
- Settings → Attachments → Sending has two switches for this, both on: one for the gallery, the camera and Share, one for
  "Choose file". A photo or video that cannot be cleaned is not sent, and the message says where the switch is.

### Chats
- Quote a part of a message: select the message, hold its text, pick the words and tap "Quote". The reply still leads to the message.
- A video that starts black shows a later picture as its preview.
- In public channels a person from your contacts has a small icon after the name, so a stranger who took the same name can be told
  apart; the participants list and the group's page have it in every group. It needs a channel that shows you the members' addresses.
- A video is in the chat at once, with "Compressing 40%" while it is made smaller. The X on it cancels that, and nothing is sent.
- The X on a photo or video that is being sent cancels the sending; before, only the message's menu did.

### Backups and connection
- A backup is written to its file piece by piece, so its size, media included, no longer depends on the phone's memory.
  The format is the same.
- A backup that fails says so in a notification, automatic backups included.
- When the app is closed in the middle of a backup, the repeated backup deletes the unfinished file.
- "Restore backup" shows the time and size of each backup.
- With an always-on VPN and no Wi-Fi or mobile data, an account says "No internet" and no connection error notification comes.
- The question about a server certificate that has expired or is not valid yet says that it cannot be remembered, and offers
  only "Once".
- A received file whose link is `http://` (no TLS) is no longer downloaded by itself: a tap asks first. A download that starts over
  HTTPS does not follow a redirect to plain HTTP. `.onion` links download as before, through Tor.
- The notification about a received file offers Download also when the sender gave the file's size. A file you chose to download
  no longer comes back as a new notification when it turns out to be large.
- "Share my stickers" sends nothing when the server gives an address without TLS for the set, and says so. A received sticker set
  was HTTPS only already.
- The TLS library, Conscrypt, is updated to 2.10.0.

### Interface
- Search in the settings: the magnifier finds a setting by its name or description, and a tap opens its page and highlights it.
- The new chat button is lighter, closer to the accent colour, in the light and the dark theme.

### Languages
- Armenian: one word for certificate everywhere, վկայագիր.

## 0.10.0-beta.2

### Interface
- The tour: another style chosen there comes with its own bars, so the styles look different also when "Floating bars" was set
  before. "Floating bars" in Appearance changes them afterwards.
- Changing the style, the accent colour or light and dark in Settings no longer jerks: the old look stays until it fades into
  the new one, without a flash of the new look first or of black.
- With a message's menu open, a tap on the message itself closes the menu too, as in Telegram.
- Tabs have one size everywhere: Activity, Calls, Blogs, Media, the search and the emoji panel use the chat list's.

## 0.10.0-beta.1

### Notifications
- Notifications: choose what they show in Settings, Notifications: name and message, only the name, or neither. With
  neither, incoming calls show no name either; the call screen still does. This replaces "Hide message text in
  notifications", and your setting carries over. "Name only" now has the reply and mark-as-read buttons.
- Notifications without the message text count the messages you received; your own quick replies are left out.
- A message that arrives while your quick reply is being sent stays unread when you dismiss the notification.
- Notifications without the message text say "1 reaction" for a reaction, not "1 message" (issue #36).
- The unread count of a chat leaves out your own quick reply.
- A chat's notification goes when only your own quick reply is left in it.

### Chats and gestures
- Swipe to reply now works as in Signal by default: swipe a message right to reply, and leave the chat with the system
  back gesture. Telegram's way (left to reply, right to close the chat) is in Interface settings, Swipe to reply. If you
  have opened those settings before, your current way stays.
- Closing a chat with a swipe to the right (Telegram's way) follows the finger exactly: no jump at the start and no small
  steps, and a cancelled swipe slides back at once. A drag that began as a scroll stays a scroll. The same swipe on
  Settings and other screens is steadier too.
- The reactions in a message's menu are now under the actions, closer to the thumb.
- The message menu in a low window, such as a phone on its side: the actions scroll and the reactions stay in view.
  In a very low one both scroll, each on its own, also with TalkBack.
- Share, Forward and Save take every photo or file of an album.
- Deleting a message you are editing ends the edit, and a message deleted meanwhile is not sent again. "Delete" stays with
  the message's own chat when another chat opens behind the question.
- A chat closed with "Clear history" or by leaving the group no longer comes back into the archive when you start it again.

### Interface
- Activity can be a tab of the bottom bar: add it in the bar's editor. Its icon shows how many invitations and contact
  requests wait. A sideways swipe turns its sections first, then goes to the neighbour tab.
- Smoother changes: menus, the reply panel, the selection and search bars, reactions, delivery ticks and unread counts now fade
  or move instead of jumping. The chat list keeps its place when you come back from the search or the archive.
- A photo opens out of its thumbnail and goes back into it, a short quick flick closes it, a zoomed photo glides on after a
  swipe, and a tap on a quote brings its message to the middle of the screen. Settings pages, theme changes, the emoji panel
  and transfer progress are animated too.
- The tour before the first login lets you choose: the look, light or dark, how a swipe replies, and what a swipe on a chat
  does. Each option plays its animation when you tap it: a style shows the chat list and a chat side by side, and a reply
  swipe also shows how you go back to the list. After the update the choices are shown once, with your present
  settings marked; "What Tatrak can do" in Settings opens them again.
- The start screen has the colour of Tatrak's own theme, so a dark Tatrak on a light phone starts dark (Android 12 and
  later, from the second start after the update). A theme chosen in the tour counts too.
- Bottom bar: a tap on another tab while the pages still slide continues from where they are, without a jump. A slanted
  flick back no longer changes the tab.
- Bottom bar and folder editors: a row that is only held at the edge no longer scrolls the list or changes its place.
- Bottom bar editor: an item dragged to the edge of the screen scrolls the list, so it reaches a hidden place in one move.
- Under "All accounts" the call history shows which account each call belongs to.
- The tabs of Blogs, Calls and Activity fill the row when they fit, instead of leaving it empty on the right.
- Chat folders are more compact, with smaller counts, so more of them fit without being cut off at the edge.
- A contact who is online but not in the app has a pale dot instead of a ring.
- The call screen has a plain dark background, and the buttons of a running call are larger with their names under them.
- "Ask before calling" in Interface settings: switch it off to call with one tap.

### Blogs
- Blogs: editing or deleting a post of yours that is far too large no longer makes the app work through all of it;
  Tatrak leaves such a post alone.
- Blogs: a published post whose Markdown holds HTML-like text such as `List<String>`, a table or an image link can be
  edited; it opens in Markdown mode.
- Blogs: a published post with the language of a code block or an encoded line break opens in Markdown mode, so an edit keeps both.
- Blogs: opening a post the visual editor cannot show in full, such as a list with three levels, leaves its text as it was.
- Blog editor: a pasted text that ends in an old-style line break (a lone carriage return) stays on its own line.

### Backup and login
- Restoring a backup: an empty list says where to choose the file, and the question before the import says that the account
  will be switched off and when to switch it on.
- Backups: the backup settings and the question before a restore say what a backup leaves out, such as scheduled
  messages, chat folders and stickers.
- Login through the browser: the answer of the server is used once, also when you return to the account screen.

### Fixes
- Stickers made from camera photos are upright. Those added earlier stay as they are: delete them and add them again.
- Commands: only web, XMPP, mail and phone addresses in a result open as links.
- The daily check for updates goes on after the phone's clock was wrong.

## 0.9.0

What is new since 0.8.1. The beta sections below have the details.

### XMPP blogs
Posts hold formatted text and links for now; photos, video and files, blog profiles, comments and
reactions, and sync between your devices come later.
- A Blogs screen with three sections: Subscriptions (the authors you follow), Contacts and My blog. It
  takes the third place in the default bottom bar, where Calls was; Calls is in Profile. A bottom bar you
  arranged yourself stays as it is, and Blogs is then in Profile.
- Write, edit and delete posts in your own blog, in a visual editor or as Markdown, for Everyone or for
  People who see my status. Drafts survive a restart.
- Follow authors, also outside your contacts. New posts are marked unread and counted on the Blogs tab,
  and can give a notification (off by default). Follows and read marks stay on the device.
- Links to XMPP blog posts open in Tatrak.
- A sideways swipe turns the sections, and goes to the neighbour tab of the bottom bar only past the
  first or the last of them.

### Chats
- Scheduled messages (issue #31): hold the send button and choose "Schedule message". The menu opens
  right above the button and dims the chat. The phone sends the message at the chosen time, encrypted
  as the chat is.
- Attached photos and files have larger previews above the text field, and one tap on Send sends them
  with the text. Tap a photo to draw on it before sending.
- Choose what a swipe on a chat in the list does: switch folders, archive, pin, mark as read, mute or
  delete.
- Search in the chat list has tabs for media, files and audio of all chats.
- See who has the app open right now, when both of you share your activity. New installs share it by
  default; an update does not change your setting.
- A reaction to your message gives a notification; Settings → Notifications → Reactions turns it off.
- Tap a call record to call back.
- Large chats and chat lists load faster. The first launch after updating may take longer while Tatrak
  indexes existing chats.

### Video
- Playback speed, 10-second jumps by a double tap, pinch to zoom, and playback at once when a video is
  opened from the chat (issue #30).
- A video whose link has no file extension opens in Tatrak's own viewer when the sender named the file.

### Interface
- Swipe right to go back on the other screens too, Activity and "Invite to server" among them (issue #28).
- Settings, Media and Profile in the bottom bar are pages you can swipe to. The side menu is gone where
  there is a bottom bar; its entries are in Profile.
- Appearance → Corners (issue #20): from square to the usual rounding, for bubbles and floating bars.
- Floating bars have one clean outline, and page titles stand on the background.
- Armenian: the screens that still showed English text are translated in both orthographies.

### Privacy
- If a chat stops using encryption while its key-trust screen is open, the message is not sent and stays
  in the message field.
- Copied text is marked sensitive, so Android 13 and later hide it in the clipboard preview.
- A photo taken with the camera from a chat is compressed like a gallery photo, without its location.
  With compression off, and for very long or wide pictures, the original is still sent as it is.
- Choosing the Conversations backup format asks first: its backups protect the account password with a
  much weaker key.
- Choosing Advanced on first start also blocks screenshots and the preview in recent apps.

### F-Droid
- A separate build for F-Droid has no in-app updater; F-Droid delivers its updates.

## 0.9.0-beta.7

### XMPP blogs
The first beta with blogs. Posts can hold formatted text and links; photos, video and files,
blog profiles, comments and reactions, and sync between your devices come later.
- Open a shared XMPP blog post as text using the chat’s account. For links from other
  apps, Tatrak asks who should open the link before sending the XMPP request, unless
  automatic opening is enabled and exactly one account is enabled.
- Add a Blogs screen. It takes the third place in the default bottom bar, where Calls
  was; Calls is in Profile and can be put back in Settings → Interface. A bottom bar you
  arranged yourself stays as it is, and Blogs is then in Profile.
- Read recent text posts from roster contacts on the Blogs screen. Each account
  reads with its own access, and a post opens under an eligible reader account.
- Keep recently read contact posts on the device for five minutes after the server
  last confirmed access, so they stay visible offline. A denied post, a blocked
  author and a reboot remove them from view.
- Update these posts when the contact publishes, edits or deletes one, and when the
  account reconnects. Tatrak takes the server's notification only as a signal and
  reads the posts again with the account's own access.
- Follow or unfollow an author from the post viewer, separately for each account. The
  choice stays on the device; Tatrak sends no subscription to the server. The
  Subscriptions view, now the default, shows posts from the authors you follow,
  including authors outside the roster. My blog shows the posts the account has
  published.
- Mark new posts from followed authors as unread, with a dot or a bold first line, and
  show their number on the Blogs tab and in Profile. A post counts as read after
  its card stays on screen for two seconds, when the feed is opened, or only when the
  post is opened, as chosen in Settings → Interface. The posts shown on the first read
  after following an author count as read. Read state stays on the device.
- Notify about new posts from followed authors, one notification per post, with a
  global switch in Settings → Notifications (off by default) and a bell beside
  Unfollow in the post viewer to turn an author on or off. No notification while the
  Blogs screen is open; reading or opening the post removes it.
- Show all posts of one author from the post viewer, up to the newest 100, with an
  Older posts button that reads 20 more at a time. Older posts are kept only while
  the list is open. Posts a followed author published while the account was offline
  now count as unread, and an unread post that is pushed off the newest 20 stays
  unread until it is read or the author deletes it.
- Write, edit and delete text posts in your own blog from My blog and the post viewer.
  A post goes to Everyone or to People who see my status; other audiences come later.
  Before publishing, Tatrak reads the blog settings and warns when the server keeps
  only a few posts. Drafts and unsent edits stay on this device and survive a restart;
  a publication the server has not confirmed stays locked until it is checked again.
  Posts with formatting Tatrak cannot write back faithfully are not offered for
  editing. Edited posts carry an edited label.
- Format posts: bold, italic, strikethrough, code, links, headings, quotes and lists, in a
  visual editor or as Markdown. A text over 500 characters is suggested as an article,
  and you can choose either form. The feed shows an article as a card with its beginning;
  the viewer shows the whole text. Other XMPP clients get the same post as XHTML and as
  Markdown text.

### Interface
- With floating bars the capsules have one clean outline. A second line used to show inside the tabs,
  the search field, the chat header, the selection bar and the profile's round buttons, and a line
  crossed the tabs in Media.
- Previews of attached photos and files above the text field are larger. A pencil marks the photos you
  can draw on, a triangle marks videos, and the cross is easier to hit. A newly added photo scrolls
  into view.

## 0.9.0-beta.6

### Contact presence
- See who has the app open right now: a filled dot and "In the app". Contacts who are only
  connected get a ring and "Online", with the time they left the app when they share it.
  Contacts set to Away or Do Not Disturb now count as online. "In the app" is shown for
  contacts who share their activity, and only while you share yours.
- Share your activity by default on new installs. An update does not change the setting;
  it is in Settings → Privacy.

### Encryption
- If a chat stops using encryption while its key-trust screen is open, the message is not
  sent: the text and the files stay in the message field. Turning encryption off on that
  screen still sends. Leaving the screen with Back sends nothing and keeps both as well.

### Interface
- The side menu is gone where there is a bottom bar. Its entries are in Profile: Activity,
  Archive, accounts, QR code, "Invite to server", the day / night button, the app version, and
  whatever the bottom bar does not hold. If your bottom bar shows Settings in place of Profile,
  they are at the top of Settings. Telegram's style without floating bars has no bottom bar and
  keeps the side menu.
- Choose what a swipe on a chat in the list does (Settings → Interface): switch folders, as
  before, or archive, pin, mark as read, mute or delete the chat. Archiving can be undone and
  deleting asks first. With any choice but folders, tap a folder's name to switch to it.
- A chat swiped to the archive slides out and the list closes up behind it. A swipe acts from a little
  under half of the row's width, and a short vibration marks that point.
- Icons on coloured buttons are white in the dark theme too: play, pause and download in messages, the
  recording microphone, "Commands", "All accounts", the swipe strip and check marks. The colour under
  them is slightly darker where white was hard to see.
- With few chats and a hidden archive, no grey circle shows below the last chat any more.
- Write a text together with attached photos or files: the text field stays under the previews,
  and one tap on Send sends both. The text is a message of its own under the files.
- Draw on an attached photo before sending it: tap its preview, draw with a finger in one of five
  colours, and tap the check mark. The drawing goes on an encrypted copy without the photo's
  location; the photo itself stays as it was. A long screenshot keeps its size, so its text stays
  readable.
- A photo that could not be prepared for sending, for example because the phone's storage is full,
  goes back above the text field, to send again or remove.
- A photo taken with the camera from a chat is now compressed like a gallery photo. It used to
  go out in full size, with the location if the camera app had written one. With compression
  turned off, and for very long or wide pictures, the original file is still sent as it is.
- With floating bars a page's title and its buttons stand on the background, without capsules
  and circles, and the title is larger. The search field and the open chat's header keep theirs.
- With floating bars the bar for selected chats, messages and files is one shared bar instead of
  several separate pieces.
- Armenian: the screens that still showed English text (scheduled messages, Activity,
  My profile, video autoplay and others) are translated in both orthographies.

## 0.9.0-beta.5

### Privacy
- Copied text (messages, links, addresses, fingerprints) is marked sensitive: on Android 13 and
  later the clipboard preview hides it instead of showing it on screen.
- Choosing the Conversations backup format asks for confirmation first: its backups protect the
  account password with a much weaker key.
- A camera photo that could not be encrypted is deleted when its draft is dropped, instead of
  staying in the cache for up to a day.
- Choosing Advanced on first start also blocks screenshots and the preview in recent apps; Easy
  allows them. Both can be changed later in Settings.

### Chat history and media
- The first launch after updating may take longer while Tatrak indexes existing chats.
- Loading large chat lists avoids copying the whole list for every chat restored.
- Media search and the viewer prepare file lists in the background. Closing the viewer
  discards late results. If the all-chats lookup fails, the selected file stays open.
- Switching accounts quickly no longer lets a late refresh replace the chat list with
  another account's chats. Activity loads local photos of known requesters and direct
  inviters even when the chat list is already cached.
- Folder tabs count unread chats without sorting the chat list again.
- Video previews release resources even when opening a clip fails. Small read-only frames
  can now display the play icon without enlarging the image.
- Large chats load recent and older messages faster using a database index on chat and send time.
- New messages with matching timestamps keep their chat order after reopening, including older archive pages. Existing history keeps its previous order.
- Scrolling back through local history now includes messages sent in the same millisecond across a page boundary.
- Chat list search loads file names in batches instead of querying the database for every attachment.
- Sending one video skips a redundant size check that could decode a second frame before upload.
- Release APKs now include the full Manrope and SQLCipher licence texts.

## 0.9.0-beta.4

### Calls
- Tapping a call record in a one-to-one chat asks at once whether to call back, without a menu
  first.

### Interface
- Video viewer (issue #30): a video opened from the chat starts playing at once; one tap is
  enough. Videos you swipe to still wait for Play, unless Settings > Attachments > Playback >
  "Autoplay videos" is on (off by default).
- Scheduled messages (issue #31): holding the send button no longer hides the keyboard.

## 0.9.0-beta.3

### Interface
- Video viewer (issue #30): pinch to zoom a playing video and pan it, as a photo; a double tap in the
  middle zooms in, and a double tap on a zoomed video goes back to fit. The playback speed opens a
  list (0.5×, 1×, 1.5×, 2×) with the current one checked, instead of stepping through them.
- Settings, Media and Profile in the bottom bar are pages you can swipe to, as Chats, Contacts and
  Calls are. Settings shows its sections under your account, and each opens as its own screen.
  Media shows the files of the chosen account; press and hold to select, and Back clears the
  selection first. Profile is a new "My profile" page with the account's connection status and
  "Edit account" (under "All accounts": "Choose account", the account list). Saved messages still opens the chat.

### Fixes
- Tapping a call record in a one-to-one chat opens its menu with "Audio call" again; it did
  nothing, so the call back added in 0.9.0-beta.1 could not be reached.

## 0.9.0-beta.2

### Interface
- Scheduled messages (issue #31): hold the send button and choose "Schedule message" to send the text
  at a chosen date and time, as in Telegram. The phone sends it, encrypted as the chat is. A bar
  above the message field lists the scheduled messages, with Send now, Change time and Delete.
  Deleting a chat or clearing its history can delete them too.
- Activity categories use the same swipeable tabs and floating bars as Calls.
- Calls and Activity: no stray line under the tabs.

## 0.9.0-beta.1

### Interface
- Swipe right to go back on the other screens too (issue #28): folders, calls, profile, group and
  contact details, search, media, share, block list, About and more. On Android 11 and later the
  previous screen shows under the finger.
- Search in the chat list has tabs: Chats, Media, Files and Audio. The file tabs show the files of all
  chats, newest first, and the search text filters them by name.
- Opening a folder from the folder list is a screen of its own; Back returns to the list.
- A reply's quote of the answered message is as wide as the message bubble, as in Telegram (issue #29).
- Appearance → Corners (issue #20): a slider from square to the usual rounding, in steps of 10 %,
  for the message bubbles and the floating bars (header, tabs, bottom bar, search and new chat
  buttons, message field, pinned and voice bars). The preview above follows it.
- Video viewer (issue #30): playback speed 1×, 1.5×, 2× or 0.5× in the video bar, and a double tap on
  the left or right side jumps 10 seconds back or ahead (TalkBack: actions on the seek bar).
- Tapping a call record in a chat offers an audio call back, or a return to the call that is running.

### Fixes
- A video whose link has no file extension opens in Tatrak's own viewer when the sender named the file,
  instead of another app (issue #30).
- A video the phone cannot play says so in the viewer instead of "Could not open the file"; "Open with"
  still hands it to another app (issue #30).
- Files ending in `.vob` are recognised as video.

### Notifications
- A reaction to your message gives a notification ("👍 to your message …"), in chats and groups, as in
  Telegram. Taking the reaction back removes it; muted chats stay silent. Settings → Notifications →
  Reactions turns it off.

### Protocol
- `tatrak.doap` declares four extensions the app already used: XEP-0013 (purging the offline
  store after archive catch-up), XEP-0158 and XEP-0231 (registration CAPTCHA) and XEP-0178
  (accounts with a client certificate).

## 0.8.1

### Interface
- Reduce line spacing in multiline settings descriptions (issue #27).
- Swipe right in Settings to return one level, including from Settings home to the previous screen
  (issue #28). The page follows the finger over the one below; leaving Settings itself shows the
  previous Tatrak screen under the finger on Android 11 and later.
- Glass: no lighter box inside the message field when it grows to several lines.
- Saving one file from a chat or the media viewer shows the folder and the name it was saved under.
- Saved files keep the name the sender gave them when the message carries one (`Tatrak_<date>` when it
  does not).
- Media browser: files and audio are listed under the name the sender gave them, or `Tatrak_<date>`,
  instead of the app's internal name. A long name is shortened in the middle, so its extension shows.
- Floating bars: the name Tatrak at the top of the chat list stands on the background, without a bubble
  of its own.

### Fixes
- Slate and Sea: no empty strip above the bottom bar; the chats run down to it, beside the new chat
  button.
- Swipe back in a chat: a second finger on the screen cancels the swipe; it could close the chat
  after a short movement.
- Removing someone from a group no longer also kicks another person who took their nickname while the
  dialog was open.
- "Unblock contact" no longer unblocks the whole server when the server was blocked from another device
  while the dialog was open; a message says that the block list has changed. Blocking likewise blocks only
  the address shown.
- A file download cancelled at the wrong moment can be started again; it stayed stuck until Tatrak was
  restarted.
- Russian: deleting 21, 31 and so on files says how many are deleted.
- A WebP photo with a caption has a thumbnail in replies, as other photos.
- Turning the phone keeps the open questions of "Clear history" (with its checkbox), "Delete chat" and
  "Delete folder".
- Playing a voice message no longer freezes the screen while a long file is opened.

## 0.8.0

### Interface
- Neutral Glass with floating bars is the default. Saved style and bar choices still apply.
- Chats with floating bars and blur: messages now show, dimmed and blurred, under the header as they
  already did under the message field, instead of being cut off above it.
- Appearance: Glass, Warm Glass and Tinted Glass are now one Glass style card with a Glass tint
  choice under it (Neutral, Warm, Accent-tinted). Your chosen style stays as it was.
- Floating bars in Telegram and Slate and Sea are now opaque, without blur; glass bars belong to the
  Glass style. "Blur under bars" shows only in Glass.
- Glass without floating bars is glass too: the full-width top bar, the tabs, the chat's banner and
  the message field let the content under them show through, and "Blur under bars" applies to them.
- Chats with floating or glass bars in a low window (a phone on its side): the emoji panel no longer
  covers the header and its back button.
- Slate and Sea: the long search field above the bottom bar is gone; search is the top bar's
  button, as in the other styles.
- Floating bottom bar: hold Profile, slide to an account and lift the finger there to choose it, in
  one gesture, as in Telegram. Lifting the finger anywhere else leaves the account menu open.
- A short animated tour before the first login: no phone number, chats encrypted on your phone,
  folders and styles, and moving from Conversations or monocles chat. If you already use Tatrak, two
  of its four pages show once after the update; all four are in Settings, "What Tatrak can do".
- Before Android 15, the profile, calls, chat folders, reaction and security choice screens no longer
  have an accent-coloured status bar and a black navigation bar.
- Slate and Sea: the pencil on the new chat button is white in the dark theme too, as in the other
  styles; it was black.
- The "Add reaction" sheet in a chat: the group names are readable in the light theme; they were white
  on white.
- Chat list: an empty chat no longer shows the "not sent yet" clock.
- A phone on its side with three navigation buttons: the chat list's times, your messages and the
  contacts and calls lists no longer run under the buttons.
- Search, new chat, accounts, media and other screens in the light theme: the system navigation
  buttons are dark again; they were white on a light bar.
- Media viewer and media lists: the photos of one album keep the order they have in the chat.

### Privacy
- When a message is deleted, replies to it no longer keep its text: the quote is removed, from
  earlier versions of edited replies too, and the reply shows "Message deleted". A reply you are
  writing to it loses the quote and keeps your text.
- The words of deleted messages are removed from the search index as well. Messages deleted before
  this update are cleaned up at the first start.

## 0.8.0-beta.9

### Interface
- Choose the camera app for chat photos under Settings → Attachments (#24).
- Choose whether to keep the night-time hint or show contact local time all day above the
  composer. The night-time hint is on by default and the all-day display is off (#26).

## 0.8.0-beta.8

### Interface
- The Compose chat warning names the open, non-anonymous room and explains that participants will
  see your XMPP address before you choose to join.
- The Activity screen shows group invitations, contact requests and account problems across
  accounts. Pending invitations and requests survive a restart. You choose when to join a group
  from an invitation, with a separate address disclosure confirmation for open non-anonymous rooms.
  Requests awaiting server redelivery can be dismissed locally. Invitations forwarded by a room
  show the address it reports and identify the room as the source.

## 0.8.0-beta.7

### Interface
- Photos and videos can be sent and received as albums of up to ten in one-to-one legacy OMEMO
  chats. The album link is visible to the server. Each file URL and key stay in its encrypted
  message.
- A voice message shows "position / total" while it plays, as the player bar above the chat does
  (issue #23).
- Armenian: the Tatrak screens that still showed English text (chat folders, profile time zone,
  language choice and others) are translated, and the Armenian wording was reviewed throughout
  (consistent terms for folder, interface, profile picture, text, host and session).

### Security
- With "Require channel binding" on, a saved fast-login token without channel binding (or with a
  binding the connection cannot provide) is no longer used, nor requested; the account signs in
  with a channel-bound method or reports that binding is missing.
- An account on a `.onion` server now fetches its server's outage status through Tor even when
  the global Tor setting is off, like the rest of that account's traffic.

### Fixes
- Settings screens no longer show a dark strip above the navigation bar on Android 15 and newer
  (issue #18).
- Links in your own messages are readable with Dynamic colors: a link that would be too faint on
  the outgoing bubble takes another wallpaper colour, or black or white (issue #19).
- A chat with floating bars no longer shows a hard dark band behind the three-button navigation
  bar: the wallpaper runs under it with a soft fade, as in Telegram (issue #21).
- Fixed a crash when a message contained a malformed location link such as `geo://x`.
- Fixed a crash when opening a chat with a reply whose quoted sender address is malformed.
- Fixed a crash when a DNS server answering over TCP or TLS closed the connection in the middle
  of a reply.

## 0.8.0-beta.6

### Interface
- The bottom bar is editable: choose up to five items (Chats and Profile, plus any of Contacts,
  Calls, Settings, Saved messages and Media) and their order under Settings → Appearance → Bottom
  bar, or with a long press on a bar item. A switch hides the labels. The side menu no longer
  repeats what the bar holds. With the classic Slate bar, Contacts now comes before Calls, and
  adding Settings to the bar shows Profile and Settings side by side.
- Swipe sideways to switch between the bottom bar's pages (Chats, Contacts, Calls), as in
  Telegram: on Chats the swipe turns the folders first and moves on from the last folder.
- Tapping the current bottom tab or pressing Back on Chats cancels a swipe that is still settling.
- The call screen's background follows your accent colour (or the wallpaper colours when dynamic
  colours are on) instead of one fixed blue-violet gradient.
- The floating search button sits above the bottom bar, under the new chat button, so the bar
  uses the full width.
- The side menu no longer lists Contacts when the bottom bar already has a Contacts tab. With the
  new chat button turned off, the menu offers New chat, so groups and channels stay reachable.
- The side menu scrolls when the window is too short to show all of its items.

### Security
- OMEMO: a contact's fingerprint you verified (by QR code or an `xmpp:` link) before you ever
  exchanged encrypted messages now turns off blind trust for that contact, as a verification made
  later does. New devices of that contact need your confirmation instead of being trusted
  automatically.
- OMEMO: trust in a device key now belongs to one contact. A key you trust or verified for one
  contact is no longer trusted automatically when it shows up under another contact, and
  verifying it for one contact no longer changes it for the others. Message and call badges of a
  key listed under several contacts show its lowest trust.

### Fixes
- Fixed crashes on a malformed sticker pack (deeply nested JSON) and on a malformed reply from
  the public channel directory.
- Contact online indicators clear when your account disconnects. The last-seen setting takes effect
  when you return to an open chat, and the last-activity query runs only when the contact has no presence.
- In the floating folder tabs the selected folder's line no longer touches the unread counter.

## 0.8.0-beta.5

- Frosted and Clear floating bars now catch the light along their rounded edges.
- Appearance hides the accent colour picker while dynamic colours are active and restores your
  previous selection when you turn them off.
- Fixed a slowdown while checking quoted text in incoming OMEMO replies.

## 0.8.0-beta.4

### Voice messages
- With **Headset (if connected)** selected under Settings → Attachments → Microphone for voice
  messages, the recorder follows Bluetooth headset connections and disconnections during a voice
  message. This has been tested with simulated device events. Actual audio switching still needs
  verification on a Bluetooth headset.

## 0.8.0-beta.3

### Interface
- Choose or remove your profile time zone from the account details menu. One-to-one chats can
  use a contact's profile time zone for the night-time hint, with device time as a fallback.
- While messages are selected, a long press on the text of a selected message selects part of
  it, with Copy and Select all, as in Telegram.

### Fixes
- A backup export that fails or is cancelled deletes its file instead of leaving a truncated
  backup that a restore would offer; a second export within the same minute no longer
  overwrites the first.
- A message a group moderator removed while the app was offline disappears when the app
  catches up from the room's archive, not only when the removal arrives live.
- Restoring a backup no longer crashes when the system has already forgotten the finished
  restore job.
- In an OMEMO-encrypted reply, the unencrypted quote range may hide only the quoted lines at the
  start of the decrypted text, never what the sender wrote.
- Opening a search result shows a message if the app could not jump to it in the chat.

### Protocol
- The published list of supported XEPs (`tatrak.doap`) declares 15 extensions the app already
  used (among them XEP-0059, 0060, 0077, 0203, 0297, 0317, 0359 and 0455) and the current versions
  of 34 others whose requirements the code already meets.
- A group chat is no longer rejoined when the self-check fails only because a remote server cannot
  be reached (XEP-0410 1.1.0).
- Call relay servers announced without a port are used with the standard port (XEP-0215 1.0.0).
- XEP-0424 Message Retraction is declared at 0.6.0 (partial: the reason and the max-age limit are
  not supported, and an OMEMO message with an unencrypted delete marker is still shown).
- A file shared with XEP-0447 alone (without the older OOB link) is shown as a file instead of
  its fallback text. The size, the sender's file name and description are shown before the
  download (unencrypted messages). A message with several shared files (up to 10) shows them in
  one bubble: photos as a grid, other files as rows, the caption under them.
- Several picked photos, videos and files go out as one album (up to 10 files each) in unencrypted
  one-to-one chats with HTTP upload, in the XEP-0447 shape Dino uses: one message names the files,
  then one message per file brings its link (with the link as the body, so older clients still see
  every file). Every upload finishes before anything is sent; one failed upload fails the album and
  Retry uploads only what is missing. Albums in that shape are received in chats and groups; a file
  whose link has not come yet shows "Waiting for the sender". Encrypted chats, groups, voice
  messages and locations keep one message per file.
- Message Styling follows XEP-0393 1.1.1. Both chat views parse quotes and fenced code in source
  order, so a fence inside a quote ends with that quote and a greater-than sign inside a code
  block stays text. Private-message labels leave styling intact. Edit history honors the sender's
  `<unstyled/>` setting for each saved version.
- A file download that is cancelled, or whose message is deleted, while it waits to start no
  longer runs later and saves the file.
- A "delete for everyone" message carries its own message id, as XEP-0424 0.6.0 asks.
- A "delete for everyone" that names an edited version of a message deletes the whole message
  (XEP-0424 0.6.0); before, it was never applied. In a group chat a public "delete for everyone"
  no longer deletes a private message, nor a private one a public message. An OMEMO message is
  not deleted this way, since the link from an edit to its message is not encrypted.
- A "delete for everyone" that came before the edit it names deletes the message when the edit
  arrives.
- A group moderation whose notice comes as plain text deletes the message instead of showing the
  text; any other "delete" message that cannot be applied is no longer shown (XEP-0424), except
  for OMEMO messages, whose unencrypted delete marker may have been added in transit.

### Test server
- The test Prosody server loads `muc_moderation`; `muc_react.py` runs in the container, can
  moderate a message and creates a missing room persistent.

## 0.8.0-beta.2

0.8.0-beta.1 was tagged but not published; this beta carries its changes with the review fixes.

### Interface
- A tap on a reply quote whose original is not loaded yet loads older history until it reaches
  that message and shows it, the way opening a search result does; if it cannot, the app says so.
- The contact chooser (inviting to a group, sharing with a new contact) is drawn in the new
  design: picked contacts show as chips under the top bar, each row has a round check mark, and
  the top bar counts the selection.
- The account choosers (for a profile picture and for an `xmpp:` link) and the classic chat
  view's reaction picker are drawn in the new design.
- Call buttons follow Telegram: during a call all buttons, hang-up included, are one row of
  equal circles; while ringing, accept and decline are two equal larger circles placed higher.
- Voice messages show a waveform, as in Telegram: the app reads it from the audio file once
  (XMPP carries none) and keeps it in memory; a file it cannot read, or one longer than ten
  minutes, keeps the plain progress bar.
- Reaction chips show the avatars of who reacted instead of the count, as in Telegram: always in a
  one-to-one chat, in a group while the message has at most three reactions.

## 0.7.0

### Interface
- About names TMelik as the copyright holder instead of CyberHayq.
- With floating bars, the "@" mention list is opaque: a message bubble behind it no longer shows
  through as a white band across the names.
- The time in a bubble with a reply quote, a sender name or a caption sits at the bubble's right
  edge (left in right-to-left languages), as in Telegram, instead of right after a short text.
- Profile in the floating bar opens the account's own profile instead of Settings: the account the
  app is filtered to, or the only one; under "All accounts" it opens the account list. Settings in
  the classic bar still opens Settings.
- Switching between Chats, Contacts and Calls in the bottom bar is smoother: a page once opened
  stays ready, so the slide no longer drops frames at its start.

## 0.7.0-beta.1 (pre-release)

### Interface
- Pulling down the hidden archive is a little heavier, as in Telegram.
- Appearance has "Search at the top" for floating bars: the chat list's search button moves to
  the top bar, as without floating bars, and the tab pill takes the bottom bar's whole width.
- On the first folder, a swipe back along a scrolled folder row scrolls the row instead of opening
  the side menu; the menu opens once the row is at its start.
- Profile in the floating bar (Settings in the classic bar) opens the same settings screen as the
  side menu, sliding up from the bottom, instead of a settings tab of its own; the Saved
  messages row of that tab is gone (the side menu keeps it).
- A few chat folders share the width of the folder row instead of crowding on the left, as in
  Telegram; many folders still scroll.
- Side menu → Media shows the photos, videos, files and audio of all chats in one place, newest
  first; each file names its chat, and the viewer swipes through the media of every chat.
- The chat list names each account with a connection problem (a wrong password, a server not
  found) and opens that account when tapped; ordinary reconnecting only changes the title to
  "Connecting…", so the list does not move. Disabled accounts and accounts outside the selected
  filter do not contribute.
- Failed outgoing messages offer an inline Send again action using the existing retry rules;
  cancelled messages and messages still sending do not show the shortcut.
- Global message search identifies the account when searching across multiple accounts, including
  chats with identical names. Search within one chat remains compact.

### Calls
- In a video call the camera button stays left of the microphone, where it was in the voice
  call, and the camera flip takes the speaker's place, so no button jumps sides when video starts.
- The microphone, and in a video call the camera, can be switched off while the call is still
  ringing or connecting; the call starts with that choice.

## 0.6.0

### UnifiedPush
- Settings → UnifiedPush lists the apps registered with Tatrak as a UnifiedPush distributor
  (issue #15): app icon and name, package, whether the app has its endpoint ("connected" or
  "waiting for an endpoint", "app not installed" for a registration left behind) and how many
  notifications Tatrak passed to it. A tap asks, then disconnects the app, which is told it was
  unregistered.
- Turning the distributor off now tells every registered app it was unregistered, not only the
  first one, and no longer deletes a registration made at that moment without telling the app.
- An app that unregisters while its endpoint is being renewed no longer gets the new endpoint.

### Calls
- A voice call shows a camera button left of the microphone, as in Telegram: it turns the video
  on (the other side accepts or declines), in place of the item in the menu. It appears when the
  contact's app supports adding video to a call.
- The round call buttons no longer have a shadow showing through their translucent fill.

### Shared media
- The media browser's tabs (Media, Files, Audio) change with a horizontal swipe, as in Telegram.

### Chat
- Glass style: the chat header's pill with the avatar and name fills the width between the back
  button and the buttons on the right, so long names are cut later; the whole pill opens the profile.

### Developer tooling
- The Appium/pytest QA suite (`tools/qa/`) is no longer published in this repository; it stays
  in the development repository.

## 0.6.0-beta.8 (pre-release)

### Voice messages
- Settings → Attachments → "Microphone for voice messages" (issue #11): "Headset (if connected)"
  records voice messages through a Bluetooth headset's microphone, as in Telegram. Default is the
  built-in microphone. The recording waits for the headset microphone ("Connecting headset…"),
  at most 4 seconds, then falls back to the built-in one; letting go before then records
  nothing. Not yet tested with a real headset.
- A voice message that could not start in encrypted form no longer switches the device to
  unencrypted recording for good: every recording tries the encrypted way first, and the
  unencrypted fallback is used only when it fails again and the warning was accepted.

### Fixes
- Sticker packs from a link: only HTTPS links and images are accepted (no redirect to plain HTTP),
  and the stickers are downloaded one at a time, so a large pack no longer fills the memory.

## 0.6.0-beta.7 (pre-release)

### Interface
- Chat: the video call button moved from the top bar to the "⋮" menu, as in Telegram. Settings →
  Appearance → "Call buttons in a chat" puts the audio call (default), the video call or both on
  the bar; the other call stays in the menu.
- Chat with blur under the floating bars: the messages dim under the composer, as in the chat
  list and in a chat without blur.

## 0.6.0-beta.6 (pre-release)

### Fixes
- Chat folders: creating a folder while the chat list was open could crash the app.
- Chat folders: the tab indicator follows the finger while swiping between folders instead of
  jumping when the swipe ends; with "All" the only tab left, the tab bar is hidden.

## 0.6.0-beta.5 (pre-release)

### Calls
- Beta: calls to phone numbers through a phone gateway such as JMP from the system Phone app
  (issue #9). With a gateway in the contacts, Tatrak offers once to set it up; the Phone app then
  offers it next to the SIM card, rings the gateway's incoming calls and sends the dial pad's
  tones (DTMF). Settings → Notifications → "Calls from the Phone app (beta)" and "Incoming
  calls through the Phone app". Not yet tested with a real gateway.

### Interface
- Own chat folders (issue #14): Settings → Chat folders creates folders of hand-picked chats
  (archived ones included) that show as tabs after "All". The built-in Personal, Groups and Unread
  can be hidden and brought back ("Recommended"), and every tab after "All" can be reordered by a
  long press and drag. A long press on a tab edits, hides or deletes it; selected chats can be
  added to folders from the "⋮" menu ("Add to folder"). Deleting a chat, closing it or leaving
  the group removes it from its folders.
- Settings → Appearance → "New chat button" hides the round new-chat button on the chat list
  (on by default); with it hidden, Contacts in the menu opens the full new chat screen (groups and
  channels included).

### Fixes
- The emoji list for a reaction ("+" in a message's reactions) scrolls again; the sheet no longer
  takes the drag. It now closes by a tap outside it or Back, not by a swipe down (issue #12).
- Commands: the buttons of a command step wrap to a second line when they do not fit, instead of
  squeezing the last one into a column of letters, and the hidden "Action" field of custom buttons
  (JMP) is no longer shown as a value (issue #8).
- With one account chosen in the account switcher, the chat's top bar no longer names the
  account; it does only under "All accounts", as the chat list does.

## 0.6.0-beta.4 (pre-release)

### Interface
- The call list's tabs (All, Incoming, Outgoing, Missed) switch by a sideways swipe too, as
  the chat folders do; each tab keeps its own scroll position.
- With several accounts, "All accounts" shows which account each chat belongs to: a small account
  avatar on the corner of the chat avatar, the account name in grey, both, or nothing
  (Settings → Appearance → "Account in the chat list", the avatar by default). TalkBack reads the
  account. Inside a chat the top bar names the account ("Work · online") whenever more than one
  account exists.
- On dark outgoing bubbles the "read" checks are white instead of light blue.
- Private groups show who has read a message as small avatars under it (up to three, then "+N");
  a tap lists the readers. Settings → Appearance → "Read marks in groups" also offers the old text
  row, or nothing in the chat and "Read by N" with the avatars as the first line of an own
  message's menu (as in Telegram). An own group message shows the read check as soon as one member
  has read it.
- Armenian translation uses native terms: «այլագիր» for "code", «սկզբնագիր» for "source code",
  «արտոնագիր» for "licence", «ցուցադրիչ» for "screen", «բնագիր» for "text", «փոխադրման անվտանգություն» for "transport
  security" and «շարժում» for the chat list's animations.

## 0.6.0-beta.3 (pre-release)

### Interface
- The update dialog shows the notes of every release you skipped, newest first, each under its
  version, not only the newest one; with Beta versions off this includes the betas before the
  offered release, whose notes the release itself does not repeat.

## 0.6.0-beta.2 (pre-release)

### Interface
- The update dialog shows the release notes formatted (headings, bullets, code) instead of the
  raw Markdown text with lines broken mid-sentence.
- The Saved Messages avatar in the chat list is Telegram's blue with a white bookmark in every
  theme; on light accent colours the bookmark used to turn dark.
- Floating bars: lists and messages stay visible under the bottom bar and fade out, as in Telegram,
  instead of ending above it on a plain band.
- Under "All accounts" the floating bar's Profile shows the "All accounts" icon from the account
  switcher instead of the first account's avatar.

## 0.6.0-beta.1 (pre-release)

### Interface
- A long press on a reaction shows who reacted, in a bottom sheet with a tab per emoji; in a group a
  tap on another person's row opens their participant menu (public issue #10).
- "Saved messages" is always reachable: a permanent entry in the side menu (after Calls) and at
  the top of the Profile tab opens the chat with yourself, created if needed; with several
  accounts under "All accounts" it asks which account. Each newly added account gets this chat
  pinned once, at its first sign-in; unpinned or deleted, it is not brought back (public issue
  #6).
- Voice messages keep playing when you leave the chat (public issue #7, step 1): a bar under
  the top bar of the chat list, the other tabs and every chat shows the playing message, with
  play/pause, the speed (1×, 1.5×, 2×, remembered), close, and a tap that opens the chat at the
  message. Playback stops when the message, its file, its chat or its account goes away, and
  pauses when headphones are unplugged.
- Voice messages keep playing in the background (public issue #7, step 2a): with the screen off
  or another app open, a notification and the system media controls (lock screen, headset
  button, Bluetooth) show "Voice message" with play/pause, seek and close; swiping Tatrak away
  closes a paused message and lets a playing one finish.
- Ad-hoc commands (XEP-0050, public issue #8): in a chat whose contact, group or server offers
  commands, a "Commands" button by the input field opens their list, like a bot menu; a command
  runs as a full-screen form (XEP-0004 fields, keyboards from XEP-0122 datatypes, results as cards,
  a single choice as buttons). Back or another chat cancels the command, asking first when a field
  was edited. A command listed on another domain than the chat's is shown greyed out and does not
  run.

### Upstream
- Tatrak now includes the fixes of Conversations 2.21.1-2.21.5 (OMEMO, TLS trust, Jingle file
  transfer and SOCKS5, group chat join, backup import, partial downloads in the cache).
- Login with OAuth: on a server that asks for it, the account screen opens the server's login page
  in the browser and comes back to Tatrak.
- New opt-in setting "Use Google push as fallback" (Settings → Privacy), off by default and
  available only with Google Play services: wakes the app through Google's push service if
  battery saving stops the background connection.
- An "always" decision to trust a server certificate is now kept on the first connection too.

### Developer tooling
- Add the Appium/pytest QA suite under `tools/qa/`: nine regression cases, three smoke cases,
  fixture helpers, pinned test-tool dependencies, run instructions and recorded emulator results.
- QA suite: Appium 3.1.0 -> 3.9.1 for the security fixes in its dependency tree.

### Fixes
- Calls: fixes for hanging up while the other side answers, for calls placed or cancelled during
  a reconnect, and for the call screen keeping the display on.
- Photo viewer: panning a zoomed photo no longer jumps to the next or previous photo when the
  pan reaches the photo's edge; the photo stops there, and a new swipe from the edge turns the
  page.
- Message previews in the chat list and notifications no longer fail on some sender names.
- In-app update: if the system refuses to start the installation (a device policy, a revoked
  permission to install apps), Tatrak says the update failed instead of closing.
- Backup import refuses a backup file with anything after its contents.
- In-app update on Android 9: a genuine update was always refused as "wrong signature", because
  Android 9 reads a downloaded file's signature only when asked the old way; it is now asked both
  ways.
- In-app update on Android 15 and later: if you left Tatrak while the update was being prepared,
  the system's confirmation never appeared and the dialog kept waiting. The installer's answer now
  comes to Tatrak in the background and the confirmation opens when you return.
- In-app update: a failed installation no longer leaves an unfinished installer session behind
  (enough of them made later attempts fail), and more installer and connection errors, a missing
  system screen for allowing installs, or a missing confirmation now show "Update failed" instead
  of closing Tatrak or waiting forever.
- Work that finishes after a delay (a picked photo, file, contact or location, a camera shot, the
  "Send N files?" question of a share, a send waiting for the key-trust screen) could go to another
  chat if one opened meanwhile, for example from a notification in the two-pane layout. It now
  belongs to the chat it started in; when another chat is open by then, it is not sent and a
  notice says so. The same holds for files waiting in the composer when Android restarts the app,
  and for a camera, video or contact request answered after a permission question. Tapping the
  same picker again, or sending another message that needs the key check, while the earlier one
  has not answered yet now says so instead of replacing it.
- "Clear chat history" names the chat, closes when a notification opens another chat in its
  place, and never clears a chat other than the one on screen, on both chat screens (the classic
  one shows OpenPGP chats).
- Rotating the media browser while it counts the files to delete no longer crashes it.
- Deleting an account also deletes the files of its closed chats; before, only the files of the
  chats still in the list went.

## 0.5.2

Built from the `release-0.5` branch: 0.5.1 plus only the update dialog's notes fixes of
0.6.0-beta.2 and beta.3.

### Fixes
- The update dialog shows the notes of every release you skipped, newest first, each under its
  version, not only the newest one; with Beta versions off this includes the betas before the
  offered release, whose notes the release itself does not repeat.
- The update dialog shows the release notes formatted (headings, bullets, code) instead of the
  raw Markdown text with lines broken mid-sentence.

## 0.5.1

### Fixes
- Restoring a backup opened from another app no longer reads a file that belongs to Tatrak
  itself: a link into Tatrak's own storage or file providers is refused as "not a backup file".
  Backups opened from a file manager or chosen in Tatrak are unaffected.
- A long press on a chat's avatar opened the chat preview, and moving the same finger to the right
  then pulled out the side menu (in the archive: went back to the chat list). A finger held still
  until the long press now belongs to the preview or the selection, not to the swipe.
- Dynamic colors: if the phone's wallpaper palette pairs a light outgoing bubble with light text,
  or a dark one with dark text (seen on some phones, issue #4), the text, time and icons in your
  own messages switch to a colour that can be read. Palettes that were already readable are
  unchanged.

### Interface
- Dark theme: in Settings, the Settings tab, contact and group profiles, the gaps between the groups
  of rows and the empty space below them are now darker than the rows, as in Telegram, instead of
  lighter; the screen reads as one piece.

## 0.5.0

### Fixes
- A file shared into Tatrak while the app had to redraw itself (for example right after a change of
  the style or accent) opened the chat without asking to send the file; the question now comes back.
- After a full restore of a monocles chat backup, encrypted messages to a contact whose OMEMO key
  the restore left out could not be sent ("unable to send encrypted messages"). The restore now
  leaves out all old OMEMO sessions of such a contact, and unreadable or oversized ones (the
  contact's other keys and their trust stay); Tatrak sets up new sessions when the contact's
  devices and their keys are available. Opening the chat fetches the device list of a contact
  that has trusted keys but no known device. A key the restore left out has to be verified anew,
  as the restore preview says.

### Interface
- Floating bars: the folder tabs and the bottom tab bar are smaller, in Telegram 13's sizes (a 36 dp
  folder bar with 14 sp titles, a 56 dp tab bar with 12 sp labels).
- The chat preview (long press on a chat's avatar) opens into the chat as in Telegram: a tap makes
  the card the full chat at once with a short bounce, and the chat stays where the card was
  scrolled. The dim behind the card is Telegram's lighter one. With the list and a chat side by
  side (large screens) there is no preview: a long press on the avatar selects the chat, as in
  Telegram on tablets.
- Account switcher: a disabled account stays in the list, greyed out with "Disabled" under its
  name, and "All accounts" shows whenever there is more than one account. Choosing a disabled
  account shows its chats, contacts, calls and profile; New chat, adding a contact and sharing
  then offer the enabled accounts, since a disabled account cannot send. A contact of a disabled
  account opens its existing chat or its details, and sharing never offers a disabled account's
  chat. The switcher's list scrolls when it does not fit above the bar.

### Translations
- Armenian: contacts, contact list, contact details, address book and server use native
  terms (կապի անձ, Կապեր, Կապերի ցանկ, Կապի տվյալներ, Հասցեագիրք, սպասարկիչ), as do interface,
  automatic and airplane mode (Միջերես, ինքնաշխատ, Թռիչքային դրություն), in both orthographies;
  the traditional orthography no longer mixes in reformed spellings.

## 0.4.0

Everything in 0.4.0-beta.1 below, and:

### Translations
- Added Eastern Armenian in Soviet and traditional orthographies.

### Interface
- Settings > Language chooses the app language apart from the system one, on every Android
  version (Android 13+ keeps it in sync with the system's per-app language). The XMPP service's
  notifications (messages, calls, failed deliveries, the foreground notification) follow it too;
  their channel names change at once on Android 8-12 and at the next start of the service on
  Android 13+ or after a change of the system language. On Android 8-12 a few other texts (backup import progress, storage
  recovery, toasts from background work) stay in the system language.
- Chats, Contacts, Calls and Profile are tabs under the bottom bar: a tap slides to the tab, the
  bar stays in place, Back returns to Chats (as in Telegram).
- A chat opens and closes as in Telegram: a short fade with a small shift; the list stays still.
  The swipe back still drags the whole chat under the finger.
- Account switcher: a long press on Profile in the floating bar shows the accounts with their
  unread chats; choosing one shows only that account's chats, contacts, calls and profile, until
  "All accounts" is chosen. Notifications still come from every account.
- A tap inside the chat preview (long press on a chat's avatar) opens the chat without the list
  flashing between the two.

### Chat
- A reply to a photo or video shows its thumbnail, in the quote and in the reply bar above the
  text field.
- A tap on a participant's avatar in a group, or on a row of the participants list, opens the
  participant menu (profile, write to them); a long press mentions them.
- "Send private message" from the participant menu stays in the chat: a bar over the text field
  names the participant; its X goes back to writing to the group and discards what was written for
  the participant. A private message is text only (with a reply); files, stickers and voice
  messages go to the group. Replying to a private message answers it privately. Leaving the chat
  ends the private message.

### Updates
- "Beta versions" in Settings → Updates (off by default): the update check also offers GitHub
  pre-releases, and a newer beta is offered to a beta install (0.4.0-beta.2 after 0.4.0-beta.1).

## 0.4.0-beta.1 (pre-release)

### Interface
- Long press on a chat's avatar in the chat list shows the chat without marking it read; a tap
  opens it, a tap outside closes it (as in Telegram).
- Frequently used reactions as a second row in the message menu.
- The block list, the profile picture, changing your or a group's picture and a message's edit
  history are drawn in the new interface.

### Chat
- Every confirmation of a destructive action (delete, clear history, leave, block, disable an
  account and others) says what is deleted where, who sees it and whether it can be undone; the
  chat menu's Archive hides the chat in the archive with Undo.
- Status rows as in the classic screen: do-not-disturb, the contact's night time, who has read up
  to a message in private groups, and a "Read by" list in the message info.
- Every notice of the classic chat (disabled account, blocked contact, add back, group errors,
  OpenPGP, message from a stranger) as a bar with its action.

### Calls
- Fixes in call setup after a reconnect and on the call screen.

### Updates
- The app checks the GitHub releases for a newer version once a day (on by default, never while
  Tor is on, off in Settings → Updates), shows the release notes, downloads the APK for the
  device and installs it only when it carries Tatrak's release signature.

## 0.3.0

### Interface
- Floating bars, as in Telegram 13: in the chat list the top bar and a new bottom tab bar (Chats,
  Contacts, Calls, Profile, search) float over the list; in the chat the header, the pinned bar and
  the composer float over the messages. A setting of its own, with any style.
- Blur under the floating bars on Android 12 and later: Frosted (checked for contrast) or Clear,
  like Telegram.
- Three new styles: Glass, Warm Glass and Tinted Glass (tinted with the accent).
- The settings pages are drawn in the new interface.
- Side menu stays open on a theme toggle; incoming and outgoing tabs in the call list.
- Archive pull as in Telegram, with a hint on the first archived chat.

### Chat
- Select several messages, as in Telegram: copy, forward, delete.
- A "Message info" sheet with send and receive times and the encryption.
- The attach menu opens in place of the keyboard and can share a contact.
- The chat slides in once its messages are laid out, and the list no longer jumps after a send.
- Delivery status icons keep one slot, so the time does not shift.

### Fixes
- OMEMO reactions sent with an encrypted fallback (Cheogram) no longer show as messages.

## 0.2.0

First public Tatrak release (0.1.0 was never published), based on Conversations 2.21.0. Changes compared to Conversations 2.21.0:

### Privacy and security
- Message history and UnifiedPush databases encrypted on the device with SQLCipher.
- Attachments, voice messages, camera captures, avatars, wallpapers and sticker packs stored
  encrypted. The key is random and wrapped by the Android Keystore; no app passcode yet.
- End-to-end and transport encryption (OMEMO, OpenPGP, TLS) unchanged from Conversations.
- The message menu shows how a message was encrypted: OMEMO with the key's trust and fingerprint
  (tap to open the key list), OpenPGP or clear text.
- Crash reports are off by default (Tatrak has no crash report address).

### Interface
- New Telegram-style interface (Jetpack Compose) for the chat list and the chat screen; the
  classic Conversations chat view remains as a fallback.
- Chat folders: All, Personal, Groups, Unread.
- Archive that keeps chats active; an unmuted chat returns to the list on a new message.
- Multi-select in the chat list: pin, mute, mark read, archive, delete.
- Swipe back from a chat to the list.
- Nine accent colours, a night background (blue-grey, graphite or AMOLED black) and chat
  wallpapers.
- Round or square avatars.
- Hold-to-record voice messages, attachment sheet and emoji panel.

### Messaging
- Replies with swipe to reply (XEP-0461), Telegram-style (swipe left) or Signal-style (swipe right).
- Delete for everyone (XEP-0424).
- Sticker packs: import, share and send.
- Last seen of offline contacts (XEP-0012).
- Sent and received times in the message menu.
- Faster message search.
- Import of monocles chat backups; Tatrak backups can include media.
- Backup restore lets you choose what to take of the OMEMO state: everything, contacts' trust
  only, or nothing.
