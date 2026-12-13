package io.github.marcdvci.dryrun

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import io.github.marcdvci.dryrun.scene.RehearsalStage
import io.github.marcdvci.dryrun.ui.HomeWindow

const val STAGE = "rehearsal"
const val HOME = "home"

/** The containers of the app: a home window, and a Stage that lays the rehearsal over the real room. */
fun dryRun(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer { PicoTheme { HomeWindow(Modifier.windowConstraints(width = 1120.dp, height = 720.dp)) } }
        Stage(id = STAGE, immersion = Immersion(default = 0, min = 0, max = 0)) { PicoTheme { RehearsalStage() } }
    }
