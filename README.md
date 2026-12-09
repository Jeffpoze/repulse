# REPULSE

An offline-capable workout logger for Android phones and Wear OS watches, built around the **Bowflex PR3000** Power Rod home gym. Both apps are native Kotlin and Jetpack Compose.

> **Latest release:** End sets early and rate them (Easy / Normal / Hard) for next-set suggestions, a badge collection with a calendar and celebrations, live workout dashboards on phone and watch, GPS routes on OpenStreetMap, a Progress journal, watch-measured calories, offline logging, home Wi-Fi sync and encrypted NutriJournal sync. See [docs/STATUS.md](docs/STATUS.md) for verification and remaining work.

## What works now

- **Bowflex PR3000 screen (phone):** an original schematic of the machine with four numbered stations (upper pulleys, chest station, seat, leg attachment). Tap a station on the drawing or in the station list to see its exercises. Choosing an exercise highlights its station. An **Exercise list** view offers the same choices without the drawing.
- **Power Rods:** left and right banks with each rod individually tappable, including both 10 lb rods (labelled `10 lb #1` and `#2`). Per-side nominal totals, mirror left→right or right→left (with a preview when the other side lacks a matching rod), clear one side or both, one-sided setups, the **50 + 30 lb per side** preset (80 lb nominal per side), and a **last used** shortcut per exercise.
- **Seeded routine:** *Bowflex PR3000 — Full Body*: chest press, seated row, lat pulldown, leg extension, wall push-ups. You can edit it. Targets stay blank until you set them.
- **General logging:** a catalog of strength, free-weight, bodyweight, timed-hold and cardio exercises, plus your own custom exercises. Empty workouts and routine workouts. You can add, reorder and skip exercises, record sets, and correct or delete them.
- **Rest timer:** configurable default, auto-start after a set, +30 s and skip. It recovers after the app is killed or the device restarts, and vibrates once when rest ends.
- **History:** finished workouts with per-exercise sets and separate totals (free-weight volume, bodyweight reps, Power Rod sets). You can correct a set (each correction is saved as a new revision), delete a set or workout, or repeat a workout.
- **Watch:** starts the PR3000 routine or an empty workout with no phone. Logs reps (buttons or rotating the crown/bezel), edits left/right rods with presets, mirror and last-used, runs rest with haptics, and finishes. With permission, it also records heart rate during workouts.
- **Watch sync:** pair the phone and watch on the same home Wi-Fi to bring completed watch workouts to the phone and send routines, exercises and rods to the watch.
- **NutriJournal sync:** send finished REPULSE workouts as read-only entries, including estimated active calories when available. REPULSE can import the latest eligible Apple Health weight via NutriJournal and use it for calorie estimates when there’s no manual override.
- **Meta Ray-Ban Display glasses:** a web app that shows the current PR3000 exercise, set, reps and rest countdown on the glasses, controlled with the Neural Band. It doesn't sync with the phone yet. See [glasses/README.md](glasses/README.md) to set it up.

### About the rods

- Stock rods per side are **5, 10, 10, 30 and 50 lb** (PR3000 owner's manual, p. 8). Edit your inventory under **Power Rods & settings** if you have upgraded or missing rods. Recorded sets keep the exact rods (ID, side, label and rating) that were selected when you logged them, so later edits never rewrite history.
- Totals are **nominal rod ratings**. Actual resistance varies, and the manual notes temperature and humidity. REPULSE has **no connection to the machine**: a selection is a record of what you clipped on.
- **Left/right** means as you sit on the seat, facing away from the rod box. This is REPULSE's own convention; the manual doesn't define one.
- **Station mappings:** lat pulldown and leg extension are confirmed from the manual's exercise text (*Narrow Pulldowns with Handgrips*, p. 24; *Leg Extension*, p. 28). Chest press maps to the manual's *Bench Press* (p. 19), but its set-up is shown only in pictures. The manual has no seated row. Both are labelled **"Station not confirmed"** in the app until you check them on your machine.

## Using the app

**Start a PR3000 workout (phone):** Home → *Bowflex PR3000* → **Start saved routine**, or **Choose an exercise on the machine** (the workout starts when you record the first set). Tap station **1. Upper pulleys** → **Lat pulldown**, tap rods on each side, set reps, then **Record set**. Change rods between sets as needed. **Workout overview & finish** reorders or skips exercises and finishes the workout.

**On the watch:** **Bowflex PR3000** starts the routine. Tap the exercise name to switch exercises, tap the rod summary to edit rods, turn the crown/bezel or use −/+ for reps, then **Log set**.

## Connect NutriJournal

1. On the iPhone, open **NutriJournal → Settings → Sync**. If sync is off, tap **Start here**. Open **Pairing code** to display the QR code.
2. On the Android phone, open **REPULSE → Summary → More → Connect NutriJournal**. Tap **Scan pairing QR**, or paste the code from NutriJournal. Keep the pairing code private.
3. Confirm REPULSE shows **Connected** and a **Last synced** time. Tap **Sync now** in REPULSE and **Sync** in NutriJournal if you want to check immediately.
4. To check workout sync, finish a REPULSE workout and look under **Diary → REPULSE workouts** on the iPhone for that date. To check weight import, look for **NutriJournal weight** on the REPULSE connection screen after NutriJournal has imported a weight from Apple Health.

The connection screen uses your REPULSE weight unit preference and the Android phone’s local time. Pairing and weight import worked in a live test with an iPhone and Pixel 9.

## Download and install (no Android Studio needed)

Use [GitHub Releases](https://github.com/Jeffpoze/repulse/releases) for the production-signed phone and watch APKs. The features documented here are in the latest release. When choosing a release, download both APKs and `SHA256SUMS.txt` from that release.

1. Check the APK checksum against `SHA256SUMS.txt`. On macOS, run `shasum -a 256 repulse-phone-release.apk`. On Windows PowerShell, run `Get-FileHash .\repulse-phone-release.apk -Algorithm SHA256`.
2. **Phone:** open `repulse-phone-release.apk` from a trusted file manager, or use [Platform Tools](https://developer.android.com/tools/releases/platform-tools):
   ```sh
   adb -s PHONE_SERIAL install -r repulse-phone-release.apk
   ```
3. **Watch (Galaxy Watch Ultra):** pair it with the phone in Galaxy Wearable. On the watch, enable wireless debugging in Developer options, then use the pairing port and debugging port shown on the watch:
   ```sh
   adb pair WATCH_IP:PAIRING_PORT
   adb connect WATCH_IP:DEBUG_PORT
   adb -s WATCH_IP:DEBUG_PORT install -r repulse-wear-release.apk
   ```
   Turn off wireless debugging afterwards.
4. For REPULSE’s own watch sync, open **Watch sync · home Wi-Fi** on the phone and tap **Pair a watch**. On the watch, open **Phone sync → Pair with phone**. Confirm the numbers match on both devices.

### Upgrading

Install a production APK over an existing production build with `adb install -r` to preserve its workout history. Debug APKs from GitHub Actions use the separate application ID `app.repulse.debug` and have separate local data. See [signing/README.md](signing/README.md) for signing details.

### Permissions

- **Vibration** (phone and watch), for the rest-timer alert.
- **Watch only, asked when you start a workout:** heart rate (`BODY_SENSORS` up to Wear OS 5, `health.READ_HEART_RATE` on Wear OS 6) and notifications. Heart rate is read through Health Services only during a workout you start, saved with that workout, and can sync to your paired phone over home Wi-Fi. If you deny it, or another app (for example Samsung Health) is already tracking a workout, logging works as before and the watch shows why there is no heart rate.
- **Phone camera**, requested only when you choose to scan the NutriJournal pairing QR. You can paste the code instead.

## Privacy and data

REPULSE stores workout data locally. Watch sync uses your home network. If you connect NutriJournal, the apps exchange encrypted data through NutriJournal’s relay. REPULSE sends finished workout summaries and keeps the imported weight it needs for estimates. The database is excluded from Android cloud backup and device-to-device transfer. Uninstalling the app deletes that installation’s local data.

## Troubleshooting

| Problem | What to do |
|---|---|
| "App not installed" or `INSTALL_FAILED_UPDATE_INCOMPATIBLE` when updating | Check that the APK is the correct build for your device and uses the same signing key. Keep the existing installation if you need its workout history. |
| Watch install fails with `INSTALL_FAILED_...` | Check that `adb devices` lists the watch, and that you downloaded `repulse-wear-release.apk` (the watch APK). |
| `adb pair` fails | Pairing codes expire quickly. Reopen *Wireless debugging → Pair new device* and use the new port and code. Both devices must be on the same network. |
| Rest alert didn't vibrate | On the watch, screen-off alerts require an active workout and heart-rate permission. Without that permission, alerts fire while REPULSE is visible. |
| A preset says rods are missing | The preset needs active rods of those ratings on each side. Restore or add rods under **Power Rods & settings**. |

## Building

GitHub Actions does all builds. No local Android SDK is needed; see [docs/TOOLCHAIN.md](docs/TOOLCHAIN.md) for the pinned versions and the workflows in `.github/workflows/`.

| Module | Contents |
|---|---|
| `:core:model` | Pure Kotlin IDs, units, exercises, Power Rods, sets, validation, seed data |
| `:core:workout` | Pure Kotlin workout state machine, rest/active-time policies, repository contracts |
| `:core:database` | Room schema, transactions, repositories, seeding (shared by both apps) |
| `:mobile` | Phone Compose Material 3 app |
| `:wear` | Wear OS Compose app |

The sync modules are `:core:sync` for shared protocol code, `:core:lan-sync` for phone/watch transport, and `:core:nj-sync` for NutriJournal’s encrypted wire format.
