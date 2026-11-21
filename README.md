# REPULSE

An offline workout logger for Android phones and Wear OS watches, built around the **Bowflex PR3000** Power Rod home gym. Both apps are native Kotlin and Jetpack Compose.

> **Status: Phase 1, offline MVP.** The phone and watch each work on their own. Watch↔phone sync, Health Connect, watch heart rate, export/import, trends and automatic rep counting are **not in this build**. See [docs/STATUS.md](docs/STATUS.md).

## What works now

- **Bowflex PR3000 screen (phone):** an original schematic of the machine with four numbered stations (upper pulleys, chest station, seat, leg attachment). Tap a station on the drawing or in the station list to see its exercises. Choosing an exercise highlights its station. An **Exercise list** view offers the same choices without the drawing.
- **Power Rods:** left and right banks with each rod individually tappable, including both 10 lb rods (labelled `10 lb #1` and `#2`). Per-side nominal totals, mirror left→right or right→left (with a preview when the other side lacks a matching rod), clear one side or both, one-sided setups, the **50 + 30 lb per side** preset (80 lb nominal per side), and a **last used** shortcut per exercise.
- **Seeded routine:** *Bowflex PR3000 — Full Body*: chest press, seated row, lat pulldown, leg extension, wall push-ups. You can edit it. Targets stay blank until you set them.
- **General logging:** a catalog of strength, free-weight, bodyweight, timed-hold and cardio exercises, plus your own custom exercises. Empty workouts and routine workouts. You can add, reorder and skip exercises, record sets, and correct or delete them.
- **Rest timer:** configurable default, auto-start after a set, +30 s and skip. It recovers after the app is killed or the device restarts, and vibrates once when rest ends.
- **History:** finished workouts with per-exercise sets and separate totals (free-weight volume, bodyweight reps, Power Rod sets). You can correct a set (each correction is saved as a new revision), delete a set or workout, or repeat a workout.
- **Watch:** starts the PR3000 routine or an empty workout with no phone. Logs reps (buttons or rotating the crown/bezel), edits left/right rods with presets, mirror and last-used, runs rest with haptics, and finishes.

### About the rods

- Stock rods per side are **5, 10, 10, 30 and 50 lb** (PR3000 owner's manual, p. 8). Edit your inventory under **Power Rods & settings** if you have upgraded or missing rods. Recorded sets keep the exact rods (ID, side, label and rating) that were selected when you logged them, so later edits never rewrite history.
- Totals are **nominal rod ratings**. Actual resistance varies, and the manual notes temperature and humidity. REPULSE has **no connection to the machine**: a selection is a record of what you clipped on.
- **Left/right** means as you sit on the seat, facing away from the rod box. This is REPULSE's own convention; the manual doesn't define one.
- **Station mappings:** lat pulldown and leg extension are confirmed from the manual's exercise text (*Narrow Pulldowns with Handgrips*, p. 24; *Leg Extension*, p. 28). Chest press maps to the manual's *Bench Press* (p. 19), but its set-up is shown only in pictures. The manual has no seated row. Both are labelled **"Station not confirmed"** in the app until you check them on your machine.

## Using the app

**Start a PR3000 workout (phone):** Home → *Bowflex PR3000* → **Start saved routine**, or **Choose an exercise on the machine** (the workout starts when you record the first set). Tap station **1. Upper pulleys** → **Lat pulldown**, tap rods on each side, set reps, then **Record set**. Change rods between sets as needed. **Workout overview & finish** reorders or skips exercises and finishes the workout.

**On the watch:** **Bowflex PR3000** starts the routine. Tap the exercise name to switch exercises, tap the rod summary to edit rods, turn the crown/bezel or use −/+ for reps, then **Log set**.

## Download and install (no Android Studio needed)

1. Open the repository's **Actions** tab → **Android build** → the latest green run on `main`.
2. Download **repulse-phone-debug** and **repulse-wear-debug** *from the same run*. Each ZIP holds the APK, `SHA256SUMS.txt` and `build-info.txt` (commit, run and signing-certificate fingerprint).
3. Check the checksum. On Windows PowerShell:
   ```powershell
   Get-FileHash .\repulse-phone-debug.apk -Algorithm SHA256
   ```
4. **Phone:** open the APK from a trusted file manager and allow installs from that app when prompted, or use [Platform Tools](https://developer.android.com/tools/releases/platform-tools):
   ```powershell
   adb -s PHONE_SERIAL install -r repulse-phone-debug.apk
   ```
5. **Watch (Galaxy Watch Ultra):** pair it with your phone in Galaxy Wearable first. On the watch, turn on **Developer options** and then **Wireless debugging**, and use a trusted Wi-Fi network:
   ```powershell
   adb pair WATCH_IP:PAIRING_PORT
   ```
   ```powershell
   adb connect WATCH_IP:DEBUG_PORT
   ```
   ```powershell
   adb -s WATCH_IP:DEBUG_PORT install -r repulse-wear-debug.apk
   ```
   The pairing and debug ports differ, so read both from the watch screen. Turn off wireless debugging afterwards.
6. Open both apps. The home screen footer shows the build version.

**Pairing for sync:** not needed yet. Each app keeps its own data in this build.

### Upgrading

Every debug build is signed with the same committed debug key ([signing/README.md](signing/README.md)), so a newer `repulse-*-debug` APK installs over an older one with `adb install -r` or a file manager, and **keeps your workout data**. Builds made before this key was introduced (21 Nov 2026) used per-run keys; replacing one of those needs a one-time uninstall, which erases that device's data. Debug builds use the application ID `app.repulse.debug` on both devices.

### Permissions

- **Vibration** (phone and watch), for the rest-timer alert.
- **Watch only, asked when you start a workout:** heart rate (`BODY_SENSORS` up to Wear OS 5, `health.READ_HEART_RATE` on Wear OS 6) and notifications. Heart rate is read through Health Services only during a workout you start, saved with that workout on the watch, and never leaves it. If you deny it, or another app (for example Samsung Health) is already tracking a workout, logging works as before and the watch shows why there is no heart rate.
- No location, no network access, and no health data on the phone in this build.

## Privacy and data

All data stays in each app's private storage on that device. There's no account, analytics, ads or network calls. The database is excluded from Android cloud backup and device-to-device transfer. Uninstalling the app deletes its data.

## Troubleshooting

| Problem | What to do |
|---|---|
| "App not installed" or `INSTALL_FAILED_UPDATE_INCOMPATIBLE` when updating | The installed app came from an older build with a different key. Uninstall once (this erases its data), then install; later builds update in place. |
| Watch install fails with `INSTALL_FAILED_...` | Check that `adb devices` lists the watch, and that you downloaded `repulse-wear-debug` (the watch APK). |
| `adb pair` fails | Pairing codes expire quickly. Reopen *Wireless debugging → Pair new device* and use the new port and code. Both devices must be on the same network. |
| Rest alert didn't vibrate | In this build the alert fires while the app is open. Background alerts on the watch need the ongoing-workout service, which is planned. |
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

Planned modules (`:core:sync`, `:core:wear-transport`, `:core:health-connect`, `:core:rep-detection`) will be added with their features.
