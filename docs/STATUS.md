# REPULSE v0.2.0 status

## Workout logging and distribution

| Item | State |
|---|---|
| Phone and Wear OS workout logging, PR3000 schematic and rod banks, editable routines, and history | Implemented |
| Rest timer from persisted deadlines, reboot fallback, and haptics | Implemented. On the watch, screen-off alerts require an ongoing workout and heart-rate permission. |
| Watch heart rate through Health Services | Implemented for user-started workouts, with permission and capability checks. Heart rate can sync to the paired phone with the workout. |
| Production phone and watch APKs | The release workflow tests, signs and publishes both APKs and their checksums. Get published versions from [GitHub Releases](https://github.com/Jeffpoze/repulse/releases). |
| Physical device smoke testing | See [DEVICE-QA.md](DEVICE-QA.md) for the remaining checklist. |

## Sync in v0.2.0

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
