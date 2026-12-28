# <img src="art/tatrak/tatrak_logo.svg" width="40" alt="Tatrak logo" /> Tatrak

**An Android messenger for the open XMPP network, with encrypted local storage and a modern interface.**

[![Licence: GPLv3](https://img.shields.io/badge/licence-GPLv3-blue)](LICENSE)
[![Reproducible build](https://img.shields.io/badge/build-reproducible-brightgreen)](knowledge/build/build-setup.md)

Tatrak brings a familiar, Telegram-style experience to the open XMPP network. Your message history
and media are stored encrypted on your phone, and your chats are protected by established OMEMO
and OpenPGP end-to-end encryption.

[![Download for Android](https://img.shields.io/badge/Download_for_Android-146C43?style=for-the-badge&logo=android&logoColor=white)](https://github.com/CyberHayq/Tatrak/releases/latest)

Android 8.0 or newer. Choose the `arm64-v8a` APK for most modern phones.

[All releases](https://github.com/CyberHayq/Tatrak/releases) ·
[Get started](#-get-started) · [Features](#-features) · [Security](#-security) ·
[Build](#-building-from-source) · [Report an issue](https://github.com/CyberHayq/Tatrak/issues)

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="200" alt="Keep your chats in order: Tatrak chat list with folders, floating bars and a contact typing" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" width="200" alt="Talk freely, privately: an OMEMO-encrypted chat in dark theme with a photo, a reply and a reaction" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" width="200" alt="Bring everyone together: a family group with names, a photo, reactions and a mention" />
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" width="200" alt="Make it yours: Appearance settings with style cards and floating bars" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" width="200" alt="No phone number, any server: the welcome screen" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" width="200" alt="Conversations and monocles backups: the backup restore list" />
</p>

## 🎯 Our goals

- 🙂 **XMPP for everyone.** Messaging on the open XMPP network should feel as simple as any
  popular messenger: no jargon and no manual setup to get started.
- 🧰 **Nothing taken from advanced users.** Power features stay, and it becomes easy to bring
  friends and family over.
- 🔐 **Secure by default.** End-to-end encryption and encrypted local storage are on from the
  start, not options to find.
- 🤝 **Compatible.** Standard XMPP, any server, and conversations with people on other clients,
  as far as the protocol allows.

These are the directions we work in; the [development status](#-development-status) shows how far
each one has come.

## 🤔 Why XMPP

XMPP is an open standard for messaging, run by many independent providers that talk to each other,
much like email. Pick a provider or run your own server, sign up without a phone number, and write
to people who use other XMPP apps.

Tatrak brings the modern messenger experience to this ecosystem and keeps your chats encrypted on
your phone.

|  | **Tatrak (XMPP)** | **Telegram** | **WhatsApp** | **Signal** |
|---|:---:|:---:|:---:|:---:|
| Sign up without a phone number | ✅ | ❌ | ❌ | ❌ |
| Not run by a single company | ✅ | ❌ | ❌ | ❌ |
| Run your own server or pick a provider | ✅ | ❌ | ❌ | ❌ |
| End-to-end encryption by default | ✅ ¹ | ❌ ² | ✅ | ✅ |
| Local message database encrypted by the app ³ | ✅ | ❌ | ❌ | ✅ |
| Open-source app with verifiable security | ✅ | ✅ | ❌ | ✅ |

¹ For one-to-one chats and private groups when the other person's app supports OMEMO; public group
chats are not end-to-end encrypted.
² Only "secret chats", which are one-to-one and not the default.
³ In addition to Android's own storage encryption.

## 🧩 Tatrak and other XMPP apps

Tatrak is built on Conversations and keeps its protocol and encryption code, with minimal changes
and added hardening. On top of it, Tatrak adds:

- **A Telegram-style interface:** chat folders, an archive, swipe to reply, swipe back to the chat
  list, wallpapers and accent colours.
- **Encryption on the phone:** the message database and every attachment, voice messages
  included. Conversations stores both unencrypted.
- **Replies, delete for everyone and sticker packs**, which Conversations does not offer.

The [comparison with other XMPP apps](docs/messenger-comparison.md#xmpp-client-comparison) also
covers Cheogram, monocles chat, Prav and Axichat.

## ✨ Features

- 🔒 **Encrypted local storage.** Message history is stored in a SQLCipher database. Attachments,
  voice messages, camera captures, avatars, wallpapers and sticker packs are stored encrypted.
- 🛡️ **End-to-end encryption.** OMEMO and OpenPGP.
- 💬 **Organised conversations.** Built-in All, Personal, Groups and Unread folders and your own
  folders of chosen chats, with archive, pin, mute and actions for several chats at once.
- 🎙️ **Voice and media.** Hold-to-record voice messages, an attachment sheet, a choice of camera app and an emoji panel.
  On Android 10 and newer, voice messages are encrypted during recording without being written
  to disk in plaintext.
- 🎨 **Personalisation.** Light and dark themes, accent colours and chat wallpapers. The default
  style is Glass with floating bars, with a highlighted rim on Android 12 and later. Personal chats
  can display the contact’s local time above the composer when available.
- 🌐 **Multiple accounts and group chats.** Connect to a standard XMPP provider or host your own
  server, and communicate with people on other servers.
- 🔔 **UnifiedPush notifications.** Push notification support without a Google account; Tatrak
  can also wake other apps as a UnifiedPush distributor and lists the apps registered with it.
- 💬 **Everyday messaging.** Replies, reactions, read marks in groups, editing, delete for
  everyone, sticker packs, scheduled messages, search across conversations, and encrypted audio
  and video calls.
- 💾 **Backups.** Back up your chats, or bring them over from a Conversations or monocles chat
  backup.
- **Activity.** Find contact requests, group invitations and account problems in
  one filterable list. Joining from an invitation requires a tap, with an address disclosure
  warning for open, non-anonymous rooms.

Some of these features are still being tested; the [development status](#-development-status)
shows which. What works also depends on your XMPP server and on the apps the people you talk to
use.

## 🚀 Get started

1. **Install Tatrak.** Download the APK from [GitHub Releases](#-download).
2. **Get an XMPP address.** Sign in with an address you already have, or create one at a public
   provider: [providers.xmpp.net](https://providers.xmpp.net) lists providers and rates how well
   they suit new users. You can also run your own server.
3. **Add your friends.** Share your address (it looks like an email address, `name@provider`) or an
   invite link, see below.

## 👋 Bring your friends

- **Invite links.** If your provider supports invitations, the Profile page offers "Invite to
  server": your friend gets a link that sets up an account and adds you as a contact.
- **Any XMPP app works.** Your friends do not need Tatrak: other platforms have their own XMPP
  apps, for example Monal on iPhone, and Gajim or Dino on the desktop.
- **No phone number to share.** People reach you by your XMPP address only.

## 📥 Download

Download the [latest stable release](https://github.com/CyberHayq/Tatrak/releases/latest).
Tatrak requires **Android 8.0 or newer**. Choose `arm64-v8a` for most modern phones or
`universal` if you are unsure which APK your device needs.
[Pre-releases](https://github.com/CyberHayq/Tatrak/releases) are available for testing.

You will need an XMPP account to use Tatrak. Choose an XMPP provider or use your own server.

**Updates.** Tatrak checks its GitHub releases for a new version once a day and checks the
release signature before it installs one. The check is on by default; turn it off, or opt in to
beta versions, under Settings → Updates. GitHub sees your IP address and the app version; there
is no check while Tor is on.

### Verify an APK

The release signing certificate has the following SHA-256 fingerprint:

```text
3bae017d66664f88502ab51a6868621c1f93fd47004b3666796d3cd9a6946d9b
```

Use `apksigner` from the Android SDK Build Tools to inspect a downloaded APK:

```sh
apksigner verify --print-certs <apk>
```

Compare the reported certificate SHA-256 digest with the fingerprint above. Release APKs are
reproducible and signed with one key; the build process is documented in the
[build setup](knowledge/build/build-setup.md). Tatrak is not on F-Droid yet.

## 🔐 Security

### Messages in transit

End-to-end encryption uses OMEMO and OpenPGP; connections use TLS, SASL and DNSSEC. This
protocol and encryption code comes from Conversations, a long-established XMPP client, with
minimal changes and added hardening.

### Data on your phone

The message database is encrypted with SQLCipher, and local media is stored encrypted.
Encryption keys are randomly generated and protected by the Android Keystore.

### 🛡️ What Tatrak protects, and what it does not

| Protected | Not protected |
|---|---|
| Message content from your provider and the network, in end-to-end encrypted chats | Your contact list, who you talk to and when: your provider sees this metadata |
| Your history and media at rest, if someone gets the phone's storage | Anyone who uses your unlocked phone: there is no app lock yet |
| Connections to your provider (TLS) | Public group chats and contacts whose apps do not support OMEMO |

### Audits and supply chain

- The encryption code Tatrak builds on was audited by Radically Open Security: an OMEMO analysis
  in [2016](https://conversations.im/omemo/audit.pdf) and a penetration test of the app it comes
  from in [2025](https://conversations.im/2025_audit_conversations.pdf). Tatrak's own code (local
  encryption, the new interface) has not been independently audited.
- No Google Play services and no known proprietary or tracking libraries: the source and the APK
  pass F-Droid's scanner.
- Release APKs build reproducibly from the public source.

Read more about [database encryption](knowledge/build/local-db-encryption.md) and
[attachment encryption](knowledge/protocol/attachment-encryption.md).

## 📊 Development status

Tatrak is under active development. **Verified** means implemented and checked on emulators;
**In testing** means implemented with validation still open. Broad testing on physical devices
is still pending. Planned features have no committed release dates.

<details>
<summary><b>Feature status: what is verified and what is in testing</b></summary>

| Feature | Status |
|---|---|
| Encrypted message database on the device (SQLCipher) | ✅ Verified |
| Encrypted storage for attachments, voice messages, avatars, wallpapers and sticker packs | ✅ Verified |
| Voice messages encrypted while you record, never written to disk in the clear (Android 10+) | ✅ Verified |
| Chat folders (All, Personal, Groups, Unread), archive, pin, mute, select several chats | ✅ Verified |
| Own chat folders: tabs of chosen chats, built-in folders hidden or reordered | 🧪 In testing |
| Chat screen, light and dark themes, accent colours and chat wallpapers | ✅ Verified |
| A chosen action for a swipe on a chat in the list: folders, archive, pin, read, mute or delete | 🧪 In testing |
| Drawing with a finger on an attached photo before sending it | 🧪 In testing |
| Swipe back one level from Settings, folders, calls, details, search, media, About, Activity and Invite to server | 🧪 In testing |
| Media, Files and Audio tabs in the chat list search, filtered by file name | 🧪 In testing |
| Videos play in the app's own viewer and start at once when opened from the chat (a setting also starts the ones you swipe to): pinch to zoom, a list of speeds from 0.5× to 2×; unzoomed, a double tap on the left or right side jumps 10 seconds and one in the middle zooms in, and a double tap on a zoomed video goes back to fit | 🧪 In testing |
| Optional time zone in each account's profile, used in one-to-one night-time hints | 🧪 In testing |
| Hold-to-record voice messages, attachment sheet, emoji panel | ✅ Verified |
| Replies, reactions, editing, delete for everyone, sticker packs, search across conversations | 🧪 In testing |
| Encrypted audio and video calls, call list | 🧪 In testing |
| Camera button next to the microphone during a voice call | 🧪 In testing |
| Backups, including import of monocles chat backups | ✅ Verified |
| Select several messages in a chat; chat preview on a long press of its avatar that opens into the chat as in Telegram | 🧪 In testing |
| Account switcher: show the whole app for one account, disabled accounts included | 🧪 In testing |
| Under "All accounts", each chat shows its account: avatar badge, name or both (Appearance) | 🧪 In testing |
| Corner rounding of message bubbles and floating bars, from square to round (Appearance) | 🧪 In testing |
| Frequently used reactions in the message menu; reactions show who reacted (avatars on the reaction, the full list on a long press) | 🧪 In testing |
| Notifications for reactions to your messages, removed when the reaction is taken back (Settings → Notifications → Reactions) | 🧪 In testing |
| Updates from GitHub releases inside the app (beta versions optional), release signature checked | 🧪 In testing |
| Private messages to a group participant from the chat (text and replies) | 🧪 In testing |
| App language chosen in the settings, on every Android version | ✅ Verified |
| "Saved messages" on the Profile page, pinned for every new account | ✅ Verified |
| Editable bottom bar (up to five items, Saved messages and Media included) and sideways swipes between its pages | 🧪 In testing |
| Voice messages keep playing outside the chat and in the background: a mini bar, a notification and the system media controls | 🧪 In testing |
| Waveform on voice messages, read from the audio file itself (the protocol carries none) | 🧪 In testing |
| Ad-hoc commands (XEP-0050): a Commands button in chats that offer them, with a form screen | 🧪 In testing |
| Calls to phone numbers through a gateway (JMP) from the system Phone app, incoming calls and dial pad tones included (beta) | 🧪 In testing |
| Bluetooth headset microphone for voice messages in Attachment settings, with switching during recording | 🧪 In testing |
| Media of all chats in one place (Profile → Media), each file with its chat | 🧪 In testing |
| Albums of up to ten photos and videos in one-to-one OMEMO chats | 🧪 In testing |
| Activity feed for contact requests, group invitations and account problems | 🧪 In testing |
| Who has the app open (a filled dot) and who is only online (a ring) in the chat list, the new chat screen and the chat header; "Show last seen" on by default for new installs | 🧪 In testing |

</details>

### 🗺️ Roadmap

<details>
<summary><b>Planned: app lock, simple sign-up, OMEMO 2 and more</b></summary>

| Feature | Status |
|---|---|
| Simple sign-up: a provider suggested for you, no jargon on the way | 🗓️ Planned |
| "Invite a friend" where people look for it: contacts, not only the Profile page | 🗓️ Planned |
| Plain words on the main screens ("address" instead of "JID") | 🗓️ Planned |
| A clear warning before a message goes out without end-to-end encryption | 🗓️ Planned |
| App lock (PIN or biometric) | 🗓️ Planned |
| Personal XMPP blogs (XEP-0277) | Shared text post links, following, and Subscriptions, Contacts and My blog feeds with live updates, unread counts, new post notifications and an author's older posts, and writing, editing and deleting posts with formatted text and long articles, from 0.9.0-beta.7. Photos, video, files, blog profiles, comments and sync between devices are planned. |
| Password mode for local encryption | 🗓️ Planned |
| OMEMO 2 | 🗓️ Planned |
| Group calls | ❓ Under assessment ([design RFC](docs/designs/group-calls.md)) |
| Post-quantum OMEMO | ❓ Under assessment |

</details>

For implementation notes and planned work, see the [roadmap](knowledge/project/roadmap.md).

## 🔧 Building from source

### Requirements

- JDK 25.
- Android SDK with compile SDK 37 and Build Tools 36.0.0.
- Accepted Android SDK licences and a configured SDK path (`ANDROID_HOME` or `local.properties`).

Use the Gradle wrapper included in the repository:

```sh
# Build an installable debug APK.
./gradlew assembleConversationsFreeDebug

# Run unit and Robolectric/Roborazzi screenshot tests.
./gradlew testConversationsFreeDebugUnitTest

# Build release APKs; unsigned unless signing.properties is configured.
./gradlew assembleConversationsFreeRelease

# The F-Droid variant: the same app without the in-app updater.
./gradlew assembleConversationsFdroidRelease
```

APKs are written to `build/outputs/apk/<variant>/`. The `conversationsFree` variant is
Tatrak; the upstream `quicksy` flavour is retained to simplify upstream merges and is not shipped.
The upstream `playstore` flavour is switched off until Tatrak is published on Google Play (its
sources stay in `src/*playstore*`; they need a `google-services.json`).

See the [build setup](knowledge/build/build-setup.md) for signing and reproducible release builds.



## 💬 Support and contributions

Report bugs and suggest improvements through the
[issue tracker](https://github.com/CyberHayq/Tatrak/issues); its templates ask for what a report
needs. Ask questions in [Discussions](https://github.com/CyberHayq/Tatrak/discussions), and report
vulnerabilities privately as [`SECURITY.md`](SECURITY.md) describes. The rules for issues and pull
requests are in [`CONTRIBUTING.md`](CONTRIBUTING.md).

Before starting a substantial contribution, open an issue to discuss the scope. Project design,
architecture and development guidance live in [`knowledge/`](knowledge/), starting with the
[project overview](knowledge/project/overview.md).
A source-based [comparison with other messengers](docs/messenger-comparison.md) is also available.

Tatrak is available in English, Russian and Armenian (Soviet and traditional orthography); more
languages are welcome.

## 🙏 Credits and licence

Tatrak is built on [Conversations](https://codeberg.org/iNPUTmice/Conversations) by Daniel Gultsch
and contributors. Parts of the chat list animations are ported from
[Telegram for Android](https://github.com/DrKLO/Telegram), licensed under GNU GPL v2 or later.

Tatrak is free software licensed under the [GNU General Public License v3](LICENSE).
