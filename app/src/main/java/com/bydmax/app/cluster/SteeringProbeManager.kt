package com.bydmax.app.cluster

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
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
 * Sonda diagnóstica opt-in e controlador opcional da Tela Central pelos botões Prev/Next do volante
 * (`KEYCODE_MEDIA_PREVIOUS = 88` / `KEYCODE_MEDIA_NEXT = 87`, validados no Song Pro DiLink 3.0).
 */
object SteeringProbeManager {
    const val ACTION_BYD_HANDLE_MEDIA_KEY = "byd.intent.action.HANDLE_MEDIA_KEY"
    const val ACTION_BYD_STEERING_WHEEL_KEY = "com.byd.action.STEERING_WHEEL_KEY"
    const val WHEEL_DEBOUNCE_MS = 250L

    private const val MAX_EVENTS = 25
    private val lock = Any()

    private val _events = MutableStateFlow<List<SteeringProbeEvent>>(emptyList())
    val events: StateFlow<List<SteeringProbeEvent>> = _events.asStateFlow()

    @Volatile
    private var receiverRegistered = false

    @Volatile
    private var probeLoggingEnabled = true

    @Volatile
    private var wheelControlEnabled = false

    @Volatile
    private var wheelStepHandler: ((Int) -> Unit)? = null

    private var lastWheelStepElapsedMs: Long = -1L

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handleBroadcastIntent(intent)
        }
    }

    fun configureWheelControl(
        probeEnabled: Boolean,
        wheelPageControlEnabled: Boolean,
        onStepPage: ((Int) -> Unit)?,
    ) {
        synchronized(lock) {
            probeLoggingEnabled = probeEnabled
            wheelControlEnabled = wheelPageControlEnabled
            wheelStepHandler = onStepPage
        }
    }

    /**
     * Processa `KeyEvent` para troca da Tela Central pelo volante:
     * - Somente quando `wheelPageControlEnabled == true`
     * - Somente em `KeyEvent.ACTION_UP` (nunca em `ACTION_DOWN`)
     * - Debounce monotônico de `250 ms`
     * - `KEYCODE_MEDIA_NEXT (87)` -> `+1`, `KEYCODE_MEDIA_PREVIOUS (88)` -> `-1`
     */
    fun handleWheelPageKeyEvent(
        event: KeyEvent,
        wheelPageControlEnabled: Boolean,
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        onStep: (Int) -> Unit,
    ): Boolean {
        if (!wheelPageControlEnabled) return false
        if (event.action != KeyEvent.ACTION_UP) return false
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> +1
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1
            else -> return false
        }
        val accepted = synchronized(lock) {
            if (lastWheelStepElapsedMs >= 0L && nowElapsedMs - lastWheelStepElapsedMs < WHEEL_DEBOUNCE_MS) {
                false
            } else {
                lastWheelStepElapsedMs = nowElapsedMs
                true
            }
        }
        if (accepted) {
            onStep(delta)
        }
        return accepted
    }

    internal fun resetWheelDebounce() {
        synchronized(lock) {
            lastWheelStepElapsedMs = -1L
        }
    }

    internal fun handleBroadcastIntent(
        intent: Intent?,
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ) {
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
            val handler = wheelStepHandler
            if (wheelControlEnabled && handler != null) {
                handleWheelPageKeyEvent(
                    event = keyEvent,
                    wheelPageControlEnabled = true,
                    nowElapsedMs = nowElapsedMs,
                    onStep = handler,
                )
            }
        }

        if (!probeLoggingEnabled) return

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
