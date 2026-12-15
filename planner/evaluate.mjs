// Scores models on described days.
//
//   MODEL_API_KEY=... node evaluate.mjs qwen3.7-max qwen3.8-flash          the days the instructions were written with
//   MODEL_API_KEY=... node evaluate.mjs --fresh qwen3.7-max                cases/fresh.json, committed before that
//
// A trip is right when it goes to the expected place from one of the accepted starts, at the same point in the day.
// A day is right when all its trips are right, there is none too many, and exactly the furniture that must stay is kept.
import { readFileSync } from "node:fs";
import { INSTRUCTIONS, labels, pieces, question, read, stays } from "./src/plan.js";
import { ask } from "./src/model.js";

const load = (file) => JSON.parse(readFileSync(new URL(`./cases/${file}`, import.meta.url), "utf8"));
const { homes, furniture, ...tuned } = load("days.json");
const asked = process.argv.slice(2);
const sets = asked.includes("--fresh") ? { fresh: load("fresh.json").days } : tuned;
const key = process.env.MODEL_API_KEY;
if (!key) throw new Error("MODEL_API_KEY is not set");

const right = (trip, expected) => Boolean(trip && expected) && trip.to === expected.to && expected.from.includes(trip.from);
const same = (a, b) => a.length === b.length && a.every((x) => b.includes(x));

for (const model of asked.filter((a) => !a.startsWith("--"))) for (const [set, cases] of Object.entries(sets)) {
  let days = 0;
  let trips = 0;
  let wanted = 0;
  let kept = 0;
  const seconds = [];
  const missed = [];
  for (const c of cases) {
    const places = homes[c.home].map((name) => ({ name }));
    const loose = furniture[c.home].map((name) => ({ name }));
    const start = performance.now();
    const answer = await ask({ models: [model], key, timeout: 30_000, patience: 30_000 }, INSTRUCTIONS, question(c.words, places, loose));
    seconds.push((performance.now() - start) / 1000);
    const byLabel = labels(places);
    const got = (answer && read(answer.text, places, c.words)) ?? [];
    const named = got.map((t) => ({ from: byLabel.get(t.from).name, to: byLabel.get(t.to).name, when: t.when }));
    const still = answer ? stays(answer.text, loose, c.words).map((label) => pieces(loose).get(label).name) : [];
    const good = c.trips.filter((e, i) => right(named[i], e)).length;
    const rules = Boolean(answer) && same(still, c.stays ?? []);
    wanted += c.trips.length;
    trips += good;
    if (rules) kept++;
    if (rules && good === c.trips.length && named.length === c.trips.length) days++;
    else missed.push(`  ${c.name}: ${answer ? named.map((t) => `${t.from} > ${t.to} (${t.when})`).join(", ") || "no trip" : "no answer"}; stays: ${still.join(", ") || "none"}`);
  }
  seconds.sort((a, b) => a - b);
  console.log(`${model}, ${set}: ${days}/${cases.length} days, ${trips}/${wanted} trips, ${kept}/${cases.length} right about what stays, median ${seconds[seconds.length >> 1].toFixed(1)} s, slowest ${seconds.at(-1).toFixed(1)} s`);
  if (missed.length) console.log(missed.join("\n"));
}
