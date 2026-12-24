package com.bydmax.app.adb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receptor exportado de eventos do sistema (`LOCKED_BOOT_COMPLETED`, `BOOT_COMPLETED`,
 * `MY_PACKAGE_REPLACED` e wake de tela) para recuperação automática limitada do ADB local.
 * Compatível com Direct Boot (`directBootAware="true"`).
 */
class AdbRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext

        // Repara eventual toggle adb_enabled=0 interrompido em crash/queda anterior.
        runCatching {
            AdbBootstrapManager.repairInterruptedRevive(app)
        }

        // Persistência específica BYD100F (no-op em outros DiLink).
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            runCatching {
                Byd100fRecoveryCoordinator.handleIntent(app, action)
            }
        }

        val trigger = when (action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> AdbBootstrapTrigger.LOCKED_BOOT_COMPLETED
            Intent.ACTION_BOOT_COMPLETED -> AdbBootstrapTrigger.BOOT_COMPLETED
            Intent.ACTION_MY_PACKAGE_REPLACED -> AdbBootstrapTrigger.PACKAGE_REPLACED
            Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> AdbBootstrapTrigger.SCREEN_WAKE
            else -> return
        }
        AdbBootstrapManager.onSystemRecoveryEvent(app, trigger)
    }
}
