package io.github.marcdvci.dryrun.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.spatial.ui.platform.containers.closeWindowContainer
import com.pico.spatial.ui.platform.containers.openStage
import io.github.marcdvci.dryrun.DryRunApplication
import io.github.marcdvci.dryrun.HOME
import io.github.marcdvci.dryrun.STAGE
import kotlinx.coroutines.launch

private const val SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"

/** The first window: what the app does in one line, and two ways in. */
@Composable
fun HomeWindow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rehearsal = DryRunApplication.rehearsal
    val open = { real: Boolean ->
        rehearsal.rehearseIn(real)
        scope.launch {
            context.openStage(STAGE, StageStyle.Mixed)
            context.closeWindowContainer(HOME)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> open(granted) }
    // The system glass is too pale for white text in a sunny room: the window gets the card's ink instead.
    val window = LocalWindowContainerParamsUpdater.current
    LaunchedEffect(Unit) { window.toggleMaterialBackground(false) }
    Column(
        modifier.fillMaxSize().clip(RoundedCornerShape(Kit.Corner)).background(Kit.Ground).padding(horizontal = 60.dp, vertical = 52.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Overline("Dry Run")
        Headline("Drive the wheelchair through your home before it arrives")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Way(
                "This room",
                "The headset measures the floor, the doors and the furniture around you.",
                Modifier.weight(1f),
                { Plan(sample = false) },
            ) {
                val granted = ContextCompat.checkSelfPermission(context, SPATIAL_DATA) == PackageManager.PERMISSION_GRANTED
                if (granted) open(true) else ask.launch(SPATIAL_DATA)
            }
            Way(
                "A sample flat",
                "A hall cabinet, a coffee table and a 60 cm bathroom door stand in the way.",
                Modifier.weight(1f),
                { Plan(sample = true) },
            ) {
                open(false)
            }
        }
    }
}

@Composable
private fun Way(title: String, line: String, modifier: Modifier, picture: @Composable () -> Unit, onClick: () -> Unit) {
    Tile("$title. $line", onClick, modifier.height(360.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            picture()
            Spacer(Modifier.height(4.dp))
            Text(title, color = Look.Paper, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
            Text(line, color = Look.Quiet, fontSize = 24.sp, lineHeight = 32.sp)
        }
    }
}

/** A floor plan drawn in tape: the route in dashes, and a cross where the chair is stuck. */
@Composable
private fun Plan(sample: Boolean) {
    Canvas(Modifier.size(width = 220.dp, height = 120.dp)) {
        val s = size.height
        val wall = Stroke(width = s * 0.045f, cap = StrokeCap.Square)
        drawRect(Look.Paper, Offset(s * 0.06f, s * 0.06f), Size(size.width - s * 0.12f, s * 0.88f), style = wall)
        if (sample) {
            drawLine(Look.Paper, Offset(size.width * 0.42f, s * 0.06f), Offset(size.width * 0.42f, s * 0.58f), wall.width)
            drawLine(Look.Paper, Offset(size.width * 0.70f, s * 0.40f), Offset(size.width * 0.70f, s * 0.94f), wall.width)
        }
        route(sample)
        cross(Offset(size.width * (if (sample) 0.42f else 0.66f), s * (if (sample) 0.76f else 0.48f)), s * 0.16f)
    }
}

private fun DrawScope.route(sample: Boolean) {
    val s = size.height
    val dash = PathEffect.dashPathEffect(floatArrayOf(s * 0.10f, s * 0.07f))
    val a = Offset(size.width * 0.14f, s * 0.30f)
    val b = Offset(size.width * 0.14f, s * 0.76f)
    val c = Offset(size.width * (if (sample) 0.86f else 0.80f), s * 0.76f)
    drawLine(Look.Clear, a, b, s * 0.05f, pathEffect = dash)
    drawLine(Look.Stuck, b, c, s * 0.05f, pathEffect = dash)
}

private fun DrawScope.cross(at: Offset, r: Float) {
    val w = r * 0.42f
    drawLine(Look.Stuck, at - Offset(r, r), at + Offset(r, r), w)
    drawLine(Look.Stuck, at + Offset(-r, r), at + Offset(r, -r), w)
}
