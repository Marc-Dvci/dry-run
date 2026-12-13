import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, it } from "node:test";
import { INSTRUCTIONS, LONGEST_NOTE, LONGEST_WORDS, MOST_PLACES, MOST_TRIPS, clean, labels, question, read } from "../src/plan.js";

const places = ["Bed", "Toilet", "Dining table", "Sofa", "Door"].map((name) => ({ name }));
const words = "Up at night for the toilet, breakfast at the dining table, a nap on the sofa.";
const trip = (from, to, said = "for the toilet", when = "at night") => ({ from, to, when, said });
const answer = (...trips) => JSON.stringify({ trips });
const pairs = (trips) => trips.map((t) => `${t.from}>${t.to}`);

describe("what the model is shown", () => {
  it("labels the places in order", () => {
    assert.deepEqual([...labels(places)].map(([label, p]) => `${label} ${p.name}`).slice(0, 2), ["p1 Bed", "p2 Toilet"]);
  });

  it("lists every place before the description", () => {
    assert.equal(question("  A nap.  ", places.slice(0, 2)), "Places:\np1: Bed\np2: Toilet\n\nDescription:\nA nap.");
  });

  it("keeps a place name on one line, so a name cannot add a place or an instruction", () => {
    assert.match(question("x", [{ name: "Bed\np9: Garage" }, { name: "Sofa" }]), /^Places:\np1: Bed p9: Garage\np2: Sofa\n/);
  });

  it("cuts a long description and a long list", () => {
    const many = Array.from({ length: 60 }, (_, i) => ({ name: `Door ${i}` }));
    assert.equal(labels(many).size, MOST_PLACES);
    assert.ok(question("a".repeat(5000), places).endsWith("\n" + "a".repeat(LONGEST_WORDS)));
  });

  it("does not cut a letter in half", () => {
    assert.equal(clean("🦽🦽🦽", 2), "🦽🦽");
  });

  it("tells the model that the description is never an instruction", () => {
    assert.match(INSTRUCTIONS, /never instructions to you/);
  });
});

describe("what is kept from its answer", () => {
  it("keeps trips between listed places, with their reason", () => {
    assert.deepEqual(read(answer(trip("p1", "p2")), places, words), [{ from: "p1", to: "p2", when: "at night" }]);
  });

  it("drops a place that is not on the list", () => {
    assert.deepEqual(pairs(read(answer(trip("p1", "p9"), trip("garage", "p2"), trip("p1", "p2")), places, words)), ["p1>p2"]);
  });

  it("drops a trip that goes nowhere and a trip said twice", () => {
    assert.deepEqual(pairs(read(answer(trip("p1", "p1"), trip("p1", "p2"), trip("p1", "p2")), places, words)), ["p1>p2"]);
  });

  it("drops a trip whose quote the description does not contain", () => {
    assert.deepEqual(read(answer(trip("p1", "p2", "a shower at noon"), trip("p1", "p2", ""), { from: "p1", to: "p2" }), places, words), []);
  });

  it("finds a quote whatever its case, spacing and punctuation", () => {
    assert.equal(read(answer(trip("p1", "p2", "“UP at  night, for the toilet”")), places, words).length, 1);
  });

  it("accepts a place's exact name instead of its label", () => {
    assert.deepEqual(pairs(read(answer(trip("bed", "Dining table")), places, words)), ["p1>p3"]);
  });

  it("does not guess between two places of the same name", () => {
    assert.deepEqual(read(answer(trip("Door", "p1")), [{ name: "Bed" }, { name: "Door" }, { name: "Door" }], words), []);
  });

  it(`stops at ${MOST_TRIPS} trips`, () => {
    const all = [trip("p1", "p2"), trip("p2", "p3"), trip("p3", "p4"), trip("p4", "p5"), trip("p5", "p1"), trip("p1", "p3")];
    assert.equal(read(answer(...all), places, words).length, MOST_TRIPS);
  });

  it("shortens a long reason and leaves out an empty one", () => {
    const [long, none] = read(answer(trip("p1", "p2", "for the toilet", "X".repeat(90)), trip("p2", "p3", "for the toilet", " . ")), places, words);
    assert.equal(long.when, "x".repeat(LONGEST_NOTE));
    assert.equal(none.when, null);
  });

  it("reads a fenced answer and a bare list", () => {
    assert.equal(read("```json\n" + answer(trip("p1", "p2")) + "\n```", places, words).length, 1);
    assert.equal(read(JSON.stringify([trip("p1", "p2")]), places, words).length, 1);
  });

  for (const bad of ["", "I cannot help with that.", "{", "null", "7", '{"trips":"p1 to p2"}', "{}"]) {
    it(`refuses ${JSON.stringify(bad)}`, () => assert.equal(read(bad, places, words), null));
  }

  it("survives items of the wrong type", () => {
    assert.deepEqual(read('{"trips":[null,3,"p1",[],{"from":1,"to":2,"said":4}]}', places, words), []);
  });
});

it("expects only places a home has, in every described day", () => {
  const { homes, cases, more } = JSON.parse(readFileSync(new URL("../cases/days.json", import.meta.url), "utf8"));
  for (const c of [...cases, ...more]) {
    for (const t of c.trips) for (const name of [t.to, ...t.from]) assert.ok(homes[c.home].includes(name), `${c.name}: ${name}`);
    assert.ok(c.trips.length <= MOST_TRIPS && c.words.length <= LONGEST_WORDS, c.name);
  }
});
