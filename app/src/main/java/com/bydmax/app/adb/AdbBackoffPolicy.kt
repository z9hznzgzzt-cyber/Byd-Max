package com.bydmax.app.adb

import kotlin.math.min

/**
 * Política de backoff exponencial limitado para recuperação automática pós-reboot/sleep.
 * Garante teto de atraso e número máximo de tentativas, evitando loop infinito em background.
 */
data class AdbBackoffPolicy(
    val baseDelayMs: Long = DEFAULT_BASE_DELAY_MS,
    val maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
) {
    init {
        require(baseDelayMs > 0L) { "baseDelayMs deve ser > 0" }
        require(maxDelayMs >= baseDelayMs) { "maxDelayMs deve ser >= baseDelayMs" }
        require(maxAttempts >= 0) { "maxAttempts deve ser >= 0" }
    }

    /**
     * Retorna o atraso em ms para a tentativa 1-based (`1..maxAttempts`), ou `null` quando
     * o limite máximo de tentativas foi atingido.
     */
    fun delayForAttempt(attempt: Int): Long? {
        if (attempt < 1 || attempt > maxAttempts) return null
        val shift = min(attempt - 1, 30)
        val factor = 1L shl shift
        val raw = if (baseDelayMs > Long.MAX_VALUE / factor) maxDelayMs else baseDelayMs * factor
        return min(maxDelayMs, raw)
    }

    fun hasMoreAttempts(completedAttempts: Int): Boolean = completedAttempts < maxAttempts

    companion object {
        const val DEFAULT_BASE_DELAY_MS = 2_000L
        const val DEFAULT_MAX_DELAY_MS = 30_000L
        const val DEFAULT_MAX_ATTEMPTS = 5
    }
}
