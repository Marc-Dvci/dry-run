package io.github.marcdvci.dryrun.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.SpatialSoundEffect

/**
 * The few pieces every screen is made of. Targets are large: the smallest is 88 dp high, well above the
 * 56 dp PICO asks for, because a hand in the air is less precise than a finger on glass.
 */
object Kit {
    val Corner = 44.dp
    val TileCorner = 30.dp
    val Gap = 22.dp

    /** A card's ground: ink, dense enough to read against a white wall in daylight. */
    val Ground = Color(0xF0102A33)
    val Raised = Color(0x1FF4F7F8)
    val RaisedOn = Color(0xFFF4F7F8)
    val Line = Color(0x33F4F7F8)
}

/** A card of fixed size: the question at the top, the way on pinned to the foot, whatever the page. */
@Composable
fun Card(width: Dp, height: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.size(width, height).clip(RoundedCornerShape(Kit.Corner)).background(Kit.Ground).padding(horizontal = 48.dp, vertical = 42.dp),
        verticalArrangement = Arrangement.spacedBy(Kit.Gap),
        content = content,
    )
}

/** A small capital line above a title: where in the rehearsal one is. */
@Composable
fun Overline(text: String) = Text(text.uppercase(), color = Look.Spike, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.4.sp)

@Composable
fun Headline(text: String, color: Color = Look.Paper) = Text(text, color = color, fontSize = 46.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold)

@Composable
fun Lead(text: String, color: Color = Look.Paper) = Text(text, color = color, fontSize = 31.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold)

@Composable
fun Body(text: String, color: Color = Look.Paper) = Text(text, color = color, fontSize = 27.sp, lineHeight = 36.sp)

@Composable
fun Quiet(text: String, align: TextAlign = TextAlign.Start) = Text(text, color = Look.Quiet, fontSize = 23.sp, lineHeight = 31.sp, textAlign = align)

/** A pill button. One primary per card: it is the answer most people give. */
@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, sound: SpatialSoundEffect? = null, narrow: Boolean = false) {
    val player = LocalAudioEffectPlayer.current
    Button(
        onClick = {
            sound?.let(player::playSystem)
            onClick()
        },
        modifier = modifier,
        enabled = enabled,
        size = ButtonDefaults.buttonSize(height = 88.dp, minWidth = if (narrow) 130.dp else 220.dp),
        colors =
            if (primary) ButtonDefaults.buttonColors(containerColor = Look.Paper, contentColor = Look.Ink)
            else ButtonDefaults.buttonColors(containerColor = Kit.Raised, contentColor = Look.Paper),
        contentPadding = PaddingValues(horizontal = if (narrow) 34.dp else 44.dp),
        shape = RoundedCornerShape(percent = 50),
    ) {
        Text(text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A row of buttons at the foot of a card: the way back on the left, the way on at the right. */
@Composable
fun ColumnScope.Actions(content: @Composable RowScope.() -> Unit) {
    Spacer(Modifier.weight(1f))
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/**
 * A large choice. It lifts toward the eye when looked at, clicks when chosen, and is filled when it is the
 * current one.
 */
@Composable
fun Tile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    accent: Color? = null,
    padding: PaddingValues = PaddingValues(horizontal = 30.dp, vertical = 26.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val player = LocalAudioEffectPlayer.current
    val shape = RoundedCornerShape(Kit.TileCorner)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) Kit.RaisedOn else Kit.Raised)
            .let { m -> accent?.let { m.border(3.dp, it, shape) } ?: m }
            .spatialHoverEffect()
            .clickable(enabled = enabled, role = Role.Button) {
                player.playSystem(SpatialSoundEffect.OpClick)
                onClick()
            }
            // One name per tile for screen readers, instead of the label followed by every line inside it.
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (selected) this.selected = true
            }
            .padding(padding),
        content = content,
    )
}

/** A line of the card that is not a button: a verdict mark beside a sentence. */
@Composable
fun Marked(verdict: io.github.marcdvci.dryrun.core.Verdict, content: @Composable ColumnScope.() -> Unit) =
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Box(Modifier.padding(top = 6.dp)) { Mark(verdict, 44.dp) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
