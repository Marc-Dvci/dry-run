# Dry Run

[![CI](https://github.com/Marc-Dvci/dry-run/actions/workflows/ci.yml/badge.svg)](https://github.com/Marc-Dvci/dry-run/actions/workflows/ci.yml)
![Tests](https://img.shields.io/badge/tests-265-2fc6a4)
![PICO Spatial SDK](https://img.shields.io/badge/PICO%20Spatial%20SDK-6.3.4-12323d)
[![Licence](https://img.shields.io/badge/licence-Apache%202.0-5aa9ff)](LICENSE)

[![Dry Run, the film: the app in the PICO emulator, 2 min 34 s. A full-size hospital bed and wheelchair stand in a scanned living room, with a model of the room in front of the viewer](docs/film.png)](https://youtu.be/WbODIqtj-ZY)

**Dry Run measures the room around you and drives a full-size wheelchair through it before the real one arrives, so a family
sees every place it gets stuck and what to move.**

I wanted the bad news before the delivery van, not after it.

[Watch the film (2:34)](https://youtu.be/WbODIqtj-ZY) · [Run it](#run-it) · [See it work](#see-it-work) · [How it works](#how-it-works) · [How PICO is used](#how-pico-is-used) · [Evidence](#evidence) · [Built with an agent](docs/agent.md)

| | |
|---|---|
| Film | [Dry Run in the PICO emulator, 2 min 34 s](https://youtu.be/WbODIqtj-ZY) |
| Install | [`dry-run-1.0.0.apk`](https://github.com/Marc-Dvci/dry-run/releases/tag/v1.0.0), for PICO OS 6 and the PICO emulator |
| Contest | PICO Space Program, Native Spatial SDK track (Kotlin). Also Best Use of Frontier Models and Best Use of Agentic Workflow |
| Built with | Kotlin, PICO Spatial SDK 6.3, Claude Code with the PICO CLI, Qwen and DeepSeek models in the planner |
| In PICO's living room | 69 scanned shapes become a floor plan in 0.5 s, and five trips are driven in 2.1 s (release build, emulator) |

## Run it

```
pico-cli emulator start
pico-cli emulator config set background livingroom_day
adb install -r dry-run-1.0.0.apk
```

1. **This room.** The headset measures the room around you. Pick a chair.
2. **A hospital bed.** The scan found no bed here, so the app asks if one has to go in. It appears at full size.
3. **Slide the bed** on the model in front of you. The one in the room follows, and every trip is driven again when you let go.
4. **Tap a trip, then "Sit in the chair".** Ride it from the seat, or push the pad and drive yourself.

Then **Finish** and choose **A sample flat**, where four of five trips get stuck. Tap "Door to Bed", then "Find a fix".

## See it work

**Slide the bed on the model.** The full-size bed follows, every trip is driven again, and three of five get stuck.

![In PICO's living room, the small bed is pulled across the model toward the coffee table, the full-size bed moves across the floor with it, and the card turns to Stuck on 3 of 5 trips](docs/slide-the-bed.gif)

**Ride the trip from the seat.** The chair stops where it is stuck: 45 cm between the bed and the coffee table, for a chair that needs 76 cm.

![The living room seen from the seat of the wheelchair, rolling past the sofa until it stops between the hospital bed and the coffee table, where a sign gives the gap](docs/ride.gif)

**Find the smallest change.** The fix is tried at once, and the trip is driven again.

![The card proposes to slide the hospital bed 35 cm away from the coffee table; after Try it, the trip is driven again and passes all the way](docs/fix.gif)

## The problem

A wheelchair often comes home on the same day as the person in it. That is when a family learns that it doesn't turn between
the sofa and the table, or that the bathroom door is too narrow. In the United States
[less than one percent of homes](https://www.huduser.gov/portal/sites/default/files/pdf/accessibility-america-housingStock.pdf)
can be used by someone in a wheelchair as they are.

Occupational therapists check this with a tape measure, when there is time for a visit. A tape measures a door. It does
not say whether a chair that comes round the corner lines up with it.

## How it works

You choose the chair, at the size of the one you are getting. Dry Run works out the trips of an ordinary day from what it
sees in the room, such as door to bed and bed to toilet, and drives each one. You can also
[describe a day in your own words](docs/planner.md): "Up at night for the toilet. The cabinet belongs to the landlord and has
to stay."

Where the chair gets stuck, a red cross lies on the floor of the model and of the room, with the number that matters: "65 cm
here. This chair needs 76 cm." One button finds the smallest change that lets the trip pass without spoiling another. What
you accept goes on a moving list for the day before the chair arrives.

![On the headset: scene understanding, a floor plan in two layers, a gap map, a drive, a verdict and the smallest change. In the cloud: a model picks trips among labels, and a check keeps only those that quote the person's words](docs/architecture.png)

Models choose among names, and code measures. No distance, verdict or fix comes from a model. The full method is in
[how Dry Run decides](docs/engine.md).

## How PICO is used

| PICO feature | What it does here | Code |
|---|---|---|
| Spatial mesh and planes, with labels | Become a floor plan with furniture that has names | [`RoomScanner.kt`](app/src/main/java/io/github/marcdvci/dryrun/sense/RoomScanner.kt) |
| Passthrough Stage | Chair, bed and tape stand on the real floor at full size | [`RehearsalScene.kt`](app/src/main/java/io/github/marcdvci/dryrun/scene/RehearsalScene.kt) |
| Draw order and depth | The real sofa hides the chair that goes behind it | [`Behind.kt`](app/src/main/java/io/github/marcdvci/dryrun/scene/Behind.kt) |
| Look and pinch, direct touch | Push the chair, slide furniture and the bed at either size, push each wheel with its own hand | [`RehearsalStage.kt`](app/src/main/java/io/github/marcdvci/dryrun/scene/RehearsalStage.kt) |
| Camera anchor | Puts your eyes at 1.19 m, the height of someone seated | [`Seat.kt`](app/src/main/java/io/github/marcdvci/dryrun/scene/Seat.kt) |
| Attachment panels | One question at a time above the model, a tray in the chair, signs at each tight spot that turn to you | [`Deck.kt`](app/src/main/java/io/github/marcdvci/dryrun/ui/Deck.kt) |
| Spatial audio | Tyres and knocks come from the chair itself | [`ChairSounds.kt`](app/src/main/java/io/github/marcdvci/dryrun/scene/ChairSounds.kt) |
| PICO CLI | Runs, presses, pinches, films and tests the app on the emulator | [`walk.mjs`](tools/emulator/walk.mjs), [how](docs/agent.md) |

## For judges

| Criterion | Where to look |
|---|---|
| Innovation and creativity | One chair at two sizes: what you push on the model happens in the room. A bed the scan did not find, placed where the day still works |
| Spatial experience design | One question at a time, above a model at waist height. The ride puts you in the seat. [`Deck.kt`](app/src/main/java/io/github/marcdvci/dryrun/ui/Deck.kt), [`Seat.kt`](app/src/main/java/io/github/marcdvci/dryrun/scene/Seat.kt) |
| Technical implementation | [How Dry Run decides](docs/engine.md), and 265 tests in [CI](https://github.com/Marc-Dvci/dry-run/actions) |
| Polish and presentation | Models, sounds, textures and icon are made by scripts in [`tools/`](tools). [The film](https://youtu.be/WbODIqtj-ZY) shows the app in the emulator |
| Frontier models | [The day planner](docs/planner.md): what is sent, what is checked, and scores on thirty days |
| Agentic workflow | [How an AI agent built this with the PICO CLI](docs/agent.md), and [`walk.mjs`](tools/emulator/walk.mjs) |

## What it keeps to itself

The app reads shapes and labels and never sees a camera image. Nothing is sent unless you describe a day, and then only your
words and the names of places and furniture. The planner stores neither. Without a network, the headset reads the words
itself.

Dry Run shows where a chair fits. A therapist still decides which chair a person should have.

## Evidence

| What I claim | Code | Test |
|---|---|---|
| A standard chair behaves as the 1991 ADA drawings say, in doors, corridors, corners and turns | [`DryRun.kt`](core/src/main/kotlin/io/github/marcdvci/dryrun/core/DryRun.kt) | [`PublishedSpacesTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/core/PublishedSpacesTest.kt) |
| Openings are right to the centimetre, from 50 to 110 cm | [`DryRun.kt`](core/src/main/kotlin/io/github/marcdvci/dryrun/core/DryRun.kt) | [`DryRunTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/core/DryRunTest.kt) |
| A drive uses only the moves of a wheelchair and never passes through anything | [`DrivePlanner.kt`](core/src/main/kotlin/io/github/marcdvci/dryrun/core/DrivePlanner.kt) | [`DryRunTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/core/DryRunTest.kt) |
| A fix opens the trip, makes no other worse, and leaves alone what must stay | [`Advisor.kt`](core/src/main/kotlin/io/github/marcdvci/dryrun/core/Advisor.kt) | [`AdvisorTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/core/AdvisorTest.kt), [`RehearsalTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/state/RehearsalTest.kt) |
| The bed stands against a wall, clear of the doors, with room for the chair beside it | [`CareBed.kt`](core/src/main/kotlin/io/github/marcdvci/dryrun/core/CareBed.kt) | [`CareBedTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/core/CareBedTest.kt) |
| From the seat the view never turns faster than 28 degrees a second on a trip | [`Playback.kt`](core/src/main/kotlin/io/github/marcdvci/dryrun/state/Playback.kt) | [`PlaybackTest`](core/src/test/kotlin/io/github/marcdvci/dryrun/state/PlaybackTest.kt) |
| The planner keeps no place, piece or trip that the words don't ask for | [`plan.js`](planner/src/plan.js) | [`plan.test.js`](planner/test/plan.test.js) |
| It reads 27 of 30 new days exactly right | [`fresh.json`](planner/cases/fresh.json) | [`evaluate.mjs`](planner/evaluate.mjs) |

| Suite | Tests | Covers | Run it |
|---|---:|---|---|
| Engine and state | 211 | 98.2 % of lines, 81.0 % of branches | `./gradlew :core:test` |
| Planner | 54 | 100 % of lines, 97.5 % of branches | `cd planner && npm test` |
| The installed app, on the emulator | 16 steps | Every page of the card, the ride and the bed | `node tools/emulator/walk.mjs --apk dry-run-1.0.0.apk` |

Everything measured in PICO's living room and bedroom comes from the emulator's own scene understanding, live. The sample
flat is drawn in code, so its 60 cm door is 60 cm, and it goes through the same scan reader.

## Build it

JDK 17 and the Android SDK (API 35). The PICO Spatial SDK comes from Maven, so nothing else has to be installed.

```
git clone https://github.com/Marc-Dvci/dry-run && cd dry-run
./gradlew :core:test              # the engine, on any computer
./gradlew :app:assembleRelease    # app/build/outputs/apk/release/app-release.apk
```

The app asks the planner at the address in `gradle.properties`. To run your own, set `MODEL_API_KEY` and deploy
[`planner/`](planner) to Cloudflare Pages. Left empty, the headset reads the words itself.

| Folder | Holds |
|---|---|
| `core/` | The engine and the state of the rehearsal, plain Kotlin |
| `app/` | The PICO app: scanning, Stage, models, cards |
| `planner/` | The service that reads a described day, and the days it is scored on |
| `tools/` | Scripts that make the 3D models, sounds, textures and icon, and the walk on the emulator |
| `docs/` | How it decides, how the planner is checked, how it was built |

## Licence

[Apache 2.0](LICENSE). The chairs, the bed, the sounds and the icon are my own and come under the same licence. The floor
planks, the oak and the woven fabric start from [Poly Haven](https://polyhaven.com) photographs (`laminate_floor_02`,
`oak_veneer_01`, `rough_linen`, CC0); [`make_textures.py`](tools/textures/make_textures.py) downloads and tints them.
