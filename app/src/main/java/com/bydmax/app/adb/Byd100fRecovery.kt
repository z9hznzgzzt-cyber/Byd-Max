package com.bydmax.app.adb

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import java.util.UUID

/**
 * Detector isolado do quirk de persistência ADB do firmware BYD100F (Android 14 / SDK 34).
 * Não afeta DiLink 3.0 / Android 10 nem outros modelos BYD.
 */
object Byd100fQuirkDetector {
    const val EXPECTED_SDK = 34
    const val EXPECTED_FINGERPRINT =
        "BYD/BYD100F/BYD100F:14/UQ1A.240205.002/20260609_240H:user/release-keys"
    const val BYD_DEVICE_CLASS = "android.hardware.bydauto.AbsBYDAutoDevice"

    @JvmStatic
    @JvmOverloads
    fun isByd100f(
        sdkInt: Int = Build.VERSION.SDK_INT,
        fingerprint: String? = Build.FINGERPRINT,
        hasAbsBydDevice: () -> Boolean = ::checkAbsBydAutoDevicePresent,
    ): Boolean {
        if (sdkInt != EXPECTED_SDK) return false
        if (fingerprint != EXPECTED_FINGERPRINT) return false
        return runCatching { hasAbsBydDevice() }.getOrDefault(false)
    }

    private fun checkAbsBydAutoDevicePresent(): Boolean {
        return try {
            Class.forName(BYD_DEVICE_CLASS, false, Byd100fQuirkDetector::class.java.classLoader)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

/** Estado de readback para cada chave aplicada na recuperação BYD100F. */
enum class Byd100fReadbackState {
    NO_OP,
    CONFIRMED,
    NO_PERMISSION,
    READ_FAILED,
    WRITE_FAILED,
    MISMATCH,
}

data class Byd100fKeyResult(
    val key: String,
    val before: String?,
    val after: String?,
    val attempted: Boolean,
    val state: Byd100fReadbackState,
)

data class Byd100fApplyReport(
    val throttled: Boolean,
    val hasPermission: Boolean,
    val results: List<Byd100fKeyResult>,
) {
    val allSatisfied: Boolean
        get() = results.isNotEmpty() && results.all {
            it.state == Byd100fReadbackState.NO_OP || it.state == Byd100fReadbackState.CONFIRMED
        }

    fun compactSummary(): String {
        if (throttled) return "Throttle ativo (aguarde 5s)"
        if (results.isEmpty()) return "Sem chaves avaliadas"
        return results.joinToString(" · ") { r ->
            val short = when (r.key) {
                Byd100fRecoveryApplier.KEY_ADB_ENABLED -> "adb_enabled"
                Byd100fRecoveryApplier.KEY_WIRESS_ENABLE -> "wiress.enable"
                Byd100fRecoveryApplier.KEY_WIRESS_CONNECT -> "wiress.connect"
                else -> r.key
            }
            "$short=${r.state.name}"
        }
    }
}

/** Leitor/escritor abstraído das 3 propriedades BYD100F para testes determinísticos. */
interface Byd100fPropertyStore {
    fun read(key: String): String?
    fun write(key: String, value: String): Boolean
}

class AndroidByd100fPropertyStore(private val context: Context) : Byd100fPropertyStore {
    override fun read(key: String): String? {
        return if (key == Byd100fRecoveryApplier.KEY_ADB_ENABLED) {
            Settings.Global.getString(context.contentResolver, key)
        } else {
            SystemPropertiesAccessor.get(key)
        }
    }

    override fun write(key: String, value: String): Boolean {
        return if (key == Byd100fRecoveryApplier.KEY_ADB_ENABLED) {
            Settings.Global.putString(context.contentResolver, key, value)
        } else {
            SystemPropertiesAccessor.set(key, value)
        }
    }
}

/**
 * Aplicador das 3 chaves de persistência BYD100F com readback obrigatório e throttle de 5 s.
 * Nota: mantém a grafia original `wiress` exigida pelo firmware BYD100F.
 */
object Byd100fRecoveryApplier {
    const val KEY_ADB_ENABLED = "adb_enabled"
    const val KEY_WIRESS_ENABLE = "persist.sys.adb.wiress.enable"
    const val KEY_WIRESS_CONNECT = "sys.connect.adb.wiress"

    const val THROTTLE_MS = 5_000L
    const val MAX_AUDIT_LEN = 96

    val TARGET_VALUES: List<Pair<String, String>> = listOf(
        KEY_ADB_ENABLED to "1",
        KEY_WIRESS_ENABLE to "true",
        KEY_WIRESS_CONNECT to "1",
    )

    fun applySingle(store: Byd100fPropertyStore, key: String, desired: String, hasPermission: Boolean): Byd100fKeyResult {
        val before = try {
            store.read(key)
        } catch (_: Throwable) {
            return Byd100fKeyResult(key, null, null, attempted = false, state = Byd100fReadbackState.READ_FAILED)
        }
        if (desired == before) {
            return Byd100fKeyResult(key, before, before, attempted = false, state = Byd100fReadbackState.NO_OP)
        }
        if (!hasPermission) {
            return Byd100fKeyResult(key, before, before, attempted = false, state = Byd100fReadbackState.NO_PERMISSION)
        }
        val wrote = try {
            store.write(key, desired)
        } catch (_: Throwable) {
            return Byd100fKeyResult(key, before, null, attempted = true, state = Byd100fReadbackState.WRITE_FAILED)
        }
        if (!wrote) {
            return Byd100fKeyResult(key, before, null, attempted = true, state = Byd100fReadbackState.WRITE_FAILED)
        }
        val after = try {
            store.read(key)
        } catch (_: Throwable) {
            return Byd100fKeyResult(key, before, null, attempted = true, state = Byd100fReadbackState.READ_FAILED)
        }
        val state = if (desired == after) Byd100fReadbackState.CONFIRMED else Byd100fReadbackState.MISMATCH
        return Byd100fKeyResult(key, before, after, attempted = true, state = state)
    }

    fun applyAll(
        store: Byd100fPropertyStore,
        hasPermission: Boolean,
        lastAttemptElapsedMs: Long,
        nowElapsedMs: Long,
        ignoreThrottle: Boolean = false,
    ): Byd100fApplyReport {
        if (!ignoreThrottle && lastAttemptElapsedMs > 0L && nowElapsedMs - lastAttemptElapsedMs in 0 until THROTTLE_MS) {
            return Byd100fApplyReport(throttled = true, hasPermission = hasPermission, results = emptyList())
        }
        val results = TARGET_VALUES.map { (k, v) -> applySingle(store, k, v, hasPermission) }
        return Byd100fApplyReport(throttled = false, hasPermission = hasPermission, results = results)
    }

    fun toAuditJson(results: List<Byd100fKeyResult>): String {
        val sb = StringBuilder("[")
        results.forEachIndexed { idx, r ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"key\":").append(jsonString(r.key)).append(',')
            sb.append("\"before\":").append(jsonNullableString(r.before?.take(MAX_AUDIT_LEN))).append(',')
            sb.append("\"after\":").append(jsonNullableString(r.after?.take(MAX_AUDIT_LEN))).append(',')
            sb.append("\"attempted\":").append(r.attempted).append(',')
            sb.append("\"state\":").append(jsonString(r.state.name))
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    private fun jsonNullableString(value: String?): String = if (value == null) "null" else jsonString(value)

    private fun jsonString(value: String): String {
        val sb = StringBuilder("\"")
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}

/**
 * Coordenador de ciclo de vida, boot, alarmes e auditoria da recuperação BYD100F.
 * Usa *device-protected storage* para funcionar com segurança em `LOCKED_BOOT_COMPLETED`.
 */
object Byd100fRecoveryCoordinator {
    const val PREFS_NAME = "byd100f_adb_recovery"
    const val ACTION_RECOVERY_START = "com.bydmax.app.ADB_RECOVERY_START"
    const val ACTION_RECOVERY_RETRY = "com.bydmax.app.ADB_RECOVERY_RETRY"
    const val ALARM_REQUEST_CODE = 100134
    const val MAX_WINDOW_MS = 600_000L // 10 min

    val RETRY_BACKOFF_MS: LongArray = longArrayOf(
        10_000L,
        30_000L,
        60_000L,
        120_000L,
        300_000L,
    )

    private const val KEY_PREPARED = "prepared"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SUSPENDED = "suspended"
    private const val KEY_OWNER_UID = "owner_uid"
    private const val KEY_CYCLE_BOOT = "cycle_boot"
    private const val KEY_AUTH_AT_MS = "authenticated_at_ms"
    private const val KEY_GENERATION = "generation"
    private const val KEY_INDEX = "index"
    private const val KEY_WINDOW_START_MS = "window_start_ms"
    private const val KEY_LAST_ATTEMPT_MS = "last_attempt_ms"
    private const val KEY_LAST_PERMISSION = "last_permission"
    private const val KEY_LAST_VALUES = "last_values"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext
            .createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isPrepared(context: Context): Boolean = prefs(context).getBoolean(KEY_PREPARED, false)
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)
    fun isSuspended(context: Context): Boolean = prefs(context).getBoolean(KEY_SUSPENDED, false)
    fun lastValuesSummary(context: Context): String? = prefs(context).getString(KEY_LAST_VALUES, null)

    fun isUserForeground(context: Context): Boolean {
        return try {
            val um = context.getSystemService(UserManager::class.java) ?: return true
            if (Build.VERSION.SDK_INT >= 31) um.isUserForeground else um.isUserUnlocked
        } catch (_: Throwable) {
            true
        }
    }

    private fun currentBootCount(context: Context): Int {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }

    private fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun shouldRunGate(context: Context, p: SharedPreferences): Boolean {
        if (!Byd100fQuirkDetector.isByd100f()) return false
        if (!p.getBoolean(KEY_PREPARED, false)) return false
        if (!p.getBoolean(KEY_ENABLED, false)) return false
        if (!p.contains(KEY_SUSPENDED) || p.getBoolean(KEY_SUSPENDED, false)) return false
        if (p.getInt(KEY_OWNER_UID, -1) != Process.myUid()) return false
        if (!isUserForeground(context)) return false
        val safety = AdbBootstrapManager.currentSafetyStatus()
        return !safety.moving && !safety.simulation
    }

    /** Marca o estado como preparado após uma conexão ADB bem-sucedida. */
    fun markPreparedAfterConnect(context: Context) {
        val p = prefs(context)
        cancelAlarm(context, p)
        val edit = p.edit()
            .putBoolean(KEY_PREPARED, true)
            .putInt(KEY_OWNER_UID, Process.myUid())
            .putBoolean(KEY_SUSPENDED, p.getBoolean(KEY_SUSPENDED, false))
            .putInt(KEY_CYCLE_BOOT, currentBootCount(context))
            .putLong(KEY_AUTH_AT_MS, System.currentTimeMillis())
        if (!p.contains(KEY_ENABLED)) {
            edit.putBoolean(KEY_ENABLED, true)
        }
        edit.apply()
    }

    /** Atualiza estado `suspended`; quando retomado, limpa `cycle_boot` e agenda recuperação. */
    fun setSuspended(context: Context, suspended: Boolean) {
        val p = prefs(context)
        val wasSuspended = p.getBoolean(KEY_SUSPENDED, false)
        p.edit().putBoolean(KEY_SUSPENDED, suspended).apply()
        if (suspended) {
            cancelAlarm(context, p)
        } else if (wasSuspended && p.getBoolean(KEY_ENABLED, false)) {
            p.edit().remove(KEY_CYCLE_BOOT).apply()
            startRecoveryCycle(context)
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val p = prefs(context)
        p.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) {
            cancelAlarm(context, p)
        }
    }

    /** Execução direta acionada pelo checklist ou disparo proativo no app. */
    fun applyNow(context: Context, ignoreThrottle: Boolean = false): Byd100fApplyReport {
        val app = context.applicationContext
        val p = prefs(app)
        val hasPerm = hasWriteSecureSettings(app)
        val nowElapsed = SystemClock.elapsedRealtime()
        val lastAttempt = p.getLong(KEY_LAST_ATTEMPT_MS, 0L)
        val report = Byd100fRecoveryApplier.applyAll(
            store = AndroidByd100fPropertyStore(app),
            hasPermission = hasPerm,
            lastAttemptElapsedMs = lastAttempt,
            nowElapsedMs = nowElapsed,
            ignoreThrottle = ignoreThrottle,
        )
        if (!report.throttled) {
            p.edit()
                .putLong(KEY_LAST_ATTEMPT_MS, nowElapsed)
                .putBoolean(KEY_LAST_PERMISSION, hasPerm)
                .putString(KEY_LAST_VALUES, Byd100fRecoveryApplier.toAuditJson(report.results))
                .apply()
        }
        return report
    }

    fun startRecoveryCycle(context: Context) {
        val p = prefs(context)
        if (!shouldRunGate(context, p)) return
        val generation = UUID.randomUUID().toString()
        p.edit()
            .putString(KEY_GENERATION, generation)
            .putInt(KEY_INDEX, 0)
            .putLong(KEY_WINDOW_START_MS, SystemClock.elapsedRealtime())
            .apply()
        handleRecoveryStep(context, isRetry = false)
    }

    fun handleIntent(context: Context, action: String?) {
        if (action == null) return
        val p = prefs(context)
        if (!shouldRunGate(context, p)) {
            cancelAlarm(context, p)
            return
        }
        val bootCount = currentBootCount(context)
        val cycleBoot = p.getInt(KEY_CYCLE_BOOT, -1)

        when (action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_RECOVERY_START,
            -> {
                if (action != Intent.ACTION_MY_PACKAGE_REPLACED && bootCount >= 0 && cycleBoot == bootCount) {
                    return
                }
                startRecoveryCycle(context)
            }
            ACTION_RECOVERY_RETRY -> handleRecoveryStep(context, isRetry = true)
        }
    }

    private fun handleRecoveryStep(context: Context, isRetry: Boolean) {
        val p = prefs(context)
        val nowElapsed = SystemClock.elapsedRealtime()
        val windowStart = p.getLong(KEY_WINDOW_START_MS, nowElapsed)
        if (nowElapsed - windowStart > MAX_WINDOW_MS) {
            cancelAlarm(context, p)
            return
        }
        val report = applyNow(context, ignoreThrottle = !isRetry)
        if (!report.throttled && report.allSatisfied) {
            p.edit().putInt(KEY_CYCLE_BOOT, currentBootCount(context)).apply()
            cancelAlarm(context, p)
            return
        }
        val index = p.getInt(KEY_INDEX, 0)
        if (index >= RETRY_BACKOFF_MS.size) {
            cancelAlarm(context, p)
            return
        }
        val delayMs = RETRY_BACKOFF_MS[index]
        if (nowElapsed + delayMs - windowStart > MAX_WINDOW_MS) {
            cancelAlarm(context, p)
            return
        }
        p.edit().putInt(KEY_INDEX, index + 1).apply()
        scheduleAlarm(context, nowElapsed + delayMs)
    }

    private fun buildAlarmIntent(context: Context): Intent =
        Intent(context.applicationContext, AdbInternalRecoveryReceiver::class.java)
            .setAction(ACTION_RECOVERY_RETRY)

    private fun scheduleAlarm(context: Context, triggerElapsedMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context.applicationContext,
            ALARM_REQUEST_CODE,
            buildAlarmIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        try {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsedMs, pi)
        } catch (_: Throwable) {
            // Silencioso caso OEM restrinja alarmes
        }
    }

    private fun cancelAlarm(context: Context, p: SharedPreferences) {
        p.edit()
            .remove(KEY_GENERATION)
            .remove(KEY_INDEX)
            .remove(KEY_WINDOW_START_MS)
            .apply()
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context.applicationContext,
            ALARM_REQUEST_CODE,
            buildAlarmIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        runCatching { am.cancel(pi) }
        runCatching { pi.cancel() }
    }
}
