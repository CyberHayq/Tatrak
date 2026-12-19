# Review criteria for Tatrak

Every reviewer of a Tatrak change (Codex, Claude, EGM lenses, Claude Code Review) works from this
page. Tatrak is an XMPP messenger with end-to-end encryption that people already use, so the
costliest failures are the silent ones.

## Always critical

- Lost or corrupted data: messages, history, attachments, keys, accounts, settings.
- A message, file or reaction sent to the wrong recipient or the wrong account, or sent twice.
- Plaintext where the user chose encryption, or a change to security code that
  `knowledge/decisions/security-untouched.md` keeps untouched.
- An upgrade that breaks existing installs: a schema or storage change without a new `onUpgrade`
  step, or a renamed persisted string (preference keys, DB columns, `tatrak`-named literals).

## What to check

- The connected code, not only the diff: callers, the legacy screen whose actions the new UI must
  call 1:1, and the state after the process is killed and restored.
- Several accounts, a disabled account, no network, a slow network.
- That a test reproduces the scenario it claims to cover; for a bug fix, that it fails on the old
  code.
- That no test was weakened, deleted or re-recorded to make the change pass.
- That a fix did not add a regression next to it, when reviewing a fix round.

## How to report

- Each finding gives a concrete scenario (inputs and state, then the wrong result) and its
  `file:line`. A claim about behaviour without a location is not a finding.
- Say when a finding is one case of a pattern, and where else the pattern occurs.
- Severity: critical (the list above), major (a user-visible bug), minor. Style remarks at most
  five, as nits; skip anything a compiler, lint or CI already checks, generated code and lockfiles.
