package com.bydmax.app.cluster

import android.view.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.bydmax.app.adb.AdbEchoResult
import com.bydmax.app.adb.AdbKeyInfo
import com.bydmax.app.adb.AdbSafetyStatus
import com.bydmax.app.adb.AdbSession
import com.bydmax.app.adb.AdbShellResult
import com.bydmax.app.adb.LocalAdbTransport
import com.bydmax.app.carplay.CarPlayBluetoothInhibitor
import com.bydmax.app.carplay.CarPlayBridgeListener
import com.bydmax.app.carplay.CarPlayBridgeScreen
import com.bydmax.app.carplay.CarPlayBridgeTransport
import com.bydmax.app.carplay.CarPlayCompanionClient
import com.bydmax.app.carplay.CarPlayDockPosition
import com.bydmax.app.carplay.CarPlayPhysicalWidthMapper
import com.bydmax.app.carplay.CarPlayPhysicalWidthMode
import com.bydmax.app.carplay.CarPlayProviderManager
import com.bydmax.app.carplay.CarPlayProviderSelection
import com.bydmax.app.carplay.CarPlayProviderType
import com.bydmax.app.carplay.CarPlayProviderUiState
import com.bydmax.app.carplay.CarPlayReconnectHelper
import com.bydmax.app.carplay.CompanionCapabilities
import com.bydmax.app.carplay.CompanionClusterTarget
import com.bydmax.app.carplay.CompanionConfig
import com.bydmax.app.carplay.CompanionConnectionState
import com.bydmax.app.carplay.CompanionSessionState
import com.bydmax.app.carplay.CompanionTurnMetadata
import com.bydmax.app.carplay.InMemoryCarPlayProviderPreferencesStore
import com.bydmax.app.carplay.StockCarPlayManager
import com.bydmax.app.carplay.StockCarPlayStatus
import com.bydmax.app.cluster.engine.ClusterEngineState
import com.bydmax.app.cluster.engine.ClusterMode as EngineClusterMode
import com.bydmax.app.cluster.ui.ClusterSemanticColors
import com.bydmax.app.cluster.ui.DualGaugeSpec
import com.bydmax.app.cluster.ui.TurnManeuverDirection
import com.bydmax.app.cluster.ui.buildTurnGuidanceUiModel
import com.bydmax.app.ui.theme.DashboardPreviewTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land")
class Version079ClusterAndCarPlayTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun physicalWidthMapperCoversAllBydScreenSizesPresetsAndSliderBounds() {
        // Automático por tamanho de tela BYD
        assertEquals(250, CarPlayPhysicalWidthMapper.widthMmForScreenInches(10.1))
        assertEquals(320, CarPlayPhysicalWidthMapper.widthMmForScreenInches(12.8))
        assertEquals(360, CarPlayPhysicalWidthMapper.widthMmForScreenInches(15.6))

        assertEquals(250, CarPlayPhysicalWidthMapper.resolveWidthMm(CarPlayPhysicalWidthMode.AUTO, 300, 10.1))
        assertEquals(320, CarPlayPhysicalWidthMapper.resolveWidthMm(CarPlayPhysicalWidthMode.AUTO, 300, 12.8))
        assertEquals(360, CarPlayPhysicalWidthMapper.resolveWidthMm(CarPlayPhysicalWidthMode.AUTO, 300, 15.6))

        // Presets fixos
        assertEquals(250, CarPlayPhysicalWidthMapper.resolveWidthMm(CarPlayPhysicalWidthMode.LARGE, 300, 12.8))
        assertEquals(320, CarPlayPhysicalWidthMapper.resolveWidthMm(CarPlayPhysicalWidthMode.BALANCED, 300, 10.1))
        assertEquals(360, CarPlayPhysicalWidthMapper.resolveWidthMm(CarPlayPhysicalWidthMode.COMPACT, 300, 12.8))

        // Limites e passo de 5 mm no slider Personalizado (200..400 mm)
        assertEquals(200, CarPlayPhysicalWidthMapper.snapCustomWidthMm(120))
        assertEquals(200, CarPlayPhysicalWidthMapper.snapCustomWidthMm(200))
        assertEquals(205, CarPlayPhysicalWidthMapper.snapCustomWidthMm(203))
        assertEquals(320, CarPlayPhysicalWidthMapper.snapCustomWidthMm(321))
        assertEquals(325, CarPlayPhysicalWidthMapper.snapCustomWidthMm(323))
        assertEquals(400, CarPlayPhysicalWidthMapper.snapCustomWidthMm(400))
        assertEquals(400, CarPlayPhysicalWidthMapper.snapCustomWidthMm(520))

        // Resumo compacto para Tela 1
        val summary = CarPlayReconnectHelper.formatCompactSummary(
            config = CompanionConfig(
                widthMode = CarPlayPhysicalWidthMode.AUTO.id,
                displayFps = 30,
                transportMode = "CAR_HOTSPOT",
            ),
            screenInches = 12.8,
        )
        assertEquals("320 mm · 30 fps · Sem fio", summary)
    }

    @Test
    fun clusterExperienceStateMachineSwitchesAtomicallyWithoutForbiddenCommandsOrSurfaceRecreation() {
        val sm = ClusterExperienceStateMachine()
        assertEquals(ClusterRenderMode.PURE_MINIMAL, sm.current().renderMode)
        assertNull(sm.current().carPlaySafeAreaPercent)
        assertFalse(sm.current().requiresSurfaceRecreation)
        assertTrue(sm.current().autoContainerCommandsEmitted.isEmpty())

        // Híbrido com CarPlay desconectado -> fallback gracioso + Safe Area declarada sem recriar Surface
        val hybridDisconnected = sm.transitionTo(
            ClusterSkinId.CARPLAY_HYBRID,
            carPlayConnected = false,
            carPlayStreamActive = false,
        )
        assertEquals(ClusterRenderMode.HYBRID_FALLBACK_GAUGE, hybridDisconnected.renderMode)
        assertEquals(ClusterExperienceStateMachine.HYBRID_SAFE_AREA, hybridDisconnected.carPlaySafeAreaPercent)
        assertNotNull(hybridDisconnected.fallbackBannerText)
        assertTrue(hybridDisconnected.keepCarPlaySurfaceMounted)
        assertFalse(hybridDisconnected.requiresSurfaceRecreation)
        assertTrue(hybridDisconnected.autoContainerCommandsEmitted.isEmpty())

        // CarPlay conecta e abre stream -> ativa mapa no backgroundLayer sem recriar Surface
        val hybridLive = sm.onCarPlayStateChanged(carPlayConnected = true, carPlayStreamActive = true)
        assertEquals(ClusterRenderMode.HYBRID_LIVE_MAP, hybridLive.renderMode)
        assertNull(hybridLive.fallbackBannerText)
        assertTrue(hybridLive.keepCarPlaySurfaceMounted)
        assertFalse(hybridLive.requiresSurfaceRecreation)
        assertTrue(hybridLive.autoContainerCommandsEmitted.isEmpty())

        // Safe area em pixels para 1280×480 protege balão esquerdo e topo
        val hybridTarget = hybridLive.carPlaySafeAreaPercent!!.toClusterTarget(1280, 480, displayId = 2)
        assertTrue(hybridTarget.safeLeftPx >= 400)
        assertTrue(hybridTarget.safeTopPx >= 100)

        // Híbrido -> CarPlay Tela Cheia -> Clássico Digital -> Minimalista
        val fullCarPlay = sm.transitionTo(ClusterSkinId.CARPLAY_FULL)
        assertEquals(ClusterRenderMode.CARPLAY_LIVE_FULL, fullCarPlay.renderMode)
        assertEquals(ClusterExperienceStateMachine.CARPLAY_FULL_SAFE_AREA, fullCarPlay.carPlaySafeAreaPercent)
        assertTrue(fullCarPlay.keepCarPlaySurfaceMounted)
        assertFalse(fullCarPlay.requiresSurfaceRecreation)
        assertTrue(fullCarPlay.autoContainerCommandsEmitted.isEmpty())

        // Sessão CarPlay cai no meio do CarPlay Tela Cheia -> fallback gracioso imediato
        val fullDropped = sm.onCarPlayStateChanged(carPlayConnected = false, carPlayStreamActive = false)
        assertEquals(ClusterRenderMode.CARPLAY_FALLBACK_GAUGE, fullDropped.renderMode)
        assertNotNull(fullDropped.fallbackBannerText)
        assertFalse(fullDropped.requiresSurfaceRecreation)
        assertTrue(fullDropped.autoContainerCommandsEmitted.isEmpty())

        val classic = sm.transitionTo(ClusterSkinId.CLASSIC_ARC)
        assertEquals(ClusterRenderMode.PURE_CLASSIC_ARC, classic.renderMode)
        assertNull(classic.carPlaySafeAreaPercent)
        assertFalse(classic.keepCarPlaySurfaceMounted)
        assertFalse(classic.requiresSurfaceRecreation)
        assertTrue(classic.autoContainerCommandsEmitted.isEmpty())

        val minimalAgain = sm.transitionTo(ClusterSkinId.MINIMAL)
        assertEquals(ClusterRenderMode.PURE_MINIMAL, minimalAgain.renderMode)
        assertFalse(minimalAgain.requiresSurfaceRecreation)
        assertTrue(minimalAgain.autoContainerCommandsEmitted.isEmpty())

        // Tradução de navegação Turn-by-Turn (instrução + distância + rua atual)
        val guidance = buildTurnGuidanceUiModel(
            CompanionTurnMetadata(
                active = true,
                maneuverCode = 2,
                currentRoad = "Av. Brasil",
                nextRoad = "Av. Paulista",
                distanceMeters = 250,
            ),
        )
        assertNotNull(guidance)
        assertEquals(TurnManeuverDirection.RIGHT, guidance!!.direction)
        assertEquals("Vire à direita", guidance.instructionText)
        assertEquals("250 m", guidance.distanceText)
        assertEquals("Av. Paulista", guidance.nextRoadText)
        assertEquals("Av. Brasil", guidance.currentRoadText)
    }

    @Test
    fun videoChangesDuringActiveSessionDoNotAutoDisconnectAndApplyOnExplicitReconnect() {
        val fakeTransport = FakeBridgeV1Transport()
        val prefs = InMemoryCarPlayProviderPreferencesStore(
            CarPlayProviderSelection(type = CarPlayProviderType.UPDATED),
        )
        val client = CarPlayCompanionClient(fakeTransport)
        val stock = StockCarPlayManager(
            sessionProvider = { AdbSession(NoOpAdbTransport()) },
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
        )
        val manager = CarPlayProviderManager(
            preferencesStore = prefs,
            companionClient = client,
            stockCarPlayManager = stock,
            bluetoothInhibitor = CarPlayBluetoothInhibitor(sdkIntProvider = { 29 }),
            stockStatusProvider = { StockCarPlayStatus.PAUSED },
            updatedAppInfoProvider = { null },
            otherAppsProvider = { emptyList() },
            adbStatusProvider = { Triple(true, "Conectado", 5555) },
            appleCarPlayModeProvider = { false },
            launchPackageAction = { true },
            yieldClusterAction = {},
        )

        manager.refresh()
        assertEquals(CompanionConnectionState.CONNECTED, manager.uiState.value.companionConnection)

        // Simula sessão CarPlay ativa
        fakeTransport.emitSession(
            CompanionSessionState(
                state = "CONNECTED",
                stateCode = 3,
                phoneName = "iPhone 15 Pro",
                mainDisplayActive = true,
            ),
        )
        assertTrue(manager.uiState.value.companionSession.isConnected)
        assertFalse(manager.uiState.value.pendingReconnectChanges)

        // Alterar largura física (320 -> 360 mm) + FPS (30 -> 60) + HEVC com sessão ativa NÃO derruba sessão
        val updated = manager.uiState.value.companionConfig.copy(
            widthMode = CarPlayPhysicalWidthMode.COMPACT.id,
            displayWidthPhysicalMm = 360,
            displayFps = 60,
            hevcEnabled = true,
            dockPosition = CarPlayDockPosition.RIGHT.id,
        )
        assertTrue(manager.applyCompanionConfig(updated))
        assertEquals(0, fakeTransport.disconnectCalls)
        assertEquals(0, fakeTransport.reconnectCalls)
        assertTrue(manager.uiState.value.companionSession.isConnected)
        assertTrue(manager.uiState.value.pendingReconnectChanges)
        assertTrue(manager.uiState.value.pendingReconnectFields.isNotEmpty())

        // Somente reconexão explícita fecha e reconecta aplicando os novos ajustes e limpando a pendência
        assertTrue(manager.reconnectCompanionSession())
        assertEquals(1, fakeTransport.reconnectCalls)
        assertFalse(manager.uiState.value.pendingReconnectChanges)
        assertTrue(manager.uiState.value.pendingReconnectFields.isEmpty())
    }

    @Test
    fun rccControlsStayCollapsedInsideAdvancedAndCarPlayIsRemovedFromSecondaryDisplay() {
        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                SecondaryDisplayScreen(
                    state = ClusterEngineState(
                        rccCandidates = listOf("DiLink100FZK_Translate_BYDMax07.rcc"),
                    ),
                    selectedMode = EngineClusterMode.FULL_SCREEN,
                    appearanceConfig = ClusterAppearanceConfig(),
                    onBack = {},
                    onStartCluster = {},
                    onStopCluster = {},
                    onSelectMode = {},
                    onSelectSkin = {},
                )
            }
        }

        // Controles .rcc NÃO aparecem na UI principal antes de expandir Avançado
        assertTrue(composeRule.onAllNodesWithTag("cluster_rcc_query_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("cluster_rcc_install_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("cluster_rcc_rollback_button").fetchSemanticsNodes().isEmpty())

        // Ajustes/ponte Apple CarPlay foram removidos de Tela Secundária
        assertTrue(composeRule.onAllNodesWithTag("cluster_open_carplay_bridge_button").fetchSemanticsNodes().isEmpty())

        // Expandir Avançado revela os controles .rcc recolhidos
        composeRule.onNodeWithTag("cluster_advanced_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(composeRule.onAllNodesWithTag("cluster_rcc_query_button").fetchSemanticsNodes().isEmpty())
        assertFalse(composeRule.onAllNodesWithTag("cluster_rcc_install_button").fetchSemanticsNodes().isEmpty())
        assertFalse(composeRule.onAllNodesWithTag("cluster_rcc_rollback_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun appleCarPlayTwoScreenFlowNavigatesAndShowsSafeReconnectBanner() {
        var reconnectClicks = 0
        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                CarPlayBridgeScreen(
                    state = CarPlayProviderUiState(
                        selection = CarPlayProviderSelection(type = CarPlayProviderType.UPDATED),
                        updatedAppInstalled = true,
                        companionConnection = CompanionConnectionState.CONNECTED,
                        companionSession = CompanionSessionState(
                            state = "CONNECTED",
                            phoneName = "iPhone 15 Pro",
                            pendingReconnectChanges = true,
                            pendingReconnectFields = listOf("Largura física"),
                        ),
                        pendingReconnectChanges = true,
                        pendingReconnectFields = listOf("Largura física"),
                        companionConfig = CompanionConfig(
                            transportMode = "CAR_HOTSPOT",
                            widthMode = CarPlayPhysicalWidthMode.AUTO.id,
                            displayWidthPhysicalMm = 320,
                            displayFps = 30,
                        ),
                        hasSwitchedFromNative = true,
                    ),
                    onBack = {},
                    onRefresh = {},
                    onSelectProvider = {},
                    onSelectOtherApp = {},
                    onRequestHideNative = {},
                    onConfirmHideNativeFromSwitch = {},
                    onCancelHideNativeFromSwitch = {},
                    onConfirmHideNativeExplain = {},
                    onConfirmRestoreNativeOnSwitch = {},
                    onDismissDialog = {},
                    onOpenCarPlay = {},
                    onToggleConnection = {},
                    onApplyConfig = {},
                    onReconnectSession = { reconnectClicks++ },
                    onRestoreOriginalCarPlay = {},
                )
            }
        }

        // Tela 1 principal visível com entrada para sub-tela e banner de reconexão
        composeRule.onNodeWithTag("carplay_main_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("carplay_safe_reconnect_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("carplay_open_settings_card").performScrollTo().assertIsDisplayed()

        // Navega para Tela 2 (Configurações do CarPlay)
        composeRule.onNodeWithTag("carplay_open_settings_card").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("carplay_settings_subscreen").assertIsDisplayed()
        composeRule.onNodeWithTag("carplay_group_display").assertIsDisplayed()
        composeRule.onNodeWithTag("carplay_reconnect_now_button").performClick()
        assertEquals(1, reconnectClicks)
    }

    @Test
    fun hybridTripComputerPagesPromoteTopBarAndRespectEvAndCustomMetrics() {
        val hybridPages = HybridCardPage.availablePages(isBevOnly = false)
        assertEquals(7, hybridPages.size)
        assertEquals(HybridCardPage.OVERVIEW, hybridPages[0])
        assertEquals(HybridCardPage.CONSUMPTION_FUEL, hybridPages[1])
        assertEquals(HybridCardPage.CONSUMPTION_ELECTRIC, hybridPages[2])
        assertEquals(HybridCardPage.CONSUMPTION_COMBINED, hybridPages[3])
        assertEquals(HybridCardPage.MEDIA, hybridPages[4])
        assertEquals(HybridCardPage.CONSUMPTION_GRAPH_50KM, hybridPages[5])
        assertEquals(HybridCardPage.CUSTOM_INFO, hybridPages[6])

        // Na tela Principal não promove; ao sair dela (páginas 1..6) velocidade/porcentagens/autonomia sobem para barra superior
        assertFalse(HybridCardPage.OVERVIEW.promotesSummaryToTopBar)
        hybridPages.drop(1).forEach { page ->
            assertTrue("Page ${page.id} must promote summary to top bar", page.promotesSummaryToTopBar)
        }

        // Em 100% EV omite páginas exclusivas de gasolina/combinado
        val evPages = HybridCardPage.availablePages(isBevOnly = true)
        assertEquals(5, evPages.size)
        assertFalse(HybridCardPage.CONSUMPTION_FUEL in evPages)
        assertFalse(HybridCardPage.CONSUMPTION_COMBINED in evPages)

        // Serialização/parse de métricas customizadas (máximo 4 únicas) e escolha de gráfico 50 km
        val serialized = HybridCustomMetric.serializeList(
            listOf(
                HybridCustomMetric.ENGINE_TEMP,
                HybridCustomMetric.TIRE_PRESSURE,
                HybridCustomMetric.ENGINE_RPM,
                HybridCustomMetric.BATTERY_TEMP,
                HybridCustomMetric.TRIP_DISTANCE,
            ),
        )
        val parsed = HybridCustomMetric.parseList(serialized)
        assertEquals(4, parsed.size)
        assertEquals(HybridCustomMetric.ENGINE_TEMP, parsed[0])
        assertEquals(HybridCustomMetric.BATTERY_TEMP, parsed[3])
        assertEquals(HybridGraphMetric.FUEL, HybridGraphMetric.fromId("FUEL"))
        assertEquals(HybridGraphMetric.ELECTRIC, HybridGraphMetric.fromId("UNKNOWN"))

        // Mínimo de 1 cartão ativo garantido em Híbrido e Dual
        val minHybrid = HybridCardPage.availablePages(isBevOnly = false, enabledPages = emptyList())
        assertEquals(1, minHybrid.size)
        val filteredHybrid = HybridCardPage.availablePages(
            isBevOnly = false,
            enabledPages = listOf(HybridCardPage.MEDIA, HybridCardPage.CUSTOM_INFO),
        )
        assertEquals(listOf(HybridCardPage.MEDIA, HybridCardPage.CUSTOM_INFO), filteredHybrid)

        val dualAll = DualCardPage.availablePages(isBevOnly = false)
        assertEquals(8, dualAll.size)
        assertEquals(DualCardPage.CARPLAY_MAP, dualAll.first())
        val minDual = DualCardPage.availablePages(isBevOnly = false, enabledPages = emptyList())
        assertEquals(1, minDual.size)

        // Zonas do círculo de consumo no tema Dual: verde (< 0), amarelo (0..30 kW), vermelho (> 30 kW)
        assertEquals(ClusterSemanticColors.PositiveGreen, DualGaugeSpec.resolvePowerZoneColor(-12f, ClusterSemanticColors.DarkTextPrimary))
        assertEquals(ClusterSemanticColors.WarningAmber, DualGaugeSpec.resolvePowerZoneColor(18f, ClusterSemanticColors.DarkTextPrimary))
        assertEquals(ClusterSemanticColors.WarningAmber, DualGaugeSpec.resolvePowerZoneColor(30f, ClusterSemanticColors.DarkTextPrimary))
        assertEquals(ClusterSemanticColors.NegativeRed, DualGaugeSpec.resolvePowerZoneColor(31f, ClusterSemanticColors.DarkTextPrimary))
        assertEquals(0.42f, DualGaugeSpec.speedFraction(84f, 200f), 0.001f)

        // Safe Area do tema Dual: Normal protege círculos grandes; Compacto reduz para as laterais
        val dualNormalSafe = ClusterExperienceStateMachine.safeAreaForSkin(ClusterSkinId.DUAL, dualCompactMode = false)
        val dualCompactSafe = ClusterExperienceStateMachine.safeAreaForSkin(ClusterSkinId.DUAL, dualCompactMode = true)
        assertEquals(ClusterExperienceStateMachine.DUAL_NORMAL_SAFE_AREA, dualNormalSafe)
        assertEquals(ClusterExperienceStateMachine.DUAL_COMPACT_SAFE_AREA, dualCompactSafe)
        assertTrue(dualCompactSafe!!.leftPercent < dualNormalSafe!!.leftPercent)
        assertTrue(dualCompactSafe.rightPercent < dualNormalSafe.rightPercent)
    }

    private class FakeBridgeV1Transport : CarPlayBridgeTransport {
        private var bound = false
        private var listener: CarPlayBridgeListener? = null
        var storedConfig = CompanionConfig()
        var session = CompanionSessionState()
        var disconnectCalls = 0
        var reconnectCalls = 0

        fun emitSession(next: CompanionSessionState) {
            session = next
            listener?.onSessionStateChanged(next)
        }

        override fun bind(listener: CarPlayBridgeListener): Boolean {
            this.listener = listener
            bound = true
            listener.onConnected(
                capabilities = CompanionCapabilities(
                    supportsClusterTarget = true,
                    supportsClusterSurface = true,
                    supportsSafeReconnect = true,
                ),
                session = session,
                config = storedConfig,
            )
            return true
        }

        override fun unbind() {
            bound = false
        }

        override fun isBound(): Boolean = bound
        override fun getProtocolVersion(): Int = 1
        override fun getCapabilities(): CompanionCapabilities =
            CompanionCapabilities(supportsClusterSurface = true, supportsSafeReconnect = true)
        override fun getCurrentSessionState(): CompanionSessionState = session
        override fun getConfig(): CompanionConfig = storedConfig

        override fun applyConfig(config: CompanionConfig): Boolean {
            val prev = storedConfig
            storedConfig = config
            if (session.isActiveOrConnecting) {
                val changed = CarPlayReconnectHelper.changedVideoFields(prev, config)
                if (changed.isNotEmpty()) {
                    emitSession(
                        session.copy(
                            pendingReconnectChanges = true,
                            pendingReconnectFields = changed,
                        ),
                    )
                }
            }
            return true
        }

        override fun openMainDisplay(): Boolean = true
        override fun openSettings(): Boolean = true
        override fun connect(transportMode: Int): Boolean = true
        override fun disconnect(): Boolean {
            disconnectCalls++
            emitSession(session.copy(state = "IDLE", pendingReconnectChanges = false, pendingReconnectFields = emptyList()))
            return true
        }

        override fun prepareHandoverToStock(): Boolean = true
        override fun setClusterTarget(target: CompanionClusterTarget): Boolean = true
        override fun releaseClusterTarget(): Boolean = true
        override fun hasPendingReconnectChanges(): Boolean = session.pendingReconnectChanges

        override fun reconnectSession(): Boolean {
            reconnectCalls++
            emitSession(session.copy(pendingReconnectChanges = false, pendingReconnectFields = emptyList()))
            return true
        }

        override fun setClusterSurface(surface: Surface?, widthPx: Int, heightPx: Int, dpi: Int): Boolean = true
        override fun clearClusterSurface(): Boolean = true
    }

    private class NoOpAdbTransport : LocalAdbTransport {
        override fun ensureKeyPair() = AdbKeyInfo(ready = true, fingerprint = "AA:BB:CC:DD")
        override fun discoverPort() = 5555
        override fun probePort(host: String, port: Int, timeoutMs: Int) = true
        override fun connectAndEcho(host: String, port: Int, timeoutMs: Int) = AdbEchoResult.Success("ok")
        override fun runShell(host: String, port: Int, command: String, timeoutMs: Int): AdbShellResult =
            AdbShellResult(exitCode = 0, stdout = "Success")
    }
}
