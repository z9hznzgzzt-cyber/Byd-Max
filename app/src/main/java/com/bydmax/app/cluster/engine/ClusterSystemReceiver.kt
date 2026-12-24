package com.bydmax.app.cluster.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Receiver global de energia/ciclo de vida para o motor do cluster:
 * - `ACC_OFF` / `SHUTDOWN` / `QUICKBOOT_POWEROFF`: grava `lastAccOffElapsedMs`, ativa *sleep residency* e cancela retries.
 * - `BOOT_COMPLETED` / `QUICKBOOT_POWERON` / `ACC_ON` / `SCREEN_ON` / `USER_PRESENT`:
 *   limpa *sleep residency* e agenda recuperação **somente** se `clusterEnabled && autoStartEnabled`.
 */
class ClusterSystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val runtime = ClusterEngineRuntime.shared(context.applicationContext)
        val now = SystemClock.elapsedRealtime()
        when (action) {
            Intent.ACTION_SHUTDOWN,
            ClusterEngineIntents.ACTION_QUICKBOOT_POWEROFF,
            ClusterEngineIntents.ACTION_BYD_ACC_OFF,
            -> {
                runtime.orchestrator.onAccOff(now)
            }

            Intent.ACTION_BOOT_COMPLETED,
            ClusterEngineIntents.ACTION_QUICKBOOT_POWERON,
            ClusterEngineIntents.ACTION_BYD_ACC_ON,
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_USER_PRESENT,
            -> {
                runtime.orchestrator.onWakeUp(action)
                if (runtime.prefs.clusterEnabled && runtime.prefs.autoStartEnabled) {
                    ClusterWatchdogService.scheduleRecovery(
                        context = context.applicationContext,
                        delayMs = 1_000L,
                        reason = action,
                        reqTs = now,
                    )
                }
            }
        }
    }
}
