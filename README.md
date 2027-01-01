# <img src="art/tatrak/tatrak_logo.svg" width="40" alt="Tatrak logo" /> Tatrak

**An Android messenger for the open XMPP network, with encrypted local storage and a modern interface.**

[![Licence: GPLv3](https://img.shields.io/badge/licence-GPLv3-blue)](LICENSE)
[![Reproducible build](https://img.shields.io/badge/build-reproducible-brightgreen)](knowledge/build/build-setup.md)

Tatrak brings a familiar, Telegram-style experience to the open XMPP network. Your message history
and media are stored encrypted on your phone, and your chats are protected by established OMEMO
and OpenPGP end-to-end encryption.

The name is Armenian: *tatrak* (տատրակ) means "turtle dove".

[![Download for Android](https://img.shields.io/badge/Download_for_Android-146C43?style=for-the-badge&logo=android&logoColor=white)](https://github.com/CyberHayq/Tatrak/releases/latest)
[![Get it on F-Droid](https://img.shields.io/badge/Get_it_on_F--Droid-1976D2?style=for-the-badge&logo=fdroid&logoColor=white)](https://f-droid.org/packages/am.cyberhayq.chat/)

Android 8.0 or newer. F-Droid picks the right APK itself; on GitHub choose `arm64-v8a` for most modern phones.

[All releases](https://github.com/CyberHayq/Tatrak/releases) ·
[Features](#-features) · [Security](#-security) · [Protocol support](#-protocol-support) ·
[Architecture](#-architecture) · [Build](#-building-from-source) ·
[Report an issue](https://github.com/CyberHayq/Tatrak/issues)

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

## 👋 What it is

XMPP is an open standard for messaging, run by many independent providers that talk to each other,
much like email. Tatrak aims to make it as simple to use as any popular messenger, without taking
anything from advanced users: encryption is on from the start, and any standard server and other XMPP
apps work with it. Here is how it [compares with Telegram, WhatsApp and
Signal](docs/messenger-comparison.md#tatrak-and-the-big-messengers).

**To start,** install Tatrak and sign in with an XMPP address, or create one at a public provider
([providers.xmpp.net](https://providers.xmpp.net) rates them); no phone number is needed. Friends can
use any XMPP app, for example Monal on iPhone and Gajim or Dino on the desktop. If your provider
supports invitations, "Invite to server" in Profile makes a link that sets up an account for them.

## ✨ Features

- 🔒 **Encrypted on the phone.** The message database (SQLCipher) and the attachments, voice messages,
  avatars, wallpapers and sticker packs. On Android 10 and newer a voice message is never written
  to disk in plaintext, not even while you record it.
- 🛡️ **End-to-end encryption.** OMEMO and OpenPGP; encrypted audio and video calls.
- 💬 **Messaging.** Replies, reactions, editing, delete for everyone, read marks in groups, scheduled
  messages, sticker packs, hold-to-record voice messages, albums, and search across all chats.
- 🗂️ **Chat list.** Built-in and own folders, archive, pin, mute, actions on several chats at once, and
  an Activity list for contact requests, group invitations and account problems.
- 📝 **Blogs (XEP-0277), from 0.9.0.** Follow authors, read contacts' posts, and write your own with
  formatted text. Unread counts, and notifications if you turn them on. Posts are text only for now
  and are not end-to-end encrypted.
- 👥 **Accounts and servers.** Several accounts at once, group chats, any standard XMPP server, ad-hoc
  commands.
- 🔔 **Push without Google.** Tatrak keeps its own connection and can wake other apps as a UnifiedPush
  distributor.
- 🎨 **Look.** Light and dark themes, accent colours, wallpapers, floating bars, an editable bottom bar.
- 💾 **Backups.** Own encrypted backups, and import from Conversations and monocles chat.

Tatrak is under active development, and part of this is still being tested, mostly on emulators: see
the [status of each feature](docs/feature-status.md). What works also depends on your server and on the
apps your contacts use.

## 🧩 Tatrak, Conversations and monocles chat

Tatrak is a fork of Conversations. It keeps the protocol and encryption code with minimal changes and
added hardening, and replaces the interface. monocles chat is a separate fork, by way of Cheogram.

|  | **Tatrak** | **Conversations** | **monocles chat** |
|---|---|---|---|
| Interface | Jetpack Compose, Telegram-style | Views, Material 3 | Views, Material |
| Message database encrypted by the app | ✅ | ❌ | ✅ |
| Stored attachments encrypted by the app | ✅ | ❌ | ✅ |
| Own password for the database | planned | ❌ | ✅ optional |
| Replies, delete for everyone, stickers | ✅ | ❌ | ✅ |
| App lock | PIN and fingerprint, in development | ❌ | ✅ PIN |
| Archive that keeps the chat active | ✅ | ❌ | ❌ |
| Chat folders, built-in and own | ✅ | ❌ | ❌ |
| Scheduled messages | ✅ | ❌ | ✅ |
| Pinned messages | ❌ | ❌ | ✅ |
| Notifications for reactions | ✅ | ❌ | ✅ |
| Videos play in the app | ✅ | ❌ | ✅ |
| Blogs (XEP-0277) | ✅ text posts | ❌ | ✅ with media and comments |
| Channel binding required by default | ✅ | ✅ | ❌ |
| Stories | ❌ | ❌ | ✅ |
| Post-quantum OMEMO | ❌ | ❌ | ✅ own variant, not interoperable |
| Licence | GPLv3 | GPLv3 | AGPL-3.0 |

This comes from reading the source of each app, not from a hands-on audit. The [full
comparison](docs/messenger-comparison.md#xmpp-client-comparison) also covers Cheogram, Prav and Axichat.

## 📥 Download

For **Android 8.0 or newer**:

- **[F-Droid](https://f-droid.org/packages/am.cyberhayq.chat/)**: stable versions, updated by the F-Droid app. This build has no
  update check of its own. A new version can appear there some days after GitHub.
- **[GitHub](https://github.com/CyberHayq/Tatrak/releases/latest)**: `arm64-v8a` for most modern phones, `universal` if you are
  unsure. [Pre-releases](https://github.com/CyberHayq/Tatrak/releases) are there for testing.

Both are signed with the same key, so you can move from one to the other without losing your data, as long as the version is not
older than the one you have.

**Updates from GitHub.** The GitHub build checks the GitHub releases for a new version once a day and checks the
release signature before it installs one. The check is on by default; turn it off, or opt in to
beta versions, under Settings → Updates. GitHub sees your IP address and the app version; there
is no check while Tor is on.

## 🔐 Security

### 🛡️ What Tatrak protects, and what it does not

| Protected | Not protected |
|---|---|
| Message content from your provider and the network, in end-to-end encrypted chats | Your contact list, who you talk to and when: your provider sees this metadata |
| Your history and media at rest, if someone gets the phone's storage | Anyone who uses your unlocked phone: there is no app lock yet |
| Connections to your provider (TLS) | Public group chats and contacts whose apps do not support OMEMO |
|  | Blog posts: the servers of the author and of the readers can read them |

### How it works

- **In transit.** OMEMO or OpenPGP end to end, over TLS with SASL channel binding. This code comes from
  Conversations with minimal changes and added hardening.
- **On the phone.** The database is encrypted with SQLCipher and media files are encrypted separately.
  Keys are random and protected by the Android Keystore. Read more about [database
  encryption](knowledge/build/local-db-encryption.md) and [attachment
  encryption](knowledge/protocol/attachment-encryption.md).

### Audits and supply chain

- The encryption code Tatrak builds on was audited by Radically Open Security: an OMEMO analysis
  in [2016](https://conversations.im/omemo/audit.pdf) and a penetration test of the app it comes
  from in [2025](https://conversations.im/2025_audit_conversations.pdf). Tatrak's own code (local
  encryption, the new interface) has not been independently audited.
- No Google Play services and no known proprietary or tracking libraries: the source and the APK
  pass F-Droid's scanner.
- Release APKs build reproducibly from the public source.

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
[build setup](knowledge/build/build-setup.md).

## 📡 Protocol support

The main extensions, each checked against the code. ✅ supported · ◐ in part. A version is named where
Tatrak follows an older one than the latest.

| XEP | Status | Note |
|---|:---:|---|
| **Connection and login** | | |
| [0198](https://xmpp.org/extensions/xep-0198.html) Stream Management, [0352](https://xmpp.org/extensions/xep-0352.html) Client State Indication | ✅ |  |
| [0368](https://xmpp.org/extensions/xep-0368.html) Direct TLS | ✅ |  |
| [0386](https://xmpp.org/extensions/xep-0386.html) Bind 2, [0388](https://xmpp.org/extensions/xep-0388.html) SASL2, [0484](https://xmpp.org/extensions/xep-0484.html) FAST | ✅ |  |
| [0440](https://xmpp.org/extensions/xep-0440.html) Channel binding, [0474](https://xmpp.org/extensions/xep-0474.html) Downgrade protection | ✅ |  |
| [0077](https://xmpp.org/extensions/xep-0077.html) In-Band Registration | ✅ |  |
| [0379](https://xmpp.org/extensions/xep-0379.html), [0401](https://xmpp.org/extensions/xep-0401.html) Invitations | ◐ | the expiry of an invitation is not read |
| **Messages** | | |
| [0280](https://xmpp.org/extensions/xep-0280.html) Carbons, [0313](https://xmpp.org/extensions/xep-0313.html) Message Archive | ✅ | 0313 at version 0.6.3 |
| [0085](https://xmpp.org/extensions/xep-0085.html) Typing, [0184](https://xmpp.org/extensions/xep-0184.html) Receipts, [0333](https://xmpp.org/extensions/xep-0333.html) Displayed markers | ✅ |  |
| [0490](https://xmpp.org/extensions/xep-0490.html) Displayed Synchronization | ✅ | read state shared between your devices |
| [0308](https://xmpp.org/extensions/xep-0308.html) Correction, [0393](https://xmpp.org/extensions/xep-0393.html) Styling, [0444](https://xmpp.org/extensions/xep-0444.html) Reactions, [0461](https://xmpp.org/extensions/xep-0461.html) Replies | ✅ |  |
| [0424](https://xmpp.org/extensions/xep-0424.html) Retraction | ◐ | no reason shown, no age limit |
| [0425](https://xmpp.org/extensions/xep-0425.html) Moderation | ✅ | version 0.3.0 |
| [0191](https://xmpp.org/extensions/xep-0191.html) Blocking, [0377](https://xmpp.org/extensions/xep-0377.html) Spam reports | ✅ |  |
| **Encryption** | | |
| [0384](https://xmpp.org/extensions/xep-0384.html) OMEMO | ✅ | version 0.3.0, as in Conversations and monocles chat; OMEMO 2 is planned |
| [0454](https://xmpp.org/extensions/xep-0454.html) OMEMO media sharing | ✅ |  |
| [0027](https://xmpp.org/extensions/xep-0027.html) OpenPGP | ✅ | needs OpenKeychain |
| **Files** | | |
| [0363](https://xmpp.org/extensions/xep-0363.html) HTTP File Upload | ✅ |  |
| [0234](https://xmpp.org/extensions/xep-0234.html) Jingle File Transfer | ✅ |  |
| [0446](https://xmpp.org/extensions/xep-0446.html), [0447](https://xmpp.org/extensions/xep-0447.html) Stateless File Sharing | ◐ | unencrypted messages only; albums of up to ten files |
| **Calls** | | |
| [0166](https://xmpp.org/extensions/xep-0166.html), [0167](https://xmpp.org/extensions/xep-0167.html) Jingle audio and video, [0353](https://xmpp.org/extensions/xep-0353.html) Call invitations | ✅ | 0353 at version 0.3.0 |
| [0215](https://xmpp.org/extensions/xep-0215.html) External services (STUN and TURN) | ✅ |  |
| **Groups and profiles** | | |
| [0045](https://xmpp.org/extensions/xep-0045.html) Group chats, [0249](https://xmpp.org/extensions/xep-0249.html) Invitations, [0402](https://xmpp.org/extensions/xep-0402.html) Bookmarks | ✅ |  |
| [0410](https://xmpp.org/extensions/xep-0410.html) Self-ping, [0421](https://xmpp.org/extensions/xep-0421.html) Occupant ids | ✅ |  |
| [0084](https://xmpp.org/extensions/xep-0084.html), [0153](https://xmpp.org/extensions/xep-0153.html) Avatars | ✅ | 0153 is read; the server converts what Tatrak publishes |
| [0277](https://xmpp.org/extensions/xep-0277.html) Blogs | ◐ | text posts; no comments, photos or files |
| [0050](https://xmpp.org/extensions/xep-0050.html) Ad-hoc commands | ◐ | from a chat, forms with several steps |

Not supported: 0357 Push Notifications (it needs a push service such as Google's) and group calls.
All declared extensions are in [`tatrak.doap`](tatrak.doap); [XEP support](knowledge/protocol/xep-support.md)
compares them with eight other clients.

## 🧱 Architecture

- **The core is Conversations** (Java, `src/main/java/eu/siacs/conversations/`): one service holds the
  connections, and the protocol and encryption code stays [as close to upstream as
  possible](knowledge/decisions/security-untouched.md).
- **The new code is Kotlin and Jetpack Compose** in `src/main/kotlin/am/cyberhayq/chat/`. The main screens
  are [fragments inside the existing activity](knowledge/decisions/ui-bridge-fragments.md), so navigation
  and intents keep working.
- **Drawing is kept apart from the service.** A background thread builds [immutable
  snapshots](knowledge/architecture/snapshot-source.md) of its state, and the [chat
  list](knowledge/architecture/chat-list.md) and [chat screen](knowledge/architecture/chat-screen.md) draw those.
- **Upstream releases are merged regularly;** the [merge policy](knowledge/decisions/upstream-merge-policy.md)
  keeps new code and resources in files of their own.
- **No server part.** Tatrak talks standard XMPP and needs nothing special from the provider.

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

## 🧭 Roadmap

Planned features have no release dates.

| Feature | Status |
|---|---|
| Simple sign-up: a provider suggested for you, no jargon on the way | 🗓️ Planned |
| "Invite a friend" where people look for it: contacts, not only the Profile page | 🗓️ Planned |
| Plain words on the main screens ("address" instead of "JID") | 🗓️ Planned |
| A clear warning before a message goes out without end-to-end encryption | 🗓️ Planned |
| App lock (PIN and fingerprint) | 🛠️ In development |
| Blogs: photos, video and files, blog profiles, comments, sync between devices | 🗓️ Planned |
| Password mode for local encryption | 🗓️ Planned |
| OMEMO 2 | 🗓️ Planned |
| Group calls | ❓ Under assessment ([design RFC](docs/designs/group-calls.md)) |
| Post-quantum OMEMO | ❓ Under assessment |

For implementation notes and planned work, see the [roadmap](knowledge/project/roadmap.md).

## 🙏 Credits and licence

Tatrak is built on [Conversations](https://codeberg.org/iNPUTmice/Conversations) by Daniel Gultsch
and contributors. Parts of the chat list animations are ported from
[Telegram for Android](https://github.com/DrKLO/Telegram), licensed under GNU GPL v2 or later.

Tatrak is free software licensed under the [GNU General Public License v3](LICENSE).
