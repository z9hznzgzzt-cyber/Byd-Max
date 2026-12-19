package com.bydmax.app.cluster

/**
 * Controlador idempotente do serviço `AutoContainer` com whitelist estrita de comandos.
 *
 * Regras de segurança e quirks do DiLink 3.0:
 * - Whitelist estrita: somente {16, 17, 18, 0, 35}. Qualquer outro comando (em especial `1`,
 *   que desconecta o Qt e destrói o display) é bloqueado explicitamente.
 * - Modo 16 (Tela cheia / Qt standby): envia 16 (e opcionalmente 35 se `enableStep35 = true`).
 * - Modo 17 (Meia-tela): se o modo atual for 18 (Original) ou desconhecido, envia 16 primeiro,
 *   aguarda ~1 s e então envia 17 (contornando o quirk do DiLink 3.0 que ignora 17 após 18).
 * - Modo 18 (Original BYD): envia 18 seguido de 0 (refresh do stream de vídeo do Qt).
 */
class AutoContainerController(
    private val transport: AutoContainerTransport,
    private val displayInspector: SecondaryDisplayInspector,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
) {
    private val lock = Any()

    @Volatile
    private var currentMode: ClusterMode = ClusterMode.UNKNOWN

    @Volatile
    private var profile30Used: Boolean = false

    fun currentMode(): ClusterMode = currentMode

    fun isServiceAvailable(): Boolean = transport.isServiceAvailable()

    fun inspectDisplay(): SecondaryDisplayInfo = displayInspector.inspect()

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
        enableStep35: Boolean = false,
        force: Boolean = false,
        enableProfile30: Boolean = false,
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
                if (enableProfile30) {
                    val r30 = dispatchChecked(CMD_PROFILE_12_3, sent)
                    if (!r30.success) return failureResult(sent, r30.detail)
                    profile30Used = true
                    sleeper(PROFILE_30_DELAY_MS)
                }
                val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                if (!r16.success) return failureResult(sent, r16.detail)
                if (enableStep35) {
                    val r35 = dispatchChecked(CMD_VIRTUAL_DISPLAY_STEP, sent)
                    if (!r35.success) return failureResult(sent, r35.detail)
                }
                currentMode = ClusterMode.FULLSCREEN
            }

            ClusterMode.SPLIT_SCREEN -> {
                if (currentMode == ClusterMode.ORIGINAL_BYD || currentMode == ClusterMode.UNKNOWN) {
                    val r16 = dispatchChecked(CMD_FULLSCREEN, sent)
                    if (!r16.success) return failureResult(sent, r16.detail)
                    sleeper(QUIRK_16_TO_17_DELAY_MS)
                }
                val r17 = dispatchChecked(CMD_SPLIT_SCREEN, sent)
                if (!r17.success) return failureResult(sent, r17.detail)
                currentMode = ClusterMode.SPLIT_SCREEN
            }

            ClusterMode.ORIGINAL_BYD -> {
                if (profile30Used || enableProfile30) {
                    val r30 = dispatchChecked(CMD_PROFILE_12_3, sent)
                    if (!r30.success) return failureResult(sent, r30.detail)
                    profile30Used = false
                }
                val r18 = dispatchChecked(CMD_ORIGINAL_BYD, sent)
                if (!r18.success) return failureResult(sent, r18.detail)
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

    /** Restauração de segurança (Original BYD: 18 + 0), usada pelo watchdog, shutdown hook e UI. */
    fun restoreOriginal(force: Boolean = true): ModeTransitionResult =
        setMode(ClusterMode.ORIGINAL_BYD, enableStep35 = false, force = force)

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
        const val CMD_PROFILE_12_3 = 30
        const val CMD_VIRTUAL_DISPLAY_STEP = 35
        const val QUIRK_16_TO_17_DELAY_MS = 1_000L
        const val PROFILE_30_DELAY_MS = 800L

        val ALLOWED_COMMANDS: Set<Int> = setOf(
            CMD_FULLSCREEN,
            CMD_SPLIT_SCREEN,
            CMD_ORIGINAL_BYD,
            CMD_QT_REFRESH,
            CMD_PROFILE_12_3,
            CMD_VIRTUAL_DISPLAY_STEP,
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
