package io.github.marcdvci.dryrun

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch

class DryRunApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::dryRun)
    }
}
