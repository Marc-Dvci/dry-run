// The day planner behind the headset. It holds the model key, so the app never does.
//
// It takes the person's words and the names of the places and furniture their scan found, asks a model to choose trips
// among them and the furniture that must stay, and answers only with what the checks in plan.js keep. Nothing is stored except the number of questions today.
import { INSTRUCTIONS, question, read, stays } from "./plan.js";
import { ask } from "./model.js";

/** Asked in this order. Each has its own free quota, so when one is spent the next answers. Scores: evaluate.mjs. */
export const MODELS = ["qwen3.7-max", "qwen3.8-flash", "qwen3.7-plus", "deepseek-v4.1-flash", "qwen4-max"];

/** Words, forty places and forty pieces of furniture fit well inside this. */
export const MOST_BYTES = 8_000;

export const PER_ADDRESS = 20;
export const WINDOW_MS = 10 * 60_000;
export const PER_DAY = 400;

const reply = (status, body) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" } });

const refuse = (status, error) => reply(status, { error });

/** At most `most` questions from one address in `windowMs`. Kept in memory, where the service runs. */
export class Limiter {
  #recent = new Map();

  constructor({ most = PER_ADDRESS, windowMs = WINDOW_MS } = {}) {
    this.most = most;
    this.windowMs = windowMs;
  }

  allows(address, now) {
    for (const [who, times] of this.#recent) if (times.at(-1) <= now - this.windowMs) this.#recent.delete(who);
    const times = (this.#recent.get(address) ?? []).filter((t) => t > now - this.windowMs);
    if (times.length >= this.most) return false;
    this.#recent.set(address, [...times, now]);
    return true;
  }
}

/** Counts the questions of the day in a key-value store, and says whether there is room for one more. */
export async function roomToday(store, now, most = PER_DAY) {
  if (!store) return true;
  const key = `questions-${new Date(now).toISOString().slice(0, 10)}`;
  const asked = Number(await store.get(key)) || 0;
  if (asked >= most) return false;
  await store.put(key, String(asked + 1), { expirationTtl: 3 * 24 * 3600 });
  return true;
}

/** Answers `POST /day` with `{"words": "...", "places": [{"name": "..."}], "furniture": [{"name": "..."}]}`. */
export async function day(request, env, { limiter, fetcher = fetch, now = Date.now() }) {
  if (request.method !== "POST") return refuse(405, "Use POST.");
  if (env.PLANNER_OFF === "1") return refuse(503, "The planner is switched off.");
  if (!env.MODEL_API_KEY) return refuse(503, "The planner has no key.");
  const text = await request.text();
  if (text.length > MOST_BYTES) return refuse(413, "The request is too long.");
  let body;
  try {
    body = JSON.parse(text);
  } catch {
    return refuse(400, "The request is not JSON.");
  }
  const words = typeof body?.words === "string" ? body.words.trim() : "";
  if (!words) return refuse(400, "There are no words.");
  const named = (list) => (Array.isArray(list) ? list.filter((thing) => typeof thing?.name === "string" && thing.name.trim()) : []);
  const places = named(body.places);
  const furniture = named(body.furniture);
  if (places.length < 2) return refuse(400, "A trip needs two places.");
  if (!limiter.allows(request.headers.get("CF-Connecting-IP") ?? "local", now)) return refuse(429, "Too many questions. Try again in a few minutes.");
  if (!(await roomToday(env.COUNTS, now))) return refuse(429, "The planner has answered enough for today.");
  const models = env.MODELS ? env.MODELS.split(",").map((m) => m.trim()) : MODELS;
  const answer = await ask({ models, key: env.MODEL_API_KEY, url: env.MODEL_URL, fetcher }, INSTRUCTIONS, question(words, places, furniture));
  if (!answer) return refuse(502, "No model answered.");
  return reply(200, { trips: read(answer.text, places, words) ?? [], stays: stays(answer.text, furniture, words), model: answer.model });
}
