package io.github.marcdvci.dryrun.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.spatial.ui.platform.containers.closeWindowContainer
import com.pico.spatial.ui.platform.containers.openStage
import io.github.marcdvci.dryrun.DryRunApplication
import io.github.marcdvci.dryrun.HOME
import io.github.marcdvci.dryrun.STAGE
import kotlinx.coroutines.launch

private const val SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"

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
    Column(modifier.padding(56.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text("Dry Run", fontSize = 56.sp)
        Button(
            onClick = {
                val granted = ContextCompat.checkSelfPermission(context, SPATIAL_DATA) == PackageManager.PERMISSION_GRANTED
                if (granted) open(true) else ask.launch(SPATIAL_DATA)
            }
        ) {
            Text("Start in this room")
        }
        Button(onClick = { open(false) }) { Text("Try the sample flat") }
    }
}
