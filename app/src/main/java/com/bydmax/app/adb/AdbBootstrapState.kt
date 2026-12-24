package com.bydmax.app.adb

/** Estados da máquina de estados do ADB Bootstrap Local (`127.0.0.1:<porta>`). */
enum class AdbBootstrapState {
    IDLE,
    PROBING_PORT,
    AWAITING_AUTH,
    CONNECTED,
    NEEDS_MANUAL_ENABLE,
    ERROR,
}

/** Origem do acionamento de sondagem/recuperação ADB. */
enum class AdbBootstrapTrigger {
    MANUAL,
    FULL_SETUP,
    APP_START,
    LOCKED_BOOT_COMPLETED,
    BOOT_COMPLETED,
    PACKAGE_REPLACED,
    SCREEN_WAKE,
    RECOVERY_START,
    RECOVERY_RETRY,
    PROVIDER_RECOVER,
    RETRY,
}

/** Status visual de cada item do checklist de ativação ADB (verde ✓ / vermelho ✕). */
enum class AdbStepStatus {
    PENDING,
    RUNNING,
    PASS,
    FAIL,
    SKIPPED,
}

/** Etapas ordenadas e independentes do checklist de ADB puro (zero acoplamento de UI com Cluster). */
enum class AdbChecklistStepId(
    val order: Int,
    val title: String,
    val description: String,
    val optional: Boolean = false,
) {
    DEV_TOOLS_READY(
        order = 1,
        title = "Ferramentas BYD (ativação inicial)",
        description = "Verifica o BYD Development Tools para habilitar \"Wireless adb debug switch\" e \"Debug mode when USB is connected\".",
        optional = true,
    ),
    PORT_DISCOVERY(
        order = 2,
        title = "Descoberta da porta TCP",
        description = "Lê service.adb.tcp.port (fallback 5555) em loopback IPv4.",
    ),
    TCP_PORT_OPEN(
        order = 3,
        title = "Porta local 127.0.0.1 aberta",
        description = "Testa conexão TCP local no daemon adbd.",
    ),
    RSA_KEY_READY(
        order = 4,
        title = "Chave RSA local segura",
        description = "Par RSA em noBackupFilesDir (permissão 0600, sem backup).",
    ),
    ADB_HANDSHAKE(
        order = 5,
        title = "Conexão e autorização ADB",
        description = "Handshake RSA e execução de 'shell echo ok'.",
    ),
    ADBD_REVIVE_READY(
        order = 6,
        title = "Reativação automática (AdbdRevive)",
        description = "Verifica init.svc.adbd e WRITE_SECURE_SETTINGS para auto-revive.",
    ),
    BYD100F_PERSISTENCE(
        order = 7,
        title = "Persistência BYD100F",
        description = "Aplica e confirma por readback adb_enabled e flags wiress (apenas BYD100F / Android 14).",
        optional = true,
    ),
    PERMISSIONS_GRANTED(
        order = 8,
        title = "Permissões essenciais (pm grant)",
        description = "Concede apenas permissões declaradas no AndroidManifest do BYD Max.",
    ),
    APPOPS_CONFIGURED(
        order = 9,
        title = "AppOps especiais",
        description = "Libera sobreposição (SYSTEM_ALERT_WINDOW) e permissões de mídia/armazenamento.",
    ),
    BATTERY_NET_WHITELIST(
        order = 10,
        title = "Isenção de bateria e rede",
        description = "Adiciona o app à whitelist de energia, netpolicy e tráfego BYD.",
    ),
    ACCESSIBILITY_MEDIA(
        order = 11,
        title = "Acessibilidade e mídia",
        description = "Ativa NotificationListener e DockAccessibilityService preservando serviços existentes.",
    ),
    AUTOSTART_OPTIONAL(
        order = 12,
        title = "Autostart BYD (opcional)",
        description = "Atalho para liberar o BYD Max no gerenciador de inicialização da BYD.",
        optional = true,
    ),
}

/** Item individual exibido no checklist visual (verde em sucesso, vermelho em falha). */
data class AdbChecklistItem(
    val id: AdbChecklistStepId,
    val status: AdbStepStatus = AdbStepStatus.PENDING,
    val detail: String? = null,
    val updatedAtMs: Long = 0L,
) {
    companion object {
        fun initialList(): List<AdbChecklistItem> =
            AdbChecklistStepId.values()
                .sortedBy { it.order }
                .map { AdbChecklistItem(id = it) }
    }
}

/** Estado imutável observado pela tela ADB puro e pelos serviços de recuperação. */
data class AdbBootstrapSnapshot(
    val state: AdbBootstrapState = AdbBootstrapState.IDLE,
    val host: String = LOCAL_HOST,
    val port: Int = LOCAL_PORT,
    val portOpen: Boolean = false,
    val portFromProperty: Boolean = false,
    val adbdServiceState: String? = null,
    val rsaKeyReady: Boolean = false,
    val rsaAuthorized: Boolean = false,
    val rsaKeyFingerprint: String? = null,
    val lastEchoOutput: String? = null,
    val lastProbeAtMs: Long = 0L,
    val lastSuccessAtMs: Long = 0L,
    val lastError: String? = null,
    val retryAttempt: Int = 0,
    val nextRetryDelayMs: Long = 0L,
    val recoveryExhausted: Boolean = false,
    val blockedByMotion: Boolean = false,
    val blockedBySimulation: Boolean = false,
    val lastTrigger: AdbBootstrapTrigger? = null,
    val setupRunning: Boolean = false,
    val devToolsAvailable: Boolean = false,
    val appStartMgmtAvailable: Boolean = false,
    val byd100fDetected: Boolean = false,
    val byd100fEnabled: Boolean = false,
    val byd100fSuspended: Boolean = false,
    val byd100fSummary: String? = null,
    val checklist: List<AdbChecklistItem> = AdbChecklistItem.initialList(),
    val lastChecklistRunAtMs: Long = 0L,
) {
    val passedStepsCount: Int get() = checklist.count { it.status == AdbStepStatus.PASS }
    val failedStepsCount: Int get() = checklist.count { it.status == AdbStepStatus.FAIL }
    val requiredStepsCount: Int get() = checklist.count { !it.id.optional && it.status != AdbStepStatus.SKIPPED }
    val requiredPassedCount: Int get() = checklist.count { !it.id.optional && it.status == AdbStepStatus.PASS }

    companion object {
        const val LOCAL_HOST = AdbEndpointPolicy.LOCAL_HOST
        const val LOCAL_PORT = AdbEndpointPolicy.DEFAULT_PORT
    }
}
