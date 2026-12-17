package com.bydmax.app.adb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receptor de eventos de boot (`BOOT_COMPLETED`) e retorno de sleep (`ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`)
 * para disparar recuperação automática limitada do ADB local (`127.0.0.1:5555`).
 */
class AdbRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val trigger = when (action) {
            Intent.ACTION_BOOT_COMPLETED -> AdbBootstrapTrigger.BOOT_COMPLETED
            Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> AdbBootstrapTrigger.SCREEN_WAKE
            else -> return
        }
        AdbBootstrapManager.onSystemRecoveryEvent(context.applicationContext, trigger)
    }
}
