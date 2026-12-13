import assert from "node:assert/strict";
import { it } from "node:test";
import { ask } from "../src/model.js";

const says = (content) => Response.json({ choices: [{ message: { content } }] });
/** A model service that answers by model name, and remembers who was asked. */
const service = (answers) => {
  const asked = [];
  const fetcher = async (url, request) => {
    const { model } = JSON.parse(request.body);
    asked.push(model);
    const answer = answers[model];
    if (answer instanceof Error) throw answer;
    return answer;
  };
  return { asked, fetcher };
};

it("takes the first model's answer and asks no one else", async () => {
  const { asked, fetcher } = service({ a: says("{}"), b: says("{}") });
  assert.deepEqual(await ask({ models: ["a", "b"], key: "k", fetcher }, "i", "q"), { model: "a", text: "{}" });
  assert.deepEqual(asked, ["a"]);
});

it("turns to the next model when a free quota is spent, a model is down or its answer is empty", async () => {
  const { asked, fetcher } = service({ spent: new Response("{}", { status: 403 }), down: new Error("no route"), empty: says("  "), last: says("[]") });
  assert.deepEqual(await ask({ models: ["spent", "down", "empty", "last"], key: "k", fetcher }, "i", "q"), { model: "last", text: "[]" });
  assert.deepEqual(asked, ["spent", "down", "empty", "last"]);
});

it("answers null when no model can", async () => {
  const { fetcher } = service({ a: new Response("", { status: 500 }) });
  assert.equal(await ask({ models: ["a"], key: "k", fetcher }, "i", "q"), null);
});

it("gives up once its patience is over", async () => {
  const { asked, fetcher } = service({ a: says("{}") });
  assert.equal(await ask({ models: ["a"], key: "k", fetcher, patience: 0 }, "i", "q"), null);
  assert.deepEqual(asked, []);
});

it("sends the instructions and the question apart, and the key only in the header", async () => {
  let sent;
  await ask({ models: ["a"], key: "secret", url: "https://model.example/v1", fetcher: async (url, r) => ((sent = { url, ...r }), says("{}")) }, "the rules", "the day");
  const body = JSON.parse(sent.body);
  assert.equal(sent.url, "https://model.example/v1");
  assert.equal(sent.headers.Authorization, "Bearer secret");
  assert.ok(!sent.body.includes("secret"));
  assert.deepEqual(body.messages, [{ role: "system", content: "the rules" }, { role: "user", content: "the day" }]);
  assert.equal(body.enable_thinking, false);
});
