package com.bydmax.app

import android.app.Application
import android.os.SystemClock
import com.bydmax.app.cluster.engine.ClusterDisplayTracker
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterWatchdogService

/**
 * `Application` do BYD Max:
 * 1. Registra globalmente o `ClusterDisplayTracker` (displayId > 0, ignorando VirtualDisplays próprios).
 * 2. Executa stale-restore pós-crash: se `projection_active == true`, reseta e agenda restauração em 25 s.
 */
class BydMaxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val tracker = ClusterDisplayTracker.shared
        tracker.register(this)

        val runtime = ClusterEngineRuntime.shared(this)
        tracker.onSecondaryDisplayAdded = { _ ->
            if (runtime.prefs.clusterEnabled && runtime.prefs.autoStartEnabled && !runtime.prefs.sleepResident) {
                ClusterWatchdogService.scheduleRecovery(
                    context = this,
                    delayMs = 1_000L,
                    reason = "onDisplayAdded",
                    reqTs = SystemClock.elapsedRealtime(),
                )
            }
        }
        runtime.scheduleStaleRestoreIfNeeded()
    }
}
