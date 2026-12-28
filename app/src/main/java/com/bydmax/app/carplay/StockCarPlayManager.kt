package com.bydmax.app.carplay

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.bydmax.app.adb.AdbBootstrapManager
import com.bydmax.app.adb.AdbSafetyStatus
import com.bydmax.app.adb.AdbSession

/** Estado do CarPlay nativo da BYD (`com.byd.carplay.ui`) para o usuário 0. */
enum class StockCarPlayStatus(val label: String) {
    ACTIVE("Ativo"),
    PAUSED("Pausado"),
    MISSING("Ausente"),
}

/** Snapshot lógico local salvo antes de qualquer ação avançada ou alteração de appops. */
data class CarPlayBridgeSnapshot(
    val stockStatusBefore: StockCarPlayStatus,
    val diPlayWriteSettingsModeBefore: String? = null,
    val capturedAtMs: Long,
    val reason: String,
)

/** Persistência local leve para o snapshot lógico (sem root, sem tocar em `/data/misc/bluedroid/`). */
interface CarPlayBridgeSnapshotStore {
    fun save(snapshot: CarPlayBridgeSnapshot)
    fun load(): CarPlayBridgeSnapshot?
    fun clear()
}

class InMemoryCarPlayBridgeSnapshotStore : CarPlayBridgeSnapshotStore {
    private var snapshot: CarPlayBridgeSnapshot? = null
    override fun save(snapshot: CarPlayBridgeSnapshot) {
        this.snapshot = snapshot
    }
    override fun load(): CarPlayBridgeSnapshot? = snapshot
    override fun clear() {
        snapshot = null
    }
}

class PrefsCarPlayBridgeSnapshotStore(context: Context) : CarPlayBridgeSnapshotStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun save(snapshot: CarPlayBridgeSnapshot) {
        prefs.edit()
            .putString(KEY_STOCK_STATUS, snapshot.stockStatusBefore.name)
            .putString(KEY_WRITE_SETTINGS_MODE, snapshot.diPlayWriteSettingsModeBefore)
            .putLong(KEY_CAPTURED_AT, snapshot.capturedAtMs)
            .putString(KEY_REASON, snapshot.reason)
            .apply()
    }

    override fun load(): CarPlayBridgeSnapshot? {
        val statusRaw = prefs.getString(KEY_STOCK_STATUS, null) ?: return null
        val status = runCatching { StockCarPlayStatus.valueOf(statusRaw) }.getOrNull() ?: return null
        val capturedAt = prefs.getLong(KEY_CAPTURED_AT, 0L)
        if (capturedAt <= 0L) return null
        return CarPlayBridgeSnapshot(
            stockStatusBefore = status,
            diPlayWriteSettingsModeBefore = prefs.getString(KEY_WRITE_SETTINGS_MODE, null),
            capturedAtMs = capturedAt,
            reason = prefs.getString(KEY_REASON, null).orEmpty(),
        )
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "bydmax_carplay_bridge_snapshot"
        private const val KEY_STOCK_STATUS = "stock_status_before"
        private const val KEY_WRITE_SETTINGS_MODE = "diplay_write_settings_before"
        private const val KEY_CAPTURED_AT = "captured_at_ms"
        private const val KEY_REASON = "reason"
    }
}

/** Resultado estruturado de uma operação ADB da ponte CarPlay. */
data class CarPlayActionResult(
    val success: Boolean,
    val commandExecuted: String = "",
    val fallbackExecuted: Boolean = false,
    val message: String,
    val commandsExecuted: List<String> = emptyList(),
)

/**
 * Gerenciador offline do CarPlay nativo da BYD (`com.byd.carplay.ui`) via camada ADB da 0.7.5.
 *
 * Regras de segurança:
 * - Nunca toca em `/system`, `/data/misc/bluedroid/` nem apaga APKs de fábrica.
 * - Pausa apenas para o usuário 0 após `am force-stop com.byd.carplay.ui` (evitando
 *   `SQLITE_READONLY_DBMOVED` com o processo vivo).
 * - "Restaurar CarPlay original" encerra o DiPlay (libera RFCOMM/iAP2), restaura e reativa
 *   `com.byd.carplay.ui`, reinicia seu processo limpo e cicla o Bluetooth sem apagar pareamentos.
 * - Não altera a camada ADB da 0.7.5 nem acessa a internet.
 */
class StockCarPlayManager(
    private val sessionProvider: () -> AdbSession,
    private val safetyProvider: () -> AdbSafetyStatus = { AdbSafetyStatus(moving = false, simulation = false) },
    private val snapshotStore: CarPlayBridgeSnapshotStore? = null,
    private val sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val prepareHandoverToStock: (() -> Boolean)? = null,
) {
    /**
     * Pausa `com.byd.carplay.ui` para o usuário 0 de forma reversível (ação avançada).
     * Sempre salva um snapshot lógico antes e executa `am force-stop` antes do `pm uninstall -k`.
     */
    fun pauseStockCarPlay(currentStatus: StockCarPlayStatus = StockCarPlayStatus.ACTIVE): CarPlayActionResult {
        safetyBlockMessage(safetyProvider())?.let { return CarPlayActionResult(false, message = it) }
        val executed = mutableListOf<String>()

        captureSnapshot(reason = "pause_stock_carplay", stockStatus = currentStatus, executed = executed)

        val forceStopCmd = buildForceStopCommand(STOCK_CARPLAY_PACKAGE)
        executed.add(forceStopCmd)
        runSafe(forceStopCmd)

        val command = buildPauseCommand()
        executed.add(command)
        val res = runSafe(command)
        val ok = isShellCommandOk(res.exitCode, res.stdout, res.stderr, requireSuccessToken = false)
        return CarPlayActionResult(
            success = ok,
            commandExecuted = command,
            message = if (ok) {
                "CarPlay nativo pausado para o usuário 0 (reversível). " +
                    "Nota: o serviço carplayserv (root) continua ativo até reiniciar a multimídia."
            } else {
                "Falha ao pausar CarPlay nativo: ${describeFailure(res.exitCode, res.stdout, res.stderr)}"
            },
            commandsExecuted = executed,
        )
    }

    /**
     * Fluxo seguro "Restaurar CarPlay original":
     * 1) `am force-stop com.shihab.diplay` (libera canais RFCOMM/iAP2 concorrentes)
     * 2) `cmd package install-existing --user 0 com.byd.carplay.ui` (fallback: `pm install-existing`)
     * 3) `pm enable --user 0 com.byd.carplay.ui`
     * 4) `am force-stop com.byd.carplay.ui` (reinício limpo do processo)
     * 5) `svc bluetooth disable` -> aguarda 3 s -> `svc bluetooth enable` (sem apagar pareamentos)
     */
    fun restoreStockCarPlay(): CarPlayActionResult {
        safetyBlockMessage(safetyProvider())?.let { return CarPlayActionResult(false, message = it) }
        val executed = mutableListOf<String>()

        // 0. Avisa o CarPlay Atualizado (IPC) antes da restauração, se o gancho estiver registrado.
        runCatching { prepareHandoverToStock?.invoke() }

        // 1. Encerra DiPlay para liberar qualquer socket RFCOMM/iAP2 concorrente (best-effort).
        val stopDiPlayCmd = buildForceStopCommand(DIPLAY_PACKAGE)
        executed.add(stopDiPlayCmd)
        runSafe(stopDiPlayCmd)

        // 2. Restaura com.byd.carplay.ui para o usuário 0 com fallback `pm`.
        val primaryCmd = buildRestoreCommand()
        executed.add(primaryCmd)
        val primaryRes = runSafe(primaryCmd)
        val usedFallback: Boolean
        val restoreCmdExecuted: String
        val restoreOk: Boolean
        val restoreFailureDetail: String

        if (isShellCommandOk(primaryRes.exitCode, primaryRes.stdout, primaryRes.stderr, requireSuccessToken = false)) {
            usedFallback = false
            restoreCmdExecuted = primaryCmd
            restoreOk = true
            restoreFailureDetail = ""
        } else {
            val fallbackCmd = buildRestoreFallbackCommand()
            executed.add(fallbackCmd)
            val fallbackRes = runSafe(fallbackCmd)
            usedFallback = true
            restoreCmdExecuted = fallbackCmd
            restoreOk = isShellCommandOk(fallbackRes.exitCode, fallbackRes.stdout, fallbackRes.stderr, requireSuccessToken = false)
            restoreFailureDetail = if (restoreOk) "" else describeFailure(fallbackRes.exitCode, fallbackRes.stdout, fallbackRes.stderr)
        }

        if (!restoreOk) {
            return CarPlayActionResult(
                success = false,
                commandExecuted = restoreCmdExecuted,
                fallbackExecuted = usedFallback,
                message = "Falha ao restaurar CarPlay nativo: $restoreFailureDetail. " +
                    REBOOT_HINT,
                commandsExecuted = executed,
            )
        }

        // 3. Garante que o pacote não ficou desabilitado.
        val enableCmd = buildEnableCommand()
        executed.add(enableCmd)
        runSafe(enableCmd)

        // 4. Força reinício limpo do processo do CarPlay nativo.
        val restartStockCmd = buildForceStopCommand(STOCK_CARPLAY_PACKAGE)
        executed.add(restartStockCmd)
        runSafe(restartStockCmd)

        // 5. Cicla a pilha Bluetooth sem apagar dispositivos pareados.
        val btDisableCmd = buildBluetoothDisableCommand()
        executed.add(btDisableCmd)
        val btDisableRes = runSafe(btDisableCmd)
        sleepMs(BLUETOOTH_CYCLE_DELAY_MS)
        val btEnableCmd = buildBluetoothEnableCommand()
        executed.add(btEnableCmd)
        val btEnableRes = runSafe(btEnableCmd)
        val btCycled = btDisableRes.isSuccess && btEnableRes.isSuccess

        val fallbackNote = if (usedFallback) " (via fallback pm)" else ""
        val btNote = if (btCycled) {
            "DiPlay encerrado e Bluetooth reiniciado (pareamentos mantidos)."
        } else {
            "Atenção: não foi possível reiniciar o Bluetooth automaticamente."
        }
        return CarPlayActionResult(
            success = true,
            commandExecuted = restoreCmdExecuted,
            fallbackExecuted = usedFallback,
            message = "CarPlay original restaurado$fallbackNote. $btNote $REBOOT_HINT",
            commandsExecuted = executed,
        )
    }

    /** Concede `WRITE_SETTINGS` ao DiPlay (`com.shihab.diplay`) salvando antes o estado lógico atual. */
    fun grantDiPlayWriteSettings(currentStatus: StockCarPlayStatus = StockCarPlayStatus.ACTIVE): CarPlayActionResult {
        safetyBlockMessage(safetyProvider())?.let { return CarPlayActionResult(false, message = it) }
        val executed = mutableListOf<String>()

        captureSnapshot(reason = "grant_write_settings", stockStatus = currentStatus, executed = executed)

        val command = buildGrantWriteSettingsCommand()
        executed.add(command)
        val res = runSafe(command)
        val ok = res.isSuccess
        return CarPlayActionResult(
            success = ok,
            commandExecuted = command,
            message = if (ok) {
                "Permissão WRITE_SETTINGS concedida ao DiPlay."
            } else {
                "Falha ao conceder WRITE_SETTINGS ao DiPlay: ${describeFailure(res.exitCode, res.stdout, res.stderr)}"
            },
            commandsExecuted = executed,
        )
    }

    private fun captureSnapshot(
        reason: String,
        stockStatus: StockCarPlayStatus,
        executed: MutableList<String>,
    ) {
        val store = snapshotStore ?: return
        val readModeCmd = buildReadWriteSettingsCommand()
        executed.add(readModeCmd)
        val modeRes = runSafe(readModeCmd)
        val mode = if (modeRes.exitCode == 0) parseAppOpsMode(modeRes.stdout) else null
        store.save(
            CarPlayBridgeSnapshot(
                stockStatusBefore = stockStatus,
                diPlayWriteSettingsModeBefore = mode,
                capturedAtMs = clockMs(),
                reason = reason,
            ),
        )
    }

    private fun runSafe(command: String) = try {
        sessionProvider().runShell(command, SHELL_TIMEOUT_MS)
    } catch (t: Throwable) {
        com.bydmax.app.adb.AdbShellResult(
            exitCode = -1,
            stderr = t.message ?: t.javaClass.simpleName,
        )
    }

    companion object {
        const val STOCK_CARPLAY_PACKAGE = "com.byd.carplay.ui"
        const val DIPLAY_PACKAGE = "com.shihab.diplay"
        const val TARGET_USER_ID = 0
        const val SHELL_TIMEOUT_MS = 15_000
        const val BLUETOOTH_CYCLE_DELAY_MS = 3_000L
        const val FLAG_INSTALLED = 0x00800000 // ApplicationInfo.FLAG_INSTALLED (8388608)
        const val REBOOT_HINT = "Se ainda não conectar, reinicie a multimídia (segure o botão de volume) para reiniciar o serviço carplayserv."

        fun buildForceStopCommand(pkg: String): String = "am force-stop $pkg"

        fun buildPauseCommand(
            pkg: String = STOCK_CARPLAY_PACKAGE,
            userId: Int = TARGET_USER_ID,
        ): String = "pm uninstall -k --user $userId $pkg"

        fun buildRestoreCommand(
            pkg: String = STOCK_CARPLAY_PACKAGE,
            userId: Int = TARGET_USER_ID,
        ): String = "cmd package install-existing --user $userId $pkg"

        fun buildRestoreFallbackCommand(
            pkg: String = STOCK_CARPLAY_PACKAGE,
            userId: Int = TARGET_USER_ID,
        ): String = "pm install-existing --user $userId $pkg"

        fun buildEnableCommand(
            pkg: String = STOCK_CARPLAY_PACKAGE,
            userId: Int = TARGET_USER_ID,
        ): String = "pm enable --user $userId $pkg"

        fun buildBluetoothDisableCommand(): String = "svc bluetooth disable"

        fun buildBluetoothEnableCommand(): String = "svc bluetooth enable"

        fun buildReadWriteSettingsCommand(
            pkg: String = DIPLAY_PACKAGE,
        ): String = "appops get $pkg WRITE_SETTINGS"

        fun buildGrantWriteSettingsCommand(
            pkg: String = DIPLAY_PACKAGE,
        ): String = "appops set $pkg WRITE_SETTINGS allow"

        /**
         * Parser puro do modo atual retornado por `appops get <pkg> WRITE_SETTINGS`.
         * Exemplos: `"WRITE_SETTINGS: allow; time=+2m ago"` ou `"No operations.\nDefault mode: default"`.
         */
        fun parseAppOpsMode(output: String): String? {
            val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val opLine = lines.firstOrNull { it.startsWith("WRITE_SETTINGS:", ignoreCase = true) }
            if (opLine != null) {
                val afterColon = opLine.substringAfter(":").trim()
                val mode = afterColon.substringBefore(";").trim().lowercase()
                if (mode.isNotEmpty()) return mode
            }
            val defaultLine = lines.firstOrNull { it.startsWith("Default mode:", ignoreCase = true) }
            if (defaultLine != null) {
                val mode = defaultLine.substringAfter(":").trim().lowercase()
                if (mode.isNotEmpty()) return mode
            }
            return null
        }

        /**
         * Parser puro de estado a partir dos metadados retornados por `PackageManager`
         * com `MATCH_UNINSTALLED_PACKAGES` (8192).
         */
        fun parseStatusFromPackageFlags(
            foundWithUninstalledFlag: Boolean,
            applicationFlags: Int,
        ): StockCarPlayStatus {
            if (!foundWithUninstalledFlag) return StockCarPlayStatus.MISSING
            val installedForUser0 = (applicationFlags and FLAG_INSTALLED) != 0
            return if (installedForUser0) StockCarPlayStatus.ACTIVE else StockCarPlayStatus.PAUSED
        }

        /**
         * Parser puro de estado a partir de saídas de `pm list packages --user 0` e
         * `pm list packages -u --user 0` (útil em fallback ADB ou testes JVM).
         */
        fun parseStatusFromPmList(
            installedPackagesOutput: String,
            includingUninstalledOutput: String,
            pkg: String = STOCK_CARPLAY_PACKAGE,
        ): StockCarPlayStatus {
            val targetLine = "package:$pkg"
            val isInstalled = installedPackagesOutput.lineSequence().any { it.trim() == targetLine }
            if (isInstalled) return StockCarPlayStatus.ACTIVE
            val existsUninstalled = includingUninstalledOutput.lineSequence().any { it.trim() == targetLine }
            return if (existsUninstalled) StockCarPlayStatus.PAUSED else StockCarPlayStatus.MISSING
        }

        @Suppress("DEPRECATION")
        fun detectStatus(context: Context): StockCarPlayStatus {
            val pm = context.packageManager
            return try {
                val info = pm.getPackageInfo(STOCK_CARPLAY_PACKAGE, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                val appInfo: ApplicationInfo? = info.applicationInfo
                if (appInfo == null) {
                    StockCarPlayStatus.MISSING
                } else {
                    parseStatusFromPackageFlags(
                        foundWithUninstalledFlag = true,
                        applicationFlags = appInfo.flags,
                    )
                }
            } catch (_: PackageManager.NameNotFoundException) {
                StockCarPlayStatus.MISSING
            } catch (_: Throwable) {
                StockCarPlayStatus.MISSING
            }
        }

        fun createAndroid(
            context: Context,
            snapshotStore: CarPlayBridgeSnapshotStore? = null,
        ): StockCarPlayManager {
            val app = context.applicationContext
            return StockCarPlayManager(
                sessionProvider = { AdbBootstrapManager.session(app) },
                safetyProvider = { AdbBootstrapManager.currentSafetyStatus() },
                snapshotStore = snapshotStore ?: PrefsCarPlayBridgeSnapshotStore(app),
            )
        }

        internal fun isShellCommandOk(
            exitCode: Int,
            stdout: String,
            stderr: String,
            requireSuccessToken: Boolean,
        ): Boolean {
            if (exitCode != 0) return false
            val combined = "$stdout\n$stderr"
            if (combined.contains("Failure", ignoreCase = true) ||
                combined.contains("Exception", ignoreCase = true) ||
                combined.contains("Unknown package", ignoreCase = true)
            ) {
                return false
            }
            return if (requireSuccessToken) combined.contains("Success", ignoreCase = true) else true
        }

        private fun safetyBlockMessage(safety: AdbSafetyStatus): String? = when {
            safety.simulation -> "Ação bloqueada em modo Simular."
            safety.moving -> "Ação bloqueada com veículo em movimento (estacione em P)."
            else -> null
        }

        private fun describeFailure(exitCode: Int, stdout: String, stderr: String): String {
            val detail = listOf(stderr.trim(), stdout.trim()).firstOrNull { it.isNotEmpty() }.orEmpty()
            return if (detail.isNotEmpty()) "exit=$exitCode ($detail)" else "exit=$exitCode"
        }
    }
}
