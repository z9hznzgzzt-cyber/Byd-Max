package com.bydmax.app.cluster

/** Modos operacionais suportados pelo controlador AutoContainer no cluster DiLink. */
enum class ClusterMode(val code: Int, val label: String) {
    UNKNOWN(-1, "Desconhecido"),
    FULLSCREEN(16, "Tela cheia (16)"),
    SPLIT_SCREEN(17, "Meia-tela (17)"),
    ORIGINAL_BYD(18, "Original BYD (18)");

    companion object {
        fun fromCode(code: Int): ClusterMode = when (code) {
            16 -> FULLSCREEN
            17 -> SPLIT_SCREEN
            18 -> ORIGINAL_BYD
            else -> UNKNOWN
        }
    }
}

/** Estado do ciclo de vida do daemon privilegiado (`app_process64`). */
enum class ClusterDaemonStatus(val label: String) {
    STOPPED("Parado"),
    STARTING("Iniciando…"),
    ACTIVE("Ativo"),
    ERROR("Erro"),
}

/** Telemetria do display secundário (cluster virtual), degradando de forma graciosa quando ausente. */
data class SecondaryDisplayInfo(
    val available: Boolean,
    val displayId: Int? = null,
    val name: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val dpi: Int? = null,
    val detail: String? = null,
) {
    fun summary(): String {
        if (!available) return detail ?: "Indisponível"
        val idPart = displayId?.let { "ID $it" } ?: "ID ?"
        val namePart = name?.takeIf { it.isNotBlank() } ?: "Display secundário"
        val resPart = if (width != null && height != null) "${width}×${height}" else "resolução ?"
        val dpiPart = dpi?.let { "${it} dpi" } ?: "dpi ?"
        return "$idPart · $namePart · $resPart · $dpiPart"
    }

    companion object {
        fun unavailable(reason: String = "Display secundário não detectado"): SecondaryDisplayInfo =
            SecondaryDisplayInfo(available = false, detail = reason)
    }
}

/** Resultado bruto de uma chamada `AutoContainer.sendInfo` ou registro de callback Binder. */
data class AutoContainerCallResult(
    val success: Boolean,
    val viaShellFallback: Boolean = false,
    val detail: String? = null,
    val returnCode: Int? = null,
)

/** Resultado estruturado de uma transição de modo no `AutoContainerController`. */
data class ModeTransitionResult(
    val success: Boolean,
    val mode: ClusterMode,
    val sentCommands: List<Int>,
    val displayInfo: SecondaryDisplayInfo,
    val serviceAvailable: Boolean,
    val detail: String? = null,
)

/** Snapshot imutável observado pela UI Compose no app. */
data class ClusterDaemonSnapshot(
    val status: ClusterDaemonStatus = ClusterDaemonStatus.STOPPED,
    val currentMode: ClusterMode = ClusterMode.UNKNOWN,
    val displayInfo: SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable(),
    val autoContainerAvailable: Boolean = false,
    val blockedByMotion: Boolean = false,
    val blockedBySimulation: Boolean = false,
    val profile29Enabled: Boolean = false,
    val port: Int = DEFAULT_IPC_PORT,
    val lastHeartbeatAtMs: Long = 0L,
    val lastError: String? = null,
) {
    companion object {
        const val LOCAL_HOST = "127.0.0.1"
        const val DEFAULT_IPC_PORT = 45718
        const val DAEMON_NICE_NAME = "bydmax_cluster_daemon"
    }
}
