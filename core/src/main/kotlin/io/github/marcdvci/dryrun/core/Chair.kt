package io.github.marcdvci.dryrun.core

/** A slab of the chair: its outline seen from above, and the heights it occupies. */
data class ChairPart(val name: String, val outline: ConvexPolygon, val bottom: Double, val top: Double)

/**
 * A wheelchair with a person in it. Lengths are metres. The origin is the point of the floor halfway
 * between the two drive wheels, because that is the point a chair turns about.
 */
data class Chair(
    val id: String,
    val name: String,
    val description: String,
    /** Widest point: over the push rims, or over the armrests on a powered chair. */
    val width: Double,
    /** Back of the rear wheels to the tip of the footrests. */
    val length: Double,
    /** How far the chair extends behind the drive axle. */
    val rearOverhang: Double,
    val seatHeight: Double,
    val handleHeight: Double,
    val wheelRadius: Double,
    val castorRadius: Double,
    val kind: Kind,
) {
    enum class Kind {
        SELF_PROPELLED,
        PUSHED,
        POWERED,
    }

    init {
        require(width in 0.4..1.0) { "Chair width $width m is outside 0.40 to 1.00 m" }
        require(length in 0.6..1.6) { "Chair length $length m is outside 0.60 to 1.60 m" }
        require(rearOverhang > 0 && rearOverhang < length) { "The axle must lie inside the chair" }
    }

    val frontOverhang
        get() = length - rearOverhang

    /** Space to leave on each side. A person who pushes the rims needs room for their knuckles. */
    val sideMargin
        get() = if (kind == Kind.SELF_PROPELLED) 0.05 else 0.03

    /** Highest lip the chair rolls over, in metres. */
    val climb
        get() = if (kind == Kind.POWERED) 0.04 else 0.02

    /** Where the knees start: the part ahead of this line can slide under a table. */
    private val kneeLine
        get() = -(frontOverhang - KNEE_DEPTH).coerceAtLeast(0.10)

    val parts: List<ChairPart> by lazy {
        val w = width / 2
        val feet = (width * 0.36).coerceAtMost(0.23)
        val tip = -frontOverhang
        val knee = kneeLine
        listOf(
            ChairPart(
                "body",
                ConvexPolygon.of(Vec2(-w, rearOverhang), Vec2(w, rearOverhang), Vec2(w, knee), Vec2(-w, knee)),
                0.0,
                handleHeight,
            ),
            ChairPart(
                "legs",
                ConvexPolygon.of(Vec2(-w, knee), Vec2(w, knee), Vec2(feet, tip), Vec2(-feet, tip)),
                0.0,
                KNEE_HEIGHT,
            ),
        )
    }

    /** The whole outline seen from above. */
    val outline: ConvexPolygon by lazy { ConvexPolygon.of(parts.flatMap { it.outline.points }) }

    /** Radius of the circle the chair sweeps when it spins on the spot. */
    val spinRadius: Double by lazy { outline.points.maxOf { it.length() } }

    /** Between the centres of the tyres of the two drive wheels. */
    val track
        get() = width - if (kind == Kind.SELF_PROPELLED) 0.09 else 0.052

    /** The same chair in another size, kept within what is sold for adults. */
    fun resized(width: Double = this.width, length: Double = this.length): Chair {
        val l = length.coerceIn(LENGTHS)
        return copy(width = width.coerceIn(WIDTHS), length = l, rearOverhang = rearOverhang * l / this.length)
    }

    companion object {
        val WIDTHS = 0.45..0.90
        val LENGTHS = 0.80..1.40

        /** Height of the knees of a seated adult: 27 inches, the knee clearance under a table. */
        const val KNEE_HEIGHT = 0.685

        /** How far a seated person's knees reach ahead of the body of the chair. */
        const val KNEE_DEPTH = 0.43

        /** Eye height of a seated adult, the middle of the 43 to 51 inch range. */
        const val EYE_HEIGHT = 1.19

        /** The adult chair drawn in the 1991 ADA guidelines: 26 inches wide, 42 inches long. */
        val STANDARD =
            Chair(
                id = "standard",
                name = "Self-propelled",
                description = "Large rear wheels, pushed by the person sitting in it",
                width = 0.66,
                length = 1.07,
                rearOverhang = 0.305,
                seatHeight = 0.485,
                handleHeight = 0.915,
                wheelRadius = 0.305,
                castorRadius = 0.10,
                kind = Kind.SELF_PROPELLED,
            )

        val TRANSIT =
            Chair(
                id = "transit",
                name = "Transit",
                description = "Small wheels, pushed by someone else",
                width = 0.57,
                length = 1.00,
                rearOverhang = 0.20,
                seatHeight = 0.48,
                handleHeight = 0.93,
                wheelRadius = 0.155,
                castorRadius = 0.10,
                kind = Kind.PUSHED,
            )

        val POWERED =
            Chair(
                id = "powered",
                name = "Powered",
                description = "Battery and joystick, heavier and longer",
                width = 0.64,
                length = 1.12,
                rearOverhang = 0.42,
                seatHeight = 0.52,
                handleHeight = 1.00,
                wheelRadius = 0.175,
                castorRadius = 0.11,
                kind = Kind.POWERED,
            )

        val ALL = listOf(STANDARD, TRANSIT, POWERED)
    }
}
