package com.bydmax.app.cluster

/**
 * Controlador idempotente do serviço `AutoContainer` com whitelist estrita de comandos.
 *
 * Comprovação física no Song Pro DM-i 2025 (DiLink 3.0 / Android 10):
 * - Whitelist estrita: `{16, 17, 18, 0, 35, 29}`.
 * - Bloqueio permanente de `1` (disconnect Qt) e `30` (layout 12.3" que trava o painel 8.8").
 * - Abertura Modo 16 (display ausente): `16 -> 1,1 s -> 35` cria `fission_bg_xdjaVirtualSurface`
 *   (`1280×480 @ 320 dpi`, 60 fps) sem travar.
 * - Fechamento / restauração Original BYD: `18 -> 1,1 s -> 0` devolve o painel original 100%.
 */
class AutoContainerController(
    private val transport: AutoContainerTransport,
    private val displayInspector: SecondaryDisplayInspector,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
) {
    private val lock = Any()

    @Volatile
    private var currentMode: ClusterMode = ClusterMode.UNKNOWN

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
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        transport.sendInfo2(channel, payload)
    }

    /** Envia um comando bruto somente se aprovado pela whitelist estrita. */
    fun sendRawCommand(cmd: Int): AutoContainerCallResult = synchronized(lock) {
        val rejection = validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection, returnCode = -1)
        }
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
                returnCode = -1,
            )
        }
        transport.sendInfo(SEND_INFO_TYPE, cmd, "")
    }

    /** Aplica de forma idempotente um dos 3 modos do painel (16, 17 ou 18). */
    fun setMode(
        target: ClusterMode,
        enableProfile29: Boolean = false,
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
                if (enableProfile29) {
                    val r29 = dispatchChecked(CMD_PROFILE_8_8, sent)
                    if (!r29.success) return failureResult(sent, r29.detail)
                    sleeper(WAKE_INTERVAL_MS)
                }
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
                if (enableProfile29) {
                    val r29 = dispatchChecked(CMD_PROFILE_8_8, sent)
                    if (!r29.success) return failureResult(sent, r29.detail)
                    sleeper(WAKE_INTERVAL_MS)
                }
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
                if (!r18.success) return failureResult(sent, r18.detail)
                sleeper(RESTORE_18_TO_0_DELAY_MS)
                val r0 = dispatchChecked(CMD_QT_REFRESH, sent)
                if (!r0.success) return failureResult(sent, r0.detail)
                currentMode = ClusterMode.ORIGINAL_BYD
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
        setMode(ClusterMode.ORIGINAL_BYD, enableProfile29 = false, force = force)

    private fun dispatchChecked(cmd: Int, sent: MutableList<Int>): AutoContainerCallResult {
        val rejection = validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection, returnCode = -1)
        }
        val result = transport.sendInfo(SEND_INFO_TYPE, cmd, "")
        if (result.success) {
            sent.add(cmd)
        }
        return result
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
        const val CMD_PROFILE_8_8 = 29
        const val CMD_FORBIDDEN_PROFILE_30 = 30
        const val CMD_CREATE_VIRTUAL_DISPLAY = 35
        const val WAKE_INTERVAL_MS = 1_100L
        const val PROFILE_29_DELAY_MS = 1_100L
        const val QUIRK_16_TO_17_DELAY_MS = 1_000L
        const val RESTORE_18_TO_0_DELAY_MS = 1_100L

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
            if (cmd !in ALLOWED_COMMANDS) {
                return "Comando $cmd fora da whitelist permitida ($ALLOWED_COMMANDS)"
            }
            return null
        }
    }
}
