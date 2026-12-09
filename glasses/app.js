import {
  ROUTINES, routineById, totalSets, start, completeSet, adjustReps, addRest, endRest, tick,
  skipExercise, restRemainingSec, formatClock, view, summary, restore,
} from "./workout.js";

const KEY = "repulse.glasses.workout";
const app = document.getElementById("app");

let state = restore(safeGet(KEY));
let screen = "home";

function safeGet(key) {
  try { return localStorage.getItem(key); } catch { return null; }
}

function save() {
  try {
    if (state) localStorage.setItem(KEY, JSON.stringify(state));
    else localStorage.removeItem(KEY);
  } catch { /* storage can be full or cleared; the workout still runs in memory */ }
}

function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (v == null || v === false) continue;
    if (k === "onclick") node.addEventListener("click", v);
    else if (k === "class") node.className = v;
    else node.setAttribute(k, v);
  }
  for (const c of children.flat()) if (c != null && c !== false) node.append(c);
  return node;
}

function button(label, onclick, cls, aria) {
  return el("button", { type: "button", class: cls, onclick, "aria-label": aria }, label);
}

function speak(text) {
  if (!("speechSynthesis" in window) || typeof SpeechSynthesisUtterance === "undefined") return;
  try {
    speechSynthesis.cancel();
    speechSynthesis.speak(new SpeechSynthesisUtterance(text));
  } catch { /* text to speech is optional */ }
}

let wakeLock = null;
async function keepAwake(on) {
  try {
    if (on && !wakeLock && navigator.wakeLock) {
      wakeLock = await navigator.wakeLock.request("screen");
      wakeLock.addEventListener("release", () => { wakeLock = null; });
    } else if (!on && wakeLock) {
      await wakeLock.release();
      wakeLock = null;
    }
  } catch { wakeLock = null; }
}

function update(next) {
  if (next === state) return;
  state = next;
  save();
  render();
}

function openWorkout() {
  screen = "workout";
  history.pushState({ screen }, "");
  render();
}

function startRoutine(routine) {
  state = start(routine, Date.now());
  save();
  openWorkout();
}

function leaveWorkout() {
  state = null;
  save();
  if (history.state?.screen === "workout") history.back();
  else { screen = "home"; render(); }
}

// ---- Screens ----

function homeScreen() {
  const parts = [
    el("section", { class: "card" },
      el("p", { class: "eyebrow" }, "REPULSE"),
      el("h1", {}, "Bowflex PR3000"),
      el("p", { class: "meta" }, "Choose a routine. Back returns here."),
    ),
  ];
  const active = state && state.phase !== "done" ? routineById(state.routineId) : null;
  if (active) {
    parts.push(button(`Resume ${active.name} · ${state.log.length}/${totalSets(active)} sets`, openWorkout, "primary"));
  }
  for (const r of ROUTINES) {
    const rest = r.entries[0].restSec;
    parts.push(button(`${r.name} · ${totalSets(r)} sets · ${rest} s rest`, () => startRoutine(r), !active && r === ROUTINES[0] ? "primary" : ""));
  }
  return parts;
}

function header(v) {
  return el("section", { class: "card" },
    el("p", { class: "eyebrow" }, `Exercise ${v.exerciseNumber} of ${v.exercises}`),
    el("h1", {}, v.exercise),
    el("p", { class: "meta" }, [v.station, v.rods ? `Rods ${v.rods}` : null].filter(Boolean).join(" · ") || "Bodyweight"),
  );
}

function workScreen(routine) {
  const v = view(state, routine);
  return [
    header(v),
    el("div", { class: "stats" },
      el("div", { class: "card stat" },
        el("span", { class: "value" }, `${v.setNumber}/${v.sets}`),
        el("span", { class: "label" }, "Set"),
      ),
      el("div", { class: "card stat" },
        el("span", { class: "value", id: "reps" }, String(v.reps)),
        el("span", { class: "label" }, v.targetReps ? `Reps · target ${v.targetReps}` : "Reps"),
      ),
    ),
    el("div", { class: "row" },
      button("−", () => update(adjustReps(state, -1)), "small", "Fewer reps"),
      button(`Set done`, () => update(completeSet(state, routine, Date.now())), "primary"),
      button("+", () => update(adjustReps(state, 1)), "small", "More reps"),
    ),
    button(v.nextExercise ? `Skip to ${v.nextExercise}` : "Skip and finish", () => update(skipExercise(state, routine, Date.now()))),
  ];
}

function restScreen(routine) {
  const v = view(state, routine);
  const left = restRemainingSec(state, Date.now());
  return [
    el("section", { class: "card" },
      el("p", { class: "eyebrow" }, `Rest · ${v.setsLogged}/${v.totalSets} sets done`),
      el("h1", {}, `Next: ${v.exercise}`),
      el("p", { class: "meta" }, `Set ${v.setNumber} of ${v.sets}` + (v.targetReps ? ` · ${v.targetReps} reps` : "") + (v.station ? ` · ${v.station}` : "")),
    ),
    el("div", { class: `card timer${left <= 5 ? " ending" : ""}`, id: "timer" },
      el("span", { class: "value", id: "clock", role: "timer" }, formatClock(left)),
    ),
    el("div", { class: "row" },
      button("+30 s", () => update(addRest(state, 30, Date.now()))),
      button("Skip rest", () => update(endRest(state)), "primary"),
    ),
  ];
}

function doneScreen(routine) {
  const s = summary(state, routine);
  return [
    el("section", { class: "card done" },
      el("p", { class: "eyebrow" }, routine.title),
      el("h1", {}, "Workout done"),
      el("p", { class: "meta" }, `${s.sets} of ${s.totalSets} sets · ${s.reps} reps · ${s.minutes} min`),
      el("p", { class: "meta" }, "Log the sets in REPULSE on your phone or watch."),
    ),
    button("Back to start", leaveWorkout, "primary"),
  ];
}

let lastKey = "";
function render() {
  const routine = state ? routineById(state.routineId) : null;
  if (screen === "workout" && !routine) screen = "home";
  let parts;
  if (screen === "home") parts = homeScreen();
  else if (state.phase === "rest") parts = restScreen(routine);
  else if (state.phase === "done") parts = doneScreen(routine);
  else parts = workScreen(routine);

  // Keep focus on the same control across re-renders (− / + presses), and move it to the
  // primary action when the screen changes.
  const key = `${screen}:${state?.phase}:${state?.entryIndex}:${state?.setsDone}`;
  const focusedLabel = document.activeElement?.getAttribute?.("aria-label") ?? document.activeElement?.textContent;
  app.replaceChildren(...parts);
  const buttons = [...app.querySelectorAll("button")];
  const same = key === lastKey && buttons.find((b) => (b.getAttribute("aria-label") ?? b.textContent) === focusedLabel);
  (same || app.querySelector("button.primary") || buttons[0])?.focus();
  lastKey = key;
  keepAwake(screen === "workout" && state?.phase !== "done");
}

// ---- Timer ----

setInterval(() => {
  if (!state || state.phase !== "rest") return;
  const next = tick(state, Date.now());
  if (next !== state) {
    update(next);
    const v = view(state, routineById(state.routineId));
    if (screen === "workout") speak(`Go. ${v.exercise}, set ${v.setNumber} of ${v.sets}.`);
    return;
  }
  if (screen !== "workout") return;
  const left = restRemainingSec(state, Date.now());
  const clock = document.getElementById("clock");
  if (clock) clock.textContent = formatClock(left);
  document.getElementById("timer")?.classList.toggle("ending", left <= 5);
}, 250);

// ---- Navigation ----

window.addEventListener("popstate", (e) => {
  screen = e.state?.screen === "workout" && state ? "workout" : "home";
  render();
});

document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "visible") {
    if (state) update(tick(state, Date.now()));
    render();
  }
});

history.replaceState({ screen: "home" }, "");
if (state) state = tick(state, Date.now());
render();
