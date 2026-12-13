// Scores models on the described days in cases/days.json.
//
//   MODEL_API_KEY=... node evaluate.mjs qwen4-max qwen3.8-flash
//
// A trip is right when it goes to the expected place from one of the accepted starts, at the same point in the day.
// A day is right when all its trips are right and there is none too many.
import { readFileSync } from "node:fs";
import { INSTRUCTIONS, labels, question, read } from "./src/plan.js";
import { ask } from "./src/model.js";

const all = JSON.parse(readFileSync(new URL("./cases/days.json", import.meta.url), "utf8"));
const homes = all.homes;
// The instructions were corrected once, on the first list. The second was written before that and never tuned on.
const sets = { cases: all.cases, more: all.more };
const key = process.env.MODEL_API_KEY;
if (!key) throw new Error("MODEL_API_KEY is not set");

export const right = (trip, expected) => Boolean(trip && expected) && trip.to === expected.to && expected.from.includes(trip.from);

for (const model of process.argv.slice(2)) for (const [set, cases] of Object.entries(sets)) {
  let days = 0;
  let trips = 0;
  let wanted = 0;
  const seconds = [];
  const missed = [];
  for (const c of cases) {
    const places = homes[c.home].map((name) => ({ name }));
    const start = performance.now();
    const answer = await ask({ models: [model], key, timeout: 30_000, patience: 30_000 }, INSTRUCTIONS, question(c.words, places));
    seconds.push((performance.now() - start) / 1000);
    const byLabel = labels(places);
    const got = (answer && read(answer.text, places, c.words)) ?? [];
    const named = got.map((t) => ({ from: byLabel.get(t.from).name, to: byLabel.get(t.to).name, when: t.when }));
    const good = c.trips.filter((e, i) => right(named[i], e)).length;
    wanted += c.trips.length;
    trips += good;
    if (good === c.trips.length && named.length === c.trips.length) days++;
    else missed.push(`  ${c.name}: ${answer ? named.map((t) => `${t.from} > ${t.to} (${t.when})`).join(", ") || "none" : "no answer"}`);
  }
  seconds.sort((a, b) => a - b);
  console.log(`${model}, ${set}: ${days}/${cases.length} days, ${trips}/${wanted} trips, median ${seconds[seconds.length >> 1].toFixed(1)} s, slowest ${seconds.at(-1).toFixed(1)} s`);
  console.log(missed.join("\n"));
}
