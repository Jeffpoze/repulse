# Status by completion gate

## Gate 1: Offline MVP (this phase)

| Item | State |
|---|---|
| Phone and watch debug APKs from one CI run, same key, verified identity and watch feature | Built in CI with the fixed debug key; CI checks the certificate |
| Interactive PR3000 screen: schematic, station list, exercise list, rod banks, presets, mirror preview, last used | Implemented |
| Editable *Bowflex PR3000 — Full Body* routine; general catalog, custom exercises, routines | Implemented |
| Manual logging, amend (revisioned), delete (tombstone), repeat, reorder/skip | Implemented |
| Rest timer from persisted deadlines, reboot fallback, haptics once | Implemented; alerts fire only while the app is visible |
| Watch: standalone start, log, rods, rest haptics, finish | Implemented, except the ongoing-activity foreground service |
| JVM tests: rods, validation, engine, timers | Written; CI runs them |
| Room and Compose instrumented tests | Written; run by *Android instrumented tests* on `main` |
| Physical device smoke test | **Pending.** See [DEVICE-QA.md](DEVICE-QA.md) |

Known gaps in gate 1:

- Watch: an ongoing-workout foreground service (with Ongoing Activity) runs while a workout is open **and heart-rate permission is granted**; it delivers screen-off rest alerts. Without the permission, rest alerts still fire only while the app is visible.
- On the watch, crown/bezel rotation adjusts reps on the workout screen instead of scrolling it; touch scrolling still works.
- History list dates use the phone's current offset (the detail view uses the recorded offset).

## Gate 2: Sync beta (not started)

Data Layer transport, versioned envelopes, outbox/inbox with ACKs, authority per session, template push to the watch, and the signed beta channel (`android-beta.yml`).

## Gate 3: Health (in progress)

- Done (needs device evidence): watch heart rate through Health Services during a workout, permission, capability and competing-workout fallbacks, stale readings shown as unavailable, samples stored per session (schema v2 with a tested v1 migration), average and max per workout on the watch.
- Next: calories from Health Services, Health Connect export on the phone (opt-in), heart rate on the phone after sync.

## Gate 4: Training and distribution (not started)

Versioned export/import, trends and PRs, opt-in suggestions, signed upgrade test. Rep detection stays an experiment that needs real-device evidence before it ships.
