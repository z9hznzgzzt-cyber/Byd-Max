package com.bydmax.app.adb

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/**
 * Provider auxiliar (`content://com.bydmax.app.recovery`) acionável em background
 * apenas por UID shell (`2000`) ou pelo próprio app (`Process.myUid()`).
 *
 * Exemplo via shell UID 2000:
 * `content call --uri content://com.bydmax.app.recovery --method recover`
 */
class AdbRecoveryProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val callingUid = Binder.getCallingUid()
        if (!isAuthorizedCaller(callingUid, Process.myUid())) {
            throw SecurityException("Acesso negado: UID $callingUid não autorizado")
        }
        val result = Bundle()
        if (method != METHOD_RECOVER) {
            result.putBoolean(KEY_OK, false)
            result.putString(KEY_STATUS, "unsupported_method:$method")
            return result
        }
        val ctx = context?.applicationContext
        if (ctx == null) {
            result.putBoolean(KEY_OK, false)
            result.putString(KEY_STATUS, "context_unavailable")
            return result
        }
        val safety = AdbBootstrapManager.currentSafetyStatus()
        if (safety.moving || safety.simulation) {
            result.putBoolean(KEY_OK, false)
            result.putString(KEY_STATUS, if (safety.moving) "blocked_motion" else "blocked_simulation")
            return result
        }
        runCatching { AdbBootstrapManager.repairInterruptedRevive(ctx) }
        runCatching { Byd100fRecoveryCoordinator.startRecoveryCycle(ctx) }
        AdbBootstrapManager.onSystemRecoveryEvent(ctx, AdbBootstrapTrigger.PROVIDER_RECOVER)
        result.putBoolean(KEY_OK, true)
        result.putString(KEY_STATUS, "recovery_triggered")
        return result
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.bydmax.app.recovery"
        const val METHOD_RECOVER = "recover"
        const val SHELL_UID = 2000
        const val KEY_OK = "ok"
        const val KEY_STATUS = "status"

        @JvmStatic
        fun isAuthorizedCaller(callingUid: Int, ownUid: Int): Boolean =
            callingUid == SHELL_UID || callingUid == ownUid
    }
}
