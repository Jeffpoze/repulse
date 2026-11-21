# Physical smoke-test checklist (gate 1)

Record for every run: the device, its Android / Wear OS / One UI version, the APK commit, the CI run link and the result.

| Device | OS version | Build (commit / run) | Date | Tester |
|---|---|---|---|---|
| Pixel 9 | | | | |
| Samsung Galaxy phone | | | | |
| Galaxy Watch Ultra | | | | |

## Phone (run on the Pixel 9, and on the Galaxy phone when available)

- [ ] Install `repulse-phone-debug` and check that its SHA-256 matches `SHA256SUMS.txt`.
- [ ] Home → Bowflex PR3000 → Choose an exercise → tap **1. Upper pulleys** on the drawing, then **Lat pulldown**. The upper pulleys are highlighted.
- [ ] Tap 50 and 30 on both sides. Each side shows "80 lb nominal". Record a set with 10 reps.
- [ ] Change the right side to 50 + 10 and record a second set.
- [ ] Force-stop the app (Settings → Apps → REPULSE → Force stop), reopen it, and check that set 1 still shows L 80 (50+30) · R 80 (50+30) and set 2 shows R 60.
- [ ] Select both 10 lb rods on one side (20 lb). Select one side only and record a one-sided set.
- [ ] Retire the right 50 lb rod, then apply the 50 + 30 preset: you get a "missing right 50 lb" message. Mirror left → right shows the partial-mirror preview. Restore the rod.
- [ ] Wall push-ups: no rods shown; recording reps works.
- [ ] Exercise list view: same exercises and same results as the drawing.
- [ ] TalkBack: stations, rods and Record set are announced with their names and selected state.
- [ ] Display size and font size at maximum: nothing is clipped and every control can be reached.
- [ ] Rest: record a set, wait for the countdown to end (one vibration), then kill the app mid-rest and reopen: the remaining time is still correct.
- [ ] Reboot mid-rest, then reopen: the countdown continues from the wall-clock deadline.
- [ ] Finish twice quickly (double tap): only one finished workout appears in History.
- [ ] History: correct a set (shows "Corrected"), delete a set, repeat the workout, delete the workout.

## Watch (Galaxy Watch Ultra)

- [ ] Install `repulse-wear-debug` from the **same run** as the phone APK.
- [ ] Airplane mode on (or phone off): Bowflex PR3000 starts the routine.
- [ ] Rods: toggle left 50 + 30, mirror L → R, apply the preset, use last.
- [ ] Reps with the bezel and with −/+. Log set. Rest starts and vibrates once at zero.
- [ ] Switch exercise, skip, add exercise. Finish; the workout appears in watch History.
- [ ] Kill the app mid-workout and reopen: the workout and rest are recovered.
- [ ] Grant heart rate when asked: a live bpm appears within about 30 s; "—" while measuring, never 0.
- [ ] Screen off during rest (permission granted): one vibration at zero; the Ongoing Activity icon reopens the workout.
- [ ] Deny heart rate: logging still works and "Enable heart rate" is offered.
- [ ] Start a Samsung Health workout first: REPULSE says another app is tracking and does not take over.
- [ ] Finish: average and max heart rate show on the finish screen and in watch history.

## Results

| Check | Pixel 9 | Galaxy phone | Watch Ultra | Notes |
|---|---|---|---|---|
| | | | | |
