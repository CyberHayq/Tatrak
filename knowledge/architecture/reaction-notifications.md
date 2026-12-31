---
type: Concept
title: Notifications for reactions to your messages
description: When Tatrak notifies about a reaction (only to the user's own messages, live or in the reconnect catch-up), how the notification is built without touching the chat list, how a taken-back or changed reaction updates it, and the upstream lines it needs.
tags: [notifications, reactions, xep-0444, settings]
status: draft
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-18T12:00:00Z }
sources:
  - id: helper
    resource: ../../src/main/kotlin/am/cyberhayq/chat/notifications/ReactionNotifications.kt
    title: Diff of the reactions per reactor, the notification message, its text
  - id: hook
    resource: ../../src/main/java/eu/siacs/conversations/xmpp/manager/ReactionManager.java
    title: The two calls before setReactions (group and 1:1 or private message)
  - id: rule
    resource: ../../src/main/java/eu/siacs/conversations/services/NotificationService.java
    title: notifyMessage (a reaction counts as a mention), clear(Message), the reply and mark-read anchor
  - id: catchup
    resource: ../../src/main/java/eu/siacs/conversations/xmpp/manager/MessageArchiveManager.java
    title: The catch-up's end, where its reaction changes are published
  - id: test
    resource: ../../src/test/kotlin/eu/siacs/conversations/xmpp/manager/ReactionNotificationsTest.kt
    title: Robolectric tests of every rule below
---

# Notifications for reactions to your messages

Conversations does not notify about XEP-0444 reactions at all. Tatrak notifies when someone reacts to
one of the user's own messages, in a 1:1 chat or a group, as Telegram does ("👍 to your message
"Let us meet tomorrow at the old sta…""). Settings → Notifications → Reactions turns it off
(`tatrak_reaction_notifications`, on by default).

## Where it hooks in

`ReactionManager.processReactions` calls `ReactionNotifications.onReactions` just before
`message.setReactions(...)`, in the group branch and in the 1:1 / private message branch (not when the
user sends a reaction). At that point the message still holds the old reactions, so the helper compares
old and new per reactor (occupant id in a group, the full address in a group's private chat, bare JID
otherwise) and needs no state of its own to tell a new reaction from a repeated stanza. Only entries with `received == true` count: the user's own
reactions, also those sent from another device, are `received == false` and never notify.

The parser and crypto are untouched. The upstream edits, each marked `// Tatrak:` (the owner agreed to
each one), are:

- those two calls in `ReactionManager`;
- in `MessageArchiveManager`, `ReactionNotifications.finishCatchup` where a query finishes and where it is
  killed, just before the backlog is finished;
- in `NotificationService`:
  - one condition in `notifyMessage`;
  - `clear(Message)` hands the removed message to `ReactionNotifications.onCleared` and cancels the
    chat's own notification when its last message goes;
  - `updateNotification(Runnable)` changes a notification's text under the stack lock;
  - the reply and mark-read actions anchor on `ReactionNotifications.lastRealMessage`, the last stacked
    message that is not a reaction notification, and are left out when there is none. A reply anchored
    on a notification that is not in the chat would lose its private-message counterpart, so a reply in
    a group's private chat would go to the whole group.

## Rules

- Only the user's own messages (status other than received), not deleted, not status, call, retracted or
  hidden messages.
- A muted chat, Do Not Disturb, the "strangers" setting and the notification channel apply as for a
  message, because the notification goes through `NotificationService.push`. A blocked sender (their
  address or, in a group, their real address) is silent, in the catch-up too.
- In a group a reaction that may be the user's own stays silent: one carrying the user's real address
  or the user's own occupant id, and, before the user's own presence in the room has given that id, one
  with only an occupant id.
- In a group set to "only when mentioned" a reaction to the user's message counts as a mention and
  notifies (`ReactionNotifications.isReaction` in `notifyMessage`).
- Live stanzas notify at once. Reactions in the reconnect catch-up (the MAM queries
  `MessageArchiveManager.catchup()` makes for the account and `catchupMUC` for each group, `isCatchup()`)
  are collected per target: the reactions before the catch-up and the last ones it brought. When the
  query ends, the net change per reactor is published once through the backlog, so a replayed reaction,
  a 👍 then ❤️ chain or one added and taken back gives one alert at most, or none. When reactions were all
  the catch-up brought, the helper finishes the backlog itself (upstream finishes it only for messages).
  Every other archive query (history loaded by scrolling up, a search) stays silent.
- A reactor who adds an emoji gets a new notification with all their emoji; one who takes some back, but
  not all, gets the text of the old one changed silently; one who takes all back loses the notification.
  A repeated stanza changes nothing.
- A message that is removed (moderation, deletion) takes the reaction notifications quoting it, through
  `NotificationService.clear(Message)`.

- When notifications hide the text, reactions are counted apart from messages: "1 reaction", "2 messages, 1 reaction"
  (`NotificationService.received`; public issue #36, 2026-12-31). The emoji and the message stay hidden.

## How the notification is built

Each notification is a `Message` that is never stored: its body is the text above, its counterpart the
reactor, so MessagingStyle shows their name and avatar, and tapping it opens the chat. The chat is not
raised in the list and its unread count does not change, because the database and the conversation never
see the message. `ReactionNotifications` tracks them by message uuid and reactor through weak references, so one the
user dismissed drops out with the service's stack; past 200 the oldest is also cleared from the
notification shade, so none stays up that a later change could no longer reach. Each is a
`ReactionNotifications.Notice`, which is how the service tells it from a real message.

## What others do

- Telegram: "%2$s to your "%3$s"" (`PushReactText`), "to your photo" and the like; a setting
  "Reactions" with a choice of whose reactions notify (Tatrak skips that choice).
- monocles chat (read for behaviour, AGPL: no code taken) notifies for reactions to any message, does
  not remove the notification when a reaction is taken back and does not exclude the user's own other
  devices in groups. Taken from it: skip deleted messages, a quote of about 35 characters, the backlog
  during the catch-up.
- Conversations has no reaction notifications.
