// Walks through the installed app on the PICO emulator, the way a person does, and checks what it says on the way.
//
//   node tools/emulator/walk.mjs                     the sample flat, then the room around the person
//   node tools/emulator/walk.mjs --apk dry-run.apk   installs the app first
//   node tools/emulator/walk.mjs --only flat         one of the two
//   node tools/emulator/walk.mjs --shots out         saves a picture after every step
//
// It needs the PICO CLI (npm i -g @picoxr/pico-cli, or PICO_CLI set to its index.js), adb, and a running emulator. The
// room has to be one without a bed: pico-cli emulator config set background livingroom_day
//
// Controls are found by the name a screen reader would say, so the walk also proves that each of them has one.
import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";

const APP = "io.github.marcdvci.dryrun";
const CLICK = "16";
const option = (name) => (process.argv.includes(name) ? process.argv[process.argv.indexOf(name) + 1] : null);
const only = option("--only");
const shots = option("--shots");
const sleep = (seconds) => new Promise((done) => setTimeout(done, seconds * 1000));

function pico(...args) {
  const [command, first] = process.env.PICO_CLI ? [process.execPath, [process.env.PICO_CLI]] : ["pico-cli", []];
  // On Windows a global npm command is a script, which only a shell can start.
  const shell = !process.env.PICO_CLI && process.platform === "win32";
  return execFileSync(command, [...first, ...args], { encoding: "utf8", shell, stdio: ["ignore", "pipe", "ignore"], maxBuffer: 1 << 26 });
}

const adb = (...args) => execFileSync(process.env.ADB ?? "adb", args, { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] });

/** Every named thing on show: its name, its id, and whether it can be pressed. */
function onShow() {
  const found = [];
  const visit = (x) => {
    if (Array.isArray(x)) return x.forEach(visit);
    if (!x || typeof x !== "object") return;
    const id = Object.values(x).find((v) => typeof v === "string" && /^n_[\w-]{10,}$/.test(v));
    if (id && typeof x.name === "string") found.push({ id, name: x.name, press: JSON.stringify(x.actions ?? "").includes('"click"') && x.role !== "EditText" });
    Object.values(x).forEach(visit);
  };
  try {
    visit(JSON.parse(pico("interact", "query", "--package", APP, "--compact", "--format", "json")));
  } catch {
    // Between two pages there may be nothing to read yet.
  }
  return found;
}

const same = (name, wanted) => (wanted instanceof RegExp ? wanted.test(name) : name.toLowerCase().includes(wanted.toLowerCase()));

/** Waits until everything in [wanted] is on show. */
async function see(...wanted) {
  const until = Date.now() + 60_000;
  let names = [];
  while (Date.now() < until) {
    names = onShow().map((n) => n.name);
    if (wanted.every((w) => names.some((n) => same(n, w)))) return;
    await sleep(0.4);
  }
  throw new Error(`never saw ${wanted.filter((w) => !names.some((n) => same(n, w))).join(" or ")}; on show: ${names.join(" | ")}`);
}

/** Presses the control whose name starts with [name]. */
async function press(name) {
  const until = Date.now() + 20_000;
  while (Date.now() < until) {
    const control = onShow().find((n) => n.press && n.name.toLowerCase().startsWith(name.toLowerCase()));
    if (control) {
      pico("interact", "perform", "--package", APP, "--node", control.id, "--action-id", CLICK, "--compact", "--format", "json");
      return sleep(0.5);
    }
    await sleep(0.4);
  }
  throw new Error(`no control called ${name}`);
}

/** Holds a pinch on a point of the view, given from 0 to 1, and pulls it to another. */
function pull(x0, y0, x1, y1, hold) {
  const path = join(mkdtempSync(join(tmpdir(), "walk-")), "pull.json");
  writeFileSync(path, JSON.stringify([0, 0.25, 0.5, 0.75, 1].map((t) => ({ x: x0 + (x1 - x0) * t, y: y0 + (y1 - y0) * t, atMs: t * 300 }))));
  pico("emulator", "input", "drag", path, "--source", "eye_hand", "--hold-after-ms", String(hold), "--format", "json");
}

let done = 0;
let failed = 0;
async function step(what, run) {
  if (failed) return;
  const start = performance.now();
  try {
    await run();
    if (shots) pico("capture", "screenshot", "--replace", "--spatial", "--size", "1920x1080", "-o", resolve(shots, `${String(done + 1).padStart(2, "0")}.png`));
    console.log(`ok ${++done} - ${what} (${((performance.now() - start) / 1000).toFixed(1)} s)`);
  } catch (e) {
    failed++;
    console.log(`not ok ${done + 1} - ${what}\n  ${e.message}`);
  }
}

async function open(way) {
  adb("shell", "am", "force-stop", APP);
  adb("shell", "pm", "grant", APP, "com.picovr.permission.SPATIAL_DATA");
  adb("shell", "am", "start", "-n", `${APP}/.MainActivity`);
  await see("This room", "A sample flat");
  await press(way);
}

async function flat() {
  await step("the sample flat asks which chair is coming home", async () => {
    await open("A sample flat");
    await see("Which chair is coming home", "Self-propelled chair", "Transit chair", "Powered chair");
  });
  await step("every trip of the day is driven, and four of five get stuck", async () => {
    await press("Self-propelled");
    await see("Stuck on 4 of 5 trips", "Dining table to Door, passes");
  });
  await step("a trip names the spot that stops it, in centimetres", async () => {
    await press("Door to Bed");
    await see("between the cabinet and the wall", "65 cm here. This chair needs 76 cm.", "The opening is 65 cm wide. The chair is 66 cm");
  });
  await step("from the seat, the chair halts at that spot", async () => {
    await press("Sit in the chair");
    await see("On the way", "Drive pad");
    await see("Between the cabinet and the wall", "Get out");
  });
  await step("the person takes over and backs away from it", async () => {
    pull(0.665, 0.797, 0.672, 0.85, 1500);
    await see("You are driving", "Free to roll");
    await press("Get out");
  });
  await step("a fix is found, tried, and the trip passes", async () => {
    await press("Find a fix");
    await see("Take the cabinet away", "Then Door to Bed passes");
    await press("Try it");
    await see("Done: take the cabinet away", "Passes all the way");
  });
  await step("no furniture is blamed for a door that is too narrow", async () => {
    await press("Next trip");
    await see("Bed to Toilet", "60 cm here");
    await press("Find a fix");
    await see("The transit chair gets through");
    await press("Back");
    await press("All trips");
  });
  await step("the moving list says what is left to do", async () => {
    await press("Moving list");
    await see("Before the chair arrives", "Take the cabinet away", "The others still need a fix");
    await press("Back to the trips");
  });
  await step("a day in the person's own words becomes trips and rules", async () => {
    await press("Describe your day");
    await press("Up at night for the toilet");
    await press("The sofa can't be moved");
    await press("Plan these trips");
    await see("Bed to Toilet, stuck", "the sofa stays");
  });
  await step("a chair of another size is measured in centimetres", async () => {
    await press("Change chair");
    await press("Another size");
    await see("66 cm", "107 cm");
    await press("Width, one centimetre less");
    await see("65 cm");
    await press("Use this size");
    await see("Bed to Toilet, stuck");
  });
}

async function room() {
  await step("the room around the person is scanned", async () => {
    await open("This room");
    await see("Your room is ready", "Which chair is coming home");
  });
  await step("a room without a bed is asked about one", async () => {
    await press("Self-propelled");
    await see("Does a bed have to go here too", "A hospital bed", "Only the chair");
  });
  await step("the bed finds a place, and every trip to it passes", async () => {
    await press("A hospital bed");
    await see("to Hospital bed, passes", "Every trip passes");
  });
  await step("the bed can be turned where it stands", async () => {
    await press("Bed");
    await see("Is this the place for the bed");
    await press("Turn it");
    await see(/trips? (passes|is tight)|stuck on|tight/i);
    await press("It stays here");
  });
  await step("the moving list says where the bed goes", async () => {
    await press("Moving list");
    await see("Stand the hospital bed by the");
    await press("Back to the trips");
  });
  await step("the app closes its Stage and is back at the first window", async () => {
    await press("Finish");
    await see("This room", "A sample flat");
  });
}

if (shots) mkdirSync(shots, { recursive: true });
if (option("--apk")) adb("install", "-r", option("--apk"));
if (only !== "room") await flat();
if (only !== "flat") await room();
console.log(failed ? `\nstopped at step ${done + 1}` : `\n${done} steps, all ok`);
process.exit(failed ? 1 : 0);
