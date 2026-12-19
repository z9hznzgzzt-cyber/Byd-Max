package com.bydmax.app.cluster

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Buffer circular em memória espelhado no Logcat (`tag = "BydMaxCluster"`) para diagnóstico
 * ao vivo da máquina de estados `ClusterMountStep`, retornos Binder e assinaturas `IAutoContainer`.
 */
class ClusterDiagnosticLog(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val mirrorToLogcat: Boolean = true,
) {
    private val lock = Any()
    private val buffer = ArrayDeque<String>(maxEntries.coerceAtLeast(1))
    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    fun append(line: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date())
        val formatted = "$ts $line"
        synchronized(lock) {
            while (buffer.size >= maxEntries) {
                buffer.removeFirst()
            }
            buffer.addLast(formatted)
            _entries.value = buffer.toList()
        }
        if (mirrorToLogcat) {
            try {
                Log.i(LOG_TAG, line)
            } catch (_: Throwable) {
                // Ambiente JVM puro sem android.util.Log mockado.
            }
        }
    }

    fun appendStep(
        stepId: String,
        elapsedMs: Long,
        dtMs: Long,
        displayInfo: SecondaryDisplayInfo? = null,
        rc: Int? = null,
        msg: String = "",
    ) {
        val displayIdStr = displayInfo?.displayId?.toString() ?: "none"
        val resStr = if (displayInfo?.width != null && displayInfo.height != null) {
            "${displayInfo.width}x${displayInfo.height}@${displayInfo.dpi ?: 0}"
        } else {
            "0x0@0"
        }
        val rcStr = rc?.toString() ?: "none"
        val cleanMsg = msg.replace('\n', ' ').trim()
        val formatted = "[$stepId] elapsedMs=$elapsedMs dtMs=$dtMs displayId=$displayIdStr res=$resStr rc=$rcStr msg=$cleanMsg"
        append(formatted)
    }

    fun snapshot(): List<String> = synchronized(lock) { buffer.toList() }

    fun exportText(): String = snapshot().joinToString("\n")

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    companion object {
        const val LOG_TAG = "BydMaxCluster"
        const val DEFAULT_MAX_ENTRIES = 200

        val shared: ClusterDiagnosticLog = ClusterDiagnosticLog()
    }
}
