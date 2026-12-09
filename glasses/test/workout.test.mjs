import { test } from "node:test";
import assert from "node:assert/strict";
import {
  ROUTINES, EXERCISES, routineById, totalSets, start, completeSet, adjustReps, addRest, endRest,
  tick, skipExercise, restRemainingSec, formatClock, view, summary, restore,
} from "../workout.js";

const fullBody = routineById("routine.pr3000.full_body");

test("every routine entry names a known exercise", () => {
  for (const r of ROUTINES) for (const e of r.entries) assert.ok(EXERCISES[e.exerciseId], e.exerciseId);
  assert.equal(totalSets(fullBody), 15);
});

test("a set starts rest, and rest ends at the deadline", () => {
  let s = start(fullBody, 0);
  assert.deepEqual([view(s, fullBody).setNumber, view(s, fullBody).reps], [1, 15]);
  s = completeSet(s, fullBody, 1000);
  assert.equal(s.phase, "rest");
  assert.equal(restRemainingSec(s, 1000), 60);
  assert.equal(tick(s, 60_999), s);
  s = tick(s, 61_000);
  assert.equal(s.phase, "work");
  assert.equal(view(s, fullBody).setNumber, 2);
});

test("finishing an exercise's sets moves to the next exercise with its target reps", () => {
  let s = start(fullBody, 0);
  s = adjustReps(s, -3);
  s = endRest(completeSet(s, fullBody, 0));
  s = completeSet(s, fullBody, 0);
  assert.equal(s.phase, "rest");
  const v = view(s, fullBody);
  assert.equal(v.exercise, "Chest press");
  assert.deepEqual([v.setNumber, v.sets, v.reps], [1, 3, 12]);
  assert.deepEqual(s.log.map((l) => l.reps), [12, 12]); // adjusted reps carry to the next set
});

test("+30 s extends rest, skipping the last exercise finishes", () => {
  let s = completeSet(start(fullBody, 0), fullBody, 0);
  s = addRest(s, 30, 10_000);
  assert.equal(restRemainingSec(s, 10_000), 80);
  for (let i = 0; i < fullBody.entries.length; i++) s = skipExercise(s, fullBody, 600_000);
  assert.equal(s.phase, "done");
  assert.deepEqual(summary(s, fullBody), { sets: 1, totalSets: 15, reps: 15, minutes: 10 });
});

test("the whole routine ends after the last set without a final rest", () => {
  let s = start(fullBody, 0);
  for (let i = 0; i < 15; i++) {
    s = completeSet(s, fullBody, i);
    if (i < 14) s = endRest(s);
  }
  assert.equal(s.phase, "done");
  assert.equal(s.log.length, 15);
});

test("routines without a rep target start at 10 reps", () => {
  const eighty = routineById("routine.pr3000.eighty_per_side");
  let s = start(eighty, 0);
  for (let i = 0; i < 3; i++) s = endRest(completeSet(s, eighty, 0));
  assert.equal(view(s, eighty).exercise, "Seated row (on the floor)");
  assert.equal(s.reps, 10);
  assert.equal(view(s, eighty).targetReps, null);
});

test("restore rejects bad data and formatClock pads seconds", () => {
  assert.equal(restore("{"), null);
  assert.equal(restore(JSON.stringify({ v: 1, routineId: "nope" })), null);
  const s = start(fullBody, 5);
  assert.deepEqual(restore(JSON.stringify(s)), s);
  assert.equal(formatClock(65), "1:05");
});
