# Tatrak: instructions for coding agents

Tatrak (`am.cyberhayq.chat`) is a fork of the Android XMPP client Conversations with a
Telegram-style Compose UI. Goal: Telegram-level smoothness and look; Conversations' protocol and
encryption stay as they are. Project knowledge lives in `knowledge/` (start at
`knowledge/index.md`); this file holds the working rules the owner has given.

This file stays within 300 lines: every session loads it. A rule that would pass the limit first
makes room, proposed to the owner: merge or drop a rule that has not been needed since it was
written, or move details only one kind of work needs to a `knowledge/` page and keep a one-line
pointer here. When every rule earns its place, the owner raises the limit.

## Talking to the owner

- Reply in Russian (the owner writes Russian). Code, code comments, commit messages and the
  `knowledge/` bundle are in English.
- Report results as they are: what was built, tested (and how), not checked, and what surprised
  you. Everything unchecked or risky also goes into `knowledge/project/risks.md`.
- A report that mentions a screenshot (Roborazzi, emulator, a crop) gives the full path of each
  file it names, so the owner can open it (owner, 2026-11-28).
- A question is not an instruction: "what if we commit X?" gets an answer (can it be done, pros,
  cons, a recommendation) and a wait; nothing is moved, edited or staged until the owner says so.
- A short approval approves only the action it names: "write" approves writing, not launching
  the agents; Codex runs, public pushes and installs need their own yes (on 2026-11-10 a "write" also
  launched two Codex reviews and spent the owner's limit). For commits see "Commits".
- Decisions go to the owner one at a time: one question, an example, every difference, a
  recommendation. The `knowledge/` page that records one keeps the rejected options and why.
- Before a recommendation, or a decision of your own that changes what the user sees, stored data or
  an earlier choice, search `knowledge/decisions/`, the backlog and memory for earlier decisions on
  the topic (owner, 2026-12-31). Follow the ones found and name them in the report; to go against
  one, ask the owner first. When none covers the case, choose by
  `knowledge/decisions/owner-principles.md`. The report lists such decisions you made yourself.
- Tatrak has some users (owner, 2026-12-05): a schema or storage change needs an upgrade path that
  keeps their data (a new `onUpgrade` step, never a change to an existing version).

## Commits

- The main session commits finished, re-checked work (tests run, the checks below done) on its
  own judgement, in focused commits (owner, 2026-11-26); other agents commit only when asked.
  Pushes to the private Tatrak-dev need no question (owner, 2026-12-31); pushes to the public repository
  and releases need the owner's yes. Before every commit go through
  `knowledge/ops/done-checklist.md`.
- Before every release, check the latest upstream changes in Conversations and monocles chat.
  Compare them with the last release review and the code Tatrak carries. Record the revisions
  checked and decide whether Tatrak needs a Conversations update, a focused backport, or no code
  change for this release. Review monocles for relevant fixes and interoperability changes.
- The owner signs commits with a hardware key. When the key does not answer, commit unsigned
  (`git -c commit.gpgsign=false commit`). The private Tatrak-dev takes unsigned commits as they are;
  in the public repository every commit is signed (owner, 2026-12-31; its pre-push hook refuses
  others). Re-sign there before the push by recreating the commits with the same trees
  (`git commit-tree -S`), so a merge is not redone (owner, 2026-11-27).
- Code copied from another project (see reference clones below) names its source (project,
  file, commit) in the commit message.
- Nothing committed contains an absolute path that shows a user name (`/home/<user>/...`): use
  repository-relative paths, or `~/` for files outside the repo. Every `.md` file is English:
  translate Codex reports that come back in Russian and quotes of the owner's words. The
  pre-commit hook checks the staged lines for both.
- Rules a tool can check are enforced by one (`knowledge/ops/agent-setup.md`: git hooks, deny
  rules, `tools/run-heavy.sh`); a new machine runs `tools/agent-setup/install.sh`. When an agent
  misses a rule, first ask whether a check can catch it, then add a line here.
- Tests use generated media, never the owner's personal files (`~/Pictures` and the like).
- Every commit goes to the public repository with its message (`knowledge/ops/public-export.md`).
  Private `knowledge/` pages (outside `PUBLIC_KNOWLEDGE` in `tools/public-export/export.py`) may
  share a commit with code only when the message says nothing they alone hold. Anything private
  (another project's defect, a finding, owner-machine details) goes in a commit of its own that
  touches only private pages.
- Before every commit and every push to the public repository, bring `README.md` and the public
  Markdown that goes with the change up to date: `CHANGELOG.md` and the public `knowledge/` pages
  (`PUBLIC_KNOWLEDGE` in `tools/public-export/export.py`) that describe what changed (features,
  screens, build steps, supported XEPs, roadmap). A commit whose change makes any of them wrong
  updates them in the same commit; if none needs a change, say so to the owner before the commit.

## What may change

- **Security and encryption code stays untouched** (`knowledge/decisions/security-untouched.md`):
  OMEMO / OpenPGP, `crypto/`, key storage and trust, choice of message encryption, TLS, SASL,
  DNSSEC, the `xmpp/` package and stanza parsers. The new UI only calls the existing APIs and
  opens the existing security screens. Changes to other upstream code outside `ui/`, `res/` and
  `entities/Conversation.Attributes` need the owner's agreement first.
- **Reuse the legacy screens' actions and dialogs 1:1**: call the same methods in the same order
  (permission checks, call start, file save, …) instead of rewriting them; share a helper when two
  screens need the same flow.
- **No new dependencies.** Smallest complete change; no speculative extras.
- **Upstream merge policy** (`knowledge/decisions/upstream-merge-policy.md`):
  - new Kotlin code under `src/main/kotlin/am/cyberhayq/chat/`; only bridge classes that need
    package-private access go to `src/main/kotlin/eu/siacs/conversations/ui/`;
  - new resources in separate `tatrak_*` files with `tatrak_`-prefixed names; strings in `values/`,
    `values-ru/`, `values-hy/`, `values-b+hy+IR/`; upstream resource files get no new strings;
  - string literals with `tatrak` are often persisted data (preference keys, DB columns, the
    `tatrak-db-key-v1` AAD, `tatrak-databases`, backup format value, `android:key`): renaming
    one breaks existing installs unless a migration is written;
  - upstream Java/XML edited only where unavoidable, with a short comment;
  - `android.namespace` stays `eu.siacs.conversations`.

## Features that exist elsewhere

- Before building a feature that monocles chat (or another reference app) already has, look at
  its implementation: use it if it fits the rules above (no new dependencies, fast enough, safe),
  otherwise build our own and record why in `knowledge/project/reference-sources.md`.
- Before building any feature, also look at how Telegram and the other messengers (Conversations,
  monocles, Signal and the like) do it, including the fixes in the history of that code (commit
  log of the files, their issue tracker), so Tatrak does not repeat bugs they already fixed (owner,
  2026-11-24). The plan or report says what was read and what was taken from it. The
  `../telegram-ref` clone is shallow: read Telegram's history on GitHub (`gh api`).
- Where to look first (owner, 2026-12-29): for anything in the interface, Telegram; for anything about
  security (locks, keys, passwords, backups, what notifications reveal), Molly and Signal, then SimpleX,
  Element X, Wire, Threema, Briar and monocles, Telegram last. The report names each one read and each one
  skipped (clones and revisions: `knowledge/project/reference-sources.md`).
- Any change to the UI, a gesture or an animation starts from Telegram's own values (owner,
  2026-12-27): read them in its code (distances, thresholds, velocities, durations, easing, haptics,
  and what happens in which order), and propose them to the owner next to Tatrak's current ones, with
  the file and commit. Never pick such numbers by eye; when Telegram has none or they do not fit, say so.
- Reference clones next to the repo are read-only: `../monocles-ref` (AGPL-3.0),
  `../telegram-ref`, `../grapheneos-messaging-ref` (re-clone instructions in
  `knowledge/project/reference-sources.md`). Check the licence before copying: Tatrak is GPL-3.0, so AGPL code is not copied (see `knowledge/project/reference-sources.md`).
- Every bug or weakness found in Tatrak (review, testing, any audit but a MASVS one, owner
  2026-12-20) is also checked in current Conversations upstream and monocles (a subagent may do the
  check). If one of them has it too, record it outside this repository, one file per finding in
  `../tatrak-private-findings/findings/` (where, how to reproduce, our fix; add it to that folder's
  `README.md`), so the owner can file issues with their developers later. That folder is a clone of
  a separate private repository: commit and push the finding there.
- A defect of another project that is not public yet never goes into the repository: not in
  code comments, commit messages, `knowledge/` or `docs/`; it lives only in
  `../tatrak-private-findings/` (its own private repository) until it is disclosed. Older details
  in `docs/` sit between private markers, which the public export cuts
  (`knowledge/ops/public-export.md`).

## Handing work to other agents

**Read `knowledge/ops/delegation.md` in full before** starting, briefing or messaging another agent
(subagent, Codex, another session), before any review by another model, and before deciding who
writes a change of more than a few lines. It holds the model table and the full rules. Always:

- The main session orchestrates, re-checks every agent's changes and reports to the owner. It
  writes the code itself when the change is small, or one focused piece it already has the
  context for; "very complex" work (storage, encryption, migrations, races) goes to a subagent.
- Pass the model and effort explicitly. Ask the owner which Codex model and effort to use before
  any Codex review; when Codex is out of limits, defer it, never start Opus in its place.
- Briefs and reports are in English; a brief says where to report (the owner and the agent that
  handed the task over) and carries the rules of this file the task needs.
- The `knowledge/log.md` entry ends with the `Outcome:` line (`knowledge/ops/done-checklist.md`).
- A rule found broken, by anyone, gets a line `Missed rule: <file, rule, what happened>` in the
  `knowledge/log.md` entry of that work (owner, 2026-12-27).

## Parallel work (owner, 2026-11-20)

- Never two builds or heavy jobs at once (owner, 2026-11-27; parallel builds ran out of memory):
  run every Gradle command and other heavy job through `tools/run-heavy.sh -- <command>`. It takes
  the machine-wide lock `~/.cache/tatrak-heavy.lock` (a `pgrep` wait lets two agents start
  together), then checks that free memory covers the job with 2 GB to spare (owner, 2026-12-14;
  `--mem`, default 5000 MB for Gradle; pass `--mem 9000` for the full suite), and sets a time limit.
  It measures load, memory and swap every 3 s (`~/.cache/tatrak-heavy-load.log`; owner, 2026-12-28)
  and stops the job when memory runs out; report the peak it prints. When memory is short it refuses:
  stop the emulators you started yourself, or tell the owner what holds the memory. An emulator
  takes the same lock with `flock -o` and `setsid nohup` instead
  (`knowledge/ops/test-environment.md`; on 2026-11-28 a leftover emulator held the lock for half an
  hour) and, after taking the lock, needs 2 to 4 GB free for it plus 2 GB spare. Every brief says
  so. At most four or five agents at once (owner, 2026-12-30).
- Finished work is committed (see "Commits") before new tasks start in the same tree, so
  tasks do not mix in one working tree.
## EGM reviews

Before running `/egm:egm-review` or starting any Goldfish reviewer, read
`knowledge/ops/egm-review-routing.md`: who runs each reviewer with which model and effort, how
the main session replaces `egm-synthesizer`, and the isolated Codex command. Every new feature's
plan: ask the owner whether to run an EGM review on it before coding starts (owner, 2026-12-18).

## After every piece of work

1. Build and run the **full** unit-test suite (unit + Robolectric/Roborazzi screenshots) and look
   at the affected screenshots in `build/outputs/roborazzi/`.
2. Update `knowledge/`: the concept pages touched, `knowledge/project/backlog.md` /
   `roadmap.md` for planned work, `knowledge/project/risks.md`, an entry in `knowledge/log.md`,
   and `knowledge/index.md` for new pages. After knowledge changes, run `ruby tools/validate-okf.rb`.
   See the OKF 0.3 runbook. Then go through
   `knowledge/ops/done-checklist.md`, with or without a commit; it holds the log rotation rule.
3. When the owner asks to implement first and check on the emulator later, don't run emulator
   checks until asked; list what is unchecked in `risks.md`.

Keep test time down (owner, 2026-11-13; one full suite with `--rerun` takes minutes, and it was
being run after every one-line fix):

- While fixing, run only the affected tests (`--tests '<class or package>'`) and without
  `--rerun`: Gradle reruns what changed. The full suite and the debug build run once, when the
  piece of work is done and before it is committed.
- Emulator checks run once per step, after all review fixes are in, not after each fix. The
  exception: a fix that depends on how a library or Android behaves (paths behind a link, what a
  library accepts) is checked on the emulator at once; steps 5 and 6 broke exactly there.
- Emulator checks follow the cost rules in `knowledge/ops/test-environment.md` ("Keeping agent
  emulator checks cheap"): small or cropped screenshots, grepped dumps and logs, frames measured
  by a script, one scenario per agent; a brief for an emulator agent points to that section.
- Benchmarks run only when the owner asks for them.

## Bugs and performance

- Find the root cause before fixing: reproduce, measure, then change one thing. Remove temporary
  probes afterwards.
- Tests first (owner, 2026-12-20): before a feature or bug fix in app code, the plan lists tests
  for its real scenarios (the bug; process death, no network, a disabled account where they apply),
  shows them failing now and waits for the owner's yes. No test is weakened to make a change pass.
- Judge speed on the `benchmark` build, not on debug (debug is 3–4× slower); see
  `knowledge/build/build-setup.md`.

## Environment and commands

Every environment or tooling setup (SDK, emulator, test server, containers, scripts) gets a
runbook in `knowledge/ops/` or `knowledge/build/`, and its config files live in the repo (e.g.
`tools/test-server/`), never only in `/tmp`. Runbooks: `knowledge/build/build-setup.md`,
`knowledge/ops/test-environment.md`.

```sh
# run-heavy.sh takes the lock, checks memory, sets JAVA_HOME (JDK 25) and ANDROID_HOME when unset
tools/run-heavy.sh -- ./gradlew -q compileConversationsFreeDebugJavaWithJavac 2>&1 | grep -E "^e:|error:|run-heavy"
tools/run-heavy.sh -- ./gradlew -q testConversationsFreeDebugUnitTest   # all tests; --rerun if a parallel run broke the results dir
grep -ho 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
  build/test-results/testConversationsFreeDebugUnitTest/*.xml \
  | awk -F'"' '{t+=$2;f+=$6;e+=$8} END{print "tests",t,"failures",f,"errors",e}'
tools/run-heavy.sh -- ./gradlew -q assembleConversationsFreeDebug   # APKs in build/outputs/apk/conversationsFree/debug/ (x86_64 for the emulator)
tools/run-heavy.sh -- ./gradlew assembleConversationsFreeBenchmark    # optimised build for speed checks
```

- Android SDK is `~/Android/Sdk`, or `~/Android` on a machine where it was unpacked straight there:
  the one with `platforms/` (`sdk.dir` in `local.properties`). Set `ANDROID_HOME` to it (the shell's
  `/opt/android-sdk` is an empty root-owned SDK and breaks the emulator; an `ANDROID_HOME` without
  the SDK fails the build, a partial one lint vital); adb is `$ANDROID_HOME/platform-tools/adb`.
- When asked for release APKs, deliver only the signed `arm64-v8a` APK unless the owner asks for
  other variants, not merely unsigned Gradle outputs. The release key's password is never
  stored, so only the owner signs with it; an agent signs separate local test APKs with the
  existing Android debug key and labels them debug-signed. Verify each signature
  with `apksigner verify --verbose --print-certs` and check signing-key compatibility before
  claiming it will update an installed app. Never delete app data to resolve a signature mismatch.
  See `knowledge/build/build-setup.md` for the commands and limitations.
- Emulators: logged in as `tester@10.0.2.2` / `secret123` against the Prosody test server in
  podman (`tatrak-prosody`). Which emulators a machine has (serial, AVD, API level) is kept in
  that machine's agent memory, never in git.
  Messages from the other side:
  `podman exec tatrak-prosody python3 /send.py friend tester "text"`.
- Don't use `pkill -f` or `pgrep -f` with a pattern that also matches its own command line:
  write the pattern as `[g]radle-wrapper.jar`, so the shell running it does not match itself (on
  2026-11-20 a wait loop with the plain pattern waited for itself for 45 minutes).
- Once at session start, before the first longer command, check which shell runs your commands:
  `echo "${ZSH_VERSION:+zsh}${BASH_VERSION:+bash}"`; write for that one, and name it in briefs (owner,
  2026-12-31). In every shell keep a command with its arguments in an array, `A=(adb -s X); "${A[@]}" shell`,
  not in a string (zsh does not split `$A`), and give functions long names (`g` may be an alias, which
  breaks `g(){`). Run bash-only code (`mapfile`, arrays from 0) through `bash <<'EOF'`.
- Every shell command an agent runs has a time limit (owner, 2026-11-20): a `timeout` on waits,
  loops and long scripts, and the tool's own timeout on Gradle runs; never an unbounded wait.
