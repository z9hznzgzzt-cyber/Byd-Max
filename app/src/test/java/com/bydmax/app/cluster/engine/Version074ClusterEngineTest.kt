package com.bydmax.app.cluster.engine

import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.AutoContainerTransport
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.SecondaryDisplayInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Version074ClusterEngineTest {

    private class FakeTransport(
        override val id: String = "fake_qt",
        override val label: String = "Fake Qt",
        override val supportsSplitScreen: Boolean = true,
        private val available: Boolean = true,
        private val onStart: (ClusterMode) -> TransportResult = { TransportResult(ok = true, displayId = 2) },
        private val onSwitch: (ClusterMode) -> TransportResult = { TransportResult(ok = true, displayId = 2) },
        private val onStop: (String) -> TransportResult = { TransportResult(ok = true, displayId = -1) },
    ) : ClusterTransportStrategy {
        val events = mutableListOf<String>()
        override fun isAvailable(): Boolean = available
        override fun start(mode: ClusterMode): TransportResult {
            events.add("start:${mode.name}")
            return onStart(mode)
        }
        override fun switchMode(mode: ClusterMode): TransportResult {
            events.add("switch:${mode.name}")
            return onSwitch(mode)
        }
        override fun stop(reason: String): TransportResult {
            events.add("stop:$reason")
            return onStop(reason)
        }
    }

    @Test
    fun closeClassifierRespectsExpected10sIntentional15sAndUnexpected() {
        var nowMs = 1_000L
        val prefs = InMemoryClusterEnginePrefs()
        val transport = FakeTransport()
        val scheduled = mutableListOf<Long>()

        val orchestrator = ClusterProjectionOrchestrator(
            prefs = prefs,
            transportProvider = { transport },
            scheduleRecovery = { delayMs, _, _ -> scheduled.add(delayMs) },
            elapsedClockMs = { nowMs },
            logSink = {},
        )

        // Start abre janela esperada de 10 s (até 11_000)
        assertTrue(orchestrator.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "test").ok)
        nowMs = 5_000L
        assertEquals(CloseClassification.EXPECTED_TRANSITION, orchestrator.onClusterClosed(nowMs))
        assertTrue(scheduled.isEmpty())

        // Troca de modo renova janela esperada de 10 s (até 25_000)
        nowMs = 15_000L
        assertTrue(orchestrator.switchMode(ClusterMode.SPLIT_SCREEN).ok)
        nowMs = 24_999L
        assertEquals(CloseClassification.EXPECTED_TRANSITION, orchestrator.onClusterClosed(nowMs))

        // Parada intencional abre janela de 15 s (até 45_000) e zera estado
        nowMs = 30_000L
        assertTrue(orchestrator.stop("user-stopped").ok)
        nowMs = 44_999L
        assertEquals(CloseClassification.INTENTIONAL_STOP, orchestrator.onClusterClosed(nowMs))
        assertFalse(prefs.projectionActive)
        assertEquals(-1, prefs.activeDisplayId)
        assertTrue(scheduled.isEmpty())

        // Após expirar ambas as janelas -> UNEXPECTED_CLOSE
        prefs.clusterEnabled = true
        nowMs = 45_001L
        assertEquals(CloseClassification.UNEXPECTED_CLOSE, orchestrator.onClusterClosed(nowMs))
        assertEquals(listOf(1_500L), scheduled)
    }

    @Test
    fun unexpectedCrashBackoffCircuitBreakerAndResetAfter30sStable() {
        var nowMs = 10_000L
        val prefs = InMemoryClusterEnginePrefs()
        val transport = FakeTransport()
        val scheduled = mutableListOf<Long>()

        val orchestrator = ClusterProjectionOrchestrator(
            prefs = prefs,
            transportProvider = { transport },
            scheduleRecovery = { delayMs, _, _ -> scheduled.add(delayMs) },
            elapsedClockMs = { nowMs },
            logSink = {},
        )

        // Start inicial -> avança 11 s (sai da janela esperada de 10 s, mas dentro dos 30 s)
        assertTrue(orchestrator.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "boot").ok)
        nowMs = 21_000L
        assertEquals(CloseClassification.UNEXPECTED_CLOSE, orchestrator.onClusterClosed(nowMs))
        assertEquals(1_500L, scheduled.last())

        nowMs = 23_000L
        assertEquals(CloseClassification.UNEXPECTED_CLOSE, orchestrator.onClusterClosed(nowMs))
        assertEquals(4_000L, scheduled.last())

        nowMs = 27_000L
        assertEquals(CloseClassification.UNEXPECTED_CLOSE, orchestrator.onClusterClosed(nowMs))
        assertEquals(10_000L, scheduled.last())

        // 4ª queda em <= 30 s abre disjuntor de 60 s e NÃO agenda retry
        val sizeBeforeBreaker = scheduled.size
        nowMs = 30_000L
        assertEquals(CloseClassification.UNEXPECTED_CLOSE, orchestrator.onClusterClosed(nowMs))
        assertEquals(sizeBeforeBreaker, scheduled.size)
        assertEquals(60_000L, orchestrator.circuitBreakerRemainingMs(nowMs))

        // Tentativa automática bloqueada enquanto disjuntor estiver aberto
        val blocked = orchestrator.start(ClusterMode.FULL_SCREEN, interactive = false, reason = "auto", reqTs = nowMs + 100L)
        assertFalse(blocked.ok)
        assertEquals("circuit_breaker", blocked.terminalError)

        // Após > 30 s estável (novo start manual fura disjuntor), contador reseta para 1ª queda (1500 ms)
        assertTrue(orchestrator.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "manual_override").ok)
        nowMs += 31_000L
        assertEquals(CloseClassification.UNEXPECTED_CLOSE, orchestrator.onClusterClosed(nowMs))
        assertEquals(1, orchestrator.currentState().crashCount)
        assertEquals(1_500L, scheduled.last())
    }

    @Test
    fun accOffInvalidatesStaleRequestsAndInteractiveBypassWorks() {
        var nowMs = 5_000L
        val prefs = InMemoryClusterEnginePrefs().apply { clusterEnabled = true }
        val transport = FakeTransport()
        var canceledCount = 0

        val orchestrator = ClusterProjectionOrchestrator(
            prefs = prefs,
            transportProvider = { transport },
            cancelPendingRecoveries = { canceledCount++ },
            elapsedClockMs = { nowMs },
            logSink = {},
        )

        val staleReqTs = 4_000L
        orchestrator.onAccOff(elapsedMs = 5_000L)
        assertTrue(prefs.sleepResident)
        assertEquals(1, canceledCount)

        // reqTs <= lastAccOffElapsedMs é rejeitado
        val staleRes = orchestrator.start(ClusterMode.FULL_SCREEN, interactive = false, reason = "late_retry", reqTs = staleReqTs)
        assertFalse(staleRes.ok)
        assertEquals("stale_acc_off", staleRes.terminalError)

        // Mesmo com reqTs novo, sleep residency bloqueia acionamento não-interativo
        val sleepRes = orchestrator.start(ClusterMode.FULL_SCREEN, interactive = false, reason = "bg", reqTs = 6_000L)
        assertFalse(sleepRes.ok)
        assertEquals("sleep_resident", sleepRes.terminalError)

        // Acionamento manual (interactive = true) fura sleep residency e inicia
        val manualRes = orchestrator.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "user", reqTs = 6_000L)
        assertTrue(manualRes.ok)
        assertFalse(prefs.sleepResident)
    }

    @Test
    fun manualStopFollowsStrictOrderClusterEnabledFalseThenStopServiceThenOrchestratorStop() {
        val log = mutableListOf<String>()
        val prefs = object : ClusterEnginePrefs by InMemoryClusterEnginePrefs() {
            override var clusterEnabled: Boolean = true
                set(value) {
                    field = value
                    log.add("clusterEnabled=$value")
                }
        }
        val transport = FakeTransport(
            onStop = { reason ->
                log.add("orchestrator.stop:$reason")
                TransportResult(ok = true, displayId = -1)
            },
        )
        val orchestrator = ClusterProjectionOrchestrator(
            prefs = prefs,
            transportProvider = { transport },
            stopWatchdogService = { log.add("stopService") },
            sendCloseBroadcast = { reason -> log.add("ACTION_CLOSE_CLUSTER:$reason") },
            logSink = {},
        )

        val res = orchestrator.stopManual("user-stopped")
        assertTrue(res.ok)
        assertFalse(prefs.clusterEnabled)
        assertEquals(
            listOf(
                "clusterEnabled=false",
                "stopService",
                "ACTION_CLOSE_CLUSTER:user-stopped",
                "orchestrator.stop:user-stopped",
            ),
            log,
        )
    }

    @Test
    fun retryEngineBackoffsAndAbortsOnNoClusterDisplayOrAccOff() {
        val sleeps = mutableListOf<Long>()
        val engine = ClusterRetryEngine(sleeper = { sleeps.add(it) })

        var attempts = 0
        val failAll = engine.runWithRetry(reqTs = 100L, lastAccOffProvider = { 0L }) {
            attempts++
            TransportResult(ok = false, detail = "transient")
        }
        assertFalse(failAll.ok)
        assertEquals(3, attempts)
        assertEquals(listOf(2_500L, 8_000L), sleeps)

        // Erro terminal no-cluster-display aborta imediatamente na 1ª tentativa
        sleeps.clear()
        attempts = 0
        val terminal = engine.runWithRetry(reqTs = 100L, lastAccOffProvider = { 0L }) {
            attempts++
            TransportResult(ok = false, terminalError = ClusterRetryEngine.TERMINAL_NO_CLUSTER_DISPLAY, detail = "sem display")
        }
        assertFalse(terminal.ok)
        assertEquals(1, attempts)
        assertEquals(ClusterRetryEngine.TERMINAL_NO_CLUSTER_DISPLAY, terminal.terminalError)
        assertTrue(sleeps.isEmpty())

        // ACC_OFF após reqTs aborta antes da tentativa
        attempts = 0
        val abortedByAccOff = engine.runWithRetry(reqTs = 100L, lastAccOffProvider = { 150L }) {
            attempts++
            TransportResult(ok = true, displayId = 2)
        }
        assertFalse(abortedByAccOff.ok)
        assertEquals(0, attempts)
        assertEquals("stale_acc_off", abortedByAccOff.terminalError)
    }

    @Test
    fun autoContainerWhitelistAndRateLimitEnforcedAndChannel8Disabled() {
        assertEquals(setOf(0, 16, 17, 18, 29, 35), AutoContainerController.ALLOWED_COMMANDS)
        for (blocked in listOf(1, 30, 31, 41, 86, 90, 91, 92, 99, -1)) {
            assertFalse("Comando $blocked deve ser bloqueado", AutoContainerController.isCommandAllowed(blocked))
        }

        var nowMs = 10_000L
        val sleeps = mutableListOf<Long>()
        val sent = mutableListOf<Int>()
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
                    assertEquals(1000, type)
                    sent.add(infoInt)
                    return AutoContainerCallResult(success = true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = {
                sleeps.add(it)
                nowMs += it
            },
            monotonicMs = { nowMs },
        )

        assertTrue(controller.sendRawCommand(16).success)
        nowMs += 300L
        assertTrue(controller.sendRawCommand(35).success)
        assertEquals(listOf(16, 35), sent)
        assertEquals("Rate-limit deve completar os 800 ms restantes até 1100 ms", listOf(800L), sleeps)

        // Bloqueio explícito de todos os comandos proibidos
        for (blocked in listOf(1, 30, 31, 41, 86, 90, 91, 92)) {
            assertFalse(controller.sendRawCommand(blocked).success)
        }

        // Canal 8 (cmdId=2..5) bloqueado em produção
        for (blockedCmdId in listOf(2, 3, 4, 5)) {
            val payload = IntercomFlatBufferCodec.encode(com.bydmax.app.cluster.IntercomMessage(cmdId = blockedCmdId, subId = 0))
            assertFalse("Canal 8 cmdId=$blockedCmdId deve ser bloqueado", controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, payload).success)
        }
    }

    @Test
    fun displayTrackerIgnoresOwnVirtualDisplaysAndEnforcesBarriers() {
        var nowMs = 1_000L
        val tracker = ClusterDisplayTracker(
            elapsedClockMs = { nowMs },
            sleeper = { nowMs += it },
            logSink = {},
        )

        tracker.registerOwnVirtualDisplay(5)
        assertFalse(tracker.isTrackedSecondaryDisplay(0))
        assertFalse(tracker.isTrackedSecondaryDisplay(5))
        assertTrue(tracker.isTrackedSecondaryDisplay(2))

        tracker.handleDisplayAdded(2)
        assertEquals(8_000L, tracker.remainingStabilizationMs(hasActiveSecondaryDisplay = true, nowElapsedMs = 1_000L))
        assertEquals(0L, tracker.remainingStabilizationMs(hasActiveSecondaryDisplay = true, nowElapsedMs = 9_001L))

        nowMs = 9_001L
        tracker.handleDisplayRemoved(2)
        assertEquals(75_000L, tracker.remainingStabilizationMs(hasActiveSecondaryDisplay = false, nowElapsedMs = 9_001L))
        assertEquals(0L, tracker.remainingStabilizationMs(hasActiveSecondaryDisplay = false, nowElapsedMs = 84_001L))
    }

    @Test
    fun transportSelectorChoosesFirstAvailableAndAutoServiceBinderDegradesSafely() {
        val qt = FakeTransport(id = "qt", available = false, supportsSplitScreen = true)
        val native = FakeTransport(id = "native", available = true, supportsSplitScreen = false)
        val virtual = FakeTransport(id = "virtual", available = true, supportsSplitScreen = false)
        val selected = ClusterTransportSelector(listOf(qt, native, virtual)).select()
        assertEquals("native", selected.id)
        assertFalse(selected.supportsSplitScreen)

        assertFalse(ClusterAutoServiceBinder.readInstrumentNaviType { null }.available)
        assertFalse(ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(0) { null }.success)
        assertFalse(ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(5) { null }.success)
        assertFalse(ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(2) { null }.success)
    }

    @Test
    fun qtFissionTransportSelectedOnDiLink3WithoutActiveSecondaryDisplay() {
        // Caso 1: fission_single_os vazio (bloqueado no UID do app) + inswver 6125f* + SEM display secundário
        val byInswver = QtFissionTransport.evaluateAvailability(
            fissionSingleOs = "",
            inswver = "6125f_240815",
            deviceInfo = "msm8998",
            daemonAutoContainerAvailable = false,
            externalDisplayNames = emptyList(),
            hasContainerServicePkg = false,
        )
        assertTrue("Deve selecionar QtFissionTransport por inswver 6125f* mesmo sem displayId > 0", byInswver.first)
        assertTrue(byInswver.second.contains("6125f"))

        // Caso 2: fission_single_os=0 + SEM daemon + SEM display secundário
        val byProp = QtFissionTransport.evaluateAvailability(
            fissionSingleOs = "0",
            inswver = "",
            deviceInfo = "",
            daemonAutoContainerAvailable = false,
            externalDisplayNames = emptyList(),
            hasContainerServicePkg = false,
        )
        assertTrue(byProp.first)
        assertTrue(byProp.second.contains("fission_single_os=0"))

        // Caso 3: fission_single_os=0 ausente, mas com com.byd.containerservice instalado (antes do daemon subir)
        val byPkg = QtFissionTransport.evaluateAvailability(
            fissionSingleOs = "",
            inswver = "",
            deviceInfo = "",
            daemonAutoContainerAvailable = false,
            externalDisplayNames = emptyList(),
            hasContainerServicePkg = true,
        )
        assertTrue(byPkg.first)
        assertTrue(byPkg.second.contains(QtFissionTransport.CONTAINER_SERVICE_PKG))

        // Caso 4: Single-OS explícito (fission_single_os=1) sem daemon e sem display fission_ -> NÃO seleciona QtFission
        val singleOs = QtFissionTransport.evaluateAvailability(
            fissionSingleOs = "1",
            inswver = "DiLink5.0_2501",
            deviceInfo = "di5",
            daemonAutoContainerAvailable = false,
            externalDisplayNames = emptyList(),
            hasContainerServicePkg = true,
        )
        assertFalse(singleOs.first)

        // Caso 5: ClusterTransportSelector prioriza QtFissionTransport (supportsSplitScreen=true) sobre VirtualDisplay
        val qt = FakeTransport(id = "qt_fission", available = byInswver.first, supportsSplitScreen = true)
        val virtual = FakeTransport(id = "virtual_display", available = true, supportsSplitScreen = false)
        val chosen = ClusterTransportSelector(listOf(qt, virtual)).select()
        assertEquals("qt_fission", chosen.id)
        assertTrue(chosen.supportsSplitScreen)

        // Caso 6: Falha do transport propaga motivo real em lastTransitionLabel e lastError
        val failingTransport = FakeTransport(
            id = "qt_fission",
            available = true,
            onStart = {
                TransportResult(
                    ok = false,
                    terminalError = ClusterRetryEngine.TERMINAL_NO_CLUSTER_DISPLAY,
                    detail = "waitForDisplay timeout 8000ms (displays=[0])",
                )
            },
        )
        val orch = ClusterProjectionOrchestrator(
            prefs = InMemoryClusterEnginePrefs(),
            transportProvider = { failingTransport },
            logSink = {},
        )
        val failRes = orch.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "user-started")
        assertFalse(failRes.ok)
        assertTrue(orch.currentState().lastError!!.contains("waitForDisplay timeout 8000ms"))
        assertTrue(orch.currentState().lastTransitionLabel.contains("displays=[0]"))
    }

    @Test
    fun qtFissionWakeSequenceUsesProfile29AndNeverUsesBlocked30Or31() {
        // Sem display secundário (displays=[0]): usa perfil 8.8" (29) antes de 16->35(/17)
        assertEquals(
            listOf(29, 16, 35),
            QtFissionTransport.buildQtWakeSequence(ClusterMode.FULL_SCREEN, displayAlreadyExists = false),
        )
        assertEquals(
            listOf(29, 16, 35, 17),
            QtFissionTransport.buildQtWakeSequence(ClusterMode.SPLIT_SCREEN, displayAlreadyExists = false),
        )
        // Display já existente: não reenvia 29 nem 35
        assertEquals(
            listOf(16),
            QtFissionTransport.buildQtWakeSequence(ClusterMode.FULL_SCREEN, displayAlreadyExists = true),
        )
        assertEquals(
            listOf(16, 17),
            QtFissionTransport.buildQtWakeSequence(ClusterMode.SPLIT_SCREEN, displayAlreadyExists = true),
        )
        // Fallback 29->35->16 usa apenas comandos da whitelist estrita (nunca 30/31/1)
        assertEquals(listOf(29, 35, 16), QtFissionTransport.FALLBACK_DISPLAY_WAKE_SEQUENCE)
        assertTrue(QtFissionTransport.FALLBACK_DISPLAY_WAKE_SEQUENCE.all { AutoContainerController.isCommandAllowed(it) })
        assertFalse(AutoContainerController.isCommandAllowed(30))
        assertFalse(AutoContainerController.isCommandAllowed(31))

        // Flags fullscreen/imersivas exatas (0x780, 0x680 e 0x1706)
        assertEquals(0x780, ClusterPresentationHost.FULLSCREEN_WINDOW_FLAGS)
        assertEquals(0x680, SecondaryClusterActivity.FALLBACK_WINDOW_FLAGS)
        assertEquals(0x1706, ClusterPresentationHost.IMMERSIVE_SYSTEM_UI_FLAGS)
    }
}
