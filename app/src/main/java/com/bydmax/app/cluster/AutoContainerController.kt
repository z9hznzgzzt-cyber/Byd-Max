package com.bydmax.app.cluster

/**
 * Controlador idempotente do serviço `AutoContainer` com whitelist estrita de comandos.
 *
 * Comprovação física no Song Pro DM-i 2025 (DiLink 3.0 / Android 10):
 * - Whitelist estrita: `{0, 16, 17, 18, 35}`.
 * - Bloqueio permanente de `1` (disconnect Qt), `30` (layout 12.3" que trava o painel 8.8") e qualquer ID fora da whitelist.
 * - Abertura Modo 16 (display ausente): `16 -> 1,1 s -> 35` cria `fission_bg_xdjaVirtualSurface`
 *   (`1280×480 @ 320 dpi`, 60 fps) sem travar.
 * - Fechamento / restauração Original BYD: `18 -> 1,1 s -> 0` devolve o painel original 100%.
 */
class AutoContainerController(
    private val transport: AutoContainerTransport,
    private val displayInspector: SecondaryDisplayInspector,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
    // [CLUSTER-LAB-0.7.4] Relógio monotônico injetável para rate-limit >= 1100 ms em sendRawCommand
    private val monotonicMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val lock = Any()

    @Volatile
    private var currentMode: ClusterMode = ClusterMode.UNKNOWN

    // [CLUSTER-LAB-0.7.4] Timestamp monotônico do último envio sendInfo(1000, ...)
    private var hasSentType1000: Boolean = false
    private var lastType1000SentAtMs: Long = 0L

    // [CLUSTER-LAB-0.7.4] Ganchos write-before-send / outcome do journal DIRTY/CLEAN no daemon
    @Volatile
    var beforeProjectionSend: ((String) -> String?)? = null

    // [CLUSTER-LAB-0.7.4] Notifica o journal sobre resultado real da restauração 18 -> 1100 ms -> 0
    @Volatile
    var onRestoreOutcome: ((ok: Boolean, rc: Int, detail: String) -> Unit)? = null

    fun currentMode(): ClusterMode = currentMode

    fun isServiceAvailable(): Boolean = transport.isServiceAvailable()

    fun inspectDisplay(): SecondaryDisplayInfo = displayInspector.inspect()

    fun dumpInterfaceSignatures(): List<String> = transport.dumpInterfaceSignatures()

    fun queryProjectionDisplayInfo(): AutoContainerCallResult {
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        return transport.queryProjectionDisplayInfo()
    }

    fun registerCallback(): AutoContainerCallResult {
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        return transport.registerCallback()
    }

    fun sendInfo2(channel: Int, payload: ByteArray): AutoContainerCallResult = synchronized(lock) {
        // [CLUSTER-LAB-0.7.4] Trava estrita Fase 1: Canal 8 é 100% somente-leitura (CMDID_1_QUERY, subId=0..4)
        if (channel == IntercomFlatBufferCodec.CHANNEL_INTERCOM) {
            val rejection = com.bydmax.app.cluster.lab.ClusterToPadResCodec.validatePhase1ReadOnlyChannel8(payload)
            if (rejection != null) {
                return AutoContainerCallResult(success = false, detail = rejection, returnCode = -2)
            }
        }
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        transport.sendInfo2(channel, payload)
    }

    // [CLUSTER-LAB-0.7.4] Porta controlada Fase 2: permite EXCLUSIVAMENTE cmdId=5 (subId=0); cmdId=2,3,4 seguem BLOQUEADOS
    fun sendPhase2SetTranslate(payload: ByteArray): AutoContainerCallResult = synchronized(lock) {
        val rejection = com.bydmax.app.cluster.lab.ClusterToPadResCodec.validatePhase2SetTranslateOnly(payload)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection, returnCode = -2)
        }
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        transport.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, payload)
    }

    /** Envia um comando bruto somente se aprovado pela whitelist estrita. */
    fun sendRawCommand(cmd: Int): AutoContainerCallResult = synchronized(lock) {
        val rejection = validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection, returnCode = -1)
        }
        // [CLUSTER-LAB-0.7.4] Write-before-send para comandos brutos de projeção (16/17/35)
        if (cmd == CMD_FULLSCREEN || cmd == CMD_SPLIT_SCREEN || cmd == CMD_CREATE_VIRTUAL_DISPLAY) {
            val blockReason = beforeProjectionSend?.invoke("raw_cmd:$cmd")
            if (blockReason != null) {
                return AutoContainerCallResult(success = false, detail = blockReason, returnCode = -6)
            }
        }
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        // [CLUSTER-LAB-0.7.4] Rate-limit monotônico obrigatório >= 1100 ms entre comandos sendInfo(1000, ...)
        enforceType1000RateLimitLocked()
        val result = transport.sendInfo(SEND_INFO_TYPE, cmd, "")
        recordType1000SendLocked()
        if (result.success) {
            when (cmd) {
                CMD_FULLSCREEN -> currentMode = ClusterMode.FULLSCREEN
                CMD_SPLIT_SCREEN -> currentMode = ClusterMode.SPLIT_SCREEN
                CMD_ORIGINAL_BYD -> currentMode = ClusterMode.ORIGINAL_BYD
            }
        }
        result
    }

    /** Aplica de forma idempotente um dos 3 modos do painel (16, 17 ou 18). */
    fun setMode(
        target: ClusterMode,
        force: Boolean = false,
    ): ModeTransitionResult = synchronized(lock) {
        if (target == ClusterMode.UNKNOWN) {
            return ModeTransitionResult(
                success = false,
                mode = currentMode,
                sentCommands = emptyList(),
                displayInfo = displayInspector.inspect(),
                serviceAvailable = transport.isServiceAvailable(),
                detail = "Modo alvo inválido",
            )
        }

        if (!transport.isServiceAvailable()) {
            return ModeTransitionResult(
                success = false,
                mode = currentMode,
                sentCommands = emptyList(),
                displayInfo = displayInspector.inspect(),
                serviceAvailable = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
            )
        }

        if (!force && currentMode == target) {
            return ModeTransitionResult(
                success = true,
                mode = currentMode,
                sentCommands = emptyList(),
                displayInfo = displayInspector.inspect(),
                serviceAvailable = true,
                detail = "Já está em ${target.label} (idempotente)",
            )
        }

        val sent = mutableListOf<Int>()
        val existingDisplay = displayInspector.inspect()
        when (target) {
            ClusterMode.FULLSCREEN -> {
                // [CLUSTER-LAB-0.7.4] Journal DIRTY write-before-send antes de 16 -> 1100 ms -> 35
                beforeProjectionSend?.invoke("setMode:16")?.let { return failureResult(sent, it) }
                val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                if (!r16.success) return failureResult(sent, r16.detail)
                if (!existingDisplay.available) {
                    sleeper(WAKE_INTERVAL_MS)
                    val r35 = dispatchChecked(CMD_CREATE_VIRTUAL_DISPLAY, sent)
                    if (!r35.success) return failureResult(sent, r35.detail)
                }
                currentMode = ClusterMode.FULLSCREEN
            }

            ClusterMode.SPLIT_SCREEN -> {
                // [CLUSTER-LAB-0.7.4] Journal DIRTY write-before-send antes de 17
                beforeProjectionSend?.invoke("setMode:17")?.let { return failureResult(sent, it) }
                if (!existingDisplay.available) {
                    val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                    if (!r16.success) return failureResult(sent, r16.detail)
                    sleeper(WAKE_INTERVAL_MS)
                    val r35 = dispatchChecked(CMD_CREATE_VIRTUAL_DISPLAY, sent)
                    if (!r35.success) return failureResult(sent, r35.detail)
                    sleeper(QUIRK_16_TO_17_DELAY_MS)
                } else if (currentMode == ClusterMode.ORIGINAL_BYD || currentMode == ClusterMode.UNKNOWN) {
                    val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                    if (!r16.success) return failureResult(sent, r16.detail)
                    sleeper(QUIRK_16_TO_17_DELAY_MS)
                }
                val r17 = dispatchChecked(CMD_SPLIT_SCREEN, sent)
                if (!r17.success) return failureResult(sent, r17.detail)
                currentMode = ClusterMode.SPLIT_SCREEN
            }

            ClusterMode.ORIGINAL_BYD -> {
                val r18 = dispatchChecked(CMD_ORIGINAL_BYD, sent)
                if (!r18.success) {
                    // [CLUSTER-LAB-0.7.4] Mantém journal DIRTY + bloqueio se 18 falhar
                    onRestoreOutcome?.invoke(false, r18.returnCode ?: -1, r18.detail ?: "Falha em cmd=18")
                    return failureResult(sent, r18.detail)
                }
                sleeper(RESTORE_18_TO_0_DELAY_MS)
                val r0 = dispatchChecked(CMD_QT_REFRESH, sent)
                if (!r0.success) {
                    // [CLUSTER-LAB-0.7.4] Mantém journal DIRTY + bloqueio se 0 falhar
                    onRestoreOutcome?.invoke(false, r0.returnCode ?: -1, r0.detail ?: "Falha em cmd=0")
                    return failureResult(sent, r0.detail)
                }
                currentMode = ClusterMode.ORIGINAL_BYD
                // [CLUSTER-LAB-0.7.4] Confirma CLEAN somente com rc=0 em 18 e 0
                val rc18 = r18.returnCode ?: 0
                val rc0 = r0.returnCode ?: 0
                val combinedRc = if (rc18 == 0 && rc0 == 0) 0 else (if (rc18 != 0) rc18 else rc0)
                onRestoreOutcome?.invoke(combinedRc == 0, combinedRc, "Restauração 18->0 concluída (rc=$combinedRc)")
            }

            ClusterMode.UNKNOWN -> Unit
        }

        ModeTransitionResult(
            success = true,
            mode = currentMode,
            sentCommands = sent.toList(),
            displayInfo = displayInspector.inspect(),
            serviceAvailable = true,
            detail = "Modo ${currentMode.label} aplicado",
        )
    }

    /** Restauração de segurança (Original BYD: `18 -> 1,1 s -> 0`), usada pelo watchdog, shutdown hook e UI. */
    fun restoreOriginal(force: Boolean = true): ModeTransitionResult =
        setMode(ClusterMode.ORIGINAL_BYD, force = force)

    private fun dispatchChecked(cmd: Int, sent: MutableList<Int>): AutoContainerCallResult {
        val rejection = validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection, returnCode = -1)
        }
        val result = transport.sendInfo(SEND_INFO_TYPE, cmd, "")
        recordType1000SendLocked() // [CLUSTER-LAB-0.7.4] Atualiza timestamp monotônico após todo envio type=1000
        if (result.success) {
            sent.add(cmd)
        }
        return result
    }

    // [CLUSTER-LAB-0.7.4] Garante intervalo mínimo >= 1100 ms entre chamadas sendInfo(1000, ...)
    private fun enforceType1000RateLimitLocked() {
        if (!hasSentType1000) return
        val elapsedMs = (monotonicMs() - lastType1000SentAtMs).coerceAtLeast(0L)
        val remainingMs = MIN_SEND_INFO_INTERVAL_MS - elapsedMs
        if (remainingMs > 0L) {
            sleeper(remainingMs)
        }
    }

    // [CLUSTER-LAB-0.7.4] Registra timestamp monotônico do último envio sendInfo(1000, ...)
    private fun recordType1000SendLocked() {
        hasSentType1000 = true
        lastType1000SentAtMs = monotonicMs()
    }

    private fun failureResult(sent: List<Int>, detail: String?): ModeTransitionResult =
        ModeTransitionResult(
            success = false,
            mode = currentMode,
            sentCommands = sent,
            displayInfo = displayInspector.inspect(),
            serviceAvailable = transport.isServiceAvailable(),
            detail = detail ?: "Falha ao enviar comando ao AutoContainer",
        )

    companion object {
        const val SEND_INFO_TYPE = 1000
        const val CMD_QT_REFRESH = 0
        const val CMD_FORBIDDEN_DISCONNECT = 1
        const val CMD_FULLSCREEN = 16
        const val CMD_SPLIT_SCREEN = 17
        const val CMD_ORIGINAL_BYD = 18
        const val CMD_FORBIDDEN_PROFILE_30 = 30
        const val CMD_FORBIDDEN_PROFILE_31 = 31 // [CLUSTER-LAB-0.7.4]
        const val CMD_CREATE_VIRTUAL_DISPLAY = 35
        const val WAKE_INTERVAL_MS = 1_100L
        const val QUIRK_16_TO_17_DELAY_MS = 1_100L // [CLUSTER-LAB-0.7.4] Intervalo mínimo >= 1100 ms entre sendInfo(1000, ...)
        const val RESTORE_18_TO_0_DELAY_MS = 1_100L
        const val MIN_SEND_INFO_INTERVAL_MS = 1_100L // [CLUSTER-LAB-0.7.4]

        val ALLOWED_COMMANDS: Set<Int> = setOf(
            CMD_FULLSCREEN,
            CMD_SPLIT_SCREEN,
            CMD_ORIGINAL_BYD,
            CMD_QT_REFRESH,
            CMD_CREATE_VIRTUAL_DISPLAY,
        )

        fun isCommandAllowed(cmd: Int): Boolean = cmd in ALLOWED_COMMANDS

        fun validateCommand(cmd: Int): String? {
            if (cmd == CMD_FORBIDDEN_DISCONNECT) {
                return "Comando 1 bloqueado permanentemente (desconecta o Qt e destrói o display)"
            }
            if (cmd == CMD_FORBIDDEN_PROFILE_30) {
                return "Comando 30 bloqueado permanentemente (layout 12.3\" que trava o painel 8.8\")"
            }
            if (cmd == CMD_FORBIDDEN_PROFILE_31) {
                return "Comando 31 bloqueado em 1280x480 / fora da whitelist permitida ($ALLOWED_COMMANDS)"
            }
            if (cmd !in ALLOWED_COMMANDS) {
                return "Comando $cmd fora da whitelist permitida ($ALLOWED_COMMANDS)"
            }
            return null
        }
    }
}
