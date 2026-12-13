package io.github.marcdvci.dryrun

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import io.github.marcdvci.dryrun.state.Rehearsal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class DryRunApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::dryRun)
    }

    companion object {
        /** One rehearsal, shared by the window and the Stage. */
        val rehearsal = Rehearsal(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Dispatchers.Default)
    }
}
