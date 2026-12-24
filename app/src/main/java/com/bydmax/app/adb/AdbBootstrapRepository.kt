package com.bydmax.app.adb

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Resultado da verificação de segurança (SafetyGate) antes de sondar/parear/configurar ADB. */
data class AdbSafetyStatus(
    val moving: Boolean,
    val simulation: Boolean,
)

/** Hooks opcionais de plataforma (mockáveis em testes JVM) usados no checklist completo. */
interface AdbPlatformHooks {
    fun isDevToolsInstalled(): Boolean = false
    fun isAppStartMgmtInstalled(): Boolean = false
    fun isByd100f(): Boolean = false
    fun isByd100fEnabled(): Boolean = false
    fun isByd100fSuspended(): Boolean = false
    fun readAdbdServiceState(): String? = null
    fun myUid(): Int = 0
    fun diagnoseRevive(): AdbdReviveResult = AdbdReviveResult(AdbdReviveStatus.NOT_NEEDED, "AdbdRevive não configurado")
    fun reviveIfNeeded(port: Int): AdbdReviveResult = AdbdReviveResult(AdbdReviveStatus.NOT_NEEDED, "AdbdRevive não configurado")
    fun markByd100fPrepared() {}
    fun applyByd100fNow(): Byd100fApplyReport = Byd100fApplyReport(throttled = false, hasPermission = false, results = emptyList())
}

/**
 * Repositório e máquina de estados do ADB Bootstrap Local (`127.0.0.1:<porta>`).
 *
 * Responsabilidades (100% ADB puro, zero UI de Cluster):
 * - Descobrir porta via `service.adb.tcp.port` (fallback `5555`).
 * - Executar sondagem de porta + `AdbdRevive` (quando seguro e autorizado) + handshake RSA + `shell echo ok`.
 * - Executar o checklist completo com resultado verde/vermelho por etapa.
 * - Respeitar [AdbSafetyStatus] (SafetyGate: bloqueia ações quando `speed > 0` ou modo Simular).
 * - Gerenciar recuperação automática pós-reboot/sleep com [AdbBackoffPolicy] limitado (sem loop infinito).
 */
class AdbBootstrapRepository(
    private val transport: LocalAdbTransport,
    private val safetyProvider: () -> AdbSafetyStatus,
    private val scheduler: AdbRecoveryScheduler,
    private val backoffPolicy: AdbBackoffPolicy = AdbBackoffPolicy(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val probeTimeoutMs: Int = DEFAULT_PROBE_TIMEOUT_MS,
    private val echoTimeoutMs: Int = DEFAULT_ECHO_TIMEOUT_MS,
    private val platformHooks: AdbPlatformHooks = object : AdbPlatformHooks {},
    private val session: AdbSession = AdbSession(transport = transport, echoTimeoutMs = echoTimeoutMs),
) {
    private val lock = Any()
    private val probing = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(AdbBootstrapSnapshot) -> Unit>()
    private var pendingRetry: AdbRecoveryScheduler.Cancellable? = null

    @Volatile
    private var currentSnapshot: AdbBootstrapSnapshot = AdbBootstrapSnapshot()

    fun snapshot(): AdbBootstrapSnapshot = currentSnapshot

    fun addListener(listener: (AdbBootstrapSnapshot) -> Unit) {
        listeners.add(listener)
        listener(currentSnapshot)
    }

    fun removeListener(listener: (AdbBootstrapSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    /** Inicializa/inspeciona o par de chaves RSA e flags do ambiente sem disparar conexão TCP. */
    fun refreshKeyStatus() {
        scheduler.execute {
            val keyInfo = runCatching { transport.ensureKeyPair() }
                .getOrElse { AdbKeyInfo(ready = false, fingerprint = null) }
            val safety = safetyProvider()
            val discoveredPort = runCatching { transport.discoverPort() }
                .getOrDefault(AdbBootstrapSnapshot.LOCAL_PORT)
            val devTools = runCatching { platformHooks.isDevToolsInstalled() }.getOrDefault(false)
            val autoStart = runCatching { platformHooks.isAppStartMgmtInstalled() }.getOrDefault(false)
            val isByd100f = runCatching { platformHooks.isByd100f() }.getOrDefault(false)
            val adbdState = runCatching { platformHooks.readAdbdServiceState() }.getOrNull()
            update {
                copy(
                    port = discoveredPort,
                    adbdServiceState = adbdState,
                    rsaKeyReady = keyInfo.ready,
                    rsaKeyFingerprint = keyInfo.fingerprint,
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    devToolsAvailable = devTools,
                    appStartMgmtAvailable = autoStart,
                    byd100fDetected = isByd100f,
                    byd100fEnabled = if (isByd100f) platformHooks.isByd100fEnabled() else false,
                    byd100fSuspended = if (isByd100f) platformHooks.isByd100fSuspended() else false,
                )
            }
            setStep(
                id = AdbChecklistStepId.DEV_TOOLS_READY,
                status = if (devTools) AdbStepStatus.PASS else AdbStepStatus.SKIPPED,
                detail = if (devTools) "com.byd.byddevelopmenttools disponível" else "Não instalado (use Opções do Desenvolvedor)",
            )
            setStep(
                id = AdbChecklistStepId.RSA_KEY_READY,
                status = if (keyInfo.ready) AdbStepStatus.PASS else AdbStepStatus.FAIL,
                detail = if (keyInfo.ready) "Pronta (${keyInfo.fingerprint ?: "sem fingerprint"})" else "Falha ao gerar/ler chave RSA",
            )
            setStep(
                id = AdbChecklistStepId.AUTOSTART_OPTIONAL,
                status = if (autoStart) AdbStepStatus.PENDING else AdbStepStatus.SKIPPED,
                detail = if (autoStart) "Disponível · toque para abrir" else "Não disponível neste firmware",
            )
        }
    }

    /** Atualiza os sinalizadores de SafetyGate (ex.: veículo começou a se mover). */
    fun refreshSafetyStatus() {
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
        }
        val isByd100f = runCatching { platformHooks.isByd100f() }.getOrDefault(currentSnapshot.byd100fDetected)
        update {
            copy(
                blockedByMotion = safety.moving,
                blockedBySimulation = safety.simulation,
                nextRetryDelayMs = if (safety.moving || safety.simulation) 0L else nextRetryDelayMs,
                byd100fDetected = isByd100f,
                byd100fEnabled = if (isByd100f) platformHooks.isByd100fEnabled() else false,
                byd100fSuspended = if (isByd100f) platformHooks.isByd100fSuspended() else false,
            )
        }
    }

    /** Regenera o par RSA local (revoga a confiança atual na central, protegido por SafetyGate). */
    fun regenerateKeyPair() {
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            update { copy(blockedByMotion = safety.moving, blockedBySimulation = safety.simulation) }
            return
        }
        if (!probing.compareAndSet(false, true)) return
        scheduler.execute {
            try {
                val keyInfo = runCatching { transport.regenerateKeyPair() }
                    .getOrElse { AdbKeyInfo(ready = false, fingerprint = null) }
                update {
                    copy(
                        state = AdbBootstrapState.IDLE,
                        rsaKeyReady = keyInfo.ready,
                        rsaAuthorized = false,
                        rsaKeyFingerprint = keyInfo.fingerprint,
                        lastEchoOutput = null,
                        lastError = if (keyInfo.ready) "Nova chave RSA gerada. Aceite a nova autorização na central." else "Falha ao regenerar chave RSA.",
                    )
                }
                setStep(
                    id = AdbChecklistStepId.RSA_KEY_READY,
                    status = if (keyInfo.ready) AdbStepStatus.PASS else AdbStepStatus.FAIL,
                    detail = if (keyInfo.ready) "Regenerada (${keyInfo.fingerprint ?: "ok"}) — reautorize na central" else "Falha ao regenerar",
                )
                setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.PENDING, "Aguardando nova autorização RSA")
            } finally {
                probing.set(false)
            }
        }
    }

    /** Acionado manualmente pelo usuário para testar/reconectar rapidamente. */
    fun testOrReconnectManual() {
        triggerProbe(AdbBootstrapTrigger.MANUAL)
    }

    /** Executa o fluxo completo com checklist verde/vermelho etapa por etapa. */
    fun runFullSetupChecklist() {
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
            update {
                copy(
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    nextRetryDelayMs = 0L,
                    lastTrigger = AdbBootstrapTrigger.FULL_SETUP,
                )
            }
            return
        }
        if (!probing.compareAndSet(false, true)) return
        cancelPendingRetry()
        scheduler.execute {
            try {
                runFullSetupSync()
            } finally {
                probing.set(false)
            }
        }
    }

    /** Acionado automaticamente em `BOOT_COMPLETED`, wake de tela ou retorno ao app. */
    fun requestAutoRecovery(trigger: AdbBootstrapTrigger) {
        require(trigger != AdbBootstrapTrigger.MANUAL && trigger != AdbBootstrapTrigger.FULL_SETUP) {
            "Use testOrReconnectManual ou runFullSetupChecklist para ação manual"
        }
        val snap = currentSnapshot
        if (snap.state == AdbBootstrapState.CONNECTED) {
            return
        }
        triggerProbe(trigger)
    }

    fun reset() {
        cancelPendingRetry()
        val safety = safetyProvider()
        update {
            AdbBootstrapSnapshot(
                state = AdbBootstrapState.IDLE,
                port = port,
                rsaKeyReady = rsaKeyReady,
                rsaKeyFingerprint = rsaKeyFingerprint,
                blockedByMotion = safety.moving,
                blockedBySimulation = safety.simulation,
                devToolsAvailable = devToolsAvailable,
                appStartMgmtAvailable = appStartMgmtAvailable,
                byd100fDetected = byd100fDetected,
                byd100fEnabled = byd100fEnabled,
                byd100fSuspended = byd100fSuspended,
            )
        }
    }

    internal fun triggerProbe(trigger: AdbBootstrapTrigger) {
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
            update {
                copy(
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    nextRetryDelayMs = 0L,
                    lastTrigger = trigger,
                )
            }
            return
        }

        if (!probing.compareAndSet(false, true)) {
            return
        }

        if (trigger != AdbBootstrapTrigger.RETRY) {
            cancelPendingRetry()
        }

        val nextAttempt = if (trigger == AdbBootstrapTrigger.RETRY) {
            currentSnapshot.retryAttempt + 1
        } else {
            0
        }

        scheduler.execute {
            try {
                runProbeSync(trigger, nextAttempt, tryRevive = trigger != AdbBootstrapTrigger.MANUAL || !currentSnapshot.portOpen)
            } finally {
                probing.set(false)
            }
        }
    }

    private fun runProbeSync(trigger: AdbBootstrapTrigger, attemptCount: Int, tryRevive: Boolean): Boolean {
        val now = clockMs()
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
            update {
                copy(
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    nextRetryDelayMs = 0L,
                    lastTrigger = trigger,
                )
            }
            return false
        }

        // Etapa 1: Ferramentas BYD
        val devTools = runCatching { platformHooks.isDevToolsInstalled() }.getOrDefault(false)
        setStep(
            AdbChecklistStepId.DEV_TOOLS_READY,
            if (devTools) AdbStepStatus.PASS else AdbStepStatus.SKIPPED,
            if (devTools) "com.byd.byddevelopmenttools disponível" else "Não instalado (use Opções do Desenvolvedor)",
        )

        // Etapa 2: Descoberta da porta TCP
        setStep(AdbChecklistStepId.PORT_DISCOVERY, AdbStepStatus.RUNNING, "Lendo service.adb.tcp.port…")
        val port = runCatching { transport.discoverPort() }.getOrDefault(AdbBootstrapSnapshot.LOCAL_PORT)
        val adbdState = runCatching { platformHooks.readAdbdServiceState() }.getOrNull()
        setStep(
            AdbChecklistStepId.PORT_DISCOVERY,
            AdbStepStatus.PASS,
            "Porta selecionada: 127.0.0.1:$port (init.svc.adbd=${adbdState ?: "desconhecido"})",
        )

        // Etapa 4 (pré-handshake): Chave RSA local
        setStep(AdbChecklistStepId.RSA_KEY_READY, AdbStepStatus.RUNNING, "Verificando par RSA…")
        val keyInfo = runCatching { transport.ensureKeyPair() }
            .getOrElse {
                setStep(
                    AdbChecklistStepId.RSA_KEY_READY,
                    AdbStepStatus.FAIL,
                    "Erro ao preparar chave RSA: ${it.message ?: it.javaClass.simpleName}",
                )
                update {
                    copy(
                        state = AdbBootstrapState.ERROR,
                        port = port,
                        adbdServiceState = adbdState,
                        rsaKeyReady = false,
                        rsaAuthorized = false,
                        lastProbeAtMs = now,
                        lastError = "Falha ao preparar chave RSA local: ${it.message ?: it.javaClass.simpleName}",
                        lastTrigger = trigger,
                        blockedByMotion = false,
                        blockedBySimulation = false,
                        devToolsAvailable = devTools,
                    )
                }
                return false
            }
        setStep(
            AdbChecklistStepId.RSA_KEY_READY,
            if (keyInfo.ready) AdbStepStatus.PASS else AdbStepStatus.FAIL,
            if (keyInfo.ready) "Pronta em noBackupFilesDir (${keyInfo.fingerprint ?: "ok"})" else "Chave indisponível",
        )

        update {
            copy(
                state = AdbBootstrapState.PROBING_PORT,
                port = port,
                adbdServiceState = adbdState,
                rsaKeyReady = keyInfo.ready,
                rsaKeyFingerprint = keyInfo.fingerprint,
                lastProbeAtMs = now,
                lastError = null,
                blockedByMotion = false,
                blockedBySimulation = false,
                recoveryExhausted = false,
                nextRetryDelayMs = 0L,
                retryAttempt = attemptCount,
                lastTrigger = trigger,
                devToolsAvailable = devTools,
            )
        }

        // Etapa 3: Sonda da porta TCP (+ AdbdRevive opcional se fechada)
        val host = AdbBootstrapSnapshot.LOCAL_HOST
        setStep(AdbChecklistStepId.TCP_PORT_OPEN, AdbStepStatus.RUNNING, "Sondando $host:$port…")
        var portOpen = runCatching { transport.probePort(host, port, probeTimeoutMs) }.getOrElse { false }

        if (!portOpen && tryRevive) {
            val revive = runCatching { platformHooks.reviveIfNeeded(port) }.getOrNull()
            if (revive != null && revive.status == AdbdReviveStatus.REVIVED) {
                portOpen = true
                setStep(AdbChecklistStepId.ADBD_REVIVE_READY, AdbStepStatus.PASS, revive.detail)
            } else if (revive != null && revive.status != AdbdReviveStatus.NOT_NEEDED) {
                setStep(
                    AdbChecklistStepId.ADBD_REVIVE_READY,
                    if (revive.status == AdbdReviveStatus.NO_PERMISSION) AdbStepStatus.PENDING else AdbStepStatus.FAIL,
                    revive.detail,
                )
            }
        }

        if (!portOpen) {
            setStep(
                AdbChecklistStepId.TCP_PORT_OPEN,
                AdbStepStatus.FAIL,
                "Porta $host:$port fechada. Abra BYD DevTools e habilite \"Wireless adb debug switch\" e \"Debug mode when USB is connected\".",
            )
            setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.PENDING, "Aguardando porta aberta")
            handleNonConnected(
                targetState = AdbBootstrapState.NEEDS_MANUAL_ENABLE,
                port = port,
                portOpen = false,
                error = null,
                trigger = trigger,
                attemptCount = attemptCount,
                now = now,
                keyInfo = keyInfo,
            )
            return false
        }
        setStep(AdbChecklistStepId.TCP_PORT_OPEN, AdbStepStatus.PASS, "Porta $host:$port respondendo.")

        // Etapa 5: Handshake RSA + shell echo ok
        setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.RUNNING, "Autenticando RSA e executando echo ok…")
        return when (val result = transport.connectAndEcho(host, port, echoTimeoutMs)) {
            is AdbEchoResult.Success -> {
                cancelPendingRetry()
                runCatching { platformHooks.markByd100fPrepared() }
                setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.PASS, "Conectado · shell echo '${result.output}'")
                update {
                    copy(
                        state = AdbBootstrapState.CONNECTED,
                        port = port,
                        portOpen = true,
                        rsaKeyReady = keyInfo.ready,
                        rsaKeyFingerprint = keyInfo.fingerprint,
                        rsaAuthorized = true,
                        lastEchoOutput = result.output,
                        lastProbeAtMs = now,
                        lastSuccessAtMs = now,
                        lastError = null,
                        retryAttempt = 0,
                        nextRetryDelayMs = 0L,
                        recoveryExhausted = false,
                        blockedByMotion = false,
                        blockedBySimulation = false,
                        lastTrigger = trigger,
                    )
                }
                true
            }

            is AdbEchoResult.AwaitingAuth -> {
                setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.FAIL, result.detail)
                handleNonConnected(
                    targetState = AdbBootstrapState.AWAITING_AUTH,
                    port = port,
                    portOpen = true,
                    error = result.detail,
                    trigger = trigger,
                    attemptCount = attemptCount,
                    now = now,
                    keyInfo = keyInfo,
                    allowRetryOnManual = true,
                )
                false
            }

            is AdbEchoResult.PortClosed -> {
                setStep(AdbChecklistStepId.TCP_PORT_OPEN, AdbStepStatus.FAIL, result.detail)
                setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.FAIL, result.detail)
                handleNonConnected(
                    targetState = AdbBootstrapState.NEEDS_MANUAL_ENABLE,
                    port = port,
                    portOpen = false,
                    error = result.detail,
                    trigger = trigger,
                    attemptCount = attemptCount,
                    now = now,
                    keyInfo = keyInfo,
                )
                false
            }

            is AdbEchoResult.Failure -> {
                setStep(AdbChecklistStepId.ADB_HANDSHAKE, AdbStepStatus.FAIL, result.detail)
                handleNonConnected(
                    targetState = AdbBootstrapState.ERROR,
                    port = port,
                    portOpen = true,
                    error = result.detail,
                    trigger = trigger,
                    attemptCount = attemptCount,
                    now = now,
                    keyInfo = keyInfo,
                )
                false
            }
        }
    }

    private fun runFullSetupSync() {
        val now = clockMs()
        update {
            copy(
                setupRunning = true,
                lastChecklistRunAtMs = now,
                lastTrigger = AdbBootstrapTrigger.FULL_SETUP,
                checklist = AdbChecklistItem.initialList(),
            )
        }
        try {
            val connected = runProbeSync(AdbBootstrapTrigger.FULL_SETUP, attemptCount = 0, tryRevive = true)
            if (!connected) {
                // Marca etapas dependentes como pendentes/puladas com razão clara
                for (pendingId in listOf(
                    AdbChecklistStepId.PERMISSIONS_GRANTED,
                    AdbChecklistStepId.APPOPS_CONFIGURED,
                    AdbChecklistStepId.BATTERY_NET_WHITELIST,
                    AdbChecklistStepId.ACCESSIBILITY_MEDIA,
                )) {
                    setStep(pendingId, AdbStepStatus.PENDING, "Aguardando conexão ADB")
                }
                val diag = runCatching { platformHooks.diagnoseRevive() }.getOrNull()
                if (diag != null) {
                    setStep(
                        AdbChecklistStepId.ADBD_REVIVE_READY,
                        if (diag.status == AdbdReviveStatus.NO_PERMISSION) AdbStepStatus.FAIL else AdbStepStatus.PASS,
                        diag.detail,
                    )
                }
                val isByd100f = runCatching { platformHooks.isByd100f() }.getOrDefault(false)
                setStep(
                    AdbChecklistStepId.BYD100F_PERSISTENCE,
                    if (isByd100f) AdbStepStatus.PENDING else AdbStepStatus.SKIPPED,
                    if (isByd100f) "Aguardando conexão ADB para preparar recuperação" else "Não aplicável (não é BYD100F / Android 14)",
                )
                return
            }

            // Etapa 8: Permissões declaradas no Manifest (inclui WRITE_SECURE_SETTINGS!)
            setStep(AdbChecklistStepId.PERMISSIONS_GRANTED, AdbStepStatus.RUNNING, "Concedendo permissões declaradas…")
            val permOutcome = AdbSetupBootstrapper.grantDeclaredPermissions(session)
            setStep(AdbChecklistStepId.PERMISSIONS_GRANTED, permOutcome.status, permOutcome.detail)

            // Etapa 6: Reavalia AdbdRevive após WRITE_SECURE_SETTINGS ser concedida
            setStep(AdbChecklistStepId.ADBD_REVIVE_READY, AdbStepStatus.RUNNING, "Verificando prontidão do AdbdRevive…")
            val reviveDiag = runCatching { platformHooks.diagnoseRevive() }.getOrNull()
            if (reviveDiag != null) {
                setStep(
                    AdbChecklistStepId.ADBD_REVIVE_READY,
                    if (reviveDiag.status == AdbdReviveStatus.NO_PERMISSION || reviveDiag.status == AdbdReviveStatus.ERROR) {
                        AdbStepStatus.FAIL
                    } else {
                        AdbStepStatus.PASS
                    },
                    reviveDiag.detail,
                )
            } else {
                setStep(AdbChecklistStepId.ADBD_REVIVE_READY, AdbStepStatus.SKIPPED, "Indisponível neste ambiente")
            }

            // Etapa 7: Persistência BYD100F (readback)
            val isByd100f = runCatching { platformHooks.isByd100f() }.getOrDefault(false)
            if (!isByd100f) {
                setStep(
                    AdbChecklistStepId.BYD100F_PERSISTENCE,
                    AdbStepStatus.SKIPPED,
                    "Não aplicável neste firmware (exclusivo BYD100F / Android 14).",
                )
                update { copy(byd100fDetected = false, byd100fSummary = "Não aplicável neste firmware") }
            } else {
                setStep(AdbChecklistStepId.BYD100F_PERSISTENCE, AdbStepStatus.RUNNING, "Aplicando e conferindo readback BYD100F…")
                val report = platformHooks.applyByd100fNow()
                val summary = report.compactSummary()
                setStep(
                    AdbChecklistStepId.BYD100F_PERSISTENCE,
                    if (report.allSatisfied) AdbStepStatus.PASS else AdbStepStatus.FAIL,
                    summary,
                )
                update {
                    copy(
                        byd100fDetected = true,
                        byd100fEnabled = platformHooks.isByd100fEnabled(),
                        byd100fSuspended = platformHooks.isByd100fSuspended(),
                        byd100fSummary = summary,
                    )
                }
            }

            // Etapa 9: AppOps
            setStep(AdbChecklistStepId.APPOPS_CONFIGURED, AdbStepStatus.RUNNING, "Configurando appops…")
            val opsOutcome = AdbSetupBootstrapper.configureAppOps(session)
            setStep(AdbChecklistStepId.APPOPS_CONFIGURED, opsOutcome.status, opsOutcome.detail)

            // Etapa 10: Bateria e rede
            setStep(AdbChecklistStepId.BATTERY_NET_WHITELIST, AdbStepStatus.RUNNING, "Aplicando whitelists de energia e rede…")
            val netOutcome = AdbSetupBootstrapper.configureBatteryAndNetwork(session, platformHooks.myUid())
            setStep(AdbChecklistStepId.BATTERY_NET_WHITELIST, netOutcome.status, netOutcome.detail)

            // Etapa 11: Acessibilidade e mídia
            setStep(AdbChecklistStepId.ACCESSIBILITY_MEDIA, AdbStepStatus.RUNNING, "Ativando mídia e acessibilidade…")
            val accessOutcome = AdbSetupBootstrapper.configureAccessibilityAndMedia(session)
            setStep(AdbChecklistStepId.ACCESSIBILITY_MEDIA, accessOutcome.status, accessOutcome.detail)

            // Etapa 12: Autostart opcional
            val autoStart = runCatching { platformHooks.isAppStartMgmtInstalled() }.getOrDefault(false)
            setStep(
                AdbChecklistStepId.AUTOSTART_OPTIONAL,
                if (autoStart) AdbStepStatus.PASS else AdbStepStatus.SKIPPED,
                if (autoStart) "Atalho pronto · toque para conferir no painel BYD" else "Pacote não instalado neste DiLink",
            )
            update { copy(appStartMgmtAvailable = autoStart) }
        } finally {
            update { copy(setupRunning = false, lastChecklistRunAtMs = clockMs()) }
        }
    }

    private fun handleNonConnected(
        targetState: AdbBootstrapState,
        port: Int,
        portOpen: Boolean,
        error: String?,
        trigger: AdbBootstrapTrigger,
        attemptCount: Int,
        now: Long,
        keyInfo: AdbKeyInfo,
        allowRetryOnManual: Boolean = false,
    ) {
        val shouldAutoRetry = (trigger != AdbBootstrapTrigger.MANUAL && trigger != AdbBootstrapTrigger.FULL_SETUP) || allowRetryOnManual
        val nextScheduledAttempt = attemptCount + 1
        val nextDelay = if (shouldAutoRetry) backoffPolicy.delayForAttempt(nextScheduledAttempt) else null
        val exhausted = shouldAutoRetry && nextDelay == null

        update {
            copy(
                state = targetState,
                port = port,
                portOpen = portOpen,
                rsaKeyReady = keyInfo.ready,
                rsaKeyFingerprint = keyInfo.fingerprint,
                rsaAuthorized = false,
                lastProbeAtMs = now,
                lastError = error,
                retryAttempt = attemptCount,
                nextRetryDelayMs = nextDelay ?: 0L,
                recoveryExhausted = exhausted,
                blockedByMotion = false,
                blockedBySimulation = false,
                lastTrigger = trigger,
            )
        }

        if (nextDelay != null) {
            scheduleRetry(nextDelay)
        } else {
            cancelPendingRetry()
        }
    }

    private fun setStep(id: AdbChecklistStepId, status: AdbStepStatus, detail: String?) {
        val now = clockMs()
        update {
            val nextList = checklist.map { item ->
                if (item.id == id) item.copy(status = status, detail = detail, updatedAtMs = now) else item
            }
            copy(checklist = nextList)
        }
    }

    private fun scheduleRetry(delayMs: Long) {
        synchronized(lock) {
            pendingRetry?.cancel()
            pendingRetry = scheduler.schedule(delayMs) {
                triggerProbe(AdbBootstrapTrigger.RETRY)
            }
        }
    }

    private fun cancelPendingRetry() {
        synchronized(lock) {
            pendingRetry?.cancel()
            pendingRetry = null
        }
    }

    private fun update(transform: AdbBootstrapSnapshot.() -> AdbBootstrapSnapshot) {
        val next: AdbBootstrapSnapshot
        synchronized(lock) {
            next = currentSnapshot.transform()
            currentSnapshot = next
        }
        for (listener in listeners) {
            listener(next)
        }
    }

    companion object {
        const val DEFAULT_PROBE_TIMEOUT_MS = 1_500
        const val DEFAULT_ECHO_TIMEOUT_MS = 4_000
    }
}
