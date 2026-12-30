# Product specification — v1

The Android client for [petkit-local](https://github.com/Gamso/petkit-local): it talks only to
the user's own petkit-local server, through the authenticated phone-app API (`/app/v1`), and
never to PetKit's cloud or to Home Assistant. The one exception is a CTW3 fountain the owner stands
next to, whose drink history the phone reads over its own Bluetooth (§5.9, decision 6).

Mockups: the design canvas "Android app mockups" (eight screens, French copy). Screens below are
numbered as on the canvas.

## 1. Goals

- Give a household the day-to-day experience of PetKit's own app — see each device at a glance,
  act on it, follow what the pets did — against a server they run themselves.
- Work from anywhere: the server is reached through the user's own domain (Cloudflare tunnel,
  reverse proxy). No VPN.
- Two languages from day one: English and French, following the phone's language.

## 2. Non-goals for v1

- Adding a device, Wi-Fi/Bluetooth provisioning, firmware patching or flashing — the panel does
  that, on the LAN.
- Anything Home Assistant does: automations, dashboards, other brands.
- Several servers or several accounts in one app.
- iOS.

## 3. Users and access

- **One account per server.** The server holds one password (issue 71); every phone signs in
  with it and receives its own session token. There are no user roles.
- A session dies after **90 days without use**, on logout, when revoked from the panel, or when the
  password changes. The app then returns to sign-in and says why.
- The server can be anywhere the phone can reach over **HTTPS**. Plain HTTP is accepted only for a
  private LAN address, with a warning.

## 4. Devices in scope

The API exposes every device the server knows. The app renders three families with a dedicated
screen and everything else with a generic one.

| Family | Models | v1 screen |
|---|---|---|
| Litter box | Pura Max (T4, confirmed on hardware), Pura X (T3), Purobot Max Pro 2 (T5), Purobot Ultra (T6), Crystal Duo (T7) | Dedicated (3) |
| Feeder | Fresh Element Solo (D4), Gemini (D4S), YumShare Solo (D4H), YumShare Dual-Hopper (D4SH), older feeders | Dedicated (6) |
| Fountain | EverSweet Ultra AI (W7H, Wi-Fi, confirmed on hardware), EverSweet 3 Pro (W5), EverSweet / W4X (W4), Solo 2 (CTW2), Max Cordless (CTW3): the last four Bluetooth-only, relayed by a litter box or feeder | Dedicated (9) |
| Others | Pura Air (K2/K3) | Generic: status, entities, actions |

Capabilities are read from the API (`DeviceDetail.actions`, entity `settable`, `is_camera`),
never hard-coded per model, except for layout choices (which entity goes where on a dedicated
screen).

## 5. Screens

### 1 · Sign-in
- Fields: server address, password, this phone's name (prefilled with the phone model).
- On submit: normalise the address, call `GET /info`, then `POST /auth/login`.
- Errors in place:
  - not a petkit-local server;
  - no password set on the server, which tells the user to set it in the panel's "Phone app access" card;
  - wrong password;
  - locked out for N seconds (HTTP 429 `Retry-After`);
  - unreachable server;
  - local network access refused. From Android 17, reaching a server on the LAN needs the
    `ACCESS_LOCAL_NETWORK` runtime permission; without it packets are silently dropped. The app
    asks for it, with its reason, before probing a LAN address;
  - the server's certificate refused (section 8). The screen shows the host, the certificate's
    subject, its validity dates and its SHA-256 fingerprint, and says why:
    - not signed by an authority the phone trusts (a self-signed certificate, a home CA not
      installed on the phone): it offers **Trust this certificate**, which pins it for this
      address and signs in again;
    - another certificate than the one pinned for this address: the new fingerprint next to the
      old one, and **Trust the new certificate**;
    - not for this host, or expired or not yet valid: refused, with nothing to trust.

### 2 · Home
- Title (the household; single, not switchable in v1), notification bell, alert banners for
  anything needing attention (consumable, error, offline device).
- While notifications are on but Android 13+ does not let them show, a banner above the alerts
  says so, with "Allow" (Android's prompt, or its notification settings for the app once refused
  for good) and "Not now", which puts it away until the next sign-in; Settings keeps its prompt.
- **Pets** row, after the alerts and any maintenance card: avatar, weight, visits today.
- **Device grid**, two columns, one card per device:
  - name, and the model's product photo (the family's glyph without one). A device's name, here
    and everywhere in the app, is the full product name the server gives (`model_name`, "Pura
    Max 2"), or its `model` from a server that does not send one;
  - the family's headline figure: visits today for a litter box, portions served for a feeder, water level for a fountain;
  - a 24-hour strip of the day's events, its axis alone while there is none;
  - a status band at the bottom: idle, busy, offline, error. An error shows in full. A part someone
    opened or took out is named ("the side cover is not closed") on the models where that was
    seen, here and wherever the fault shows; elsewhere the fault keeps the device's or the
    server's name for it.
- **A litter box in maintenance** has a card of its own above the grid: since when, that it will
  not clean, and "Exit maintenance". Its status band is orange: a chosen state, not a fault.
- Pull to refresh. Live updates while open.

### 3 · Litter box
- Header: name, settings shortcut, **mode chips** (auto clean, auto deodorize — from switches).
- **Hero**: the product photo of the model and generation the server reports, else our drawing
  of the family, with **hotspot pills** on its parts:
  - litter level;
  - waste bin;
  - deodorizer liquid or N50;
  - any other consumable the model reports.

  Each pill opens the matching setting or explanation, and its colour follows its state.
- Live status line: idle, cleaning, pet inside, error with its label. How the device connects (MQTT,
  HTTP) is in its settings only, here and on the other device pages.
- **Today** card: visits and average duration, each with the change since yesterday as a neutral
  arrow and the amount ("↑ 2 since yesterday"); nothing when yesterday has no visit to compare with.
- **24-hour chart**: one stem per visit, from the axis at its time up to its duration, capped with a
  dot coloured per pet, with a pet filter.
- **Activity**: the day's timeline for this device, linking to History. One row per visit with
  the pet's photo (its initial on its colour without one, a paw for a pet the box could not tell)
  and a sentence ("Mochi spent 1:35 · 4.3 kg"); under it, the steps the server grouped with the
  visit (cleaning done, deodorizing done, a failed one with its reason). A pet seen and a
  cleaning on its own are single rows with their symbol. The feeder and fountain pages list their
  meals and drinks the same way.
- **Bottom action sheet**: the model's actions (clean, level, deodorize…), from
  `DeviceDetail.actions`. Destructive ones ask for confirmation and send `confirm: true`. An
  action the server describes (`Action.description`, translated by key: Food Replenished
  serves a portion from an empty hopper, Gamso/petkit-local#215) says so beside its button: under its name behind
  More, under its button on a part's dialog and in the settings, and first in its confirmation.
  A tile in the collapsed row has no room for it.
- **Restart** (`reboot`, Gamso/petkit-local#180), on every embedded-Linux model (T5, T6, T7, D4H,
  D4SH, W7H) since the server offers it there: behind More, last, confirmed, its description
  saying the device goes off line for about a minute and that a running meal or cleaning is cut
  short. The page then shows the device off line until it reports again.
- **What the box is doing** (issue #155, petkit-local#197), in one card under the status line,
  from the cycle the server reports (`DeviceDetail.cycle`, `last_cycle`), whoever started it:
  - *Cleaning, emptying, leveling*: how long it has run and, once the server knows how long that
    box usually takes, a bar and the time left, always called an estimate. Without a start the
    card says neither. Paused, it says why (a pet near, a pet inside, the cover) and offers
    Resume. Times are the server's; a phone whose clock is behind never shows a negative one.
  - *Maintenance*: an orange banner, since when, and "Exit maintenance", which is also first in
    the action sheet. The request is "sent" until the box says so; it is then leaving (the drum
    goes back to its place) before it is out. After 60 seconds without a word from the box, the
    banner says that it did not confirm, and offers to try again.
  - *An emptying*, from the request until the user says that the remover is off (below).
  - An older server sends no cycle: no progress, and the maintenance banner comes from
    `device_status` alone, without a time.
- **Emptying the litter** needs hands: PetKit's magnetic remover has to be clipped on the sifter
  before, and taken off after. No box reports it, so the app asks and never claims to have checked.
  - A five-step guide, one screen each with a drawing: a new bag, the remover on, empty, wait, the
    remover off. It can be left and found again where it was; it is offered for the models whose
    manual was read (`DumpProcedures`: Pura Max, Pura Max 2, Purobot Max Pro 2). The others keep
    the plain confirmation.
  - Once an emptying went to its end from this phone, a short confirmation replaces the guide:
    what to have done before and to do after, with "See the steps again".
  - Afterwards the card asks for the remover to be taken off until "Done", and offers to clean the
    drum (maintenance) or to add litter. An emptying that stopped, or found the bin full, says so
    and offers to start again.
- **Adding litter** (behind More, on the maintenance banner and after an emptying): enter
  maintenance, pour, end it, level. Each step moves on when the box reports it, not on the tap.
- Settings (gear): every settable entity, grouped, with the type-appropriate control. Facial
  recognition (`ai_recognition`) is one of them, on a device that does it: petkit-local's own
  setting, `delivered: local`.
- Settings also hold the device's **clock** (`GET`/`PUT /devices/{id}/timezone`), once read: the
  UTC offset it runs its schedules on and where it comes from (its zone with daylight saving, the
  offset it gave at setup, or petkit-local's zone). Its editor chooses automatic, or a fixed offset
  from UTC−12 to UTC+14 by quarter hours; the banner says how it went out, a refusal is said in
  the editor. An accessory has no clock of its own.

### 4 · History
- Week strip to pick a local day (arrows to the weeks before, never past today).
- A device picker and a pet picker and, on a row of their own under them, the kind chips: all,
  then the server's own, single-select (`kind` of `GET /timeline`): pet, toileting (visits),
  drinking, feeding (meals), cleaning, health alert, fault (alerts).
- Opened from a device's page, History shows that device; from Home, every device.
- Timeline of cards, newest first, cursor-paginated (`GET /timeline`) into the cache, each with
  time, pet, device, weight, duration and media thumbnails. Empty, loading, error and offline
  states as everywhere.
- A card opens a detail sheet: decoded fields (named by key; the others on demand), photos
  (full screen, swiped and zoomed), clips (played in-app, seekable).

### 5 · Pet
- Switch between pets at the top; avatar (`GET /pets/{id}/photo`), name, how it is recognised.
- Tiles: weight (median of the last weighed visits), visits today, last visit.
- Weight chart over 30 days / 6 months; recent visits linking to History.
- **Managing pets** (issue #98, petkit-local#131):
  - The list adds a pet; a pet's page edits it (the header's pencil). The editor sets the name,
    the weight (optional, in kg) and the devices that recognise it by its face: only those the
    server says can (`supports_ai`) are offered, and a device set in the panel that the editor does
    not offer stays assigned. Only what changed is sent. Deleting asks first; its visits stay in
    History, unnamed.
  - Its **reference photos** (from the page's "Recognition photos" card): listed, deleted after a
    confirmation, and added from the camera app or the gallery (the photo picker; neither needs a
    permission). Before the camera or the gallery, a tips screen shows a good example and bad ones
    as drawings, not photos (one pet, head facing the camera, close-up, good light, no blur). The
    photo is then cropped to a square around the head (drag and pinch, or the zoom buttons for
    TalkBack); a square under 224 px is refused with its size. When the server checks the photo
    (petkit-local#132), its warnings are said in words, with "Keep anyway" and "Retake" (which
    deletes it). When the server says which devices took a photo in, each says "Recognised by X" or
    "Waiting for X". At the server's limit, Add stays enabled and says why when pressed.
  - **Pets for recognition** (petkit-local#130): while the server is in proxy mode, the list shows
    whether the cameras recognise PetKit's app's pets or these, and changes it; with PetKit, it
    says that the pets edited here are not used for recognition. Proxy mode itself is the panel's.

### 6 · Feeder
- Header and hero as for the litter box (hotspots: food level, desiccant, hoppers on dual feeders).
- Next meal card with **Serve** and **Later**, which open the serve sheet (issue #128): now or
  later (day and time, ten minutes from now by default), one portion wheel per hopper (one on a
  single hopper; none for a single hopper's own manual portion, now). Under the buttons, only
  when there are some, the one-off feeds still to come, each with its cancel button.
- **Feeding plan**: today's meals with their state (served, skipped, upcoming) and their portions
  per hopper ("01 ×2 · 02 ×1"), the day's total, and the weekly plan. The card's header says
  "Active" or "Paused" in words (no switch on the page) and unfolds the meals; it opens folded,
  on the day's total, and stays as it was left while the app runs. The weekly plan is
  edited day by day as PetKit's app does: "Every day" (its meals in short, or "differs from day to
  day"), then the week (one row per day with its meals in short) and the plan's active/paused
  switch; a day's meals (each opening a sheet with its time, its wheels and Delete), and on saving
  a day the other days to apply it to. Every day's meals open from today's and are saved to all
  seven days at once, after a confirmation when the days differ. The app folds the days back into
  the API's groups.
- **Today**: the day's meals, newest first, as the activity card lists them, and the pets the
  camera saw; a meal that failed in the error colour with its reason. Chips with counts: all,
  meals, and "at the camera" on a camera feeder only. A meal says what it put out, as its
  timeline card does (`served`): "2 portions" on a single hopper, "2 portions · Hopper 1 ×1 ·
  Hopper 2 ×1" on a Dual-Hopper, each hopper in its colour. A row whose event has a clip shows its thumbnail, which
  opens the clip player. A camera feeder's eating episodes are rows of it, under "at the camera".
- On a camera feeder only (`is_camera`), the top of that Today card says what the camera saw the
  pets eat: meals eaten and the average meal, each with the change since yesterday as on the
  litter box, then the day's chart, one stem per meal eaten (its height the time spent eating) in
  the pet's colour, with the pet filter. Meals eaten with no duration keep their count, lose the
  average and lie on the chart's axis, as a fountain's drinks do. A feeder without a camera cannot
  see who eats, and shows none of it.
- Bottom action sheet: feed, plan, later, history.

### 7 · Live video (camera models only)
- Plays **in place** in the **live card** at the top of the camera's page (litter box, feeder,
  fountain or any other device with `is_camera`), under the header and its chips, as in PetKit's
  app (issues #97, #99, #101). The live video is the camera's picture: a camera's page shows no
  photo or drawing of the device and no part pills. A part needing attention (a hopper empty, the
  desiccant due, the bin full...) shows as its pill under the status line, opening its dialog; a
  part that is fine shows nothing. The pills' actions are in the action sheet, and the counter
  resets also in the settings' consumables; a box's Pura Air has its own button.
  - nothing connects when the page is shown (issue #109): the card shows the latest still with
    a play button in its middle, and no socket or viewer slot is taken until play. Full screen
    and Talk on a card waiting for play start it too, in one tap (both mean watching; Talk still
    says why when the camera cannot talk). Once played, it stops, releasing its viewer slot, when
    the card leaves the screen, the app goes to the background or another screen covers the
    page, and coming back shows the still and play again, never restarting by itself: a stream
    must not run while nobody looks (a D4SH's camera is reached through a relay holding the
    device's only connection);
  - until the first frame, the latest still the camera produced (the thumbnail of its newest
    timeline media) with when it was taken, and a busy indicator; a start still going after 8 s
    says the camera is waking up (a D4SH's first open takes up to ~30 s), never an error;
  - on the video, at the top so the camera's own time stamp at the bottom stays readable: the
    "live" badge, the sound (muted at first) and full screen; errors and "Watch again" with the
    live screen's own words. Tapping the video itself does nothing;
  - **Talk** under the card, as on the live screen (below);
  - **full screen** is the same player and the same session in the whole window, on the page:
    landscape, system bars hidden, the badges, sound, snapshot and the way back at the top, Talk
    at the bottom. Back, or the button, returns to the page. No new viewer, no navigation.
  The header has no live button: the card is the way in.
- The live video screen (full-width player, "live" badge with no delay figure, fullscreen, mute,
  snapshot, recent clips) is no longer reached from the card; nothing navigates to it now.
- Plays the fMP4-over-WebSocket stream (`/devices/{id}/live`); falls back to HLS automatically on
  close code `1013` or repeated failures.
- **Talk**, under the card and in its full screen (and under the live screen's controls): held
  to speak through the camera's speaker, walkie-talkie style,
  over `/devices/{id}/talk` (the phone's microphone as raw PCM, no encoder).
  - "Hold to talk" while the server says the camera can talk (`DeviceSummary.talk`); while held,
    "Connecting…" until the camera accepts, then "Talking · release to stop" with a red dot and
    what is happening under it. Letting go, sliding off, leaving the screen or the app going to
    the background stops it cleanly; the camera plays what it received.
  - The camera's own sound is off from the press until the talk is over (it has no echo
    cancellation), then back as the user left it.
  - When the server says the camera cannot talk now (the Two-Way Talk patcher is missing, the
    camera has not reported its address, it is not a camera, or the server is too old to say),
    Talk stays pressable with the short reason under it, and pressing it says what to do.
  - The microphone is asked for at the first press, with the reason; refused, the screen says how
    to allow it and opens the app's page in Android's settings.
  - Every error the socket can bring (busy, unreachable, no audio for 15 s, the server
    restarting...) is said in words under Talk, and TalkBack announces it.
  - TalkBack has no practical hold: there, a double tap starts talking and the next one stops.

### 8 · Settings
- Server: address, server version.
- Notifications: on/off for this phone; while on, what Android must still allow (the notification
  permission from Android 13, the battery-optimisation exemption), each with the action that
  fixes it; and the kinds to show. Whether the connection is up is said by its own ongoing
  notification, not here.
- App: this phone's name. No language or theme setting: the app follows the phone's language
  and its light or dark theme.
- Change password (needs the current one; signs out every other phone), sign out.
- About: the app's version, the non-affiliation notice (decision 1), the app's own licence (MIT,
  the repository's LICENSE) and the open-source licences: one line per project the app is built
  on (all of AndroidX and Compose is one), with its licences and, when it has several components,
  their list with versions; the licence text on a tap. Only the direct dependencies of the
  release build are listed (what our modules declare, not what those bring along), plus the
  bundled fonts and icons. The list is generated at build time from Gradle's resolution (never
  kept by hand), shipped in the APK and read offline, with no Google service.

### 9 · Fountain
- Header and hero as for the litter box. Hotspots only for the parts the model has (a table per
  model, citing petkit-local): water level, filter and pump on the W5, W4 and CTW2, plus the
  battery on the CTW3; drinking tray, clean and waste water tanks and pump on the W7H. A value the
  fountain does not report draws no pill; "missing" or "low" only when it says so.
- Under the header, one status area: the battery's level when the fountain reports it; a chip
  for each feature the model has and reports ON (smart or intermittent mode, do not disturb,
  child lock), nothing for one that is off or unreported; and for a Bluetooth fountain, when it
  last reported and through which device, online or not
  ("Seen 2 min ago · via YumShare Dual-Hopper (online)"), which opens that device. A write to it
  needs that device on MQTT.
- **Today**: on the W7H (camera, on-device recognition), drinks and their average duration
  against yesterday, each pet's drinks, and the 24-hour chart of the drinks with a pet filter. A
  Bluetooth fountain reports no drinks: its pump's running time today, as the fountain counts it
  (no yesterday to compare with), and a line saying it reports no drinks. A drink the server sends
  without a duration is counted; when no drink has one, there is no average tile, and the chart
  draws such a drink as a hollow mark on its axis, saying so to TalkBack.
- Bottom action sheet from `DeviceDetail.actions` (refill, drain and flush, filter reset...);
  destructive ones (drain, deep clean, filter reset) are confirmed. A device page shows no sheet
  when its device has no everyday action and its pills offer every other one (a Bluetooth
  fountain's filter reset is on its filter's pill).
- **Mode**: when the server exposes the fountain's mode as a settable select, the sheet's
  collapsed row is the mode selector, one tile per option the server lists, in place of the
  quick actions: the selected tile is the mode the fountain reported, a tapped one shows as
  pending until its report says so, and every action is behind More. That row is not editable.
  A W5's options are Normal and Smart, PetKit's names for that model.
- **CTW3 bar** (EverSweet Max Cordless, Gamso/petkit-local#116), as PetKit's: **Pause**
  (`ctw3_working`, a switch: filled while paused, the mode staying selected), **Continuous** and
  **Intermittent** (the stable keys `normal` and `smart` of `ctw3_mode`), and **Battery mode**.
  The battery mode is a state, never a choice: the fountain enters it by itself unplugged
  (`ctw3_mode` shows `battery`, outside its options, and `ctw3_battery_mode` is true), so its tile
  is filled while it lasts and no mode is selected; a tap opens its working and sleep times
  (`ctw3_energy_interval` 15–300 s, `ctw3_sleep_time` 60–10800 s), each with the settings
  screen's editor. On battery, Continuous and Intermittent stay enabled: a tap is sent, and the
  server's refusal (422 `on_battery`) is said in the banner over the bar, in the app's words.
  Pause works on battery too.
- **Drink history** (CTW3, issues #104, #121, #122): the fountain keeps its drinks and gives them
  only over a direct Bluetooth link, so the phone reads them and uploads the records newer than
  what the server holds; the timeline of the days they fall on is read again, and the page counts
  and charts them like a W7H's (today's drinks and average duration, the 24-hour chart, the
  activity), its empty chart pointing at the sync rather than saying the fountain keeps nothing.
  The sync is one line at the top of the page, as in PetKit's app: it starts by itself when the
  page opens if Android already allows Bluetooth (never asking on open), and says each step in a
  few words: Searching for the fountain…, Connected over Bluetooth, Syncing… N % (with "N of M
  drinks read"), Sending N drinks to petkit-local…, then Done (N new drinks, or none), or why it
  failed: Bluetooth off, no Bluetooth LE on the phone, the permission refused (a tap opens
  Android's settings), the fountain not found, no pairing key on the server (`secret_unknown`,
  with the server's own words), the fountain refusing the key, the clock or the stream, the
  fountain no longer answering, the link lost, or the server unreachable. Its second row says
  when a sync last succeeded on this phone. A tap syncs again (asking for the permission first
  when needed); it takes no tap only while a sync runs. The sync also tells the server the
  fountain's firmware, shown then on its page and in its settings as any device's is.
- **Link badge** (CTW3, issue #122): beside the sync line, how the phone reaches the fountain
  now: **Bluetooth** while the drink sync holds a direct link, **Relay** otherwise (through its
  parent). The rule also knows **Server** (a fountain on Wi-Fi), but only a fountain the phone
  syncs shows the badge: elsewhere the link never changes and the status or relay line says it.

## 6. Cross-cutting behaviour

- **Live updates.** While a screen that shows devices is visible, the app keeps one `GET /ws`
  socket open:
  - the `hello` message replaces local state; `state`, `device`, `device_removed`, `timeline`,
    `pet` and `pet_removed` messages patch it;
  - on close, it reconnects with backoff, except on code `4401`, which ends the session;
  - it is closed in the background, so no battery is spent.
- **Offline and errors.**
  - Last known data stays visible, with a banner when the server is unreachable.
  - Device cards show "offline" from the API's `online` flag.
  - Every action reports success (`delivered`: mqtt, queued or local) or the server's error message.
  - A command queued for a device that polls over HTTP says it will arrive within ~10 s.
- **Notifications.** The app keeps its own connection to the server for them (section 9,
  decision 4): no other app or server is needed.
  - The server sends structured messages only; the app writes the notification text in the
    phone's language. A fault is named when the app knows the device's flag (`FaultLabels`); a
    full waste bin is a consumable to see to, never a fault.
  - One Android notification channel per kind (visit, meal, consumable/error, offline), so the
    user can mute them in system settings too.
  - A low-importance ongoing notification, on its own channel, shows that the connection is up;
    Android requires it, and the user can hide that channel.
  - One reminder is the phone's own (ADR 0009): a litter box still in maintenance half an hour
    after it started, once, on its own channel, with "Exit maintenance" on the notification. It
    needs a server that says since when, and a phone that heard of the maintenance.
  - After a network loss or a reboot, the alerts missed meanwhile are delivered on reconnection.
- **Accessibility.** Contrast ≥ 4.5:1, touch targets ≥ 48 dp, TalkBack labels on every
  icon-only control, dynamic font size, no information carried by colour alone.
- **Dark theme** from the same tokens, following the phone's setting (no in-app switch).

## 7. Languages

- English and French string resources; plurals and number/date formats from the locale; weights in
  kg, durations in m:ss.
- The language is the phone's. The app has no switch of its own; from Android 13 the system's own
  per-app setting (Settings > Apps > Patoune > Language) can still give it the other one,
  because the app declares the two languages it ships (`locales_config.xml`).
- **Server-provided labels are English** (entity names, event labels). The app translates by
  **stable keys** (entity `key`, event kind and code) and falls back to the server's text for
  anything it does not know. A missing translation is a bug report, never a crash.

## 8. Security

- The session token is stored encrypted (Android Keystore); the password is never stored.
- HTTPS required off the LAN. The app trusts the system's CAs and the user's (a home CA
  installed in Android's settings), plus **at most one certificate the owner pinned explicitly**
  for their server, from the sign-in screen (section 5.1):
  - the pin is that leaf certificate, for that server's address (host and port), in addition to
    the CAs, never in place of them; it covers every connection to the server (the API, media,
    `/ws`, live video, talk, HLS and the notification socket), which share one HTTP client;
  - the certificate must still name the host: one that does not is refused, pinned or not, and
    never offered;
  - it is stored with the session (encrypted like the token), and forgotten when the session ends
    (signed out, or ended by the server) and when the app signs in to another server;
  - a different certificate later (a renewal, or someone in the middle) is refused and never
    accepted silently: wherever the app is, it shows the new fingerprint next to the pinned one
    and asks again (**Trust the new certificate** or **Not now**).
- There is no switch that turns certificate checks off: accepting any certificate would hand the
  session token to whoever answers on the network.
- The token travels only in the `Authorization` header, never in a URL (media and video included).
- Screenshots of the video screen are allowed (it is the user's own camera).

## 9. Decisions

1. **Name: "Patoune"** (issue #107), the same in every language, with a paw for its icon.
   "Petkit" is the manufacturer's brand, so the app does not carry it; the server it connects to
   keeps its own name, petkit-local, and the app says it is for petkit-local servers. The package
   id stays `org.petkitlocal.android`, so a release still updates an installed v0.1.x. The app is
   distributed on GitHub only, not on a store. The README and the app's About screen state that it
   is not affiliated with PetKit, and no PetKit logo, image or colour is used.
2. **Distribution: GitHub releases.**
   - Signed APKs are attached to each `v*` release; the signing key lives in GitHub Actions
     secrets.
   - Updates are installed by hand from the releases page.
3. **Minimum Android: 10 (API 29).** Nothing in the plan needs a higher floor.
   - Compose, Media3, Room, Keystore and foreground services all work there.
   - Notification permission is asked at runtime from Android 13.
   - Raise the floor only if a library drops 29.
4. **Notifications: all in one, over the app's own connection to petkit-local** (ADR 0007; needs
   petkit-local issue 89).
   - While the user is signed in and notifications are on, a foreground service keeps one
     WebSocket open to the server's notification channel. It is the only thing that runs in the
     background, and it carries nothing but notifications.
   - No ntfy server, no ntfy app, no Google services: petkit-local and this app are enough.
   - The server sends a small JSON message: kind, device id, pet, event code, time, and an id the
     app passes back on reconnection to get what it missed.
   - The app builds the notification text itself, in the phone's language.
   - Every signed-in phone can get notifications; logout, revocation, expiry or a password change
     closes the connection.
   - The app asks to be exempted from battery optimisation, as ntfy does, or alerts arrive late
     while the phone sleeps. Battery use is that of one idle WebSocket kept alive by pings.
   - The server also keeps UnifiedPush endpoint registration (`PUT /app/v1/push`) and its ntfy
     topic setting, for people who already run ntfy. The app does not use them in v1.
   - Changed on 2026-11-15: the first version of this decision used UnifiedPush with the ntfy app
     as distributor, which needed a self-hosted ntfy server and a second app on the phone.
5. **Two-way talk over the app's own connection**, not WebRTC: the phone's microphone goes to the
   camera as raw PCM over the authenticated `/devices/{id}/talk` WebSocket (petkit-local#108),
   which works from anywhere the API does, with no TURN relay. Held to speak (§7): the issue left
   hold or toggle open, and the owner chose press-and-hold.
   - Changed on 2026-11-19: the first version of this decision kept two-way talk out of v1, as it
     was thought to need WebRTC through a TURN relay.
6. **A CTW3's drink history over the phone's own Bluetooth** (ADR 0008, issue #104; server side
   petkit-local#141): the fountain answers its history only over a direct link, so the app runs
   PetKit's own session with it, on the owner's press only, with the address and pairing secret
   petkit-local gives, and uploads the records to petkit-local. The secret is kept in memory for
   that one sync and never logged or stored.
