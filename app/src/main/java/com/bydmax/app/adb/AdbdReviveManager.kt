package com.bydmax.app.adb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings

/** Resultado estruturado da tentativa de reativação do `adbd` (`AdbdRevive`). */
enum class AdbdReviveStatus {
    NOT_NEEDED,
    REVIVED,
    NO_PERMISSION,
    BLOCKED_BY_SAFETY,
    RATE_LIMITED,
    PORT_STILL_CLOSED,
    ERROR,
}

data class AdbdReviveResult(
    val status: AdbdReviveStatus,
    val detail: String,
    val attemptsUsed: Int = 0,
    val repairedInterruptedToggle: Boolean = false,
)

/** Abstrações mockáveis para testar `AdbdReviveManager` de forma determinística. */
interface AdbdReviveEnv {
    fun hasWriteSecureSettings(): Boolean
    fun readAdbdServiceState(): String?
    fun readAdbEnabled(): String?
    fun writeAdbEnabled(value: String): Boolean
    fun isPending(): Boolean
    fun setPending(pending: Boolean)
    fun readAttempts(): Int
    fun readLastAttemptMs(): Long
    fun saveAttempt(attempts: Int, timestampMs: Long)
    fun resetAttempts()
    fun acquireWakeLock(timeoutMs: Long): () -> Unit
}

/**
 * Reativação automática do `adbd` local (clean-room equivalente ao fluxo `AdbdRevive`):
 * - Nunca executa se `SafetyGate` bloquear (movimento ou modo Simular).
 * - Exige `WRITE_SECURE_SETTINGS`.
 * - Persiste flag `pending` em storage *device-protected* para restaurar `adb_enabled=1`
 *   caso o processo seja interrompido entre `0` e `1`.
 * - Respeita limite de 30 tentativas e cooldown exponencial limitado.
 * - Alterna `Settings.Global.adb_enabled`: `0 → sleep(400ms) → 1` sob WakeLock de 20 s
 *   e testa TCP `127.0.0.1:<porta>` a cada 500 ms por até 10 s (20 iterações).
 */
class AdbdReviveManager(
    private val env: AdbdReviveEnv,
    private val transport: LocalAdbTransport,
    private val safetyProvider: () -> AdbSafetyStatus,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val maxAttempts: Int = MAX_ATTEMPTS,
    private val backoffPolicy: AdbBackoffPolicy = AdbBackoffPolicy(
        baseDelayMs = 2_000L,
        maxDelayMs = 30_000L,
        maxAttempts = MAX_ATTEMPTS,
    ),
) {
    /**
     * Caso o app tenha sido encerrado entre `adb_enabled=0` e `adb_enabled=1`,
     * restaura `adb_enabled=1` e limpa a flag `pending`.
     */
    fun repairIfInterrupted(): Boolean {
        if (!env.isPending()) return false
        if (!env.hasWriteSecureSettings()) return false
        val ok = runCatching { env.writeAdbEnabled("1") }.getOrDefault(false)
        if (ok) {
            env.setPending(false)
        }
        return ok
    }

    fun diagnoseReadiness(): AdbdReviveResult {
        val state = env.readAdbdServiceState()
        val hasPerm = env.hasWriteSecureSettings()
        return when {
            !hasPerm -> AdbdReviveResult(
                status = AdbdReviveStatus.NO_PERMISSION,
                detail = "WRITE_SECURE_SETTINGS ausente (será concedido após 1ª conexão ADB). init.svc.adbd=${state ?: "desconhecido"}.",
                attemptsUsed = env.readAttempts(),
            )
            state == "running" -> AdbdReviveResult(
                status = AdbdReviveStatus.NOT_NEEDED,
                detail = "adbd em execução e WRITE_SECURE_SETTINGS concedida.",
                attemptsUsed = env.readAttempts(),
            )
            else -> AdbdReviveResult(
                status = AdbdReviveStatus.NOT_NEEDED,
                detail = "Pronto para auto-revive (WRITE_SECURE_SETTINGS ok; init.svc.adbd=${state ?: "parado"}).",
                attemptsUsed = env.readAttempts(),
            )
        }
    }

    fun reviveIfNeeded(port: Int): AdbdReviveResult {
        AdbEndpointPolicy.validateLoopback(AdbEndpointPolicy.LOCAL_HOST, port)
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            val reason = if (safety.moving) "Veículo em movimento (SafetyGate)" else "Modo Simular ativo"
            return AdbdReviveResult(AdbdReviveStatus.BLOCKED_BY_SAFETY, reason)
        }

        val repaired = repairIfInterrupted()
        val adbdState = env.readAdbdServiceState()
        if (adbdState == "running" && transport.probePort(AdbEndpointPolicy.LOCAL_HOST, port, 800)) {
            env.resetAttempts()
            return AdbdReviveResult(
                status = AdbdReviveStatus.NOT_NEEDED,
                detail = "adbd já ativo em 127.0.0.1:$port",
                repairedInterruptedToggle = repaired,
            )
        }

        if (!env.hasWriteSecureSettings()) {
            return AdbdReviveResult(
                status = AdbdReviveStatus.NO_PERMISSION,
                detail = "Sem WRITE_SECURE_SETTINGS para alternar adb_enabled (init.svc.adbd=${adbdState ?: "desconhecido"}).",
                attemptsUsed = env.readAttempts(),
                repairedInterruptedToggle = repaired,
            )
        }

        val now = clockMs()
        val attempts = env.readAttempts()
        if (attempts >= maxAttempts) {
            return AdbdReviveResult(
                status = AdbdReviveStatus.RATE_LIMITED,
                detail = "Limite de $maxAttempts tentativas de AdbdRevive atingido.",
                attemptsUsed = attempts,
                repairedInterruptedToggle = repaired,
            )
        }

        val cooldown = if (attempts > 0) (backoffPolicy.delayForAttempt(attempts) ?: backoffPolicy.maxDelayMs) else 0L
        val elapsed = now - env.readLastAttemptMs()
        if (attempts > 0 && elapsed in 0 until cooldown) {
            val waitSec = ((cooldown - elapsed) + 999L) / 1000L
            return AdbdReviveResult(
                status = AdbdReviveStatus.RATE_LIMITED,
                detail = "Aguardando cooldown do AdbdRevive (${waitSec}s).",
                attemptsUsed = attempts,
                repairedInterruptedToggle = repaired,
            )
        }

        val nextAttempt = attempts + 1
        env.saveAttempt(nextAttempt, now)

        val releaseWakeLock = runCatching { env.acquireWakeLock(WAKELOCK_TIMEOUT_MS) }.getOrElse { {} }
        return try {
            env.setPending(true)
            val offOk = env.writeAdbEnabled("0")
            if (!offOk) {
                env.setPending(false)
                return AdbdReviveResult(
                    status = AdbdReviveStatus.ERROR,
                    detail = "Falha ao gravar adb_enabled=0",
                    attemptsUsed = nextAttempt,
                    repairedInterruptedToggle = repaired,
                )
            }
            sleeper(TOGGLE_DELAY_MS)
            val onOk = env.writeAdbEnabled("1")
            if (!onOk) {
                return AdbdReviveResult(
                    status = AdbdReviveStatus.ERROR,
                    detail = "Falha ao restaurar adb_enabled=1 (flag pending mantida para reparo)",
                    attemptsUsed = nextAttempt,
                    repairedInterruptedToggle = repaired,
                )
            }
            env.setPending(false)

            for (i in 0 until POLL_ITERATIONS) {
                if (transport.probePort(AdbEndpointPolicy.LOCAL_HOST, port, 500)) {
                    env.resetAttempts()
                    return AdbdReviveResult(
                        status = AdbdReviveStatus.REVIVED,
                        detail = "adbd reativado em 127.0.0.1:$port após ${(i + 1) * POLL_INTERVAL_MS}ms",
                        attemptsUsed = 0,
                        repairedInterruptedToggle = repaired,
                    )
                }
                if (i + 1 < POLL_ITERATIONS) {
                    sleeper(POLL_INTERVAL_MS)
                }
            }
            AdbdReviveResult(
                status = AdbdReviveStatus.PORT_STILL_CLOSED,
                detail = "adb_enabled alternado (0→1), mas 127.0.0.1:$port permaneceu fechada após 10s",
                attemptsUsed = nextAttempt,
                repairedInterruptedToggle = repaired,
            )
        } catch (t: Throwable) {
            AdbdReviveResult(
                status = AdbdReviveStatus.ERROR,
                detail = "Erro no AdbdRevive: ${t.message ?: t.javaClass.simpleName}",
                attemptsUsed = nextAttempt,
                repairedInterruptedToggle = repaired,
            )
        } finally {
            runCatching { releaseWakeLock() }
        }
    }

    companion object {
        const val PREFS_NAME = "adbd_revive"
        const val KEY_PENDING = "pending"
        const val KEY_ATTEMPTS = "attempts"
        const val KEY_LAST_ATTEMPT_MS = "last_attempt_ms"
        const val MAX_ATTEMPTS = 30
        const val TOGGLE_DELAY_MS = 400L
        const val POLL_INTERVAL_MS = 500L
        const val POLL_ITERATIONS = 20
        const val WAKELOCK_TIMEOUT_MS = 20_000L
        const val WAKELOCK_TAG = "bydmax:AdbdRevive"

        fun createAndroid(context: Context, transport: LocalAdbTransport, safetyProvider: () -> AdbSafetyStatus): AdbdReviveManager {
            val app = context.applicationContext
            val dpCtx = app.createDeviceProtectedStorageContext()
            val prefs = dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val env = object : AdbdReviveEnv {
                override fun hasWriteSecureSettings(): Boolean =
                    app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

                override fun readAdbdServiceState(): String? = AdbPortDiscovery.readAdbdServiceState()

                override fun readAdbEnabled(): String? = runCatching {
                    Settings.Global.getString(app.contentResolver, Settings.Global.ADB_ENABLED)
                }.getOrNull()

                override fun writeAdbEnabled(value: String): Boolean = runCatching {
                    Settings.Global.putString(app.contentResolver, Settings.Global.ADB_ENABLED, value)
                }.getOrDefault(false)

                override fun isPending(): Boolean = prefs.getBoolean(KEY_PENDING, false)

                override fun setPending(pending: Boolean) {
                    prefs.edit().putBoolean(KEY_PENDING, pending).commit()
                }

                override fun readAttempts(): Int = prefs.getInt(KEY_ATTEMPTS, 0)

                override fun readLastAttemptMs(): Long = prefs.getLong(KEY_LAST_ATTEMPT_MS, 0L)

                override fun saveAttempt(attempts: Int, timestampMs: Long) {
                    prefs.edit()
                        .putInt(KEY_ATTEMPTS, attempts)
                        .putLong(KEY_LAST_ATTEMPT_MS, timestampMs)
                        .apply()
                }

                override fun resetAttempts() {
                    prefs.edit()
                        .putInt(KEY_ATTEMPTS, 0)
                        .putLong(KEY_LAST_ATTEMPT_MS, 0L)
                        .apply()
                }

                override fun acquireWakeLock(timeoutMs: Long): () -> Unit {
                    val pm = app.getSystemService(PowerManager::class.java) ?: return {}
                    val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                        setReferenceCounted(false)
                    }
                    return try {
                        wl.acquire(timeoutMs)
                        val release: () -> Unit = {
                            if (wl.isHeld) runCatching { wl.release() }
                        }
                        release
                    } catch (_: Throwable) {
                        {}
                    }
                }
            }
            return AdbdReviveManager(env = env, transport = transport, safetyProvider = safetyProvider)
        }
    }
}
