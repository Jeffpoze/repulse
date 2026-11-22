# REPULSE status

## Latest additions

| Item | State |
|---|---|
| End set early with the reps you did; Easy / Normal / Hard after each set with a next-set suggestion (reps, weight, hold time or PR3000 rods) | Implemented. Phone checked on an emulator; the watch rating screen is not yet checked on a watch. |
| Reps − / + on the Push-ups and wall push-ups cards | Implemented. Checked on an emulator. |
| "New best!" banner, 30 badges (grid, detail, per workout, Summary row), celebration on new badges, Progress calendar | Implemented. Checked on an emulator. |

## Earlier additions

| Item | State |
|---|---|
| Body-area exercise picker (scroll wheel with haptic ticks) on the PR3000 screen | Implemented. Checked on a Pixel 9. |
| Watch-measured calories (Health Services) with body weight shared phone → watch | Implemented. Checked on a Pixel 9 and Galaxy Watch Ultra: measured calories reached the phone as "Active calories · watch". The watch asks for activity recognition before a workout starts. |
| Live workout dashboard: PR3000 hero or timer dial, burn-rate ruler, tiles by workout type, heart-rate graph; condensed watch tiles | Implemented. Phone checked on an emulator, watch tiles on a Galaxy Watch Ultra during a live workout. |
| Phone keeps the watch link up during workouts with the screen off (foreground service) | Implemented. Checked on an emulator; not yet on the Pixel during a real workout. |
| Progress journal: latest workout, 4-week calories with average, goal rings, awards, past workouts | Implemented. Checked on a Pixel 9 with real history. |
| GPS routes on phone and watch: live trail, OpenStreetMap route page, splits, climb, GPX export | Implemented. Checked on an emulator with simulated GPS. Not yet checked on a real outdoor walk or with a route syncing from the watch. |


## Workout logging and distribution

| Item | State |
|---|---|
| Phone and Wear OS workout logging, PR3000 schematic and rod banks, editable routines, and history | Implemented |
| Rest timer from persisted deadlines, reboot fallback, and haptics | Implemented. On the watch, screen-off alerts require an ongoing workout and heart-rate permission. |
| Watch heart rate through Health Services | Implemented for user-started workouts, with permission and capability checks. Heart rate can sync to the paired phone with the workout. |
| Production phone and watch APKs | The release workflow tests, signs and publishes both APKs and their checksums. Get published versions from [GitHub Releases](https://github.com/Jeffpoze/repulse/releases). |
| Physical device smoke testing | See [DEVICE-QA.md](DEVICE-QA.md) for the remaining checklist. |

## Sync (since v0.2.0)

| Connection | Setup and behavior |
|---|---|
| REPULSE phone ↔ Wear OS | Pair once on the same home Wi-Fi. Finished watch workouts sync to the phone, and routines, exercises and rods sync to the watch. |
| REPULSE ↔ NutriJournal | On iPhone, open **NutriJournal → Settings → Sync → Pairing code**. On Android, open **REPULSE → Summary → More → Connect NutriJournal** and scan the QR or paste the code. |
| Finished workouts | REPULSE sends finished workouts through NutriJournal’s encrypted relay. NutriJournal shows them as read-only and includes estimated active calories in Burned and Net when available. |
| Apple Health weight | REPULSE imports the latest eligible weight via NutriJournal and uses it for estimates when no manual override is set. The connection screen follows the REPULSE weight-unit preference and the Android phone’s local time. |

**Device verification:** Pairing and weight import worked between an iPhone running the NutriJournal sync build and a Pixel 9 running REPULSE. The Pixel showed **Connected**, a **Last synced** timestamp and an imported weight. The pounds and local-time display fixes were added after that check. Workout export, hide/edit behavior and calorie totals remain on the end-to-end checklist in [NutriJournal PR #7](https://github.com/Jeffpoze/nutrition-journal/pull/7).

**Automated verification:** The Android CI build for the sync changes passed build, unit tests, lint and APK signature verification. The sync protocol tests and Room migration tests check the wire format and database upgrade.

## Remaining work

- Verify the production-signed phone and watch upgrade in place on real devices and run the remaining sync checks above.
- Add opt-in Health Connect export. Automatic rep detection still needs real-device evidence.
- On the watch, the crown or bezel adjusts reps on the workout screen. Use touch to scroll.
