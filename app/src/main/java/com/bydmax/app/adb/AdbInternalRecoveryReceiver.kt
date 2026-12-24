package com.bydmax.app.adb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receptor interno (`exported="false"`) para as actions próprias
 * `com.bydmax.app.ADB_RECOVERY_START` e `com.bydmax.app.ADB_RECOVERY_RETRY`,
 * evitando disparo forjado por apps terceiros.
 */
class AdbInternalRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Byd100fRecoveryCoordinator.ACTION_RECOVERY_START &&
            action != Byd100fRecoveryCoordinator.ACTION_RECOVERY_RETRY
        ) {
            return
        }
        val app = context.applicationContext
        runCatching { AdbBootstrapManager.repairInterruptedRevive(app) }
        runCatching { Byd100fRecoveryCoordinator.handleIntent(app, action) }
        val trigger = if (action == Byd100fRecoveryCoordinator.ACTION_RECOVERY_START) {
            AdbBootstrapTrigger.RECOVERY_START
        } else {
            AdbBootstrapTrigger.RECOVERY_RETRY
        }
        AdbBootstrapManager.onSystemRecoveryEvent(app, trigger)
    }
}
