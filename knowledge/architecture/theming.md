---
type: Concept
title: Theming and accent colours
description: How Tatrak colours both the Compose UI and the classic XML screens from nine accent presets, the style (Telegram, Slate and Sea, Glass, Warm Glass, Tinted Glass) and the night background (blue-grey, graphite, AMOLED), with a contrast check of every pair.
tags: [ui, theme, compose, accent]
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-11-19T12:00:00Z }
sources:
  - id: accents
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/theme/Accents.kt
    title: Accent presets and resolution
  - id: generator
    resource: ../../art/tatrak/gen_accents.py
    title: Accent colour generator
  - id: night
    resource: ../../src/main/kotlin/am/cyberhayq/chat/ui/theme/NightBackground.kt
    title: Night background setting
  - id: contrast
    resource: ../../art/tatrak/check_contrast.py
    title: Contrast check of every accent on every surface
---

# One source for both UIs

- Nine accents, all ordinary (owner, 2026-11-15): blue (default), cyan, sea, green, violet, pink,
  orange, red, gold, in that picker order; setting `tatrak_accent` (`AppSettings.ACCENT`). The
  signature themes (Ember, Steel, Crimson, Teal, Forest, Copper) and the editor palettes (One Dark,
  Dracula) were removed on 2026-11-15 without migration (no installs): `Accent.of` gives blue for
  their stored keys. Gold is an ordinary accent now. An accent only colours; the surfaces come from
  the style and the night background (below).
- Colours are resources in `res/values{,-night}/tatrak_accent_colors.xml`, generated from one
  seed per accent by `art/tatrak/gen_accents.py` (re-run after changing a seed; never edit the
  outputs). Each accent has a day and a night set, the night one lighter. Blue and Sea start from
  hand-picked colours (blue = the Compose colours the app shipped with); a contrast fit pass then
  changes only the slots that fail (below), so blue's day primary is now `247BB8` (was `298ACF`).
- `res/values/tatrak_accent_themes.xml`: `ThemeOverlay.Tatrak` (neutral Telegram day / night
  surfaces), the night-background overlays (below) and `ThemeOverlay.Tatrak.Accent.<Name>`
  (Material3 primary / secondary / tertiary families plus custom attrs `tatrakLink`,
  `tatrakBubbleOutgoing`, … from `tatrak_attrs.xml`; no surfaces).
- XML screens: `BaseActivity.onCreate` applies the overlays before `super` unless dynamic
  colours are on, and recreates in `onStart` when the accent, style or night background changed
  (like night mode).
- Call screen (owner, 2026-12-31): one colour, `tatrak_call_background` `#191F26`, Telegram's plain call background
  (`VoIpGradientLayout`), in light and dark and with every accent. The buttons of a running call are 64 dp (Telegram: 52)
  with 32 dp icons and a name under each: `ui/call/CallButtonRow.kt` draws the button's `android:tag`, 12 sp and 6 dp below
  it, so the name comes, goes and hides with its button and TalkBack reads only the content description. Side margins of
  7, 12 and 17 dp (from 320, 360 and 400 dp of width) keep four buttons on the screen. Rejected: the accent gradient of
  2026-12-08, which the owner disliked, and the contact's blurred picture.
- Wallpapers (`ui/chat/ChatWallpaper.kt`, `Wallpapers`): spec `default`, `preset:<id>` (nine
  presets, solid or two-colour gradient, each with a hand-picked night variant) or
  `photo:<file>` (picked picture scaled to ≤ 1920 px JPEG in `files/wallpapers`, dimmed at
  night by `AppSettings.WALLPAPER_DIM`, default 35 %, slider 0–80 % under the photo tiles).
  After a change `Wallpapers.deleteUnused` removes photo files that neither the app-wide setting
  nor any open or archived chat names (stage 7a). App-wide `AppSettings.WALLPAPER`, per chat `Conversation.tatrakWallpaper` (null =
  app-wide), chosen from the chat menu → Wallpaper sheet. Date chips are tinted from preset
  wallpapers (`LocalWallpaperTint`).
- Wallpaper patterns (2026-11-05): a preset spec may end in `#<pattern>` (`WallpaperPattern`:
  `sparkles`, `leaves`, `bubbles`; e.g. `preset:sky#leaves`, `default#bubbles`). Our own shapes,
  drawn with `android.graphics.Path` into one 110 dp tile (black 12 % by day, white 9 % at night)
  and repeated by an `ImageShader`, so a frame costs one shader draw. The sheet shows a "Pattern"
  row under the colours when the current wallpaper is a preset; picking another colour keeps the
  pattern. Photos have no pattern.
- Settings (stage 6c): `SettingsActivity` starts on `SettingsHomeFragment` (Compose, account
  header + grouped rows into the unchanged preference pages; `MainSettingsFragment` is no
  longer used but kept for upstream merges). `AppearanceFragment`: theme mode (existing
  `theme` setting and arrays), dynamic colours, accent, app-wide wallpaper with a live preview.
- Search in the settings (2026-12-31, issue #32): `SettingsSearch.kt` holds the matching and the list of results; `settingsSearchIndex`
  (`SettingsHomeFragment.kt`) reads the entries from the preference screens themselves and from `appearanceRows()`, so a new setting is found
  without a second list. A result opens its page with a target; `PreferenceList` and `AppearanceScreen` scroll to it and light it once.
  A new row of Appearance goes into `appearanceRows()`.
- Multiline descriptions in `PreferenceList` and Appearance use 1.3 em line height (issue #27).
- A theme change crossfades: `ThemeFade` keeps a picture of the old screen and fades it out over the recreated one in 450 ms.
  The picture also covers the old screen until it goes: the preference is written before the recreate and redraws it, so it flashed new,
  old, new (2026-12-31). Android is told the night mode (`SettingsUtils.tellNightMode`, for the start screen) at every start and when no
  screen of Tatrak is shown (`TRIM_MEMORY_UI_HIDDEN`): told on screen, Android 12+ builds the activity a second time, black and without the fade.
  Telegram reveals the new theme in a growing circle instead.
- Swipe back in Settings (issue #28) has two layers. Each page wraps its view in its own
  `SwipeBackLayout` (`settingsPage`, `settingsPageAnimator` in `SettingsContent.kt`): the drag pops
  the page off the fragment back stack as in the chat, with the page below visible. The toolbar is
  shared, so it stays in place and its title changes when the drag starts; `keepTitle` restores it
  after a cancelled one. A tapped page moves in by 48 dp in 150 ms
  (`settingsPageAnimator`); the page an activity starts with does not.
- The first page has `SettingsActivity`'s own layout (`fragmentTransition = false`), which checks
  at touch time that the back stack is empty (a back-stack listener left it off after a pop on API
  30). It moves the whole content, and `WindowReveal` makes the window translucent for the gesture
  (API 30+). The window's background goes only after the activity below has committed a frame.
  Below API 30, or with nothing of ours below, the content slides over the window background.
  Android 14+ runs a TO_FRONT transition when the window turns translucent and would slide the
  activity below in for 600 ms, with black beside the page. `TatrakRevealedWindow` turns that one
  animation off; `overrideActivityTransition` covers only open and close and has no effect here.
  A committed swipe calls `finish()`: from Android 14 `onBackPressed()` only asks the system to
  finish, so the window would come back for a moment. Touches are swallowed while the window settles.
  The style card carousel keeps its own horizontal gesture.
- The other separate activities use the same whole-activity mode (2026-12-17): `swipeBackWindow()`
  (`SwipeBack.kt`) puts the layout around the content that is already set. `composeOver` calls it for
  its screens; folders, calls, profile, About, change password, contact and group details, channel
  discovery and "Invite to server" (2026-12-28) call it themselves. An enabled back callback (unsaved folder, open search) stops the
  swipe, as does the open group name editor.
- A child that claims the drag keeps it, so text fields and carousels work. The exception is a pager
  on its first page: it takes a rightward drag too, though it has nowhere to go. `SwipeGate` therefore
  also tells the layout (`overChild`) when the page may be left to the right.
- Where no child takes the first touch (plain text, a picture, empty space), a whole-window layout takes
  it and follows the drag by the same rules (`onTouchEvent`, 2026-12-28). The chat's layout does not.
- Activity is not a window: `ChatListFragment` draws it in place of the chat list or Profile. Its swipe
  back (2026-12-28) is `claimHorizontalDrag` over the whole page in `ActivityFeedScreen`: rightward only,
  and only when neither the pager nor a touched tab strip can scroll that way. The page does not follow the
  finger; on release `SwipeBackLayout.shouldFinish` decides (a third of the width or 3500 px/s). A
  touch the system cancels, as its edge back does, closes nothing.
- No swipe back on purpose: account editing (unsaved form), trust and certificate screens, the call,
  scanner, recorder, media viewer, maps, onboarding, backup import, update and storage screens.
- Every translucent floating surface (composer, reply block, banner, voice bar, tabs pill, header pieces,
  bottom bar, search and profile buttons) casts its shadow with `outerShadow` (`FloatingBars.kt`), clipped
  to outside the shape: a Surface's `shadowElevation` or `Modifier.shadow` is drawn under a translucent
  fill too and shows through it as a second outline. `Modifier.shadow` also clips and `outerShadow` does
  not, so outside a Surface it is followed by `clip(shape)`. Tabs in a floating pill have no divider: it
  crossed the pill near its lower edge. `FloatingPillTest` checks the outline, the corners and the divider.
- Grouped lists (2026-11-24, owner's choice "B"): settings home, `PreferenceList` and
  `ProfileScreen` draw rows on `surface` over `ColorScheme.groupedBackground` (Theme.kt):
  `surfaceVariant` by day, `surface` mixed 35 % with black at night, so the gaps are darker than
  the rows, as in Telegram (with `surfaceVariant` they were lighter at night). AMOLED rows are
  already black, so there the gaps match the rows.
- Dynamic colours: outgoing text, time and icons go through `readableOn` (4.5:1 against the
  bubble, else `contentOn`), against makers' palettes that pair light with light or dark with dark (issue #4).
  Links on the outgoing bubble use `ChatColors.linkOutgoing` (issue #19): `readableLink` takes the
  first of the scheme's primary, the other mode's primary and both modes' `onPrimaryContainer`
  that reaches 4.5:1, else black or white. Without dynamic colours it equals `link`.
- Navigation bar in a chat with floating bars (issue #21): `NavigationBarStyle` turns off the
  system's three-button contrast scrim (and on API < 35 makes the bar transparent), sets the
  button colour for the chat's theme, and restores all of it on leave. Only the last chat screen
  to set the bar restores it (a tag on the decor view hands the saved values on). The chat draws
  its own scrim instead: a gradient to 50 % of the chat background, 24 dp above the bar, only
  when the bar has buttons (`WindowInsets.tappableElement`). A side-mounted bar keeps the system
  scrim. Compose settings screens consume the navigation-bar inset their host layout already
  applied (`SettingsContent`, issue #18).
- Language (2026-11-23; `am.cyberhayq.chat.ui.settings.LanguageSettings.kt`): a "Language" row after
  Interface, its summary the chosen language or "System default". `LanguageFragment` lists "System
  default" and every locale of `res/xml/locales_config.xml` (parsed with `getXml`; `LocaleConfig`
  is API 33+), each in its own language with its name in the current one below, sorted by the
  own name (`Collator` of `Locale.ROOT`), as `RadioRow`s of the Appearance page. Armenian (`hy`,
  `hy-IR` for the traditional orthography) gets fixed names from `tatrak_language_strings.xml`;
  `hy` and `hy-IR` are not in this branch's `locales_config` yet: the Armenian translation branch
  adds them, and the labels are tested through `languageLabel` directly.
  The checked row (`chosenTag`) is the stored locale itself, else the entry with the same
  language and script (Android 13's picker may store `de-DE` for our `de`); a stored tag no longer
  in the list (AppCompat keeps it on 8-12 after an update removed it) becomes an extra checked
  row under "System default", so one row is always checked. The settings home re-reads the
  summary in `onResume` and keys its rows by it (choosing the language already
  in effect recreates nothing).
  A choice calls `AppCompatDelegate.setApplicationLocales` on every Android version: on 13+ that
  is the system per-app language (kept in sync with the system setting); below 13 AppCompat
  stores it (`AppLocalesMetadataHolderService` with `autoStoreLocales` in the manifest) and
  applies it to the AppCompat activities, which are all of the app's activities. Below 13 the
  service and application context keep the system language: `NotificationService` (the XMPP
  service's notifications only) builds its texts from `tatrakLanguage()`, a context made by
  `languageContext` (what `ContextCompat.getContextForLanguage` does, chosen locales first and
  the system ones after them as AppCompat does, but for a given list, since AppCompat writes its
  file asynchronously after a choice). Service start (`initializeChannels`) reads the stored
  choice, cleans up the legacy channels and registers every channel as upstream does, then
  re-labels the existing ones (`relabelChannels`). A choice in the Language list (when the
  activity holds the service) and every activity's bind (`XmppActivity.registerListeners`, run
  on both bind paths, so a choice made while unbound arrives even after the Language page was
  left) call `setLanguage`, which only
  re-labels the existing channels and groups (names, descriptions) and does nothing when the
  list is unchanged; NotificationManager lookups and ringtone settings go through the service.
  On 13+ the context is the service itself, and the re-label right after a choice may still read
  the old resources (the system's configuration change reaches the service on its own schedule);
  the binds after it carry an unchanged list and do nothing. `XmppConnectionService` has no
  `onConfigurationChanged`, so on 13+ channel labels follow a language change (in the app or in
  Android's settings) at the next service start, and below 13 a change of the system language
  with "System default" does too (risks).
  Tatrak's UI code that builds text away from an activity (the chat list and chat view models'
  snapshots, the inline message search, toasts and the archive snackbar shown after a background
  step) takes `appLanguageContext(context)`: the application context through `languageContext`
  with AppCompat's current locales, no activity reference, cached until the chosen or the system
  locales change; on 13+ it is the application context itself, returned before AppCompat is
  asked (its lookup walks the activity delegates, not safe off the main thread). `languageContext`
  overrides only the locales (a `Configuration` carrying just the locale list), so font scale,
  night mode and the other qualifiers follow the application's own configuration. The view models
  outlive the recreation after a choice and get the new context at their next build (the
  recreated fragment's refresh); the chat's text cache key holds the resolved private-message
  marker, so a cached text changes with the language. `applicationContext` used only for files, players, services and
  preferences stays as it was.
- Night background (owner, 2026-11-15; `NightBackground.kt`, preference `tatrak_night_background`:
  `blue_grey` default, `graphite`, `amoled`; unset or unknown = blue-grey). A plain preference read by
  key like `TatrakStyle`, `AppSettings` untouched. It replaces the old opt-in "elegant dark" switch
  (`tatrak_elegant_dark`, removed without migration) and the houses' own surfaces. Only the night
  changes; each style keeps one day set. Mapping (`neutralsOf(style, dark, night)` in the generated
  `ui/theme/Neutrals.kt`):

  | Night background | Telegram style | Slate and Sea |
  |---|---|---|
  | blue-grey | default night of `Theme.kt` (no neutrals) | `slateNight` (`SLATE_D`) |
  | graphite | `graphiteNight` (`GRAPHITE`: list `121214`, top bar `1A1A1D`, chat `0B0B0D`, incoming `1E1E22`, text `ECE9E6`) | `slateGraphiteNight` (`SLATE_GRAPHITE`: `111315`, `181B1E`, `0B0C0E`, `1E2124`, `E8EBED`) |
  | AMOLED black | `amoledNight` (`AMOLED`) | `slateAmoledNight` (the same set plus Slate's online green `4CC38A`) |

  AMOLED: background, surface and chat background `000000`; top bar `121212`; incoming bubble,
  surface variant, sheets / menus (`container`), drawer header and unread divider `1A1A1A`;
  highest container `262626`; dividers (`outline_variant`) `2E2E2E`; outline `666666` (3.7:1 on
  black); archive `3A3A3A`; text `E8E8E8`, muted `A0A0A0`, incoming time `999999`; date chip
  `CC262626`. Slate and Sea did not get a slate-tinted AMOLED set: every pair passes with the
  neutral one and on pure black a tint would only show in the raised layers.
  XML: `NightBackground.overlay(style)` names the overlay `BaseActivity` applies between
  `ThemeOverlay.Tatrak` and the accent: Telegram `0` (none) / `ThemeOverlay.Tatrak.Graphite` /
  `ThemeOverlay.Tatrak.Amoled`; Slate `ThemeOverlay.Tatrak.SlateSea` / `.SlateSea.Graphite` /
  `.SlateSea.Amoled`. Each equals its style's day neutrals by day, so the activity needs no
  night-mode check. Every overlay, the base `ThemeOverlay.Tatrak` included, also sets
  `colorSurfaceContainerLowest` .. `Highest` and `colorOutlineVariant` the way
  `ColorScheme.withNeutrals` maps them in Compose (Low = background, High = container), so classic
  Material dialogs and sheets get the same surfaces as Compose (before 2026-11-15 they inherited
  Material's `2B2930`); `NightOverlayTest` compares the resolved attributes with `neutralsOf`. With dynamic colours the setting is hidden in Appearance and not applied (its
  value is kept), as the elegant switch was.
- Frosted and Clear floating bars on Android 12 and later draw a light upper crescent and a shaded
  lower crescent over the fill. The rim follows the bar's shape and stays at its edge.
- Contrast (2026-11-15, `python3 art/tatrak/check_contrast.py`, `-v` for every pair; exit 1 on a
  failure): 9 accents x {Telegram, Slate and Sea} x {day, blue-grey, graphite, AMOLED}, 1541
  pairs, all pass; since 2026-11-19 also Glass, Warm Glass and Tinted Glass (below), 4365 pairs, and the floating
  bars' text, tabs and link over the translucent bar on pure black and white
  (floating bars), 6165 pairs, and the chat's floating composer and banner pills, 7965 pairs, and both again for "Blur under bars:
  Frosted" over the style's own content (background, chat background, incoming bubble, the accent's
  outgoing bubble, primary; primary added to the alpha search as a 3:1 part), 17685 pairs, all pass.
  "Clear" (fixed 0.72) is reported, not failed: 9000 more pairs, the ones below the need listed per set. Per surface set: text on background / top bar / incoming bubble / chat background
  / sheets / highest container / surface variant (4.5), muted text on the same except the bare chat
  background (4.5), top-bar muted, incoming time, warning bubble (4.5); for the generated sets also
  outline (3), date chip, drawer header (4.5) and the archive icon (3). Per accent: text, time and
  link on the outgoing bubble, link on background and incoming bubble, button text on primary (4.5);
  primary on background, badge text, white icons on `iconFill` of the primary and of the round file buttons,
  read check, `accent_in` / `accent_out` (3); the Telegram day drawer header on `primary_container`
  (4.5); reaction chips: the count on an own chip (`contentOn` on `accent_in` / `accent_out`) and on
  another's chip (the accent on itself at 14 % over the bubble), 3 as badge counts; Slate dock,
  every accent: selected label (`link`) on the top bar (4.5) and selected icon on its 14 % pill (3). The generator's fit pass makes them pass by construction (each slot is nudged away from
  the worst surface of the mode, in both styles and all night backgrounds); the script checks
  independently. Rules the fit pass applies:
  - Day `on_primary`: white, with the primary darkened until white reaches 4.5; light seeds (white
    below 3:1 on the seed: cyan, orange, gold) keep their hue and take dark text `1A1A1A` instead.
    Night `on_primary`: dark text on every lightened primary (Sea keeps its own `0B1F22`).
  - Day FAB (`secondary`) and badge under a white glyph are darkened to 3:1 for white.
  - `link` is the accent as text: fitted on backgrounds, bubbles and every top bar (4.5) and on its
    own 14 % pill (3). The Slate dock draws its selected item in `link`, not `primary` (Gold by day
    was 3.31:1 as primary); own reaction counts use `contentOn(accent)` instead of fixed white
    (Gold at night was 1.82:1).
  - Informational, not a failure: the primary used as text (text buttons, section titles) is 3.0
    to 4.0 on day surfaces for most accents (the script prints the list); the plan asks 3:1 for
    primary on background.
- Telegram day / blue-grey neutrals adjusted by the check (they live in `Theme.kt`, mirrored as
  `TELEGRAM_L` / `TELEGRAM_D` in the generator, keep both in sync): day muted text `75787A` ->
  `6C6E70`, day top-bar muted `848688` -> `747678`, day incoming time `A1AAB3` -> `71777D`, night
  muted `7F8B96` -> `96A0A9`, night incoming time `6D7F8F` -> `7D8D9B`; XML `on_surface_variant` day
  `6C6E70`, night `93A0AC`; graphite outline `3A3A3E` -> `616165` (was 1.7:1).
- The Appearance picker shows the nine accents as 48 x 48 dp touch targets (40 dp circles, 4 dp
  apart) in a `FlowRow`: one line where it fits (about 500 dp), two lines on a phone (6 + 3 at
  360 dp); the selected circle with a ring and a check, radio role and label per target. "Night background" (three radio rows) follows the theme radios and the dynamic-colours
  switch. When dynamic colours are active, Appearance hides both the night background and the
  accent picker. Their saved choices apply again when dynamic colours are turned off. The style
  cards preview the chosen night.
- Compose: `TatrakTheme(accent = rememberAccent())` reads the same overlay through
  `resolveAccent` (a `ContextThemeWrapper` with the wanted night mode) and updates live via a
  SharedPreferences listener. Accent slots change; neutrals follow the style and the night background
  (`TatrakTheme(style, nightBackground)`).
  With dynamic colours on (API 31+, stage 7a) `TatrakTheme` takes the accent slots from
  `dynamicLight/DarkColorScheme` instead (`dynamicAccent`). Only the accent follows the wallpaper:
  Compose keeps the Telegram neutrals, and since 2026-11-05 `BaseActivity` applies
  `ThemeOverlay.Tatrak` (neutrals only) under dynamic colours too, so XML screens match; since
  2026-11-15 that includes `colorSurfaceContainer*` (dialogs and bottom sheets lost the wallpaper
  tint and use the Telegram containers, as Compose does).
- Icons on accent fills are white in both themes (owner, 2026-12-27): the fill is `iconFill(accent)`,
  the accent darkened just until white reaches 3:1, e.g. night blue `5DA7E8` ->
  `569AD5`; an accent that already carries white is unchanged. Used by the round buttons in bubbles,
  the recording microphone, "Commands", "All accounts", the strip under a swiped chat, the tick on
  the chosen swatch and check boxes (`ui/common/CheckMark.kt`). Classic check boxes take it from
  `tatrakIconFill` and `Widget.Tatrak.CheckBox` in the accent overlays; under dynamic colours these
  stay the system's. The "Delete" strip at night is Telegram's `E56555` (`key_dialogSwipeRemove`, 3.3:1;
  owner), because the night error colour darkened for white came out a dull pink. Telegram's icons on such fills are white in all its themes. Rejected: white on
  the unchanged accent (down to 1.8:1 on gold) and 4.5:1.
- Text on accent fills (unread badges, folder-tab counters, scroll-down counter, own reaction counts)
  uses `contentOn(fill)`: near-black `1A1A1A` on a fill with luminance > 0.30, white otherwise (was
  0.45 until 2026-11-15). At 0.30 any fill reaches 3:1 (white at least 3.0 below, near-black at least
  5.8 above); `glyph()` in the generator mirrors it. Effect: the night accents and the grey muted
  badges take dark text; blue's day badge `229AF0` keeps white (3.0).
  The round buttons for a new chat, a new contact and blocking have a white icon on `ChatColors.fab` (owner, 2026-12-31): `iconFill` of
  the accent as the picker shows it (`Accent.swatch`) by day, of `primary` at night and under dynamic colours. The day `primary` is darkened
  for text, so it is not used. Rejected: 4.5:1 (2026-11-15 to 2026-12-31; too dark by day) and the accent unchanged (2.4:1 on gold).

## Slate and Sea style (2026-11-03)

Setting `tatrak_style` (`telegram`, `slate_sea` and the Glass keys below), read by key in
`ui/theme/TatrakStyle.kt` (not in `AppSettings`). Design: design_draft.

- Precedence: dynamic colours (neutrals dropped in `TatrakTheme`), then `neutralsOf(style, dark,
  night)` (generated): Slate's day set by day, the night background's set of the style at night
  (table above). XML: `ThemeOverlay.Tatrak.SlateSea` or its graphite / AMOLED variant is applied in
  `BaseActivity` before the accent.
- Sea accent (`0B6F7A`; night `5CC4CE` with dark text, outgoing bubble day `CFE9EC`, night `12414A`).
  The stored accent is never changed: `TatrakStyle.effectiveAccent` gives Sea only while the key is unset
  and the style is Slate and Sea (Compose `rememberAccent` and `BaseActivity` both use it).
- Avatars: `LocalAvatarShape` (circle, or rounded square 36%) used by `LetterAvatar`, `ChatAvatar`, the
  archive avatar; the online dot / check moves 3 dp into the corner (`LocalAvatarDotOffset`). Bubbles,
  badges, FAB, icon circles stay round / unchanged. Shapes also apply with dynamic colours.
  Since 2026-11-15 the shape is its own Appearance setting (`AvatarShape`, preference
  `tatrak_avatar_shape`: round / rounded square, `TatrakStyle.kt`); while it was never chosen it
  follows the style (Telegram round, Slate and Sea square), a stored choice wins in either style.
- Appearance: a Style section (cards), a note under dynamic colours. Unread-divider override now
  applies by day too (`ChatScreenTheme`).
- Palette (day / night) mapped to `Neutrals`: background and surface `EEF1F4` / `0F1316`; top bar, incoming
  bubble, sheets `F8FAFB` / `171C20` (bubble `1F262B`); chat background `E3E9EE` / `0F1316`; text and
  on-top-bar `14191F` / `E6EAEE`; muted, time and on-top-bar-muted `56616C` / `98A3AD`; variant `E3E9EE` / `1F262B`;
  highest container and outline-variant `DCE2E8` / `2A323A`,`232B31`; outline `7C8791` / `5E6B76`; archive and swipe
  `7F8C98`,`768390` / `3A444D`; drawer header `2B3A44` / `1F262B`; unread divider `F8FAFB` / `1F262B`;
  date chip `B326323B` / `CC1F262B`; online `2FA85A` / `4CC38A`. Source: `SLATE_L`, `SLATE_D` in `art/tatrak/gen_accents.py`.
- Contrast (2026-11-04 Slate-only run; since 2026-11-15 the script covers every accent and night, above):
  `python3 art/tatrak/check_contrast.py` (reuses `cr()` of the generator; 4.5 text, 3 icons).
  Result: all pairs pass (body and muted text on every Slate surface 4.8 to 16.9, link 5.4 to 11.2, time on
  outgoing 6.0 / 6.6, badge and button text 5.9 / 8.3, date chip 5.6 / 16.1, check marks 4.6 and up, outline 3.2 / 3+).
  First run failed three pairs, fixed: white icon on archive / swipe by day (1.9 / 2.5, now darker), night
  outline (1.9), and the warning bubble text by day (3.77; `warningText` darkened to `8F5600`, which also
  changes the Telegram style slightly). Not a failure but worth knowing: other accents keep their own link /
  time colours on slate surfaces (cyan, green, pink, orange links are 3.0 to 4.0 on the incoming bubble, as in Telegram).

## Slate and Sea phase 2 (2026-11-04)

`TatrakTheme` provides `LocalTatrakStyle` and `LocalTatrakFont` (Manrope family in Slate, null otherwise); composables read the locals, never the preference. Slate-only branches (the Telegram code path is the old code verbatim): chat list `bottomBar` with `ChatListBottomBar` (compose button, dock of four shortcuts, hidden by `dockVisible` while searching, in the archive or selecting; no FAB; search is the top bar's icon since the owner dropped Slate's search pill on 2026-12-14), `SlateComposer` in `Composer.kt` (pill over the wallpaper, insets outside the pill, reply or edit and emoji panels as separate blocks, recording halo and mic ring), `BubbleShape(soft = true)` with `bubbleRadii` (20 dp and 6 dp, no tail), a `Typography` with only the font family changed, `StyleCards` in Appearance (fixed preview colours mirroring the generator). The font is applied explicitly to `BodyStyle`, `MetaStyle` and the composer `BasicTextField`; XML screens keep the system font. Font license: [Manrope](../../src/main/res/raw/tatrak_manrope_ofl.txt).

## Corners (2026-12-18, issue #20)

Appearance -> "Corners": a slider 0-100 % in steps of 10 (Telegram's "Message corners", 0-17 dp,
sets the bubbles only; monocles has no setting). Key `tatrak_corners` (`Corners`); never set means
100, the design as it was, so no migration. `TatrakTheme` provides `LocalCorners` (a fraction).
It scales `bubbleRadii` (the small grouped radius never exceeds the big one, so 0 is square; the
tail stays), the floating pieces through `barShape()` (circle at 100 %, `RoundedCornerShape` of
half the percent below it: header pieces, folder tabs, bottom bar and its selection, search and
new-chat buttons, profile header buttons) and the radii of the floating composer island, pinned
banner and voice bar. Full-width bars, the classic FAB, avatars and inner elements (reply quote,
reactions) keep their shapes.

## Glass, Warm Glass and Tinted Glass (2026-11-19)

Plan and owner decisions: floating style (steps 1 and 2). Keys of
`tatrak_style`: `glass`, `warm`, `tinted` (`TatrakStyle.GLASS`, `WARM`, `TINTED`). Cards "Glass",
"Warm Glass", "Tinted Glass" (the Russian labels translate them literally).

Since 2026-12-14 (owner) Appearance shows one "Glass" card for all three and a "Glass tint" section
under the cards (Neutral / Warm / Accent-tinted, radio rows with the old card summaries) while a
Glass style is in force and dynamic colours are off. The card shows and keeps the tint in force
(plain Glass when another style is). The stored keys are unchanged, so no migration;
`TatrakStyle.isGlass` names the three. An unset or unknown style uses neutral Glass. Floating bars
are on for Glass unless a bar preference was saved. A stored style or bar choice still applies.

- Telegram's look except the colours: round avatars unless `tatrak_avatar_shape` says otherwise,
  system font (`LocalTatrakFont` null), Telegram bubbles, Telegram composer and chat list (no dock;
  every `== TatrakStyle.SLATE_SEA` branch stays Slate-only). An unset accent stays blue.
- Precedence as for Slate: dynamic colours drop the neutrals; otherwise
  `neutralsOf(style, dark, night, accent)` gives the style's day set or the night background's set
  of the style. `accent` matters only for Tinted (the accent in effect, as `TatrakTheme` gets it).
- Sets in `art/tatrak/gen_accents.py`: `GLASS_L`, `GLASS_D` (the blue-grey choice = the style's own
  night), `GLASS_GRAPHITE`, `GLASS_AMOLED` (= the neutral `AMOLED` set) and `WARM_L`, `WARM_D`,
  `WARM_GRAPHITE`, `WARM_AMOLED` (AMOLED's black grounds, warm raised layers). The owner's starting
  colours, then `fit_neutrals()` nudges only text-like slots (text, muted, incoming time, top-bar
  muted, outline, white-text drawer header, archive, date chip) until the contrast pairs pass. Final
  values (day / blue-grey / graphite / AMOLED; background, top bar, chat background, incoming bubble,
  text, muted):

  | Set | background | top bar | chat | incoming | text | muted |
  |---|---|---|---|---|---|---|
  | Glass day | `F2F2F7` | `FFFFFF` | `E5E5EA` | `FFFFFF` | `111114` | `66666C` (fit, was `6B6B72`) |
  | Glass night | `0E0E10` | `1C1C1E` | `0E0E10` | `1F1F22` | `F2F2F5` | `9C9CA3` |
  | Glass graphite | `151517` | `1D1D20` | `0B0B0C` | `232326` | `ECECEE` | `A3A3A8` |
  | Glass AMOLED | `000000` | `121212` | `000000` | `1A1A1A` | `E8E8E8` | `A0A0A0` |
  | Warm day | `F5F3EF` | `FFFDF9` | `ECE8E1` | `FFFDF9` | `1A1816` | `6C6862` (fit, was `6E6A64`) |
  | Warm night | `121110` | `1E1C1A` | `121110` | `22201E` | `F2EFEA` | `A09B94` |
  | Warm graphite | `161514` | `1E1C1A` | `0D0C0B` | `242220` | `EDE9E4` | `A8A39C` |
  | Warm AMOLED | `000000` | `141210` | `000000` | `1C1A17` | `E8E8E8` | `A39E97` |

  Other slots follow the Slate pattern: surface variant and highest container one step from the
  ground (`E5E5EA` / `EBE8E2` by day), dividers `D1D1D6` / `DDD9D2`, drawer header dark (`2C2C2E` /
  `3A342D` by day, the bubble colour at night) with white text, date chip `B3` + `3A3A3C` / `3D3731` by
  day and `CC` + the bubble at night, unread divider = incoming bubble, online green = Telegram's.
  The fit pass also changed the night outline: Glass `5E5E64` -> `606066`, Warm `625D57` -> `65605A`.
- Graphite for Glass and Warm: the style's own night is already near-black, so graphite is a
  softer charcoal (lighter ground, darker chat background) in the same cast.
- Tinted Glass (Compose only): `TINTED[accent]` = the Glass sets with the accent's seed mixed into
  every surface slot, 4 % by day and 6 % at night; AMOLED keeps `000000` grounds (background,
  surface, chat background, lowest container) and tints the raised layers; text slots stay neutral
  and are re-fitted (by day the muted text moves one step darker for every accent). 9 accents x 4
  sets = 36 sets, emitted as `tinted<Accent><Day|Night|GraphiteNight|AmoledNight>` in `Neutrals.kt`.
  Example, violet: day background `EEECF5`, top bar `FAF9FD`; night `16131B`, `232029`.
- XML: `NightBackground.overlay(style)` gives `ThemeOverlay.Tatrak.Glass` / `.Glass.Graphite` /
  `.Glass.Amoled` for Glass and for Tinted (owner: the tint is Compose only, settings pages are
  neutral grey), `ThemeOverlay.Tatrak.Warm` / `.Warm.Graphite` / `.Warm.Amoled` for Warm. Each
  equals its style's day set by day; `NightOverlayTest` compares them with `neutralsOf`.
- Accent fit: an accent's slots are fitted against every style's sets and its own tinted sets.
  Adding the new sets moved four day slots slightly: blue link `2472AD` -> `2370A9`, cyan primary
  `1C99A7` -> `1B97A6`, pink `accent_in` `D95789` -> `D75687`, orange link `9F5D20` -> `9D5C1F`.
- Contrast: the same pairs as Slate's (without the dock and composer-pill pairs, which are
  Slate-only) for Glass and Warm under each night, and for each tinted set with its own accent only:
  4365 pairs in all, all pass.
- Appearance: five style cards in a row that scrolls sideways (148 dp each; it opens with the chosen
  card second from the left), stacked as before when
  the font scale is above 1.3 or the screen is narrower than 340 dp. The card previews read their
  colours from `neutralsOf` (Telegram's fixed colours where it has none), so Tinted's card shows the
  chosen accent.

