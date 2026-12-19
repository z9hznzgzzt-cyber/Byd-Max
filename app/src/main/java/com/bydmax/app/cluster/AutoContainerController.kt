package com.bydmax.app.cluster

/**
 * Controlador idempotente do serviço `AutoContainer` com whitelist estrita de comandos.
 *
 * Regras de segurança e quirks do DiLink 3.0 (Song Pro DM-i 2025):
 * - Whitelist estrita: somente {16, 17, 18, 0, 29}. Qualquer outro comando — em especial `1`
 *   (desconecta o Qt e destrói o display) e `30`/`35` (travam o display no DiLink 3.0) —
 *   é bloqueado explicitamente.
 * - Modo 16 (Tela cheia / Qt standby): envia 16 (ou `29 -> ~1,08 s -> 16` se `enableProfile29 = true`).
 * - Modo 17 (Meia-tela):
 *   - Com `enableProfile29 = true`: envia `29 -> ~1,08 s -> 16 -> ~1,08 s -> 17`.
 *   - Sem `enableProfile29`: se o modo atual for 18 ou desconhecido, envia `16 -> ~1,08 s -> 17`.
 * - Modo 18 (Original BYD): envia `18 -> ~1,09 s -> 0` (refresh do stream de vídeo do Qt).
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

    /** Envia um comando bruto somente se aprovado pela whitelist estrita. */
    fun sendRawCommand(cmd: Int): AutoContainerCallResult = synchronized(lock) {
        val rejection = validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection)
        }
        if (!transport.isServiceAvailable()) {
            return AutoContainerCallResult(
                success = false,
                detail = "Serviço AutoContainer indisponível neste dispositivo",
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
        when (target) {
            ClusterMode.FULLSCREEN -> {
                if (enableProfile29) {
                    val r29 = dispatchChecked(CMD_PROFILE_8_8, sent)
                    if (!r29.success) return failureResult(sent, r29.detail)
                    sleeper(PROFILE_29_DELAY_MS)
                }
                val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                if (!r16.success) return failureResult(sent, r16.detail)
                currentMode = ClusterMode.FULLSCREEN
            }

            ClusterMode.SPLIT_SCREEN -> {
                if (enableProfile29) {
                    val r29 = dispatchChecked(CMD_PROFILE_8_8, sent)
                    if (!r29.success) return failureResult(sent, r29.detail)
                    sleeper(PROFILE_29_DELAY_MS)
                    val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                    if (!r16.success) return failureResult(sent, r16.detail)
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

    /** Restauração de segurança (Original BYD: 18 -> ~1,09 s -> 0), usada pelo watchdog, shutdown hook e UI. */
    fun restoreOriginal(force: Boolean = true): ModeTransitionResult =
        setMode(ClusterMode.ORIGINAL_BYD, enableProfile29 = false, force = force)

    private fun dispatchChecked(cmd: Int, sent: MutableList<Int>): AutoContainerCallResult {
        val rejection = validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection)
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
        const val PROFILE_29_DELAY_MS = 1_080L
        const val QUIRK_16_TO_17_DELAY_MS = 1_080L
        const val RESTORE_18_TO_0_DELAY_MS = 1_090L

        val ALLOWED_COMMANDS: Set<Int> = setOf(
            CMD_FULLSCREEN,
            CMD_SPLIT_SCREEN,
            CMD_ORIGINAL_BYD,
            CMD_QT_REFRESH,
            CMD_PROFILE_8_8,
        )

        fun isCommandAllowed(cmd: Int): Boolean = cmd in ALLOWED_COMMANDS

        fun validateCommand(cmd: Int): String? {
            if (cmd == CMD_FORBIDDEN_DISCONNECT) {
                return "Comando 1 bloqueado explicitamente (desconecta o Qt e destrói o display)"
            }
            if (cmd !in ALLOWED_COMMANDS) {
                return "Comando $cmd fora da whitelist permitida ($ALLOWED_COMMANDS)"
            }
            return null
        }
    }
}
