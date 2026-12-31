---
type: Runbook
title: Build and screenshot-test setup
description: How to build Tatrak and run its Robolectric/Roborazzi screenshot tests with JDK 25 and Android SDK 37 on the development machine.
tags: [build, gradle, sdk, tests, runbook]
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-10-31T21:00:00Z }
sources: []
---

# Requirements

| What | Where it comes from | Check |
|------|---------------------|-------|
| JDK 25 | `pacman -S jdk25-openjdk` (Gradle toolchain asks for language version 25; it does not download one) | `ls /usr/lib/jvm` shows `java-25-openjdk` |
| Android SDK with `platforms;android-37.0` and `build-tools;36.0.0`, licences accepted | Android Studio (pacman package `android-studio`) → SDK Manager; SDK root `~/Android/Sdk` | `ls ~/Android/Sdk/platforms ~/Android/Sdk/build-tools ~/Android/Sdk/licenses` |
| `ANDROID_HOME` | `~/Android/Sdk` (with `~/Android`, lint vital resolves no class and fails with 62 `Instantiatable` errors; found 2026-11-13) | `ls $ANDROID_HOME/platforms` |

`ANDROID_HOME` in the shell points to `/opt/android-sdk` (pacman `android-sdk` 26.1.1, owned by
root, no platforms or licences). `local.properties` takes precedence for Gradle, so it does not
matter for builds; the emulator, however, reads `ANDROID_HOME` (see the
[test environment runbook](../ops/test-environment.md)).

Alternative without Studio: AUR `android-platform` (37) and `android-sdk-build-tools` into
`/opt/android-sdk`. That package ships build-tools **37.0.0**, while the Android Gradle Plugin
asks for 36.0.0, so the build fails with "licences have not been accepted … build-tools;36.0.0"
unless `buildToolsVersion = '37.0.0'` is added to the `android {}` block. The Studio SDK avoids
that change.

# Commands

```sh
./gradlew testConversationsFreeDebugUnitTest        # unit + Roborazzi screenshot tests
./gradlew assembleConversationsFreeDebug            # APKs in build/outputs/apk/conversationsFree/debug/
```

Count results:

```sh
grep -ho 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
  build/test-results/testConversationsFreeDebugUnitTest/*.xml \
  | awk -F'"' '{t+=$2;f+=$6;e+=$8} END{print "tests",t,"failures",f,"errors",e}'
```

On 2026-10-31: 196 tests, 0 failures. For the emulator use the `x86_64` APK.

Screenshot tests record every image to `build/outputs/roborazzi/` for viewing
(`roborazzi.test.record`). Seventeen key screens are also compared with references committed in
`src/test/screenshots/` (list and tolerance in `src/test/kotlin/am/cyberhayq/chat/ui/KeyScreens.kt`):
a changed or missing reference fails the test, and the difference is written to
`build/outputs/roborazzi/<name>_compare.png`. A pixel counts as changed only past Roborazzi's
default colour distance (0.007), so a one-step change of one colour channel passes. The references
are a task input, so editing one re-runs the comparison. After an intended visual change, re-record them on
purpose and commit the new references on their own, saying why:

```sh
./gradlew testConversationsFreeDebugUnitTest -PtatrakUpdateScreenshots=true
```

The update run never counts as up to date and is not taken from the build cache.

A key screen must not depend on the clock: the chat list rows show times relative to today, so the
empty folder stands for the chat list. A press ripple is caught at a random phase, so key-screen
tests click through the semantics action (`SemanticsActions.OnClick`).

The unit tests run in several JVMs side by side (`maxParallelForks` in `build.gradle`): one per
~2.5 GB of `MemAvailable` when Gradle configures, at most 2 (owner, 2026-12-28), one JVM where `/proc/meminfo` is
missing. Each JVM has a 2 GB heap, so a run started next to emulators gets fewer. Measured on
2026-11-28 (12 cores, 32 GB, `--rerun`, compile up to date): 1174 tests in 132 s with one JVM,
78 s and 79 s with six. A test that writes a fixed path under `build/` must not share it with
another test class: the JVMs get whole classes.
A test that calls Compose's `waitForIdle()` with no screen open waits two seconds of real time for one:
check first (`aScreenIsOpen()` in the lock tests; `FingerprintTest` went from 203 s to 36 s). The same two
seconds pass when the open screen has no Compose view, so `aScreenIsOpen()` looks for one.

Before a check that something did not happen, use `untilQuiet { … }` (`ui/Quiet.kt`), not a fixed pause: it ends when no
thread of the app works and the queues of `Dispatchers.IO` and `Default` have passed. It does not see a timer that
has not fired or a task a test holds back; a check whose wrong pass would hide an open lock keeps its full pause.

# Signed release APK

`assembleConversationsFreeRelease` signs with the release key only when the ignored
`signing.properties` exists; otherwise its APK is unsigned and cannot be installed. Tatrak keeps no
`signing.properties` (owner, 2026-11-14): the release key is a password-protected PKCS#12 file,
`~/tatrak-release.p12`, and its password is typed for every release, never stored.
Agents cannot sign with it; they build the unsigned APKs and the owner runs the signing in their own
terminal. Never generate a replacement release key to update an existing app.

Check both licence texts in the release APK after shrinking. About mentions their source
paths as text, so `res/raw/tatrak_keep.xml` keeps the resources. The packager may shorten
their filenames. Compare contents instead of paths, with `APK` set to the file to check.

```sh
python3 - "$APK" <<'PYTHON'
from pathlib import Path
import sys
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as apk:
    for name in ("tatrak_manrope_ofl.txt", "tatrak_sqlcipher_license.txt"):
        data = (Path("src/main/res/raw") / name).read_bytes()
        if not any(f.file_size == len(data) and apk.read(f) == data for f in apk.infolist()):
            sys.exit(f"Missing licence: {name}")
PYTHON
```

Before tagging, raise `versionCode` in `build.gradle` for every release, each beta included
(`0.4.0-beta.1` → `0.4.0-beta.2` → `0.4.0` each need a higher code). The in-app updater offers a
release by its version name but installs it only when its versionCode is higher than the installed
one; with the same code the user gets "not newer than the installed app" after the download
(updater). Tag pre-releases `vX.Y.Z-beta.N` (valid
SemVer: no empty identifiers, no leading zeros): the updater decides beta or release from the tag.
A stable release's notes list only what changed since its last pre-release (as `CHANGELOG.md`
does): the update dialog also shows the notes of every skipped release, pre-releases included,
also to users with Beta versions off. Exception: the first stable release after the skipped notes ship
(0.6.0) also lists the betas' changes in its own notes, since users updating from 0.5.x still run
the old updater, which shows only the offered release's notes. 0.5.2 (2026-11-29, `release-0.5`
branch: 0.5.1 plus only the two notes fixes, `versionCode` 50011) ships the new dialog to 0.5.x
users; those still on 0.5.1 when 0.6.0 comes keep the old one. A fix release on an older line takes
the next unused `versionCode` (above every beta), and is exported to the public repository on the
same-named branch, from the public tag it starts at.

A published release (GitHub and F-Droid's reproducible build) is built from the public
repository's tag (`~/workspace/tatrak-public`, see public export), not from
the development tree, because F-Droid rebuilds that tag and compares it with the signed APKs. It is
built in a temporary worktree of the public repository, removed after signing (the permanent
`~/workspace/tatrak-release` clone was removed on 2026-11-16: its APKs had the same names as the test
builds, and the owner sent an old one to his phone):

```sh
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk
# the SDK root is ~/Android/Sdk, or ~/Android where it was unpacked straight there (2026-11-28: the
# wrong one fails with "SDK location not found"; a worktree has no local.properties)
for d in ~/Android/Sdk ~/Android; do [ -d "$d/platforms" ] && export ANDROID_HOME=$d && break; done
unset ANDROID_SDK_ROOT   # the shell's /opt/android-sdk conflicts with ANDROID_HOME and fails the build
# the release APK carries no git data (vcsInfo off), so a worktree builds the same APK as a clone
git -C ~/workspace/tatrak-public worktree add --detach ~/workspace/tatrak-build-v<version> v<version>
cd ~/workspace/tatrak-build-v<version> && ./gradlew assembleConversationsFreeRelease
./gradlew assembleConversationsFdroidRelease   # stable releases only: F-Droid takes no betas
~/tatrak-sign.sh ~/workspace/tatrak-build-v<version>/build/outputs/apk/conversationsFree/release
git -C ~/workspace/tatrak-public worktree remove --force ~/workspace/tatrak-build-v<version>
```

`~/tatrak-sign.sh` is a link to `tools/release/tatrak-sign.sh`. It first refuses a stale build: every
APK must carry the version of the repository's `HEAD` (`build.gradle` `versionName`) and be newer than
the `HEAD` commit (on 2026-11-16 a run without the folder argument signed the development tree's old
0.1.0 build as `v0.2.0`, because the development repository's `HEAD` sat on the private `v0.2.0`
tag; for a release, always pass the release worktree's folder). It asks for the key password once,
signs with `--alignment-preserved` (apksigner's default realigns every entry, and F-Droid's copy of
our signature onto its own unsigned build then fails with a `CHUNKED_SHA256` digest mismatch;
found on `v0.2.0`, 2026-11-16),
signs every APK in the folder (v2 + v3, v1 off for minSdk 26), checks zipalign and the certificate
digest, and leaves the signed APKs under Gradle's names in `<release-dir>/signed` (for the GitHub
release). It also copies them to `~/tatrak-apks` under names that cannot be confused: a build at a
clean release tag as `tatrak-v<version>-<abi>.apk` (every ABI), any other build as
`tatrak-test-<commit>[-dirty]-<yyyymmdd-HHMM>-arm64-v8a.apk`. Send or install only from
`~/tatrak-apks`.

At a stable tag (`vX.Y.Z`) the script also signs the F-Droid build of the same worktree
(`am.cyberhayq.chat-<version>-fdroid-<abi>.apk`) with the same password entry, and stops when it is
missing: F-Droid compares its own build with these files, so without them in the GitHub release it
cannot publish the version.

The signed APKs go to the tag's GitHub release. The release certificate (`CN=Tatrak, O=CyberHayq`,
RSA-2048, valid 2026-11-14 to 2054-04-01; public key SHA-256 `25087311…5b64`) has the SHA-256
digest
`3bae017d66664f88502ab51a6868621c1f93fd47004b3666796d3cd9a6946d9b`, the value for F-Droid's
`AllowedAPKSigningKeys` and the README. First run 2026-11-14 for `v0.1.0`: all five APKs signed
(v2 + v3), aligned, one certificate. The same key first had a certificate named `CN=Android APK
Signing`; it was reissued before anything was published, and that certificate is not used.

A test APK for the owner's phone is built in the development repository and signed the same
way (the phone's install is release-signed, so a debug-signed APK cannot update it):

```sh
cd ~/workspace/tatrak && ./gradlew assembleConversationsFreeRelease
~/tatrak-sign.sh            # default folder: this repository's release build
# -> ~/tatrak-apks/tatrak-test-<commit>[-dirty]-<time>-arm64-v8a.apk
```

When release APKs are only requested for testing, provide the signed `arm64-v8a` APK only, unless
the owner asks for other variants. An agent cannot run the release signing (the password is never
stored); it can sign a separate local test APK with the existing debug key (find its path with
`./gradlew signingReport`) and label it debug-signed:

```sh
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk
# the SDK root is ~/Android/Sdk, or ~/Android where it was unpacked straight there (2026-11-28: the
# wrong one fails with "SDK location not found"; a worktree has no local.properties)
for d in ~/Android/Sdk ~/Android; do [ -d "$d/platforms" ] && export ANDROID_HOME=$d && break; done
BUILD_TOOLS="$ANDROID_HOME/build-tools/36.0.0"
RELEASE_DIR=build/outputs/apk/conversationsFree/release
mkdir -p "$RELEASE_DIR/signed-debug"
for abi in arm64-v8a; do
  APK="am.cyberhayq.chat-<version>-$abi.apk"
  "$BUILD_TOOLS/apksigner" sign --ks "$HOME/.android/debug.keystore" \
    --ks-key-alias AndroidDebugKey --ks-pass pass:android --key-pass pass:android \
    --out "$RELEASE_DIR/signed-debug/$APK" "$RELEASE_DIR/$APK" || exit 1
  "$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$RELEASE_DIR/signed-debug/$APK" || exit 1
  "$BUILD_TOOLS/zipalign" -c 4 "$RELEASE_DIR/signed-debug/$APK" || exit 1
done
```

The debug key is for local testing, not distribution. Android accepts an update only when the
installed app's signing certificate matches (and normally its version code does not decrease).
Do not uninstall or clear data to work around a mismatch. The universal build can have a lower
version code than an ABI-specific build; `adb install -r -d` was used on the API 31 test emulator.

# F-Droid scanner

fdroidserver is not a project dependency; it lives in its own virtualenv outside the repository.
The scanner reads the source "current state" of an app that has a metadata file without `Builds`:

```sh
python3 -m venv ~/.venvs/fdroidserver && ~/.venvs/fdroidserver/bin/pip install fdroidserver
d=$(mktemp -d) && mkdir -p $d/metadata $d/build/am.cyberhayq.chat
git archive HEAD | tar -x -C $d/build/am.cyberhayq.chat
printf 'Categories:\n  - Internet\nLicense: GPL-3.0-only\nRepoType: git\nRepo: https://github.com/CyberHayq/Tatrak.git\n' \
  > $d/metadata/am.cyberhayq.chat.yml
(cd $d && ~/.venvs/fdroidserver/bin/fdroid scanner -r --json am.cyberhayq.chat)   # source tree
(cd $d && ~/.venvs/fdroidserver/bin/fdroid scanner -e <path/to.apk>)              # built APK
```

Expected today: no errors, warnings only for the binary test vectors in
`src/test/resources/media-vectors/`. The scanner deletes the Gradle wrapper in its copy, which is
normal.

# F-Droid build test

F-Droid closed the inclusion request on 2026-11-17 only for the project's age. Its policy has asked
for six months of public development since 2026-12-10 (three before), with an exception for apps
"proven to have some users"; the request was reopened with 0.9.0 on 2026-12-28
(backlog). Until it is merged nobody installs Tatrak from F-Droid.

`tools/fdroid/am.cyberhayq.chat.yml` is our copy of the fdroiddata recipe (per-ABI builds like
fdroiddata's `eu.siacs.conversations.yml`: JDK 25 from Debian through `sudo`, flavour
`conversations` + `fdroid` (no in-app updater), one `output` glob per ABI, `binary:` from the GitHub release,
`AllowedAPKSigningKeys` = the release certificate). `tools/fdroid/test-build.sh <repo> <commit>
[abi]` builds one ABI as F-Droid's CI does: fdroidserver from git in the official
`registry.gitlab.com/fdroid/fdroidserver:buildserver` image (Debian 13, JDK 21 default, JDK 25
installed by the recipe), `fdroid build --on-server`, the repository mounted read-only (so the
still private public repository works), `binary:` left out, version name and code read from the commit's `build.gradle`. It prints the unsigned APK's SHA-256;
compare it with a local unsigned `assembleConversationsFdroidRelease` of the same commit (a worktree
of `tatrak-public`, `ANDROID_HOME` = this machine's SDK, `~/Android` on the first dev machine).

```sh
WORK=$(mktemp -d) tools/fdroid/test-build.sh ../tatrak-public <commit>   # about 6 min, needs podman
# also check that F-Droid can publish our signed APK (copies its signature onto F-Droid's build):
SIGNED=~/tatrak-apks/tatrak-v<version>-fdroid-arm64-v8a.apk APKSIGNER=<build-tools>/apksigner \
  WORK=$(mktemp -d) tools/fdroid/test-build.sh ../tatrak-public v<version>
```

Before a stable release is pushed (owner, 2026-12-28): with the tag made only locally in `../tatrak-public`, build all
four ABIs this way, compare each with our unsigned F-Droid APK, and after signing run the `SIGNED` check for each.
First run `podman pull registry.gitlab.com/fdroid/fdroidserver:buildserver`: podman keeps using an old local copy.
Each run leaves 1.2 GB in `WORK`; where `/tmp` is in memory, delete its `build`, `srclibs` and `tmp` (`podman unshare rm -rf`).
Push the tag and publish only when all four match, because a published tag is not moved.

The APKs that GitHub offers (`free`) are compared too (owner, 2026-12-31): their code differs from the F-Droid flavour, so its
match says nothing about them. One run builds all five, the universal APK included, and prints their SHA-256; compare them with the unsigned
APKs of the release worktree before it is removed, and publish only when all five match:

```sh
FLAVOR=free WORK=$(mktemp -d) tools/fdroid/test-build.sh ../tatrak-public v<version>
sha256sum ~/workspace/tatrak-build-v<version>/build/outputs/apk/conversationsFree/release/*.apk
```

Then add a row for each flavour here, also when a comparison failed. The hashes are those of the unsigned APKs:

| Date | Version (`versionCode`) | Commit | Flavour | Independent build | Result | SHA-256, per APK |
|---|---|---|---|---|---|---|
| 2026-12-28 | 0.9.0 (50037) | `e76cfc961` | `fdroid`, four ABIs | F-Droid's CI | same | not recorded |

R8's output may change from run to run on the same code. One match proves little, so when an APK differs, or
after an update of R8, AGP or a library, repeat the step alone and compare the dex files (about 40 s a run):

```sh
for i in $(seq 12); do
  ./gradlew -q minifyConversationsFdroidReleaseWithR8 --rerun
  find build/intermediates/dex/conversationsFdroidRelease -name '*.dex' | sort | xargs sha256sum
done
```

When the hashes differ, compare `dexdump -d` of the two outputs. On 2026-12-28 they differed only in one parameter type of
two coroutine methods; `proguard-rules.pro` keeps both signatures, and 12 runs of 12 were then the same. One R8
thread (`android.r8.threadPoolSize=1`) did not help and took three times as long.

Do not add Conversations' `prebuild` that turns `universalApk` off: the main output then becomes
the first ABI split, `BuildConfig.VERSION_CODE` changes (5000000 → 5000001, used in
`LocationActivity`'s user agent) and the dex no longer matches the APK we sign (found 2026-11-16).
`fdroid lint` outside fdroiddata reports the categories as invalid (it lacks
`config/categories.yml`); `fdroid rewritemeta` leaves the recipe unchanged apart from its comment
header, which goes when the recipe is submitted.

# Secret scan

Run before a public export is pushed. The scanners run from their container images; on the first
dev machine gitleaks is also a system package (`gitleaks git ../tatrak-public --redact=60` gives the
same 14 matches). trufflehog runs without verification, so no candidate secret is sent to a
provider's API.

```sh
podman run --rm -v ../tatrak-public:/repo:ro -v "$PWD/build":/out ghcr.io/gitleaks/gitleaks:latest \
  git /repo --report-format json --report-path /out/gitleaks.json --redact=60 --no-banner
podman run --rm -v ../tatrak-public:/repo:ro docker.io/trufflesecurity/trufflehog:latest \
  git file:///repo --no-verification --json --no-update > build/trufflehog.json
git -C ../tatrak-public log --all --name-only --format= \
  | grep -iE '\.(p12|jks|keystore|pfx|pem|key)$|signing\.properties|local\.properties|\.env$'
```

Known false positives (2026-11-16, gitleaks 8.30.1, trufflehog 3.99.9): `AllowedAPKSigningKeys` in
the F-Droid recipe (the public certificate digest), `pgpKey = "0x1A2B3…"` in
`ParticipantsScreenshotTest`, `masterKey` in `src/test/resources/media-vectors/tink.json` (a random
key made by `tools/media-vectors/Generate.java` for the test vectors only), and trufflehog's
"Honeycomb" match inside upstream's old `bin/SecureConversations.apk` (an Android API name).

# Local static analysis with Semgrep

Install the standalone CLI with `uv` and an existing Python 3.12 interpreter. Run the version
check from the checkout to confirm the CLI is on `PATH`.

```sh
uv tool install --python 3.12 --no-python-downloads semgrep==1.188.0
semgrep --disable-version-check --version
```

Semgrep Community Edition can scan Java and Kotlin using local rules. The Gradle build does not
invoke it.

# Judging speed: the `benchmark` build

Debug builds are 3–4× slower than release (on 2026-10-31 the first chat build took 315 ms in
debug and 95 ms optimised on the emulator), so smoothness is judged on the `benchmark` build type:
release code (R8, baseline profile) signed with the debug key, installed next to the debug app as
`am.cyberhayq.chat.benchmark` (its own login).

```sh
./gradlew assembleConversationsFreeBenchmark       # APKs in build/outputs/apk/conversationsFree/benchmark/
```

# Recovery history

2026-10-31: JDK 25 and the Flatpak Android Studio (with its SDK and AVDs) had disappeared from
the machine; restored with `jdk25-openjdk` and the pacman `android-studio`, SDK in `~/Android/Sdk`.
