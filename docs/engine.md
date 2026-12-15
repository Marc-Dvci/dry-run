# How Dry Run decides whether a chair passes

Everything on this page runs on the headset, in plain Kotlin with no Android in it (`core/`). It can be read, tested and
run on any computer: `./gradlew :core:test`.

## From a scan to a room

PICO scene understanding reports the room twice: as a mesh of triangles, each with a label such as `SOFA`, `DOOR` or
`FLOOR`, and as flat planes with the same labels. [`RoomBuilder`](../core/src/main/kotlin/io/github/marcdvci/dryrun/core/Scan.kt)
turns that into a floor plan.

1. The floor is the height that holds the largest area labelled as floor. Its outline is traced on a 2 cm grid.
2. Everything else is cut into two layers, because what stops the wheels is not what stops the armrests: from the floor to
   the knees (68.5 cm, the knee space under a table), and from the knees to 1.30 m. A table becomes four thin legs
   below and a wide top above, so the knees of someone seated slide under it.
3. The grid only finds which triangles belong together. The outline itself goes back to the measured corners, so a bed is
   1.40 m wide in the plan when it is 1.40 m wide in the scan.
4. What rests on something belongs to it: the vase moves with the table.
5. Names are the ones a person would use. A low table of 0.5 m² is a coffee table, a high one a desk.

## The gap, everywhere at once

For one heading of the chair, the positions where it would overlap a piece of furniture form a convex shape, the Minkowski
difference of the two outlines. The gap between chair and furniture is the distance from the chair's position to that
shape. [`ClearanceMap`](../core/src/main/kotlin/io/github/marcdvci/dryrun/core/ClearanceMap.kt) stores it for every 5 cm of
floor and every 5 degrees of heading: 3.5 million values for PICO's living room.

## The widest way

[`WidestRoute`](../core/src/main/kotlin/io/github/marcdvci/dryrun/core/WidestRoute.kt) answers the question that matters:
of all the ways from the bed to the door, how narrow is the narrowest moment of the widest one? It opens the grid from the
widest gap to the tightest, joining neighbours as they open, until the two places are connected. The gap at that moment is
the answer. When it is negative the chair does not pass, and the number says by how many centimetres.

## A drive a person could make

[`DrivePlanner`](../core/src/main/kotlin/io/github/marcdvci/dryrun/core/DrivePlanner.kt) then looks for a route with only the
moves a wheelchair makes: rolling, curving, and turning on the spot. It is a hybrid A* search over exact positions. Going
backwards costs three times as much as going ahead.

Each spot with less than a hand's width left is measured again, exactly: an opening between two things the way a tape
measure would, a turn on a finer grid of 2 cm and 3 degrees. The verdict follows from that measurement.

| Verdict | Meaning |
|---|---|
| Passes | At least 5 cm stays free on each side for hands on the rims (3 cm for chairs nobody pushes by the rims) |
| Tight | The chair gets through, with less than that |
| Stuck | It does not get through |

## The smallest change

[`Advisor`](../core/src/main/kotlin/io/github/marcdvci/dryrun/core/Advisor.kt) takes the furniture at the tight spot and slides
each piece in eight directions, 5 cm further each time, up to 90 cm. A coarse map sorts out the promising positions, and
the trip is driven again in full for each of them, nearest first. A change is proposed only when the trip then passes and
no other trip gets worse. When no slide helps it tries the room without the piece, then the other chairs. Furniture the
person wants left alone is never touched.

## Checked against published spaces

The standard chair is the one drawn in the
[1991 ADA guidelines](https://www.access-board.gov/adaag-1991-2002.html): 26 inches wide and 42 long. The same document gives
the spaces such a chair needs, and
[`PublishedSpacesTest`](../core/src/test/kotlin/io/github/marcdvci/dryrun/core/PublishedSpacesTest.kt) holds the engine to them.

| Space | Published | Engine |
|---|---|---|
| Door, 32 inches clear | Passes | Passes |
| Opening of 24 inches | Narrower than the chair | Stuck |
| Turning space, 60 inches across | Turns round | Turns round |
| Square of 45 inches | Below the minimum | Does not turn |
| T of 36 inch corridors, 60 inches across | Turns round | Turns round |
| Corner between 36 inch corridors | Passes | Passes |
| Table with 27 inches for the knees | Knees fit | Knees fit |
