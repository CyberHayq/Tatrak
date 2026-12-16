---
type: Log
title: Tatrak work log
description: Changes and verification for navigation work.
tags: [navigation, qa]
status: stable
generated: { by: codex, at: 2026-12-16 }
sources:
  - resource: architecture/chat-list.md
    title: Chat list and navigation
---

## 2026-12-16 — Call history and bottom bar

Call history under All accounts identifies the owning account per row using the chat search
label convention. The dock editor uses the existing folder editor's edge-scroll approach to
keep a dragged row under the finger. The 0.8.0 release already moved classic Slate search to
the header; a regression test checks the switch from floating to classic bars.

The source check covered Conversations `edb9f06` and monocles `f2bfba8`. The upstream chat list
uses a toolbar search surface. Monocles has account addresses in call rows when its own-account
labels are enabled and uses a fixed bottom navigation menu. Tatrak uses its existing account
labels and folder drag behavior. [Conversations source](https://codeberg.org/iNPUTmice/Conversations/src/commit/edb9f06/src/main/java/eu/siacs/conversations/ui/ConversationsOverviewFragment.java), [monocles source](https://codeberg.org/monocles/monocles_chat/src/commit/f2bfba8/src/main/java/eu/siacs/conversations/ui/adapter/CallsAdapter.java).

All 1,546 unit and Robolectric tests passed, and the debug APK built successfully. The
device checks are listed in [Open verification risks](project/risks.md).

Outcome: written by Codex GPT-6, effort unspecified; review by main session: self-review; reverted: no
