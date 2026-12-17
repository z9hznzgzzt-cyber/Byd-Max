package com.bydmax.app.adb

/** Estados da máquina de estados do ADB Bootstrap Local (127.0.0.1:5555). */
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
    APP_START,
    BOOT_COMPLETED,
    SCREEN_WAKE,
    RETRY,
}

/** Estado imutável observado pela UI e pelos serviços de recuperação. */
data class AdbBootstrapSnapshot(
    val state: AdbBootstrapState = AdbBootstrapState.IDLE,
    val host: String = LOCAL_HOST,
    val port: Int = LOCAL_PORT,
    val portOpen: Boolean = false,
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
) {
    companion object {
        const val LOCAL_HOST = "127.0.0.1"
        const val LOCAL_PORT = 5555
    }
}
