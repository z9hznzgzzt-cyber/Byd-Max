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
    private const val MAX_EVENTS = 25
    private val lock = Any()

    private val _events = MutableStateFlow<List<SteeringProbeEvent>>(emptyList())
    val events: StateFlow<List<SteeringProbeEvent>> = _events.asStateFlow()

    @Volatile
    private var receiverRegistered = false

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val action = intent.action ?: return
            @Suppress("DEPRECATION")
            val keyEvent = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            val detail = if (keyEvent != null) {
                "$action · keyCode=${keyEvent.keyCode} (${KeyEvent.keyCodeToString(keyEvent.keyCode)}) action=${keyEvent.action}"
            } else {
                "$action · extras=${intent.extras?.keySet()?.joinToString(",") ?: "nenhum"}"
            }
            record("Broadcast", detail)
        }
    }

    fun setBroadcastListening(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        synchronized(lock) {
            if (enabled && !receiverRegistered) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_MEDIA_BUTTON)
                    addAction("android.intent.action.VOICE_COMMAND")
                    addAction("com.byd.action.STEERING_WHEEL_KEY")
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
