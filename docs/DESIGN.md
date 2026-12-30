# Design system

The look of the app, as drawn on the "Android app mockups" canvas. Inspired by the *ergonomics* of
PetKit's own app:
- device cards in a two-column grid;
- a device page built around an illustration with labelled hotspots;
- a bottom action sheet;
- big daily figures compared with yesterday.

The identity itself is original: palette, type and illustrations. Icons are Material Symbols
(below). **No PetKit logo, colour or app artwork is used anywhere.** The one exception, decided by
the owner (issue #69), is PetKit's product photo of each supported model (below, Illustrations),
© PetKit and listed in `NOTICE`; a model without one shows our own simplified drawing.

## Tokens

Defined once in `core:designsystem` (`PkColors`, `PkTypography`, `PkShapes`, `PkSpacing`) and
exposed through a `PkTheme` composition local; screens never use raw values.

### Colour (light)

| Token | Value | Use |
|---|---|---|
| `background` | `#EEF0F7` | Screen background |
| `surface` | `#FFFFFF` | Cards, sheets |
| `surfaceMuted` | `#F1F2F9` | Secondary buttons (with an `outline` edge), tiles |
| `onSurface` | `#1B1F24` | Primary text |
| `onSurfaceMuted` | `#5B6470` | Secondary text (6.0:1 on white, 5.3:1 on `background`) |
| `accent` | `#3F51B5` | Primary actions, selected tab, OK state (6.9:1 on white) |
| `accentContainer` | `#E8EBFB` | Accent backgrounds, "idle" band |
| `onAccentContainer` | `#2A3790` | Text on accent backgrounds |
| `secondary` | `#0F6E66` | Second pet colour, informative chips |
| `warning` | `#B45309` | Attention states, alert dots |
| `warningContainer` | `#FFF4E5` | Alert banners and pills |
| `onWarningContainer` | `#7A3A06` | Text on alert backgrounds |
| `success` | `#1F7A3A` | "Served", "idle" status text |
| `danger` | `#B42318` | Sign out, destructive confirmation |
| `outline` | `#D6D9E4` | Field borders, separators, the edge of secondary buttons and of chips that are off |

Device pages use a soft vertical gradient behind the hero, tinted per family: litter
`#E6E9FA`, feeder `#E8EEF7`, fountain `#E2EFF7`, pet `#F6EBDF`, each fading into `background`.

Three "on" tokens complete the table for text and icons on filled colours: `onAccent`
`#FFFFFF` (6.9:1), `onSecondary` `#FFFFFF` (6.1:1), `onDanger` `#FFFFFF` (6.6:1).

### Colour (dark)

Every token has a dark value. Text tokens keep at least 4.5:1 on the surfaces they are drawn on:
`PkColorsContrastTest` (core:designsystem) computes the WCAG ratio of every such pair in both
palettes and fails the build below 4.5:1. Ratios are against `surface` unless stated.

| Token | Value | Contrast |
|---|---|---|
| `background` | `#101219` | — |
| `surface` | `#1A1D27` | — |
| `surfaceMuted` | `#252936` | — |
| `onSurface` | `#E6E9ED` | 13.8:1 (15.4:1 on `background`, 11.9:1 on `surfaceMuted`) |
| `onSurfaceMuted` | `#A4ADB9` | 7.4:1 (6.4:1 on `surfaceMuted`) |
| `accent` | `#B4C0FF` | 9.5:1 |
| `onAccent` | `#0E1A5C` | 9.0:1 on `accent` |
| `accentContainer` | `#262F63` | — |
| `onAccentContainer` | `#DCE1FF` | 9.7:1 on `accentContainer` |
| `secondary` | `#6ED3C7` | 9.5:1 |
| `onSecondary` | `#00201D` | 9.6:1 on `secondary` |
| `warning` | `#F2A65A` | 8.3:1 |
| `warningContainer` | `#3A2810` | — |
| `onWarningContainer` | `#FFD8A8` | 10.5:1 on `warningContainer` |
| `success` | `#74CF8F` | 8.9:1 |
| `danger` | `#FF8B7E` | 7.4:1 |
| `onDanger` | `#3A0904` | 7.6:1 on `danger` |
| `outline` | `#3A3F52` | Separators and edges only, like its light value |

Hero tints in dark: litter `#1E2342`, feeder `#1B2433`, fountain `#15293A`, pet `#33281C`.
`photoPlate` is what a product photo lies on: nothing in light, `#DDE2E7` in dark (Illustrations). In dark, filled colours
are light and their "on" colours dark, the reverse of the light palette. The live-video screen
is always dark.

Pets get colours in a fixed order so charts and avatars agree everywhere: accent, secondary,
then rose (`#A8436A` light, `#F291B3` dark) and ochre (`#8A5A00` light, `#E8BE6A` dark), each
at least 5.7:1 on `surface`. A Dual-Hopper's hoppers have theirs too, the food drawn in each and
the portions it gave: hopper 1 indigo, the accent (`#3F51B5` light, `#B4C0FF` dark), hopper 2
orange (`#B45309` light, `#F2A65A` dark), each at least 4.5:1 on `surface` and always beside its
name. Every coloured state also has a label or a shape, never colour alone: a selected filter chip carries a
check mark, a mode chip says "On" or "Off".

### Type

| Style | Font | Size / weight |
|---|---|---|
| Display (home title) | Plus Jakarta Sans | 28 / 800 |
| Headline (section, big figures) | Plus Jakarta Sans | 22–34 / 800 |
| Title (card, page) | Inter | 15–20 / 600–700 |
| Body | Inter | 14–15 / 400–500 |
| Label | Inter | 11–13 / 500–600 |

Both fonts are SIL OFL and bundled (no network font loading): the variable files from Google
Fonts (`google/fonts`, `ofl/inter` and `ofl/plusjakartasans`), each weight an instance of the
`wght` axis, with their licences in `core/designsystem/licenses/`. Sizes are in `sp` and follow
the user's font scale; layouts are checked at 130 %.

### Icons

Material Symbols first: Google's Material 3 icon set, Rounded style, weight 400, unfilled, 24 dp,
under the Apache License 2.0 (`core/designsystem/licenses/`). They live in `PkIcons` as path data
copied from `google/material-design-icons` (the source commit and each symbol's name are in the
file), not through the Compose material-icons libraries, which stopped at 1.7.8. An icon is drawn
for the project only where no symbol fits. Icon-only controls are `PkIconButton` (48 dp, round, on
the surface colour) with a TalkBack label; the way back from a screen is `PkBackButton`, a left
arrow mirrored in right-to-left languages.

### App icon

Patoune's icon is a paw drawn for the project (issue #107): four rounded toes above a rounded pad,
white on the accent (`#3F51B5`). It is an adaptive icon (`app/src/main/res/mipmap-anydpi/`): a
vector foreground kept inside the 66 dp safe zone, a solid background, and the same paw as the
monochrome layer of Android 13's themed icons. The notifications' small icon is the same paw as a
white silhouette (`push`, `ic_notification`). The 512 px rendering is `docs/icon-512.png`.

### Shape and spacing

- Radius:
  - cards 22–24 dp;
  - tiles and pills 16–18 dp;
  - buttons and fields 14–16 dp;
  - chips fully rounded;
  - bottom sheet top corners 26 dp.
- Spacing scale 4 dp; screen gutter 16–20 dp; gap between cards 12 dp.
- Elevation is a hairline shadow only (cards), plus a soft upward shadow under the action sheet.

## Components

| Component | Where | Notes |
|---|---|---|
| `DeviceCard` | Home | Name, the model's product photo (56 dp, else the family's glyph), headline figure, 24 h strip (its axis alone on a day with no event), status band (idle / busy / offline / error) |
| `AlertBanner` | Home | Warning container, one line, chevron to the device |
| `PetChip` | Home, Pets | Avatar (photo or initial on pet colour), name, weight, visits today |
| `DeviceHero` | Litter, Feeder, Fountain | With the model's photo: the photo fills the hero, each `HotspotPill` right beside a dot on its part (positions per photo, `PhotoSpots`), kept inside the frame, overlapping pills pushed apart, a part the photo does not place under it. Without one: the family's drawing with the pills on either side, positions defined per family in a small layout table |
| `LitterWorkCards` | Litter | What the box is at, one card per matter: `CycleCard` (progress bar only with an estimate), the maintenance banner and the emptying's card on `warningContainer`: orange, not red, for a state the user chose. Titles are polite live regions for TalkBack |
| `MaintenanceCard` | Home | The same banner for a box in maintenance, opening its page, with "Exit maintenance" |
| `GuideScaffold` | Litter (emptying, adding litter) | One step per screen: a segment per step ("Step 2 of 5" in words), the drawing, a heading, a sentence, what the step follows, and its buttons at the bottom, full width. Scrolls from the top when it does not fit. Knows nothing of litter, for the next guide |
| `HotspotPill` | Device pages | Label and value, a dot on the illustrated part, colour by state, tappable |
| `ModeChip` | Device header | Shows an on/off mode from a switch entity: `accentContainer` with an `accent` edge when on, `surface` with an `outline` edge when off, so that it stands out from the header's tint; on a fountain, only the features that are on, after its battery |
| `StatCompareTile` | Device (litter box, W7H, camera feeder), Pet | Big figure and the change since yesterday: a neutral arrow (Material Symbol, never a good/bad colour) and the amount, read in words by TalkBack ("2 more than yesterday") |
| `DayStemChart` | Litter, Fountain (W7H), camera feeder | 24 h × duration: a stem from the axis per visit, drink or meal eaten, capped with a dot in its pet's colour (unknown pet neutral); events close in time are spread a few dp apart; a drink or meal eaten with no duration a hollow mark on the axis; pet filter; on a camera feeder, inside its Today card, under the tiles |
| `ActionSheet` | Device pages | Pull handle, 4 actions per row, primary action filled; none when the device has no everyday action and every other one is on a part's pill; on a fountain whose mode can be set, the row is its mode (the reported one filled and bold, a tapped one with a spinner until reported), actions behind More; behind More, an action the server describes has that description under its name in `onSurfaceMuted` body text (`ActionDescription`), as it has under its button on a part's dialog |
| `ConfirmDialog` | Destructive actions | Explains the effect (the action's description first, when the server gives one), danger-coloured confirm; a slot for more, such as an emptying's before and after |
| `TimelineRow` | History, device activity | Time rail, icon or pet avatar, title, details, media thumbnails; on a device page, one row per visit, drink or meal (photo, else initial on the pet's colour, else a paw) with the steps that followed indented under a dotted connector, a failed one in `danger` with its reason; on the feeder's day, a meal's portions per hopper in the hopper's colour and the event's clip as a thumbnail at the end, nothing when it has none |
| `DayStrip` | History | 7 days, selected one filled |
| `FilterChips` | History (a row of their own, under the pickers), feeder's day | Single-select; the feeder's day counts each chip ("Meals 4") |
| `SettingRow` | Settings, device settings | Switch, select, number, time, text editors per entity type |
| `LiveCard` | Camera device pages | At the top, under the header and its chips, in place of the hero (a camera's page has none: only the parts needing attention show, as their pills under the status line): the live video playing in place (16:9), once played: the page opens on the latest still with a round play button in its middle (TalkBack: "Play the live video"), nothing connected. Until the first frame, the latest still (cropped) with "Still from 14:32" in a veiled pill at the bottom left and a busy indicator over a light veil; playing, the "Live" badge top left; an error and "Watch again" over a darker veil, with the live screen's words. Sound and full screen are round buttons at the top right, away from the camera's time stamp at the bottom, always pressable. Talk under it. Full screen (`LiveCardFullscreen`) is the same picture in the whole window, landscape: sound, snapshot and the way back top right, Talk bottom centre on a veil. Dark in both themes, like the live screen. The card itself is not a button: TalkBack reads it as "Live video of …" with the still's time, then its controls |
| `VideoPlayer` | Live | Live badge, measured delay, fullscreen, mute, snapshot |
| `TalkControls` | Live | Talk held to speak: "Hold to talk" in the accent colour, "Connecting…" while held, "Talking · release to stop" in `danger` with a red dot and what is happening under it; a camera that cannot talk keeps the button (secondary, crossed-out microphone) with the reason under it, and pressing it says what to do. Errors and the microphone permission are said under it, announced by TalkBack; TalkBack's double tap toggles instead of holding |
| `StateViews` | Everywhere | Skeleton loading, empty (illustration and one line), error with retry, offline banner |

Every component has light/dark × EN/FR previews and a screenshot test.

## Illustrations

**Product photos** (issue #69): PetKit's own shot of each supported model, the device alone,
shipped unedited as lossless WebP of at most 900 px in `core:designsystem` (`drawable-nodpi`,
`DevicePhoto`, keyed by the server's codename). They are © PetKit and not covered by the MIT
licence (`NOTICE`). A photo's pixels are never altered: its white background melts into the page
by a multiply blend on what lies under it (the hero's tint, the card's surface), which keeps the
shading of a white product. In dark the same blend would sink the product into the page, so the
photo lies on a light rounded plate (`photoPlate`). The positions of a photo's parts are given in
percent of the photo padded to a square, per photo. Where PetKit sells several
generations under one codename (`t4`, `d4h`, `d4sh`), the photo is the one of the generation the
server reports (`DeviceSummary.generation`), with that photo's pill positions; no generation
(unknown, or a server that predates them, which names the device by its codename alone, "Pura
Max") is the first, so the photo matches the name shown. A generation without a photo (a Pura
Max 3) keeps the drawing, never another generation's photo (`DevicePhoto.of`).

**Drawings**: simple line-and-fill drawings, one per family (litter box, feeder, fountain, camera
litter box), with anchor points for hotspots; what a model without a photo shows.

**Guides** (issue #155): our own line drawings of a litter box, drawn in code
(`LitterGuideDrawing`) from the theme's colours: the box in outline, what to act on in the accent
colour with an arrow for the gesture, trouble in the warning colour. They show the gesture, not
the model, copy nothing from PetKit's manuals, and are decoration for TalkBack: the heading and
the sentence say it all. In French the magnetic litter remover is the "extracteur magnétique", a
working name.

## Copy

- Short, plain sentences; sentence case; no exclamation marks.
- Device and pet names are user data and are never translated.
- Units come from the locale: "4,3 kg" in French, "4.3 kg" in English.
