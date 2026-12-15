# How an AI agent built this with the PICO CLI

Dry Run was written with Claude Code (Claude Opus 5.5), which had the PICO CLI as its eyes and hands. I chose the
idea, set the rules, judged the look and decided what to keep. The emulator was the test device from the first hour.

## The loop

1. **Read.** The agent looked up each SDK call in the reference that the PICO CLI installs next to the emulator.
2. **Build.** It wrote the Kotlin and ran Gradle.
3. **Use the app.** `pico-cli interact query` lists every control by the name a screen reader would say, and
   `interact perform` presses it. `emulator input drag` pinches and pulls, which is how a piece of furniture is slid.
4. **Look.** `capture screenshot --spatial` and `capture record` show the room with the app in it. The agent looked at
   the picture, said what was wrong with it, and went back to step 2.
5. **Keep it.** What was found by hand became a test: 211 for the engine, 54 for the planner, and
   [`tools/emulator/walk.mjs`](../tools/emulator/walk.mjs), which walks through the installed app in 16 steps.

## What the loop found

| Seen in the emulator | Cause | Now |
|---|---|---|
| Floors and curtains blinked out during the ride | The SDK's `BoundingBox` takes a centre and a half size, and the code passed two corners | [`MeshSketch.bounds`](../app/src/main/java/io/github/marcdvci/dryrun/scene/Geometry3D.kt) |
| The full-size chair showed through the real sofa | The emulator draws the smaller draw order first | [`Behind.kt`](../app/src/main/java/io/github/marcdvci/dryrun/scene/Behind.kt) hides it whichever way the order runs |
| A crash the first time five trips were driven at once | Each search held its own copy of the grid, over the 192 MB an app gets | The trips share one sorted grid, three run at a time, and [a test](../core/src/test/kotlin/io/github/marcdvci/dryrun/core/SideBySideTest.kt) compares them with trips driven alone |
| Pushing a wheel did nothing | A pinch from afar moves up and down, a hand on the rim moves ahead | `RehearsalScene.ahead` reads the kind of pinch |
| The chair turned round and reversed into the bedroom | Reversing cost too little, and the door left no room to enter ahead | Reversing costs three times as much |
| Typed words were black on dark ink | The text field's own colours win over the text style | `TextFieldDefaults.textFieldColors` |
| In PICO's living room every trip passed, so there was nothing to fix | The room is large, and a chair is not all that comes home | The app asks about a hospital bed when the scan finds none |

## Where models work in the app itself

Frontier models read the person's own words: see [the day planner](planner.md). They pick among the names the scan found. All
measuring, judging and advice is code, described in [how Dry Run decides](engine.md).
