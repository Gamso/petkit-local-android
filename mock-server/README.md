# petkit-local mock server

A fake [petkit-local](https://github.com/Gamso/petkit-local) for developing and testing the app
without a server or real devices. It serves the whole phone-app API, `/app/v1`, as described by the
vendored contract `api/openapi.yaml`. Behind it is a fixed household: one device of every family,
two cats and a week of history, with a scenario engine that keeps things happening. A control API
under `/mock` lets tests trigger events, move the clock and force errors.

It is a standalone Gradle build (Kotlin, Ktor, JDK 25), with its own wrapper and version catalog.
It is not part of the app's build.

## Run it

With Gradle (JDK 25):

```sh
cd mock-server
./gradlew run                                   # http://localhost:8097/app/v1, password "demo"
./gradlew run --args="--port=9000 --scenario-interval=5"
```

With Docker, building from the **repo root** (the image needs `api/openapi.yaml`):

```sh
docker build -f mock-server/Dockerfile -t petkit-local-mock .
docker run --rm -p 8097:8097 petkit-local-mock
docker run --rm -p 8097:8097 -e PETKIT_MOCK_PASSWORD=s3cret -e PETKIT_MOCK_SCENARIO_INTERVAL=0 petkit-local-mock
```

Pointing the app at it:

- **Emulator:** `http://10.0.2.2:8097`. This is the emulator's address for the host.
- **Phone on the LAN:** `http://<computer's IP>:8097`. The app accepts plain HTTP only for a private
  LAN address, with a warning.
- **Over HTTPS, with a self-signed certificate:** start it with `--tls-port=8443` (and
  `--tls-names=<computer's IP>,...` for a phone), then `https://10.0.2.2:8443`. The app shows the
  certificate's fingerprint and asks before trusting it; the log prints the same fingerprint.
- Sign in with `demo`.

Try it with curl:

```sh
curl -s localhost:8097/app/v1/info
TOKEN=$(curl -s -X POST -H 'Content-Type: application/json' -d '{"password":"demo"}' \
  localhost:8097/app/v1/auth/login | jq -r .token)
curl -s -H "Authorization: Bearer $TOKEN" localhost:8097/app/v1/devices | jq '.devices[].model'
curl -s -X POST -H "Authorization: Bearer $TOKEN" localhost:8097/app/v1/devices/1002/actions/cleaning_start
```

## Options

Every option can be set as a flag, `--name=value`, or as an environment variable,
`PETKIT_MOCK_NAME`. The flag wins.

| Option | Default | |
|---|---|---|
| `port` / `host` | `8097` / `0.0.0.0` | The real app API's port. |
| `password` | `demo` | Empty means no password is set: every `/app/v1` route answers 401 `password_not_set`. |
| `control` | `true` | Serves `/mock`. Set it to `false` to run the mock as a plain server. |
| `scenario-interval` | `20` | Seconds between two scenario events. `0` turns the engine off, including scheduled meals. |
| `seed` | `42` | Seeds the history and the scenario. The same seed replays the same week, relative to today. |
| `busy` | `6` | Seconds a device stays busy (cleaning, feeding...) after an action. |
| `visit` | `8` | Seconds a cat stays in the box during a live visit. |
| `video-delay` | `5` | Seconds before a visit's recording "arrives". |
| `lockout-base` / `lockout-max` | `1` / `900` | Login lockout: the first wait, doubled at each further wrong password, up to the max. `0` disables it. |
| `heartbeat` | `25` | Protocol ping interval on `/ws`, also sent as `hello.heartbeat_sec`. |
| `ws-queue-limit` | `256` | Messages waiting for one `/ws` client before it is closed with 1013. |
| `timezone` | `Europe/Paris` | Where days, meal times and one-off feeds are cut. |
| `server-version` | `mock-0.1.0` | The `server_version` in `/info`. |
| `tls-port` | `0` | A second port serving the same API over HTTPS, with a self-signed certificate made at start by the JDK's `keytool` (0: none). The certificate the port presents is switched through `/mock/tls`. |
| `tls-names` | `localhost,127.0.0.1,10.0.2.2` | The names and addresses the certificate is for, comma-separated. |

## What it implements

Every operation in `api/openapi.yaml` but UnifiedPush (`/push`, which the app does not use: every
session says `push: null`), with petkit-local's own rules. These were read from its `app_api/` at
the commit recorded in `api/SOURCE`.

- **Access**
  - No password set: 401 `password_not_set` on everything, unknown paths included.
  - `/info` and `/openapi.yaml` are public.
  - Everything else needs a bearer token, including unknown paths, so a caller without one cannot
    map the API. With a token, an unknown path is a JSON 404 and a wrong method a 405 with `Allow`.
- **Sessions**
  - One per phone, from `POST /auth/login`.
  - Ended by logout (that session only), by a password change (needs the current password; ends
    every other session) or after 90 days unused. Each use extends it. The clock can be advanced.
- **Notification kinds:** `GET`/`PUT /notifications` keep each session's `kinds` (`null` for
  every kind, `[]` for none), in the server's order without unknown kinds, as `Session.kinds`
  too. `server_kinds` lists the seven kinds, all switched on unless the control API turned some
  off; `connected` says whether the session holds the notification socket, `last_id` is the
  newest id logged.
- **Notification socket** (`/notifications/ws`, `app_api/notify/channel.py`):
  - `hello` first (`last_id`, `replayed`, `gap`), then what the session missed after `?after=`,
    oldest first with `replay: true`, then each notification live. A bad `after` is a 400
    `bad_parameter` before any upgrade.
  - One log shared by every phone, ids monotonic, at most 500 entries of at most 3 days. A
    notification is logged when a session that has opened the socket once (connected or not)
    wants its kind, and is sent live to the connected ones that do. A kind switched off with the
    control API reaches no phone. A replay never holds anything older than the session.
  - An `after` above `last_id` comes from a log that is gone: everything held is replayed, with
    `gap: true` (`DELETE /mock/notifications/log` loses the log on purpose).
  - One socket per session: a second one closes the first with 4409. 4401 when the session ends,
    1001 on shutdown; `{"type":"ping"}` gets a `pong`.
  - Notifications are sent by the control API: `POST /mock/notifications`, and the `visit`, `meal`,
    `error` and `offline` triggers, which send the `toilet`, `feed_served`, `error` (code
    `errorMsg`) and `offline` notification petkit-local would. The scenario engine sends none.
- **Login throttle:** wrong passwords lock the client's address out for 1 s, 2 s, 4 s and so on,
  capped. Answers are 401 `invalid_password`, then 429 `too_many_attempts`, both with `Retry-After`.
- **Devices and entities**
  - Entity values, units, `settable`, `min`/`max`/`step` and `options` follow petkit-local.
  - Writes are typed by component and refused with 422 `refused`, `not_settable` or
    `confirmation_required` exactly where petkit-local refuses them.
  - Bluetooth accessories are listed with `connection: ble` and their `parent_id`, and their parent
    lists them in `accessories`. An accessory is online, and on a transport, as its parent is. A
    write to one is relayed by its parent while that parent is online on MQTT (`delivered: mqtt`)
    and refused with 409 `accessory_unreachable` otherwise, never queued.
  - `delivered` is `mqtt` for a device online on MQTT, `queued` otherwise, and `local` for
    petkit-local's own settings.
  - Facial recognition (`ai_recognition`, on by default) is offered on every device with
    `supports_ai`, whatever its model's catalog says (a Dual-Hopper 2 has it), as petkit-local
    appends it per device; a write is `local`.
  - Every WiFi device has a clock (`/devices/{id}/timezone`): it reported the mock's zone and its
    offset at setup. An override from −12 to 14 wins until set back to null; anything else is 422
    `invalid_timezone`, and an accessory is 404.
  - A CTW3's battery mode (`states.mode` 3) shows as `ctw3_mode` `display` `battery`, never among
    its `options`, with the read-only `ctw3_battery_mode` true. A `ctw3_mode` write then gets 422
    `on_battery` (after the relay check, as petkit-local orders them) and nothing is stored; Pause
    (`ctw3_working`) and the battery times (`ctw3_energy_interval` 15–300 s, `ctw3_sleep_time`
    60–10800 s) are still written. Picking a mode also powers the fountain on and un-pauses it.
  - A CTW3's drink history, synced by the phone over its own Bluetooth (petkit-local#141):
    `GET /accessories/{id}/ble-sync` gives its address (`A4:C1:38:00:0B:BB`), its pairing secret
    (`0000a1b2c3d4e5f6`) and the newest record held (`Cache-Control: no-store`); any other
    accessory answers `sync_supported: false`, a WiFi device 404. With no secret held, 409
    `secret_unknown`; one that is not 16 hex digits, 409 `secret_invalid`. `POST
    /accessories/{id}/drinks` stores each plausible record not held yet as a drinking card on the
    accessory, timed by its stay and sent on `/ws`; a record held is a duplicate, an implausible
    one (out of its width, a negative stay, before 2020 or over a day ahead) skipped; 413 over
    5000 records. While petkit-local reads the fountain itself (`server-bluetooth` below,
    petkit-local#254), `ble-sync` has `server_sync` and no secret, and `POST
    /accessories/{id}/sync` answers 202, its reading over by the next `ble-sync`; otherwise 409
    `server_sync_off`.
  - A litter box says what its drum is doing (`cycle`, petkit-local#197) and how the last cycle
    ended (`last_cycle`), each change with a `device` message. `pause` and `resume` stop and
    finish the cycle under way; `typical_duration_sec` is null until a cycle of that mode was
    completed since the reset, then what it took without its pauses. `maintenance_start` lasts
    until `maintenance_stop`, whose `resetting` phase lasts `busy` seconds. A box that is doing
    something, paused and maintenance included, ignores another start: what a real one does with
    a cleaning asked during maintenance is not known.
- **Feeding:** plan read, write and pause; one-off feeds with `invalid_schedule` / `invalid_feed`.
  Due meals and one-off feeds are served at their time.
- **Timeline**
  - Cards newest first, with the server's opaque `(ts, id)` cursor.
  - Filters: `device`, `day` (cut at local midnight), `kind` and `pet`.
  - Steps, `GET /timeline/{event_id}` for a card or any of its steps.
- **Media:** generated placeholder JPEGs and one bundled 9 KB synthetic MP4. Both support `Range`
  (206), and thumbnails.
- **Pets** (`app_api/handlers/pets.py`)
  - List, detail with statistics and recent visits, create (`POST /pets`, 201, appended with the
    next id), edit (`PATCH`, only the fields sent) and delete.
  - Validation: 400 `invalid_pet` for a `name` missing, blank or not a string (trimmed otherwise), a
    `weight_g` not null-or-number in (0, 100000] (a boolean is not a number), `device_ids` not a list
    of integers (duplicates are dropped, order kept), a `reset_learned_weight` not a boolean; 400
    `bad_request` for an edit naming none of the four fields (`reset_learned_weight: false` alone
    names none); `bad_json`, 415, 404 `pet_not_found`.
  - A `weight_g` that changes the entered weight, or `reset_learned_weight: true`, forgets the
    learned weight. `weight_g: null` clears the entered weight.
  - A deleted pet's visits stay in the timeline under its id, with `pet.name` null.
  - `supports_ai` on every device: true for the cameras that recognise pets (see the household),
    always false for an accessory.
- **Face photos**
  - `GET /pets/{id}/faces` (`max_faces` 6), `POST` with the raw JPEG as the body (201), `DELETE
    /pets/{id}/faces/{face_id}`, `GET .../{face_id}/photo`. `Pet.faces` lists them oldest first;
    `Pet.photo` is `/app/v1/pets/{id}/photo` while there is one, which serves the first.
  - Upload refusals: 400 `bad_request` (empty body), 413 `photo_too_large` (over 16 MiB), 415
    `not_jpeg` when the body does not start with `FF D8 FF` whatever its content type, 422
    `photo_too_small` under 224 px on the short side (read from the JPEG's start-of-frame header,
    as petkit-local does; a body without one is taken), 409 `too_many_faces` at six. A face of
    another pet is 404 `face_not_found`.
  - The upload answers `{face, quality}`. The mock decodes nothing, so `quality.checked` is false
    and its only warning is `not_square` (over 1.6:1), which petkit-local also reads from the header.
  - Each face says which of its pet's devices that recognise faces hold it (`accepted_by`) and
    which are still to fetch it (`waiting_for`). Seeded: Mochi's first photo is held by all her
    cameras (T5, T6, T7, W7H), her second by the T5 only. An uploaded one waits for all of them.
  - The mock does not keep or crop what it is sent: each face is a generated 224x224 placeholder,
    the same bytes on every GET. Face ids come from one counter, unique across pets.
- **Pets source:** `GET`/`PATCH /settings/pets-source`. `pets_source` is `petkit` until changed;
  `effective` is `pets_source` while proxy mode is on, `local` otherwise. Proxy mode is set in
  petkit-local's panel only, here by `PUT /mock/proxy`. A bad value is 400 `bad_parameter`.
- **`/ws`**
  - Messages: `hello` first; `state` with only the entities that changed; `device` when the summary
    changes; `device_removed`; `timeline` with `replaces`; `pet` after every pet write (create,
    edit, face added or deleted) and `pet_removed` after a delete. `hello` carries no pets.
  - A visit opens an in-progress card that its summary then replaces. Its recording and its cleaning
    cycle later change the same card.
  - `{"type":"ping"}` gets a `pong`.
  - Close codes: 4401 when the session ends (logout, revocation, password change or expiry), 1013
    when the client reads too slowly, 1001 on shutdown.
- **Live video** plays a test pattern on every camera (T5, T6, T7, D4H, D4SH, W7H), the way
  petkit-local relays go2rtc:
  - `/devices/{id}/live` is fMP4 over a WebSocket. The client sends one
    `{"type":"mse","value":"<codecs>"}`; the mock answers the MIME type
    (`video/mp4; codecs="avc1.42C01E"`), the init segment, then a 0.5 s fragment as each one
    completes, from the stream's live edge. Any other message, or a second request, gets an
    `error`. A plain GET is 426 `upgrade_required`, any other device 404 `stream_not_found`;
    refusals all come before the upgrade.
  - `/devices/{id}/live/hls/playlist.m3u8` opens an HLS view and answers a master playlist naming
    `playlist.m3u8?id=<view>`. That media playlist lists the last six segments with an
    `EXT-X-MAP` to `init.mp4?id=<view>`; segments are `segment.m4s?id=<view>&n=<n>`. A view lapses
    after 5 s without a request (404 `hls_session_expired`); another session's or device's id is
    404 `hls_session_not_found`.
  - Viewers are capped at two per camera and four in all, sockets and HLS views together (429
    `live_limit_reached`, `Retry-After: 5`). A session opening the same camera again replaces its
    older view, whose socket closes with 4409. A socket closes with 4401 when its session ends,
    1013 when more than 4 MiB wait for a client that does not read, and 1001 on shutdown.
  - The pattern is `src/main/resources/media/live.mp4` (126 KB): 6 s of ffmpeg's `testsrc2`,
    320x240 at 16 fps, H.264 Constrained Baseline, a keyframe every 0.5 s, written as a fragmented
    MP4 with one fragment per keyframe. `tools/make_live_pattern.sh` generated it with ffmpeg in
    Docker (`alpine` and its `ffmpeg` package). The mock loops its twelve fragments forever,
    rewriting each one's decode time and sequence number, so a player sees one continuous stream.
    Every camera shows the same picture, on one clock: a viewer joining late gets the stream where
    it is.
- **Talk** (`/devices/{id}/talk`) is a WebSocket taking the phone's microphone as raw PCM, as
  petkit-local's: there is no camera behind it, so the mock counts the audio bytes it receives
  (`talk_bytes` in `GET /mock`).
  - Each device's `talk` says whether it can start: the T5 and the D4H are `available`, the T6,
    the D4SH and the W7H `needs_patcher`, the T7 `device_unreachable`, the rest `unsupported`
    (`PUT /mock/devices/{id}/talk` changes it, with a `device` message).
  - Only 401, 404 `device_not_found` and 426 are refused before the upgrade. On the open socket
    the mock answers `{"type":"ready","format":"s16le","sample_rate":16000,"channels":1}`, or an
    `error` (`not_a_camera`, `needs_patcher`, `device_unreachable`, `busy` while another socket
    talks through the device) and closes with 4000.
  - Binary frames are counted; one over 64 KiB closes with 1009. `{"type":"stop"}` is answered
    `{"type":"stopped"}` and closes with 1000; other text is ignored. 15 s without audio ends the
    talk with `idle_timeout`. A socket closes with 4401 when its session ends and 1001 on
    shutdown or reset.

## The seeded household

| Id | Type | Model | Kind | Transport | Notes |
|---|---|---|---|---|---|
| 1001 | t3 | Pura X | litter box | http | An error and its clearing three days ago. |
| 1002 | t4 | Pura Max 2 | litter box | http | The owner's model, generation 2; cleans every night at 03:00. |
| 1003 | t5 | Purobot Max Pro 2 | litter box | mqtt | Camera, `supports_ai`; also logs cats passing by. |
| 1004 | t6 | Purobot Ultra | litter box | mqtt | Camera, `supports_ai`, waste bags, PTZ. |
| 1005 | t7 | Purobot Crystal Duo | litter box | mqtt | Camera, `supports_ai`. |
| 2001 | d4 | Fresh Element Solo | feeder | http | 3 meals a day; desiccant nearly spent. |
| 2002 | d4s | Fresh Element Gemini | feeder | http | Dual hopper; plan paused for two days. |
| 2003 | d4h | YumShare Solo | feeder | mqtt | Camera, generation unknown, so no `supports_ai`; weekday and weekend plans; a one-off feed tomorrow. |
| 2004 | d4sh | YumShare Dual-Hopper 2 | feeder | mqtt | Camera, generation 2, `supports_ai`; hopper 2 empty. |
| 3001 | w7h | EverSweet Ultra AI | fountain | mqtt | Camera, `supports_ai`; recognises the cats' drinks. |
| 3002 | w5 | EverSweet 3 Pro | fountain | ble, via 2004 | Relayed over MQTT: writes go through. Last frame three hours ago. |
| 3003 | ctw3 | EverSweet Max 2 | fountain | ble, via 2001 | The owner's model, generation 2. Battery, plugged in, smart mode, light on 07:00-22:00, quiet hours 22:00-06:00. Its parent polls HTTP: writes get 409 until `PUT /mock/devices/2001/transport` puts it on MQTT. `PUT /mock/devices/3003/state {"states.mode": 3, "states.batteryMode": 1}` unplugs it. |
| 4001 | k3 | Pura Air K3 | purifier | ble, via 1002 | The Pura Max 2's K3: liquid (N60) and battery only, no actions. |

- **Pets:** Mochi (id 1, 4.2 kg entered, learned weight in use, two face photos, ids 1 and 2, the
  second still awaited by the T6, T7 and W7H) and
  Tigrou (id 2, 6 kg, heavier, no face photo). A new pet gets id 3, a new face id 3.
- **`supports_ai`:** true for the T5, T6, T7, D4SH and W7H; false for every other device, the D4H
  (generation unknown) and every accessory included.
- **History:** seven days of it, about 210 cards. It holds visits with weights and durations,
  auto, periodic and manual cleanings, scheduled meals, drinks, cats seen by a camera, cats
  eating at the two camera feeders (Mochi at the YumShare Solo, Tigrou at the Dual-Hopper, and a
  cat neither camera could tell), one fault episode and one visit flagged as a health alert. The history is generated from the seed, so a
  given seed always replays the same week relative to today.
- **Today on the feeders:** besides the meals already due, whatever the hour (once the day is
  ten minutes old), a meal served from the app on the Solo, the YumShare Solo and the
  Dual-Hopper, a meal that put nothing out on the Solo and the Dual-Hopper ("Feeding failed
  (nothing dispensed)"), a cat at the camera of both YumShares (code 8 "Pet detected", with
  a clip), and cats eating at both of them, one the camera could not tell. A meal's event carries
  what it put out as petkit-local passes the device's report through: `real_amount` on a single
  hopper, `real_amount1` and `real_amount2` on a Dual-Hopper; its card says the same as
  `served` (`total`, and `hopper1`/`hopper2` on a Dual-Hopper; 0 for a meal that put nothing
  out).
- **Durations:** a visit, a drink and a meal eaten carry `duration_sec`, a dispensed feed none.
  A meal eaten is 5 "Eating started" then 6 "Eating done"; on the Dual-Hopper, two days ago, one
  never got its end, so its card is the start, with no duration.

Each model's entity keys and action keys are exactly the ones petkit-local defines for it.
`src/main/resources/catalog.json` is generated from petkit-local's own definitions
(`ha/categories.py`, `ha/entities/*.py`, `ha/commands.py`) by `tools/dump_catalog.py`. To refresh
it, run that script from a petkit-local checkout with its requirements installed. Its docstring
has the command.

**W5, CTW3 and K3 are Bluetooth accessories.** In petkit-local they reach the server through a
parent device (`app_api/inventory.py`), with the entities and buttons petkit-local's BLE
definitions give them: a fountain's filter reset (destructive), none on a K3. A K3 has no
`last_seen` of its own, and no accessory has a firmware version until an upload of a CTW3's drinks
brings its (`version`), as in petkit-local. The control API's `offline` and `online` refuse an accessory (400): take its parent offline instead.

## Scenarios

The scenario engine works on two timers:

- **Every second:** it serves the planned meals and one-off feeds that fell due.
- **Every `scenario-interval` seconds:** it rolls one event:
  - a visit on a free litter box, usually by a cat that uses that box;
  - a drink at the W7H;
  - a consumable going down by one (N50/N60 days, desiccant, litter, filters, battery, K3 liquid);
  - a device dropping offline and coming back two intervals later;
  - a "bin full" error and its clearing;
  - a cat seen by a camera box;
  - a Wi-Fi signal change.

Actions behave like the device. For example, `cleaning_start` moves `device_status` to cleaning for
`busy` seconds, then back to idle, and lowers the litter level. Its card first appears as
"Mechanism started" and is then replaced by "Manual cleaning completed". A box that is already busy
ignores a new start.

A feeder's "food replenished" (`food_replenished`) serves one portion from each empty hopper of the
Dual-Hopper, as petkit-local does (Gamso/petkit-local#215), and changes nothing on any other
feeder or when no hopper is empty. A feed that puts out portions from a hopper marks that hopper as
having food, which is how the seeded empty hopper 2 is filled again.

## Control API

Under `/mock`, no authentication, JSON in and out. It is meant for the app's end-to-end tests, and
`--control=false` removes it.

| Route | Body | Effect |
|---|---|---|
| `GET /mock` | | Routes, clock offset, scenario state, open sockets (`/ws`, notifications, live video, HLS views, talks), `talk_bytes` (the audio bytes every talk received since the last reset), `proxy_mode` and `pets_source`. |
| `POST /mock/reset` | | Back to the seed: devices, pets and their faces (and the pet and face id counters), history, password, proxy mode off and `pets_source` `petkit`. Sessions are dropped. |
| `POST /mock/devices/{id}/visit` | `pet_id?`, `weight_g?`, `duration_sec?`, `auto_clean?`, `health_alert?` | A live visit on a litter box. |
| `POST /mock/devices/{id}/meal` | `amount?`, `amount1?`, `amount2?` | A feeder serves a meal. |
| `POST /mock/devices/{id}/drink` | `pet_id?`, `duration_sec?` | A drink at a fountain. |
| `POST /mock/devices/{id}/eat` | `pet_id?`, `duration_sec?` | A cat eating at a camera feeder (422 on any other device): an "Eating done" card, timed. |
| `POST /mock/devices/{id}/error` | `message?` (default `bin full`), `fault?` | Error state and a fault card. The notification is an `error` naming the device's flag `fault` (`blk_d`), or the `boxFull` consumable when a litter box's message says full. |
| `POST /mock/devices/{id}/error/clear` | | Clears it, with an "Error cleared" card. |
| `POST /mock/devices/{id}/cycle` | `mode?` (`cleaning`, `dumping`, `odor removal`, `resetting`, `leveling`; default `dumping`), `duration_sec?` (default `busy`), `typical_sec?`, `ago_sec?` | The drum starts that cycle, `ago_sec` ago, with `typical_sec` as its usual length. 409 while the box is doing something. These drum routes are 422 on anything but a litter box. |
| `POST /mock/devices/{id}/cycle/pause` | `reason?`: `pet_approaching`, `pet_entered` or `cover_opened` | Pauses the cycle under way, for that reason or none. |
| `POST /mock/devices/{id}/cycle/resume` | | Resumes it: it still has to run what it had left. |
| `POST /mock/devices/{id}/cycle/finish` | `result?` (`completed`, `canceled`, `failed`, `unknown`; default `completed`), `bin_full?` | Ends it now. `bin_full` also fills the waste bin: with `failed`, a box that stopped on its way, as the Purobot Max Pro 2's manual says; with `completed`, one that says so once done, as a real Pura Max 2 does. |
| `PUT /mock/devices/{id}/maintenance` | `on`: boolean, `ago_sec?`, `resetting_sec?` (default `busy`) | Puts the box in maintenance, since `ago_sec`, or takes it out as its own buttons would: `resetting` for `resetting_sec`, then idle. |
| `PUT /mock/devices/{id}/deaf` | `deaf`: boolean | A box that takes its buttons and does nothing: the action is accepted, no report follows. |
| `POST /mock/devices/{id}/offline`, `/online` | | Sends a `device` message; an MQTT device falls back to `http` while offline. |
| `POST /mock/devices/{id}/remove` | | Sends `device_removed`; a reset brings the device back. |
| `PUT /mock/devices/{id}/talk` | `talk`: `available`, `needs_patcher`, `device_unreachable` or `unsupported` | Sets whether the device can be talked through, with a `device` message. |
| `PUT /mock/devices/{id}/supports-ai` | `supports_ai`: boolean | Sets whether the device recognises pets, with a `device` message. 400 for an accessory (always false). |
| `PUT /mock/devices/{id}/transport` | `transport`: `mqtt` or `http` | Moves a device (not an accessory) to that transport, with `device` messages for it and the accessories it relays: an accessory is written only through a parent on MQTT. Back online after `offline`, a device returns to its seeded transport. |
| `PUT /mock/devices/{id}/ble-secret` | `secret`: 16 hex digits, or `null` | The pairing secret petkit-local holds for a Bluetooth accessory; `null` holds none, so the CTW3's `ble-sync` answers 409 `secret_unknown`. A reset gives it back. 400 for a WiFi device. |
| `PUT /mock/devices/{id}/server-bluetooth` | `enabled`: boolean | Has petkit-local read a CTW3 over the server's Bluetooth, so the phone asks `/sync` instead of connecting. 400 for any other device. |
| `PUT /mock/devices/{id}/state` | `{"<value_path>": value, ...}` | Sets raw state behind any entity, for example `{"consumables.liquid": 5}`. |
| `POST /mock/clock/advance` | `seconds` | Moves the fake clock forward, for session expiry and lockouts. |
| `GET /mock/sessions` | | Live sessions, with the notification `kinds` each chose. |
| `DELETE /mock/sessions/{id}`, `DELETE /mock/sessions` | | Revokes one or all; their sockets close with 4401. |
| `PUT /mock/notifications` | `disabled`: list of kinds | Switches those kinds off as the panel's per-kind switches do (`server_kinds[].enabled`); `[]` turns them all back on, as does a reset. |
| `POST /mock/notifications` | `kind`, `device_id?`, `pet_id?`, `code?`, `ts?` | Sends one notification, through the panel's switches and each session's kinds. Answers its `id`, or `null` when no phone using the socket wanted it. |
| `POST /mock/notifications/close` | `code?` (default 1001), `reason?` | Closes every notification socket with that code (1001, 1013, 4401...). |
| `DELETE /mock/notifications/log` | | Loses the catch-up log: ids start again from 1, and the next `hello` with a higher `after` says `gap`. |
| `PUT /mock/proxy` | `proxy_mode`: boolean | Turns petkit-local's proxy mode on or off, as its panel does; answers `proxy_mode`, `pets_source` and `effective`. Only with it on does `pets_source` apply (`effective`). |
| `PUT /mock/password` | `password`: string or `null` | Sets it as the panel does and drops every session. `null` means no password. |
| `POST /mock/fail` | `method`, `path`, `status`, `error?`, `message?`, `retry_after?`, `times?` | The next `times` (default 1) requests to that route get this error. `path` is a spec template (`/devices/{id}`) or a concrete path. |
| `DELETE /mock/fail` | | Clears forced failures. |
| `POST /mock/ws/close` | `code?` (default 1001), `reason?` | Closes every `/ws` socket with that code. |
| `POST /mock/live/close` | `code?` (default 1011), `reason?` | Closes every live-video socket with that code: 1011 or 1001 (stream ended), 1013 (too slow, the app falls back to HLS), 4409 (replaced). |
| `POST /mock/live/error` | `message?`, `next?` | Sends an `error` to every open live-video socket, which then stops streaming, and answers the next `next` (default 0) `mse` requests with that `error` instead of the stream: a camera that does not take a new viewer yet. |
| `POST /mock/talk/error` | `code`, `message?`, `next?` | Sends an `error` with that `code` (`not_a_camera`, `needs_patcher`, `device_unreachable`, `busy`, `transcoder_failed`, `idle_timeout`) to every open talk, which closes with 4000, and answers the next `next` (default 0) talks with it instead of `ready`. |
| `POST /mock/talk/close` | `code?` (default 1001), `reason?` | Closes every talk socket with that code (1000, 1001, 1009, 4401...). |
| `POST /mock/scenario/tick` | | Rolls one scenario event now. |
| `PUT /mock/scenario` | `interval_sec` | Restarts the engine at that interval; `0` stops it. |
| `GET /mock/tls` | | The certificate the HTTPS port presents now (`certificate`, `sha256`), and every one's SHA-256 (`certificates`). 404 `tls_off` without `--tls-port`. |
| `PUT /mock/tls` | `certificate`: `primary`, `renewed` or `wrong-host` | Presents that certificate from the next connection on, and closes the open ones: `renewed` is another certificate for the same names (a renewal), `wrong-host` one for `wrong-host.invalid` only. A reset goes back to `primary`. |

## Tests

```sh
./gradlew check     # ktlint, detekt and the tests
```

The tests use JUnit 5 and Ktor `testApplication`. Every response a test receives is checked
against `api/openapi.yaml`:

- the status must be declared for the operation;
- the content type must be declared;
- the headers the app relies on (`Retry-After`, `WWW-Authenticate`) must be present;
- the body must pass the JSON Schema, checked with networknt json-schema-validator in its OpenAPI 3.1
  dialect;
- every key sent must be named by the schema.

Every `/ws` message is checked against `UpdateMessage`, every notification-socket message against
`NotificationSocketMessage`. One test fails if any operation of the spec
went uncalled, so a route added to petkit-local fails this suite until the mock serves it.

The other tests cover:

- the auth rules;
- paging;
- the `/ws` sequences and close codes;
- live video: the pattern's fragments and their timestamps, the socket's flow, HLS, the viewer caps and
  the close codes;
- talk: `ready`, the audio counted, `stop`, the refusals, `busy`, the control API's errors and closes;
- the control API;
- the write validation;
- pets, their face photos, the pets source and the `pet` / `pet_removed` messages;
- the determinism of the seed.

To update the contract, run `scripts/update-openapi.sh <petkit-local ref>` from the repo root,
then run the tests.
