# The day planner

"Up at night for the toilet, breakfast at the table, a nap on the sofa. The cabinet belongs to the landlord and has to
stay." A language model is the right reader for a sentence like that, and the wrong judge of a 65 cm gap. So it only
chooses among names, and the engine on the headset does all the measuring.

## What leaves the headset, and what comes back

The app sends the words, the names of the places the scan found, and the names of the loose furniture. No shape, size or
position is sent.

```json
{"words": "Up at night for the toilet. The cabinet has to stay.",
 "places": [{"name": "Bed"}, {"name": "Toilet"}],
 "furniture": [{"name": "cabinet"}, {"name": "sofa"}]}
```

The model sees them as `p1: Bed`, `f1: cabinet` and answers with labels. Each trip and each rule has to quote the words it
comes from, and [`plan.js`](../planner/src/plan.js) drops whatever does not hold:

- a label that is not on the list, or a trip from a place to itself;
- a trip or a rule whose quote is not in the description;
- anything past five trips.

The headset then checks the answer once more ([`DayPlan.kt`](../core/src/main/kotlin/io/github/marcdvci/dryrun/day/DayPlan.kt)),
whatever the service sent.

## Scores

[`cases/fresh.json`](../planner/cases/fresh.json) holds thirty described days in five languages, with the trips and the rules a
careful reader would take from them. It was written and committed before the planner learned about furniture that
stays, and each model read it once, after the instructions were settled. A day counts only when every trip and every rule
in it is right.

| Model | Whole days | Trips | What stays | Median answer |
|---|---:|---:|---:|---:|
| qwen3.7-max | 27 of 30 | 43 of 45 | 29 of 30 | 1.8 s |
| qwen3.8-flash | 26 of 30 | 41 of 45 | 29 of 30 | 1.2 s |
| qwen3.7-plus | 23 of 30 | 38 of 45 | 29 of 30 | 2.3 s |
| deepseek-v4.1-flash | 26 of 30 | 41 of 45 | 29 of 30 | 0.9 s |
| qwen4-max | 20 of 30 | 40 of 45 | 23 of 30 | 1.6 s |

```
cd planner && MODEL_API_KEY=... node evaluate.mjs --fresh qwen3.7-max
```

The instructions were written against [`cases/days.json`](../planner/cases/days.json), where qwen3.7-max gets 43 of 44 days.

## The service

[`planner/`](../planner) is plain JavaScript with no dependencies, on Cloudflare Pages. It asks the models in the order of
the table, on Alibaba Cloud Model Studio. When one has no quota left or takes over six seconds, the next one answers.
It keeps the model key, so the app holds none. It stores no words, and it answers at most 20 questions per address in ten
minutes and 400 a day.

## Without a network

[`DayReader.kt`](../core/src/main/kotlin/io/github/marcdvci/dryrun/day/DayReader.kt) reads the words on the headset: it finds
places by name or by what people do there, and furniture that "stays" or "can't be moved". It reads English, and the card
then says "matched by name on the headset".
