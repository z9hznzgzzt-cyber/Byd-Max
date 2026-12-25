package com.bydmax.app.carplay

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.bydmax.app.adb.AdbBootstrapManager
import com.bydmax.app.adb.AdbBootstrapState
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Metadados do app externo DiPlay (`com.shihab.diplay`). */
data class DiPlayAppInfo(
    val installed: Boolean = false,
    val versionName: String? = null,
    val versionCode: Long? = null,
) {
    fun displayLabel(): String {
        if (!installed) return "Não instalado"
        val ver = versionName?.takeIf { it.isNotBlank() } ?: "sem versão"
        val code = versionCode?.let { " ($it)" }.orEmpty()
        return "Instalado · $ver$code"
    }
}

/** Snapshot reativo exibido em `CarPlayBridgeScreen`. */
data class CarPlayBridgeState(
    val adbConnected: Boolean = false,
    val adbStatusLabel: String = "Desconectado",
    val adbPort: Int = 5555,
    val stockCarPlayStatus: StockCarPlayStatus = StockCarPlayStatus.MISSING,
    val diPlay: DiPlayAppInfo = DiPlayAppInfo(),
    val bluetoothInhibitStatus: BluetoothInhibitStatus = BluetoothInhibitStatus.UnsupportedApi29(29),
    val appleCarPlayModeActive: Boolean = false,
    val lastSnapshot: CarPlayBridgeSnapshot? = null,
    val busy: Boolean = false,
    val lastMessage: String? = null,
    val lastError: String? = null,
)

/**
 * Gerenciador da ponte opcional para Apple CarPlay via DiPlay (`com.shihab.diplay`).
 *
 * - 100% offline, zero download de APK, zero GPL-3.0, zero chaves MFi, zero GMS.
 * - Quando o modo `APPLE_CARPLAY` é ativado, cede de forma limpa o controle do cluster
 *   (liberando `Presentation`/watchdog sem disputar `mDisplayId=1` / `AutoContainer`).
 */
class DiPlayBridgeManager(
    private val stockCarPlayManager: StockCarPlayManager,
    private val bluetoothInhibitor: CarPlayBluetoothInhibitor,
    private val diPlayInfoProvider: () -> DiPlayAppInfo,
    private val stockStatusProvider: () -> StockCarPlayStatus,
    private val adbStatusProvider: () -> Triple<Boolean, String, Int>,
    private val appleCarPlayModeProvider: () -> Boolean,
    private val launchDiPlayAction: () -> Boolean,
    private val yieldClusterAction: (reason: String) -> Unit,
    private val snapshotProvider: () -> CarPlayBridgeSnapshot? = { null },
    private val executor: ExecutorService? = null,
) {
    private val _state = MutableStateFlow(CarPlayBridgeState())
    val state: StateFlow<CarPlayBridgeState> = _state.asStateFlow()

    fun refresh() {
        val (adbConnected, adbLabel, adbPort) = adbStatusProvider()
        val stockStatus = stockStatusProvider()
        val diPlay = diPlayInfoProvider()
        val btStatus = bluetoothInhibitor.checkAvailability()
        val carPlayMode = appleCarPlayModeProvider()
        _state.value = _state.value.copy(
            adbConnected = adbConnected,
            adbStatusLabel = adbLabel,
            adbPort = adbPort,
            stockCarPlayStatus = stockStatus,
            diPlay = diPlay,
            bluetoothInhibitStatus = btStatus,
            appleCarPlayModeActive = carPlayMode,
            lastSnapshot = snapshotProvider(),
        )
    }

    /** Ativa o modo `APPLE_CARPLAY`, liberando a projeção própria do BYD Max para o DiPlay. */
    fun activateAppleCarPlayMode(reason: String = "apple_carplay_handoff") {
        yieldClusterAction(reason)
        _state.value = _state.value.copy(
            appleCarPlayModeActive = true,
            lastMessage = "Projeção própria do cluster liberada para o DiPlay.",
            lastError = null,
        )
    }

    fun pauseStockCarPlayAsync() {
        val currentStatus = stockStatusProvider()
        runAction("Encerrando e pausando CarPlay nativo…") {
            stockCarPlayManager.pauseStockCarPlay(currentStatus)
        }
    }

    fun restoreStockCarPlayAsync() {
        runAction("Restaurando CarPlay original e reiniciando Bluetooth…") {
            stockCarPlayManager.restoreStockCarPlay()
        }
    }

    fun grantDiPlayWriteSettingsAsync() {
        val currentStatus = stockStatusProvider()
        runAction("Concedendo WRITE_SETTINGS ao DiPlay…") {
            stockCarPlayManager.grantDiPlayWriteSettings(currentStatus)
        }
    }

    /** Abre o app externo DiPlay (`com.shihab.diplay`) após ceder o cluster, se instalado. */
    fun openDiPlay(): Boolean {
        val info = diPlayInfoProvider()
        if (!info.installed) {
            _state.value = _state.value.copy(
                diPlay = info,
                lastError = "DiPlay ($DIPLAY_PACKAGE) não está instalado nesta central.",
                lastMessage = null,
            )
            return false
        }
        yieldClusterAction("open_diplay")
        val opened = runCatching { launchDiPlayAction() }.getOrDefault(false)
        _state.value = _state.value.copy(
            diPlay = info,
            appleCarPlayModeActive = opened || _state.value.appleCarPlayModeActive,
            lastMessage = if (opened) "DiPlay aberto. O BYD Max liberou o cluster." else null,
            lastError = if (opened) null else "Não foi possível abrir o DiPlay ($DIPLAY_PACKAGE).",
        )
        return opened
    }

    private fun runAction(progressLabel: String, action: () -> CarPlayActionResult) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, lastMessage = progressLabel, lastError = null)
        val task = Runnable {
            val result = action()
            val (adbConnected, adbLabel, adbPort) = adbStatusProvider()
            _state.value = _state.value.copy(
                adbConnected = adbConnected,
                adbStatusLabel = adbLabel,
                adbPort = adbPort,
                stockCarPlayStatus = stockStatusProvider(),
                diPlay = diPlayInfoProvider(),
                bluetoothInhibitStatus = bluetoothInhibitor.checkAvailability(),
                lastSnapshot = snapshotProvider(),
                busy = false,
                lastMessage = if (result.success) result.message else null,
                lastError = if (result.success) null else result.message,
            )
        }
        if (executor != null) {
            executor.execute(task)
        } else {
            task.run()
        }
    }

    companion object {
        const val DIPLAY_PACKAGE = StockCarPlayManager.DIPLAY_PACKAGE
        private val lock = Any()

        @Volatile
        private var instance: DiPlayBridgeManager? = null

        @JvmStatic
        fun shared(context: Context): DiPlayBridgeManager {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: createAndroid(context.applicationContext).also { instance = it }
            }
        }

        private fun createAndroid(app: Context): DiPlayBridgeManager {
            val snapshotStore = PrefsCarPlayBridgeSnapshotStore(app)
            val stockManager = StockCarPlayManager.createAndroid(app, snapshotStore = snapshotStore)
            val btInhibitor = CarPlayBluetoothInhibitor.createAndroid(app)
            val bgExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "bydmax-carplay-bridge").apply { isDaemon = true }
            }
            return DiPlayBridgeManager(
                stockCarPlayManager = stockManager,
                bluetoothInhibitor = btInhibitor,
                diPlayInfoProvider = { detectDiPlay(app) },
                stockStatusProvider = { StockCarPlayManager.detectStatus(app) },
                adbStatusProvider = {
                    val snap = AdbBootstrapManager.repository(app).snapshot()
                    val connected = snap.state == AdbBootstrapState.CONNECTED
                    Triple(connected, formatAdbState(snap.state), snap.port)
                },
                appleCarPlayModeProvider = {
                    ClusterEngineRuntime.shared(app).orchestrator.currentState().mode == ClusterMode.APPLE_CARPLAY
                },
                launchDiPlayAction = {
                    val launchIntent = app.packageManager.getLaunchIntentForPackage(DIPLAY_PACKAGE)
                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (launchIntent != null) {
                        app.startActivity(launchIntent)
                        true
                    } else {
                        false
                    }
                },
                yieldClusterAction = { reason ->
                    ClusterEngineRuntime.shared(app).yieldForAppleCarPlayAsync(reason)
                },
                snapshotProvider = { snapshotStore.load() },
                executor = bgExecutor,
            ).also { it.refresh() }
        }

        private fun formatAdbState(state: AdbBootstrapState): String = when (state) {
            AdbBootstrapState.IDLE -> "Inativo"
            AdbBootstrapState.PROBING_PORT -> "Sondando porta…"
            AdbBootstrapState.AWAITING_AUTH -> "Aguardando autorização"
            AdbBootstrapState.CONNECTED -> "Conectado"
            AdbBootstrapState.NEEDS_MANUAL_ENABLE -> "Ativação manual necessária"
            AdbBootstrapState.ERROR -> "Erro"
        }

        @Suppress("DEPRECATION")
        fun detectDiPlay(context: Context): DiPlayAppInfo {
            return try {
                val info = context.packageManager.getPackageInfo(DIPLAY_PACKAGE, 0)
                val code = if (Build.VERSION.SDK_INT >= 28) {
                    info.longVersionCode
                } else {
                    info.versionCode.toLong()
                }
                DiPlayAppInfo(
                    installed = true,
                    versionName = info.versionName,
                    versionCode = code,
                )
            } catch (_: PackageManager.NameNotFoundException) {
                DiPlayAppInfo(installed = false)
            } catch (_: Throwable) {
                DiPlayAppInfo(installed = false)
            }
        }
    }
}
