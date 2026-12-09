# REPULSE on Meta Ray-Ban Display

A web app for the Meta Ray-Ban Display glasses. It shows the current Bowflex PR3000 exercise, its station, the set you're on, the reps, and a rest countdown. You move between buttons with the Neural Band or the touchpad on the glasses, so you don't need your phone during a set.

It uses Meta's [Web Apps](https://wearables.developer.meta.com/docs/develop/webapps) path for display glasses, which is currently a developer preview. The app is plain HTML, CSS and JavaScript with no build step.

## What it does

- **Routines:** *Full Body* (6 exercises, 15 sets, 60 s rest) and *80 lb per side* (5 exercises, 11 sets, 30 s rest). They're copied from `Seed.kt`, so keep `workout.js` in step when the seeded routines change.
- **During a set:** shows the exercise, its station, the set (for example `2/3`), and reps with − / +. **Set done** starts the rest timer. **Skip to …** moves on to the next exercise.
- **During rest:** a big countdown, what's next, **+30 s** and **Skip rest**. When rest ends, the glasses say the next exercise out loud if text to speech is available.
- **Resume:** the workout is saved on the glasses (`localStorage`), and the timer runs from a saved deadline. If you close the app or the glasses sleep, **Resume** on the start screen continues where you left off. Back from a workout returns to the start screen.
- **It doesn't sync.** It has no connection to the phone app or the machine yet, so log your sets in REPULSE on your phone or watch as usual. The finish screen says this too.

## Put it on the glasses

1. **Turn on GitHub Pages once:** repository **Settings → Pages → Build and deployment → Source: GitHub Actions**. After that, the *Glasses web app* workflow publishes on every merge to `main` that touches `glasses/`. You can also run it by hand from the Actions tab.
2. The app is then at **https://jeffpoze.github.io/repulse/glasses/**. Its icon and name come from `glasses/.well-known/meta-wearables-manifest.json`.
3. **Turn on Developer Mode:** in the Meta AI app, open **Settings → App Info** and tap **App Version** five times. Wear the glasses while you do this.
4. **Add the web app:** in the Meta AI app, open **App Settings → App connections → Add a Web App** and enter the URL above.
5. Open **REPULSE** from the apps list on the glasses.

Menu names in the Meta AI app can change between versions. If a step doesn't match, see Meta's [Web Apps setup](https://wearables.developer.meta.com/docs/develop/webapps/setup/) page.

## Try it without the glasses

```sh
cd glasses
python3 -m http.server 8000
```

Open http://localhost:8000 in Chrome at 600 × 600 (the glasses' display size). Use the arrow keys and Enter, as the glasses do. Chrome needs `--enable-spatial-navigation` for the arrow keys to move between buttons. Meta's [Ray-Ban Display Simulator](https://chromewebstore.google.com/detail/meta-ray-ban-display-simu/jpjlmmodokemlepklkdbimceggpbjcll) extension is closer to the real thing.

Run the tests with `npm test` in `glasses/` (Node 22, no install needed).

## Design notes

- The display is additive, so black is see-through. Text sits on small dark cards, with mint for numbers and lime for the rest countdown and focus ring.
- Every action is a native `<button>`, so the glasses' built-in directional navigation reaches it. Focus is shown with a thick ring and a slight scale, not color alone.
- Sizes use `vmin`, and every screen was checked to fit in 600 × 600 without scrolling.
