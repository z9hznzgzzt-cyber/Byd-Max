package com.bydmax.app.cluster

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro de um evento capturado pela Sonda de Botões do Volante (opt-in). */
data class SteeringProbeEvent(
    val timestampLabel: String,
    val source: String,
    val detail: String,
)

/**
 * Sonda diagnóstica opt-in para validar se eventos de botões do volante (KeyEvent ou broadcasts
 * de mídia/volante da central DiLink) chegam ao processo Android.
 */
object SteeringProbeManager {
    const val ACTION_BYD_HANDLE_MEDIA_KEY = "byd.intent.action.HANDLE_MEDIA_KEY"
    const val ACTION_BYD_STEERING_WHEEL_KEY = "com.byd.action.STEERING_WHEEL_KEY"

    private const val MAX_EVENTS = 25
    private val lock = Any()

    private val _events = MutableStateFlow<List<SteeringProbeEvent>>(emptyList())
    val events: StateFlow<List<SteeringProbeEvent>> = _events.asStateFlow()

    @Volatile
    private var receiverRegistered = false

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handleBroadcastIntent(intent)
        }
    }

    internal fun handleBroadcastIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        val parts = mutableListOf(action)

        val keyEvent = try {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
        } catch (_: Throwable) {
            null
        }
        if (keyEvent != null) {
            parts.add(
                "keyCode=${keyEvent.keyCode} (${KeyEvent.keyCodeToString(keyEvent.keyCode)}) action=${keyEvent.action}",
            )
        }

        val extrasSummary = try {
            val bundle = intent.extras
            if (bundle == null || bundle.isEmpty) {
                null
            } else {
                bundle.keySet()
                    .filter { it != Intent.EXTRA_KEY_EVENT }
                    .sorted()
                    .take(8)
                    .joinToString(", ") { key ->
                        val formatted = try {
                            @Suppress("DEPRECATION")
                            when (val v = bundle.get(key)) {
                                null -> "null"
                                is Int, is Long, is Short, is Byte, is Boolean, is Float, is Double -> v.toString()
                                is String -> v.take(32)
                                is KeyEvent -> "KeyEvent(${v.keyCode})"
                                else -> v.javaClass.simpleName
                            }
                        } catch (_: Throwable) {
                            "<unreadable>"
                        }
                        "$key=$formatted"
                    }
                    .takeIf { it.isNotEmpty() }
            }
        } catch (_: Throwable) {
            "<extras indisponíveis>"
        }

        if (extrasSummary != null) {
            parts.add("extras={$extrasSummary}")
        } else if (keyEvent == null) {
            parts.add("extras=nenhum")
        }

        record("Broadcast", parts.joinToString(" · "))
    }

    fun setBroadcastListening(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        synchronized(lock) {
            if (enabled && !receiverRegistered) {
                val filter = IntentFilter().apply {
                    addAction(ACTION_BYD_HANDLE_MEDIA_KEY)
                    addAction(Intent.ACTION_MEDIA_BUTTON)
                    addAction("android.intent.action.VOICE_COMMAND")
                    addAction(ACTION_BYD_STEERING_WHEEL_KEY)
                }
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        app.registerReceiver(mediaReceiver, filter, Context.RECEIVER_EXPORTED)
                    } else {
                        @Suppress("UnspecifiedRegisterReceiverFlag")
                        app.registerReceiver(mediaReceiver, filter)
                    }
                    receiverRegistered = true
                } catch (_: Throwable) {
                }
            } else if (!enabled && receiverRegistered) {
                try {
                    app.unregisterReceiver(mediaReceiver)
                } catch (_: Throwable) {
                }
                receiverRegistered = false
            }
        }
    }

    fun isListening(): Boolean = receiverRegistered

    fun onKeyEvent(event: KeyEvent, enabled: Boolean) {
        if (!enabled) return
        val actionLabel = when (event.action) {
            KeyEvent.ACTION_DOWN -> "DOWN"
            KeyEvent.ACTION_UP -> "UP"
            else -> "ACT_${event.action}"
        }
        record(
            source = "KeyEvent",
            detail = "${KeyEvent.keyCodeToString(event.keyCode)} (code=${event.keyCode}, scan=${event.scanCode}, $actionLabel)",
        )
    }

    fun record(source: String, detail: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        synchronized(lock) {
            val next = listOf(SteeringProbeEvent(ts, source, detail)) + _events.value
            _events.value = next.take(MAX_EVENTS)
        }
    }

    fun clear() {
        synchronized(lock) {
            _events.value = emptyList()
        }
    }
}
