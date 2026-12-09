// Workout state for the REPULSE glasses display. Pure functions only, so they can be tested in
// Node and the page can rebuild everything from localStorage after a reload.
//
// Routines mirror core/model/src/commonMain/kotlin/app/repulse/core/model/Seed.kt. Keep them in
// step when the seeded routines change.

export const STATIONS = {
  UPPER_PULLEYS: "Upper pulleys",
  CHEST: "Chest station",
  SEAT: "Seat",
  LEG_ATTACHMENT: "Leg attachment",
  LOW_PULLEYS: "Low pulleys",
};

export const EXERCISES = {
  "ex.pr3000.abdominal_crunch": { name: "Seated abdominal crunch", station: "CHEST", page: 27 },
  "ex.pr3000.chest_press": { name: "Chest press", station: "CHEST", page: 19 },
  "ex.pr3000.lat_pulldown": { name: "Lat pulldown", station: "UPPER_PULLEYS", page: 24 },
  "ex.pr3000.high_rear_delt_row": { name: "Crossover high rear delt row", station: "UPPER_PULLEYS", page: 20 },
  "ex.pr3000.incline_press": { name: "Incline chest press", station: "CHEST", page: 20 },
  "ex.pr3000.leg_extension": { name: "Leg extension", station: "LEG_ATTACHMENT", page: 28 },
  "ex.pr3000.floor_seated_row": { name: "Seated row (on the floor)", station: "LOW_PULLEYS", page: null },
  "ex.bw.wall_push_up": { name: "Wall push-ups", station: null, page: null },
};

export const ROUTINES = [
  {
    id: "routine.pr3000.full_body",
    name: "Full Body",
    title: "Bowflex PR3000 — Full Body",
    rods: null,
    entries: [
      { exerciseId: "ex.pr3000.abdominal_crunch", sets: 2, reps: 15, restSec: 60 },
      { exerciseId: "ex.pr3000.chest_press", sets: 3, reps: 12, restSec: 60 },
      { exerciseId: "ex.pr3000.lat_pulldown", sets: 3, reps: 12, restSec: 60 },
      { exerciseId: "ex.pr3000.high_rear_delt_row", sets: 2, reps: 12, restSec: 60 },
      { exerciseId: "ex.pr3000.incline_press", sets: 2, reps: 12, restSec: 60 },
      { exerciseId: "ex.pr3000.leg_extension", sets: 3, reps: 12, restSec: 60 },
    ],
  },
  {
    id: "routine.pr3000.eighty_per_side",
    name: "80 lb per side",
    title: "Bowflex PR3000 · 80 lb per side",
    rods: "50 + 30 lb a side",
    entries: [
      { exerciseId: "ex.pr3000.chest_press", sets: 3, reps: 12, restSec: 30 },
      { exerciseId: "ex.pr3000.floor_seated_row", sets: 2, reps: null, restSec: 30 },
      { exerciseId: "ex.pr3000.lat_pulldown", sets: 2, reps: null, restSec: 30 },
      { exerciseId: "ex.pr3000.leg_extension", sets: 2, reps: null, restSec: 30 },
      { exerciseId: "ex.bw.wall_push_up", sets: 2, reps: null, restSec: 30 },
    ],
  },
];

/** Reps shown when a routine entry has no target, so − / + have somewhere to start. */
export const DEFAULT_REPS = 10;

export function routineById(id) {
  return ROUTINES.find((r) => r.id === id) ?? null;
}

export function totalSets(routine) {
  return routine.entries.reduce((n, e) => n + e.sets, 0);
}

export function start(routine, now) {
  return {
    v: 1,
    routineId: routine.id,
    startedAt: now,
    entryIndex: 0,
    setsDone: 0,
    reps: routine.entries[0].reps ?? DEFAULT_REPS,
    phase: "work",
    restEndsAt: null,
    log: [],
    finishedAt: null,
  };
}

function enterEntry(state, routine, index) {
  const entry = routine.entries[index];
  return { ...state, entryIndex: index, setsDone: 0, reps: entry ? entry.reps ?? DEFAULT_REPS : state.reps };
}

function finish(state, now) {
  return { ...state, phase: "done", restEndsAt: null, finishedAt: now };
}

/** Records a set at the current reps, then rests (or finishes after the last set). */
export function completeSet(state, routine, now) {
  if (state.phase !== "work") return state;
  const entry = routine.entries[state.entryIndex];
  let next = {
    ...state,
    log: [...state.log, { exerciseId: entry.exerciseId, reps: state.reps, at: now }],
    setsDone: state.setsDone + 1,
  };
  if (next.setsDone >= entry.sets) {
    if (state.entryIndex + 1 >= routine.entries.length) return finish(next, now);
    next = enterEntry(next, routine, state.entryIndex + 1);
  }
  return { ...next, phase: "rest", restEndsAt: now + entry.restSec * 1000 };
}

export function adjustReps(state, delta) {
  if (state.phase !== "work") return state;
  return { ...state, reps: Math.max(1, Math.min(99, state.reps + delta)) };
}

export function addRest(state, sec, now) {
  if (state.phase !== "rest") return state;
  return { ...state, restEndsAt: Math.max(state.restEndsAt, now) + sec * 1000 };
}

export function endRest(state) {
  if (state.phase !== "rest") return state;
  return { ...state, phase: "work", restEndsAt: null };
}

/** Moves from rest to work once the deadline passes. Returns the same object when nothing changes. */
export function tick(state, now) {
  if (state.phase === "rest" && now >= state.restEndsAt) return endRest(state);
  return state;
}

export function skipExercise(state, routine, now) {
  if (state.phase === "done") return state;
  if (state.entryIndex + 1 >= routine.entries.length) return finish(state, now);
  return { ...enterEntry(state, routine, state.entryIndex + 1), phase: "work", restEndsAt: null };
}

export function restRemainingSec(state, now) {
  if (state.phase !== "rest") return 0;
  return Math.max(0, Math.ceil((state.restEndsAt - now) / 1000));
}

export function formatClock(sec) {
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return `${m}:${String(s).padStart(2, "0")}`;
}

/** What to show: the set being done now, or during rest the set coming up. */
export function view(state, routine) {
  const entry = routine.entries[state.entryIndex];
  const ex = entry ? EXERCISES[entry.exerciseId] : null;
  const nextEntry = routine.entries[state.entryIndex + 1];
  return {
    exercise: ex?.name ?? "",
    station: ex?.station ? STATIONS[ex.station] : null,
    setNumber: Math.min(state.setsDone + 1, entry?.sets ?? 0),
    sets: entry?.sets ?? 0,
    targetReps: entry?.reps ?? null,
    reps: state.reps,
    restSec: entry?.restSec ?? 0,
    exerciseNumber: state.entryIndex + 1,
    exercises: routine.entries.length,
    nextExercise: nextEntry ? EXERCISES[nextEntry.exerciseId].name : null,
    setsLogged: state.log.length,
    totalSets: totalSets(routine),
    rods: routine.rods,
  };
}

export function summary(state, routine) {
  const reps = state.log.reduce((n, s) => n + s.reps, 0);
  const minutes = Math.max(1, Math.round(((state.finishedAt ?? state.startedAt) - state.startedAt) / 60000));
  return { sets: state.log.length, totalSets: totalSets(routine), reps, minutes };
}

/** Parses saved state, dropping anything from an older format or an unknown routine. */
export function restore(json) {
  try {
    const s = JSON.parse(json);
    if (!s || s.v !== 1 || !routineById(s.routineId)) return null;
    return s;
  } catch {
    return null;
  }
}
