import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { onRequest as health } from "../functions/health.js";
import { Limiter, MOST_BYTES, PER_ADDRESS, WINDOW_MS, day, roomToday } from "../src/service.js";

const NOON = Date.UTC(2027, 1, 3, 12);
const asked = { words: "He goes from the bed to the sofa.", places: [{ name: "Bed" }, { name: "Sofa" }] };
const good = '{"trips":[{"from":"p1","to":"p2","when":"after lunch","said":"from the bed to the sofa"}]}';

const post = (body, address = "203.0.113.7") =>
  new Request("https://planner.example/day", { method: "POST", headers: { "CF-Connecting-IP": address }, body: typeof body === "string" ? body : JSON.stringify(body) });

/** Calls the service with a model that always gives `content`, and counts how often the model was asked. */
const setup = (content = good, env = {}) => {
  const calls = { model: 0, limiter: new Limiter() };
  const fetcher = async () => (calls.model++, Response.json({ choices: [{ message: { content } }] }));
  const send = async (request, now = NOON) => {
    const response = await day(request, { MODEL_API_KEY: "k", ...env }, { limiter: calls.limiter, fetcher, now });
    return { status: response.status, body: await response.json() };
  };
  return { calls, send };
};

const store = (start = {}) => {
  const kept = new Map(Object.entries(start));
  return { kept, get: async (k) => kept.get(k) ?? null, put: async (k, v) => void kept.set(k, v) };
};

describe("a question", () => {
  it("is answered with checked trips and the model that chose them", async () => {
    const { status, body } = await setup().send(post(asked));
    assert.equal(status, 200);
    assert.deepEqual(body, { trips: [{ from: "p1", to: "p2", when: "after lunch" }], stays: [], model: "qwen3.7-max" });
  });

  it("is told which furniture must stay", async () => {
    const answer = '{"trips":[],"stays":[{"piece":"f1","said":"The sofa stays"}]}';
    const { body } = await setup(answer).send(post({ ...asked, words: "The sofa stays.", furniture: [{ name: "sofa" }, { name: " " }, 4] }));
    assert.deepEqual([body.trips, body.stays], [[], ["f1"]]);
  });

  it("gets no trips when the model answers with something else", async () => {
    assert.deepEqual((await setup("Sorry, no.").send(post(asked))).body.trips, []);
  });

  it("gets no trips when the model invents a place", async () => {
    assert.deepEqual((await setup(good.replace("p2", "p7")).send(post(asked))).body.trips, []);
  });
});

describe("a bad request", () => {
  const cases = {
    "not JSON": ["{", 400],
    "JSON of another shape": ["[1]", 400],
    "no words": [{ ...asked, words: "  " }, 400],
    "words that are not text": [{ ...asked, words: 4 }, 400],
    "no places": [{ words: "x" }, 400],
    "a single place": [{ ...asked, places: [{ name: "Bed" }, { name: " " }, 3] }, 400],
    "too much": ["x".repeat(MOST_BYTES + 1), 413],
  };
  for (const [name, [body, status]] of Object.entries(cases)) {
    it(`with ${name} is refused and never reaches the model`, async () => {
      const { calls, send } = setup();
      const answer = await send(post(body));
      assert.equal(answer.status, status);
      assert.ok(answer.body.error);
      assert.equal(calls.model, 0);
    });
  }

  it("that is not a POST is refused", async () => {
    assert.equal((await setup().send(new Request("https://planner.example/day"))).status, 405);
  });
});

describe("limits", () => {
  it("stops an address that asks too often, lets others through, and opens again later", async () => {
    const { calls, send } = setup();
    for (let i = 0; i < PER_ADDRESS; i++) assert.equal((await send(post(asked))).status, 200);
    assert.equal((await send(post(asked))).status, 429);
    assert.equal((await send(post(asked, "198.51.100.1"))).status, 200);
    assert.equal((await send(post(asked), NOON + WINDOW_MS + 1)).status, 200);
    assert.equal(calls.model, PER_ADDRESS + 2);
  });

  it("stops everyone once the day is full, until the next day", async () => {
    const counts = store({ "questions-2027-02-03": "400" });
    const { calls, send } = setup(good, { COUNTS: counts });
    assert.equal((await send(post(asked))).status, 429);
    assert.equal(calls.model, 0);
    assert.equal((await send(post(asked), NOON + 24 * 3600_000)).status, 200);
  });

  it("counts each question of the day", async () => {
    const counts = store();
    assert.ok(await roomToday(counts, NOON, 2));
    assert.ok(await roomToday(counts, NOON, 2));
    assert.ok(!(await roomToday(counts, NOON, 2)));
    assert.equal(counts.kept.get("questions-2027-02-03"), "2");
  });

  it("stops every call when switched off", async () => {
    const { calls, send } = setup(good, { PLANNER_OFF: "1" });
    assert.equal((await send(post(asked))).status, 503);
    assert.equal(calls.model, 0);
  });

  it("says so when no model answers", async () => {
    const response = await day(post(asked), { MODEL_API_KEY: "k" }, { limiter: new Limiter(), fetcher: async () => new Response("", { status: 403 }), now: NOON });
    assert.equal(response.status, 502);
  });

  it("refuses without a key", async () => {
    assert.equal((await setup(good, { MODEL_API_KEY: "" }).send(post(asked))).status, 503);
  });
});

describe("the health check", () => {
  it("says whether the planner can answer, and never shows the key", async () => {
    assert.deepEqual(await health({ env: { MODEL_API_KEY: "k" } }).json(), { up: true, planner: true });
    assert.deepEqual(await health({ env: { MODEL_API_KEY: "k", PLANNER_OFF: "1" } }).json(), { up: true, planner: false });
  });
});
