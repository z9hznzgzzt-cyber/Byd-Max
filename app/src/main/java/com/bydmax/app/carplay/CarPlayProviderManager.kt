package com.bydmax.app.carplay

import android.content.Context
import android.content.Intent
import android.view.Surface
import com.bydmax.app.adb.AdbBootstrapManager
import com.bydmax.app.adb.AdbBootstrapState
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Pop-ups obrigatórios do fluxo multi-provedor da `0.7.7`. */
sealed class CarPlayDialog {
    /**
     * Exibido ao trocar de `CarPlay Nativo` para `CarPlay Atualizado` ou `Outros`,
     * ou ao conectar pela 1ª vez a um app alternativo com o nativo ainda ativo.
     */
    data class ConfirmHideNativeOnSwitch(
        val targetType: CarPlayProviderType,
        val isFirstConnect: Boolean = false,
        val otherPackage: String? = null,
        val otherLabel: String? = null,
    ) : CarPlayDialog()

    /**
     * Exibido ao tocar em `Ocultar CarPlay Original`, detalhando efeitos e pedindo
     * confirmação de ciência antes de acionar `StockCarPlayManager`.
     */
    data object ConfirmHideNativeExplain : CarPlayDialog()

    /**
     * Exibido ao trocar de um provedor alternativo (`CarPlay Atualizado` / `Outros`)
     * de volta para `CarPlay Nativo`.
     */
    data object ConfirmRestoreNativeOnSwitch : CarPlayDialog()
}

/** Snapshot reativo completo exibido em `CarPlayBridgeScreen` (v0.7.7). */
data class CarPlayProviderUiState(
    val selection: CarPlayProviderSelection = CarPlayProviderSelection(),
    val updatedAppInstalled: Boolean = false,
    val updatedAppVersion: String? = null,
    val otherApps: List<InstalledCarPlayApp> = emptyList(),
    val adbConnected: Boolean = false,
    val adbStatusLabel: String = "Desconectado",
    val adbPort: Int = 5555,
    val stockCarPlayStatus: StockCarPlayStatus = StockCarPlayStatus.MISSING,
    val bluetoothInhibitStatus: BluetoothInhibitStatus = BluetoothInhibitStatus.UnsupportedApi29(29),
    val appleCarPlayModeActive: Boolean = false,
    val lastSnapshot: CarPlayBridgeSnapshot? = null,
    val hasSwitchedFromNative: Boolean = false,
    val hasConnectedAlternative: Boolean = false,
    val hasHiddenNative: Boolean = false,
    val hideNativeOfferDismissed: Boolean = false,
    val companionConnection: CompanionConnectionState = CompanionConnectionState.UNBOUND,
    val companionCapabilities: CompanionCapabilities? = null,
    val companionSession: CompanionSessionState = CompanionSessionState(),
    val companionTurn: CompanionTurnMetadata = CompanionTurnMetadata(),
    val companionNowPlaying: CompanionNowPlaying = CompanionNowPlaying(),
    val companionWarning: CompanionHealthWarning? = null,
    val companionConfig: CompanionConfig = CompanionConfig(),
    val pendingReconnectChanges: Boolean = false,
    val pendingReconnectFields: List<String> = emptyList(),
    val centralScreenInches: Double = CarPlayPhysicalWidthMapper.DEFAULT_SCREEN_INCHES,
    val activeDialog: CarPlayDialog? = null,
    val busy: Boolean = false,
    val lastMessage: String? = null,
    val lastError: String? = null,
) {
    /** Modo de integração atual: `Nativo`, `Integrado` ou `App externo`. */
    val integrationMode: CarPlayIntegrationMode
        get() = when (selection.type) {
            CarPlayProviderType.NATIVE -> CarPlayIntegrationMode.NATIVE
            CarPlayProviderType.UPDATED -> if (companionConnection == CompanionConnectionState.CONNECTED) {
                CarPlayIntegrationMode.INTEGRATED
            } else {
                CarPlayIntegrationMode.EXTERNAL_HANDOFF
            }
            CarPlayProviderType.OTHER -> CarPlayIntegrationMode.EXTERNAL_HANDOFF
        }

    val isIntegrated: Boolean
        get() = selection.type == CarPlayProviderType.UPDATED &&
            companionConnection == CompanionConnectionState.CONNECTED

    /**
     * Botão `Restaurar CarPlay Original` sempre visível no fim da tela:
     * habilitado apenas quando o usuário tiver trocado o CarPlay ou ocultado o nativo;
     * desabilitado (cinza) quando estiver no CarPlay Nativo original intacto.
     */
    val isRestoreOriginalEnabled: Boolean
        get() = !busy && (
            selection.type != CarPlayProviderType.NATIVE ||
                hasSwitchedFromNative ||
                hasHiddenNative ||
                stockCarPlayStatus == StockCarPlayStatus.PAUSED
            )

    /** Botão `Ocultar CarPlay Original` aparece quando o nativo segue ativo e o usuário recusou ocultar ou usa alternativo. */
    val showHideNativeButton: Boolean
        get() = stockCarPlayStatus == StockCarPlayStatus.ACTIVE && (
            hideNativeOfferDismissed ||
                (selection.type != CarPlayProviderType.NATIVE && !hasHiddenNative)
            )

    val isDiPlaySelected: Boolean
        get() = selection.type == CarPlayProviderType.OTHER &&
            selection.resolvedPackage() == CarPlayProviders.DIPLAY_PACKAGE
}

/**
 * Orquestrador multi-provedor da `0.7.7` entre:
 * - `CarPlay Nativo` (`com.byd.carplay.ui`)
 * - `CarPlay Atualizado` (`com.bydmax.carplay`, IPC `ICarPlayBridgeV1`)
 * - `Outros` (`com.shihab.diplay` ou app instalado escolhido pelo usuário, handoff simples)
 */
class CarPlayProviderManager(
    private val preferencesStore: CarPlayProviderPreferencesStore,
    private val companionClient: CarPlayCompanionClient,
    private val stockCarPlayManager: StockCarPlayManager,
    private val bluetoothInhibitor: CarPlayBluetoothInhibitor,
    private val stockStatusProvider: () -> StockCarPlayStatus,
    private val updatedAppInfoProvider: () -> InstalledCarPlayApp?,
    private val otherAppsProvider: () -> List<InstalledCarPlayApp>,
    private val adbStatusProvider: () -> Triple<Boolean, String, Int>,
    private val appleCarPlayModeProvider: () -> Boolean,
    private val launchPackageAction: (packageName: String) -> Boolean,
    private val yieldClusterAction: (reason: String) -> Unit,
    private val snapshotProvider: () -> CarPlayBridgeSnapshot? = { null },
    private val centralScreenInchesProvider: () -> Double = { CarPlayPhysicalWidthMapper.DEFAULT_SCREEN_INCHES },
    private val executor: ExecutorService? = null,
) {
    private val _uiState = MutableStateFlow(
        CarPlayProviderUiState(centralScreenInches = centralScreenInchesProvider()),
    )
    val uiState: StateFlow<CarPlayProviderUiState> = _uiState.asStateFlow()

    @Volatile
    private var activeSessionBaselineConfig: CompanionConfig? = null

    @Volatile
    private var pendingClusterSurface: Surface? = null

    @Volatile
    private var pendingClusterWidthPx: Int = 0

    @Volatile
    private var pendingClusterHeightPx: Int = 0

    @Volatile
    private var pendingClusterDpi: Int = 320

    @Volatile
    private var pendingClusterTarget: CompanionClusterTarget? = null

    @Volatile
    private var lastReplayedClusterSurface: Surface? = null

    init {
        companionClient.setStateObserver { syncCompanionFlows() }
    }

    /** Sincroniza todos os metadados locais e do cliente IPC com o `uiState`. */
    fun refresh() {
        val selection = preferencesStore.loadSelection()
        val (adbConnected, adbLabel, adbPort) = adbStatusProvider()
        val stockStatus = stockStatusProvider()
        val updatedApp = updatedAppInfoProvider()
        val otherApps = otherAppsProvider()
        val btStatus = bluetoothInhibitor.checkAvailability()
        val carPlayMode = appleCarPlayModeProvider()

        if (selection.type == CarPlayProviderType.UPDATED && !companionClient.isConnected) {
            companionClient.bind()
        } else if (selection.type == CarPlayProviderType.UPDATED && companionClient.isConnected) {
            companionClient.refreshSnapshot()
        }

        _uiState.value = _uiState.value.copy(
            selection = selection,
            updatedAppInstalled = updatedApp != null,
            updatedAppVersion = updatedApp?.versionName,
            otherApps = otherApps,
            adbConnected = adbConnected,
            adbStatusLabel = adbLabel,
            adbPort = adbPort,
            stockCarPlayStatus = stockStatus,
            bluetoothInhibitStatus = btStatus,
            appleCarPlayModeActive = carPlayMode,
            lastSnapshot = snapshotProvider(),
            hasSwitchedFromNative = preferencesStore.hasSwitchedFromNative(),
            hasConnectedAlternative = preferencesStore.hasConnectedAlternative(),
            hasHiddenNative = preferencesStore.hasHiddenNative() || stockStatus == StockCarPlayStatus.PAUSED,
            hideNativeOfferDismissed = preferencesStore.hideNativeOfferDismissed(),
            companionConnection = companionClient.connectionState.value,
            companionCapabilities = companionClient.capabilities.value,
            companionSession = companionClient.sessionState.value,
            companionTurn = companionClient.turnMetadata.value,
            companionNowPlaying = companionClient.nowPlaying.value,
            companionWarning = companionClient.healthWarning.value,
            companionConfig = companionClient.config.value,
            pendingReconnectChanges = resolvePendingReconnect(
                session = companionClient.sessionState.value,
                currentConfig = companionClient.config.value,
            ).first,
            pendingReconnectFields = resolvePendingReconnect(
                session = companionClient.sessionState.value,
                currentConfig = companionClient.config.value,
            ).second,
            centralScreenInches = centralScreenInchesProvider(),
        )
    }

    /** Re-sincroniza apenas os `StateFlow`s emitidos pelo `CarPlayCompanionClient`. */
    fun syncCompanionFlows() {
        if (companionClient.isConnected) {
            replayPendingClusterBindingIfNeeded()
        } else {
            lastReplayedClusterSurface = null
        }
        val session = companionClient.sessionState.value
        val cfg = companionClient.config.value
        if (session.isActiveOrConnecting && activeSessionBaselineConfig == null) {
            activeSessionBaselineConfig = cfg
        } else if (!session.isActiveOrConnecting) {
            activeSessionBaselineConfig = null
        }
        val (pending, fields) = resolvePendingReconnect(session, cfg)
        _uiState.value = _uiState.value.copy(
            companionConnection = companionClient.connectionState.value,
            companionCapabilities = companionClient.capabilities.value,
            companionSession = session,
            companionTurn = companionClient.turnMetadata.value,
            companionNowPlaying = companionClient.nowPlaying.value,
            companionWarning = companionClient.healthWarning.value,
            companionConfig = cfg,
            pendingReconnectChanges = pending,
            pendingReconnectFields = fields,
        )
    }

    private fun resolvePendingReconnect(
        session: CompanionSessionState,
        currentConfig: CompanionConfig,
    ): Pair<Boolean, List<String>> {
        if (!session.isActiveOrConnecting) return false to emptyList()
        if (session.pendingReconnectChanges) {
            return true to session.pendingReconnectFields
        }
        val baseline = activeSessionBaselineConfig ?: return false to emptyList()
        val localDiff = CarPlayReconnectHelper.changedVideoFields(baseline, currentConfig)
        return localDiff.isNotEmpty() to localDiff
    }

    /** Solicita troca para um dos 3 provedores, abrindo os pop-ups obrigatórios quando aplicável. */
    fun onSelectProvider(targetType: CarPlayProviderType) {
        val current = _uiState.value.selection
        if (current.type == targetType) return

        val stockStatus = stockStatusProvider()
        when {
            current.type == CarPlayProviderType.NATIVE &&
                targetType != CarPlayProviderType.NATIVE &&
                stockStatus == StockCarPlayStatus.ACTIVE -> {
                _uiState.value = _uiState.value.copy(
                    stockCarPlayStatus = stockStatus,
                    activeDialog = CarPlayDialog.ConfirmHideNativeOnSwitch(
                        targetType = targetType,
                        isFirstConnect = false,
                        otherPackage = current.otherPackage,
                        otherLabel = current.otherLabel,
                    ),
                )
            }
            current.type != CarPlayProviderType.NATIVE &&
                targetType == CarPlayProviderType.NATIVE -> {
                _uiState.value = _uiState.value.copy(
                    stockCarPlayStatus = stockStatus,
                    activeDialog = CarPlayDialog.ConfirmRestoreNativeOnSwitch,
                )
            }
            else -> {
                applyProviderSelection(
                    targetType = targetType,
                    otherPackage = current.otherPackage,
                    otherLabel = current.otherLabel,
                )
            }
        }
    }

    /** Seleciona o app instalado usado quando o provedor `Outros` estiver ativo. */
    fun onSelectOtherApp(app: InstalledCarPlayApp) {
        val current = _uiState.value.selection
        val updatedSelection = current.copy(
            otherPackage = app.packageName,
            otherLabel = app.label,
        )
        preferencesStore.saveSelection(updatedSelection)
        _uiState.value = _uiState.value.copy(
            selection = updatedSelection,
            lastMessage = "App selecionado em Outros: ${app.label}.",
            lastError = null,
        )
        if (current.type != CarPlayProviderType.OTHER) {
            onSelectProvider(CarPlayProviderType.OTHER)
        }
    }

    /** Confirma o pop-up de ocultar o CarPlay Nativo ao trocar (ou conectar pela 1ª vez). */
    fun onConfirmHideNativeFromDialog() {
        val dialog = _uiState.value.activeDialog as? CarPlayDialog.ConfirmHideNativeOnSwitch ?: return
        _uiState.value = _uiState.value.copy(activeDialog = null)

        applyProviderSelection(
            targetType = dialog.targetType,
            otherPackage = dialog.otherPackage ?: _uiState.value.selection.otherPackage,
            otherLabel = dialog.otherLabel ?: _uiState.value.selection.otherLabel,
        )
        if (dialog.isFirstConnect) {
            preferencesStore.setHasConnectedAlternative(true)
        }
        hideNativeCarPlayAsync()
    }

    /**
     * Cancela o pop-up de ocultar o CarPlay Nativo:
     * mantém o nativo ativo como está e passa a exibir o botão `Ocultar CarPlay Original`.
     */
    fun onCancelHideNativeFromDialog() {
        val dialog = _uiState.value.activeDialog as? CarPlayDialog.ConfirmHideNativeOnSwitch ?: return
        preferencesStore.setHideNativeOfferDismissed(true)
        if (dialog.isFirstConnect) {
            preferencesStore.setHasConnectedAlternative(true)
        }
        _uiState.value = _uiState.value.copy(
            activeDialog = null,
            hideNativeOfferDismissed = true,
        )
        if (!dialog.isFirstConnect) {
            applyProviderSelection(
                targetType = dialog.targetType,
                otherPackage = dialog.otherPackage ?: _uiState.value.selection.otherPackage,
                otherLabel = dialog.otherLabel ?: _uiState.value.selection.otherLabel,
            )
            _uiState.value = _uiState.value.copy(
                lastMessage = "CarPlay Nativo mantido ativo. Use \"Ocultar CarPlay Original\" se houver conflito.",
                lastError = null,
            )
        } else {
            _uiState.value = _uiState.value.copy(
                lastMessage = "CarPlay Nativo mantido ativo.",
                lastError = null,
            )
        }
    }

    /** Abre o pop-up informativo obrigatório ao tocar em `Ocultar CarPlay Original`. */
    fun onRequestHideNativeOriginal() {
        _uiState.value = _uiState.value.copy(activeDialog = CarPlayDialog.ConfirmHideNativeExplain)
    }

    /** Confirma ciência dos efeitos e aciona `StockCarPlayManager.pauseStockCarPlay()`. */
    fun onConfirmHideNativeExplain() {
        if (_uiState.value.activeDialog != CarPlayDialog.ConfirmHideNativeExplain) return
        _uiState.value = _uiState.value.copy(activeDialog = null)
        hideNativeCarPlayAsync()
    }

    /** Cancela o pop-up explicativo sem alterar o CarPlay Nativo. */
    fun onDismissDialog() {
        _uiState.value = _uiState.value.copy(activeDialog = null)
    }

    /** Confirma o pop-up de troca de volta para `CarPlay Nativo` e dispara restauração segura. */
    fun onConfirmRestoreNativeOnSwitch() {
        if (_uiState.value.activeDialog != CarPlayDialog.ConfirmRestoreNativeOnSwitch) return
        _uiState.value = _uiState.value.copy(activeDialog = null)
        restoreOriginalCarPlayAsync()
    }

    /** Abre o provedor selecionado; para `OTHER` faz handoff simples sem bind IPC. */
    fun openSelectedCarPlay(): Boolean {
        val state = _uiState.value
        val selection = state.selection

        if (shouldPromptHideNativeOnFirstConnect(selection.type)) {
            _uiState.value = state.copy(
                activeDialog = CarPlayDialog.ConfirmHideNativeOnSwitch(
                    targetType = selection.type,
                    isFirstConnect = true,
                    otherPackage = selection.otherPackage,
                    otherLabel = selection.otherLabel,
                ),
            )
            return false
        }

        return when (selection.type) {
            CarPlayProviderType.NATIVE -> {
                val opened = runCatching { launchPackageAction(CarPlayProviders.STOCK_CARPLAY_PACKAGE) }
                    .getOrDefault(false)
                _uiState.value = _uiState.value.copy(
                    lastMessage = if (opened) {
                        "CarPlay Nativo aberto."
                    } else {
                        "O CarPlay Nativo inicia automaticamente ao conectar o iPhone."
                    },
                    lastError = null,
                )
                opened
            }
            CarPlayProviderType.UPDATED -> {
                // Na 0.7.9 o CarPlay4BydMax projeta no backgroundLayer do próprio cluster BYD Max:
                // não derrubar o cluster ativo ao abrir o CarPlay Alternativo.
                preferencesStore.setHasConnectedAlternative(true)
                val opened = if (companionClient.isConnected && companionClient.openMainDisplay()) {
                    true
                } else {
                    runCatching { launchPackageAction(CarPlayProviders.UPDATED_CARPLAY_PACKAGE) }
                        .getOrDefault(false)
                }
                _uiState.value = _uiState.value.copy(
                    hasConnectedAlternative = true,
                    appleCarPlayModeActive = opened || _uiState.value.appleCarPlayModeActive,
                    lastMessage = if (opened) "CarPlay Atualizado aberto." else null,
                    lastError = if (opened) null else {
                        "CarPlay Atualizado (${CarPlayProviders.UPDATED_CARPLAY_PACKAGE}) não está instalado ou não pôde ser aberto."
                    },
                )
                opened
            }
            CarPlayProviderType.OTHER -> {
                val pkg = selection.resolvedPackage()
                val label = selection.resolvedLabel()
                yieldClusterAction("open_other_carplay")
                preferencesStore.setHasConnectedAlternative(true)
                val opened = runCatching { launchPackageAction(pkg) }.getOrDefault(false)
                _uiState.value = _uiState.value.copy(
                    hasConnectedAlternative = true,
                    appleCarPlayModeActive = opened || _uiState.value.appleCarPlayModeActive,
                    lastMessage = if (opened) "$label aberto. O BYD Max liberou o cluster." else null,
                    lastError = if (opened) null else "Não foi possível abrir $label ($pkg).",
                )
                opened
            }
        }
    }

    /** Alterna conexão da sessão quando `CarPlay Atualizado` está `Integrado`. */
    fun toggleCompanionConnection(): Boolean {
        val state = _uiState.value
        if (state.selection.type != CarPlayProviderType.UPDATED || !companionClient.isConnected) {
            return false
        }
        val session = companionClient.sessionState.value
        if (session.isConnected || session.isTransitioning) {
            val ok = companionClient.disconnect()
            syncCompanionFlows()
            _uiState.value = _uiState.value.copy(
                lastMessage = if (ok) "Solicitada desconexão do CarPlay Atualizado." else null,
                lastError = if (ok) null else "Falha ao desconectar do CarPlay Atualizado.",
            )
            return ok
        }

        if (shouldPromptHideNativeOnFirstConnect(CarPlayProviderType.UPDATED)) {
            _uiState.value = _uiState.value.copy(
                activeDialog = CarPlayDialog.ConfirmHideNativeOnSwitch(
                    targetType = CarPlayProviderType.UPDATED,
                    isFirstConnect = true,
                ),
            )
            return false
        }

        // Na 0.7.9 o CarPlay4BydMax usa o backgroundLayer do cluster do BYD Max (não derrubar cluster).
        preferencesStore.setHasConnectedAlternative(true)
        val transportCode = CarPlayBridgeContract.transportCode(companionClient.config.value.transportMode)
        val ok = companionClient.connect(transportCode)
        syncCompanionFlows()
        _uiState.value = _uiState.value.copy(
            hasConnectedAlternative = true,
            appleCarPlayModeActive = ok || _uiState.value.appleCarPlayModeActive,
            lastMessage = if (ok) "Conectando ao CarPlay Atualizado…" else null,
            lastError = if (ok) null else "Falha ao iniciar conexão com o CarPlay Atualizado.",
        )
        return ok
    }

    fun openCompanionSettings(): Boolean {
        val ok = companionClient.openSettings()
        if (!ok) {
            _uiState.value = _uiState.value.copy(
                lastError = "Não foi possível abrir os ajustes do CarPlay Atualizado.",
                lastMessage = null,
            )
        }
        return ok
    }

    fun refreshCompanionConfig(): CompanionConfig? {
        val loaded = companionClient.getConfig()
        syncCompanionFlows()
        return loaded
    }

    fun applyCompanionConfig(config: CompanionConfig): Boolean {
        if (!companionClient.isConnected) {
            _uiState.value = _uiState.value.copy(
                lastError = "CarPlay Alternativo não está vinculado para aplicar ajustes.",
                lastMessage = null,
            )
            return false
        }
        val sessionBefore = companionClient.sessionState.value
        val previousConfig = companionClient.config.value
        if (sessionBefore.isActiveOrConnecting && activeSessionBaselineConfig == null) {
            activeSessionBaselineConfig = previousConfig
        }
        val ok = companionClient.applyConfig(config)
        syncCompanionFlows()
        val pending = _uiState.value.pendingReconnectChanges
        _uiState.value = _uiState.value.copy(
            lastMessage = if (ok) {
                if (pending) {
                    "Ajuste salvo. A sessão ativa foi mantida; reconecte quando quiser aplicar."
                } else {
                    "Configurações aplicadas ao CarPlay."
                }
            } else {
                null
            },
            lastError = if (ok) null else "Falha ao aplicar configurações no CarPlay.",
        )
        return ok
    }

    /**
     * Ação explícita acionada somente pelo usuário ("Fechar conexão e reconectar") para aplicar
     * alterações pendentes de vídeo/exibição com segurança.
     */
    fun reconnectCompanionSession(): Boolean {
        if (!companionClient.isConnected) {
            _uiState.value = _uiState.value.copy(
                lastError = "CarPlay Alternativo não está vinculado para reconectar.",
                lastMessage = null,
            )
            return false
        }
        val ok = companionClient.reconnectSession()
        if (ok) {
            activeSessionBaselineConfig = companionClient.config.value
        }
        syncCompanionFlows()
        _uiState.value = _uiState.value.copy(
            pendingReconnectChanges = if (ok) false else _uiState.value.pendingReconnectChanges,
            pendingReconnectFields = if (ok) emptyList() else _uiState.value.pendingReconnectFields,
            lastMessage = if (ok) "Reconectando CarPlay com os novos ajustes…" else null,
            lastError = if (ok) null else "Falha ao reconectar sessão do CarPlay.",
        )
        return ok
    }

    /** Vincula a Surface do `backgroundLayer` do cluster para projeção limpa do mapa/vídeo CarPlay. */
    fun attachClusterBackgroundSurface(surface: Surface, widthPx: Int, heightPx: Int, dpi: Int): Boolean {
        pendingClusterSurface = surface
        pendingClusterWidthPx = widthPx
        pendingClusterHeightPx = heightPx
        pendingClusterDpi = dpi
        if (!companionClient.isConnected && _uiState.value.selection.type == CarPlayProviderType.UPDATED) {
            companionClient.bind()
            return false
        }
        val sent = companionClient.setClusterSurface(surface, widthPx, heightPx, dpi)
        if (sent) {
            lastReplayedClusterSurface = surface
        }
        return sent
    }

    /** Desvincula a Surface do `backgroundLayer` do cluster sem derrubar a sessão principal. */
    fun detachClusterBackgroundSurface(): Boolean {
        pendingClusterSurface = null
        lastReplayedClusterSurface = null
        return companionClient.clearClusterSurface()
    }

    /** Envia alvo RCC / safe-area ao `CarPlay Atualizado`, reenviando automaticamente após bind assíncrono. */
    fun setClusterTarget(target: CompanionClusterTarget): Boolean {
        pendingClusterTarget = target
        if (!companionClient.isConnected && _uiState.value.selection.type == CarPlayProviderType.UPDATED) {
            companionClient.bind()
            return false
        }
        return companionClient.setClusterTarget(target)
    }

    /** Libera alvo de cluster no `CarPlay Atualizado`. */
    fun releaseClusterTarget(): Boolean {
        pendingClusterTarget = null
        return companionClient.releaseClusterTarget()
    }

    private fun replayPendingClusterBindingIfNeeded() {
        val target = pendingClusterTarget
        val surface = pendingClusterSurface
        if (surface != null && surface.isValid && lastReplayedClusterSurface !== surface) {
            if (target != null) {
                companionClient.setClusterTarget(target)
            }
            if (companionClient.setClusterSurface(surface, pendingClusterWidthPx, pendingClusterHeightPx, pendingClusterDpi)) {
                lastReplayedClusterSurface = surface
            }
        }
    }

    fun grantDiPlayWriteSettingsAsync() {
        val currentStatus = stockStatusProvider()
        runAction("Concedendo WRITE_SETTINGS ao DiPlay…") {
            stockCarPlayManager.grantDiPlayWriteSettings(currentStatus)
        }
    }

    fun hideNativeCarPlayAsync() {
        val currentStatus = stockStatusProvider()
        runAction("Ocultando CarPlay Original (reversível)…") {
            val result = stockCarPlayManager.pauseStockCarPlay(currentStatus)
            if (result.success) {
                preferencesStore.setHasHiddenNative(true)
                preferencesStore.setHideNativeOfferDismissed(false)
            }
            result
        }
    }

    /**
     * Executa `Restaurar CarPlay Original`:
     * avisa `prepareHandoverToStock()` no `CarPlay4BydMax` se ativo e executa restauração segura
     * (com ciclo BT de 3 s em `StockCarPlayManager`).
     */
    fun restoreOriginalCarPlayAsync() {
        runAction("Restaurando CarPlay Original e reiniciando Bluetooth…") {
            if (companionClient.isConnected) {
                companionClient.prepareHandoverToStock()
            }
            val result = stockCarPlayManager.restoreStockCarPlay()
            if (result.success) {
                companionClient.unbind()
                preferencesStore.resetToNativeOriginal()
            }
            result
        }
    }

    private fun applyProviderSelection(
        targetType: CarPlayProviderType,
        otherPackage: String,
        otherLabel: String,
    ) {
        val newSelection = CarPlayProviderSelection(
            type = targetType,
            otherPackage = otherPackage,
            otherLabel = otherLabel,
        )
        preferencesStore.saveSelection(newSelection)
        if (targetType != CarPlayProviderType.NATIVE) {
            preferencesStore.setHasSwitchedFromNative(true)
        }

        if (targetType == CarPlayProviderType.UPDATED) {
            companionClient.bind()
        } else {
            companionClient.unbind()
        }

        _uiState.value = _uiState.value.copy(
            selection = newSelection,
            hasSwitchedFromNative = preferencesStore.hasSwitchedFromNative(),
            companionConnection = companionClient.connectionState.value,
            companionCapabilities = companionClient.capabilities.value,
            companionSession = companionClient.sessionState.value,
            companionTurn = companionClient.turnMetadata.value,
            companionNowPlaying = companionClient.nowPlaying.value,
            companionWarning = companionClient.healthWarning.value,
            companionConfig = companionClient.config.value,
            lastMessage = "Provedor ativo: ${newSelection.resolvedLabel()}.",
            lastError = null,
        )
    }

    private fun shouldPromptHideNativeOnFirstConnect(targetType: CarPlayProviderType): Boolean {
        if (targetType == CarPlayProviderType.NATIVE) return false
        val stockStatus = stockStatusProvider()
        return stockStatus == StockCarPlayStatus.ACTIVE &&
            !preferencesStore.hasConnectedAlternative() &&
            !preferencesStore.hideNativeOfferDismissed() &&
            !preferencesStore.hasHiddenNative()
    }

    private fun runAction(progressLabel: String, action: () -> CarPlayActionResult) {
        if (_uiState.value.busy) return
        _uiState.value = _uiState.value.copy(busy = true, lastMessage = progressLabel, lastError = null)
        val task = Runnable {
            val result = action()
            val (adbConnected, adbLabel, adbPort) = adbStatusProvider()
            val stockStatus = stockStatusProvider()
            _uiState.value = _uiState.value.copy(
                selection = preferencesStore.loadSelection(),
                adbConnected = adbConnected,
                adbStatusLabel = adbLabel,
                adbPort = adbPort,
                stockCarPlayStatus = stockStatus,
                bluetoothInhibitStatus = bluetoothInhibitor.checkAvailability(),
                lastSnapshot = snapshotProvider(),
                hasSwitchedFromNative = preferencesStore.hasSwitchedFromNative(),
                hasConnectedAlternative = preferencesStore.hasConnectedAlternative(),
                hasHiddenNative = preferencesStore.hasHiddenNative() || stockStatus == StockCarPlayStatus.PAUSED,
                hideNativeOfferDismissed = preferencesStore.hideNativeOfferDismissed(),
                companionConnection = companionClient.connectionState.value,
                companionSession = companionClient.sessionState.value,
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
        private val lock = Any()

        @Volatile
        private var instance: CarPlayProviderManager? = null

        @JvmStatic
        fun shared(context: Context): CarPlayProviderManager {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: createAndroid(context.applicationContext).also { instance = it }
            }
        }

        private fun createAndroid(app: Context): CarPlayProviderManager {
            val prefsStore = PrefsCarPlayProviderPreferencesStore(app)
            val snapshotStore = PrefsCarPlayBridgeSnapshotStore(app)
            val companionClient = CarPlayCompanionClient.createAndroid(app)
            val stockManager = StockCarPlayManager(
                sessionProvider = { AdbBootstrapManager.session(app) },
                safetyProvider = { AdbBootstrapManager.currentSafetyStatus() },
                snapshotStore = snapshotStore,
                prepareHandoverToStock = {
                    if (companionClient.isConnected) companionClient.prepareHandoverToStock() else false
                },
            )
            val btInhibitor = CarPlayBluetoothInhibitor.createAndroid(app)
            val bgExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "bydmax-carplay-provider").apply { isDaemon = true }
            }
            return CarPlayProviderManager(
                preferencesStore = prefsStore,
                companionClient = companionClient,
                stockCarPlayManager = stockManager,
                bluetoothInhibitor = btInhibitor,
                stockStatusProvider = { StockCarPlayManager.detectStatus(app) },
                updatedAppInfoProvider = {
                    CarPlayProviders.detectPackage(
                        app,
                        CarPlayProviders.UPDATED_CARPLAY_PACKAGE,
                        fallbackLabel = CarPlayProviderType.UPDATED.label,
                    )
                },
                otherAppsProvider = { CarPlayProviders.listOtherCandidateApps(app) },
                adbStatusProvider = {
                    val snap = AdbBootstrapManager.repository(app).snapshot()
                    Triple(snap.state == AdbBootstrapState.CONNECTED, formatAdbState(snap.state), snap.port)
                },
                appleCarPlayModeProvider = {
                    ClusterEngineRuntime.shared(app).orchestrator.currentState().mode == ClusterMode.APPLE_CARPLAY
                },
                launchPackageAction = { pkg ->
                    val launchIntent = app.packageManager.getLaunchIntentForPackage(pkg)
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
                centralScreenInchesProvider = { CarPlayPhysicalWidthMapper.detectScreenInches(app) },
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
    }
}
