package io.github.marcdvci.dryrun.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.marcdvci.dryrun.core.Verdict

/** Tape colours on ink. Every verdict also has a shape of its own. */
object Look {
    val Ink = Color(0xFF12323D)
    val InkSoft = Color(0xE6163A46)
    val Paper = Color(0xFFF4F7F8)
    val Quiet = Color(0xB3F4F7F8)
    val Clear = Color(0xFF2FC6A4)
    val Tight = Color(0xFFFFC933)
    val Stuck = Color(0xFFFF4B3E)
    val Moved = Color(0xFF5AA9FF)

    /** Spike tape: what stage managers mark the set with. Used for the small capital lines. */
    val Spike = Color(0xFF8FD3E8)

    fun of(v: Verdict) =
        when (v) {
            Verdict.CLEAR -> Clear
            Verdict.TIGHT -> Tight
            Verdict.STUCK -> Stuck
        }

    fun word(v: Verdict) =
        when (v) {
            Verdict.CLEAR -> "Passes"
            Verdict.TIGHT -> "Tight"
            Verdict.STUCK -> "Stuck"
        }
}

/** The mark of a verdict: a dash of tape, a ring, or a cross. */
@Composable
fun Mark(verdict: Verdict, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val stroke = w * 0.19f
        val c = Look.of(verdict)
        when (verdict) {
            Verdict.CLEAR -> drawLine(c, Offset(w * 0.08f, w * 0.5f), Offset(w * 0.92f, w * 0.5f), stroke * 1.25f)
            Verdict.TIGHT -> drawCircle(c, w * 0.36f, style = Stroke(stroke))
            Verdict.STUCK -> {
                drawLine(c, Offset(w * 0.16f, w * 0.16f), Offset(w * 0.84f, w * 0.84f), stroke, StrokeCap.Butt)
                drawLine(c, Offset(w * 0.84f, w * 0.16f), Offset(w * 0.16f, w * 0.84f), stroke, StrokeCap.Butt)
            }
        }
    }
}
