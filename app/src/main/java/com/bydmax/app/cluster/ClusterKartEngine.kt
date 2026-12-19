package com.bydmax.app.cluster

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot
import kotlin.math.max

/** Estado da máquina de cronômetro 0–100 km/h do Modo Kart. */
enum class KartZeroToHundredPhase(val label: String) {
    WAITING_STOP("PARE P/ ARMAR"),
    ARMED("ARMADO"),
    RUNNING("MEDINDO"),
    FINISHED("CONCLUÍDO"),
}

/** Snapshot reativo completo do Modo Kart (0–100, cronômetro de volta, Força G e picos). */
data class ClusterKartState(
    val phase: KartZeroToHundredPhase = KartZeroToHundredPhase.WAITING_STOP,
    val currentRunElapsedMs: Long = 0L,
    val lastZeroTo60Ms: Long? = null,
    val lastZeroTo100Ms: Long? = null,
    val bestZeroTo100Ms: Long? = null,
    val lapRunning: Boolean = false,
    val currentLapElapsedMs: Long = 0L,
    val lastLapMs: Long? = null,
    val lapCount: Int = 0,
    val peakSpeedKmh: Double = 0.0,
    val peakPowerKw: Double = 0.0,
    val peakRegenKw: Double = 0.0,
    val gForceAvailable: Boolean = false,
    val lateralG: Float = 0f,
    val longitudinalG: Float = 0f,
    val currentG: Float = 0f,
    val peakG: Float = 0f,
) {
    fun formatLapTime(ms: Long = currentLapElapsedMs): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val hundredths = (safe % 1_000L) / 10L
        return "%02d:%02d.%02d".format(minutes, seconds, hundredths)
    }

    fun formatSeconds(ms: Long?): String {
        if (ms == null) return "—"
        return String.format(java.util.Locale.US, "%.1f s", ms / 1000.0)
    }
}

/**
 * Máquina de estados pura (100% testável na JVM) para o Modo Kart:
 * - 0–100 km/h com parcial 0–60 km/h e rearme automático ao parar em 0 km/h.
 * - Cronômetro de volta (Start/Pause, Lap, Reset).
 * - Picos da sessão (velocidade, potência, regeneração e força G).
 */
class ClusterKartEngine {
    private val lock = Any()
    private val _state = MutableStateFlow(ClusterKartState())
    val state: StateFlow<ClusterKartState> = _state.asStateFlow()

    private var runStartMs: Long = -1L
    private var runZeroTo60Ms: Long? = null
    private var lapStartBaseMs: Long = -1L
    private var lapAccumulatedMs: Long = 0L

    fun current(): ClusterKartState = _state.value

    /** Avança o cronômetro de volta ao vivo (chamado pelo ticker reativo em Compose enquanto `lapRunning`). */
    fun tick(nowMs: Long) {
        synchronized(lock) {
            val s = _state.value
            if (!s.lapRunning || lapStartBaseMs < 0L) return
            val nextElapsed = lapAccumulatedMs + (nowMs - lapStartBaseMs).coerceAtLeast(0L)
            if (nextElapsed != s.currentLapElapsedMs) {
                _state.value = s.copy(currentLapElapsedMs = nextElapsed)
            }
        }
    }

    fun onTelemetrySample(speedKmh: Double?, powerKw: Double?, nowMs: Long) {
        synchronized(lock) {
            var s = _state.value
            val spd = speedKmh?.takeIf { it.isFinite() && it >= 0.0 }
            val pwr = powerKw?.takeIf { it.isFinite() }

            if (spd != null && spd > s.peakSpeedKmh) {
                s = s.copy(peakSpeedKmh = spd)
            }
            if (pwr != null) {
                if (pwr > s.peakPowerKw) s = s.copy(peakPowerKw = pwr)
                if (pwr < 0.0 && -pwr > s.peakRegenKw) s = s.copy(peakRegenKw = -pwr)
            }

            // Atualiza tempo da volta em andamento
            if (s.lapRunning && lapStartBaseMs >= 0L) {
                s = s.copy(currentLapElapsedMs = lapAccumulatedMs + (nowMs - lapStartBaseMs).coerceAtLeast(0L))
            }

            // Máquina de estados 0–100 km/h
            if (spd != null) {
                s = when (s.phase) {
                    KartZeroToHundredPhase.WAITING_STOP -> {
                        if (spd <= STOP_THRESHOLD_KMH) {
                            runStartMs = -1L
                            runZeroTo60Ms = null
                            s.copy(phase = KartZeroToHundredPhase.ARMED, currentRunElapsedMs = 0L)
                        } else {
                            s
                        }
                    }

                    KartZeroToHundredPhase.ARMED -> {
                        if (spd >= LAUNCH_THRESHOLD_KMH) {
                            runStartMs = nowMs
                            runZeroTo60Ms = null
                            s.copy(phase = KartZeroToHundredPhase.RUNNING, currentRunElapsedMs = 0L)
                        } else {
                            s
                        }
                    }

                    KartZeroToHundredPhase.RUNNING -> {
                        if (spd <= STOP_THRESHOLD_KMH) {
                            // Abortado e rearmado ao parar
                            runStartMs = -1L
                            runZeroTo60Ms = null
                            s.copy(phase = KartZeroToHundredPhase.ARMED, currentRunElapsedMs = 0L)
                        } else {
                            val elapsed = (nowMs - runStartMs).coerceAtLeast(0L)
                            var split60 = runZeroTo60Ms
                            if (split60 == null && spd >= SPLIT_SPEED_KMH) {
                                split60 = elapsed
                                runZeroTo60Ms = split60
                            }
                            if (spd >= TARGET_SPEED_KMH) {
                                val best = s.bestZeroTo100Ms?.let { minOf(it, elapsed) } ?: elapsed
                                s.copy(
                                    phase = KartZeroToHundredPhase.FINISHED,
                                    currentRunElapsedMs = elapsed,
                                    lastZeroTo60Ms = split60 ?: s.lastZeroTo60Ms,
                                    lastZeroTo100Ms = elapsed,
                                    bestZeroTo100Ms = best,
                                )
                            } else {
                                s.copy(
                                    currentRunElapsedMs = elapsed,
                                    lastZeroTo60Ms = split60 ?: s.lastZeroTo60Ms,
                                )
                            }
                        }
                    }

                    KartZeroToHundredPhase.FINISHED -> {
                        // Rearma automaticamente ao parar novamente em 0 km/h, preservando último resultado
                        if (spd <= STOP_THRESHOLD_KMH) {
                            runStartMs = -1L
                            runZeroTo60Ms = null
                            s.copy(phase = KartZeroToHundredPhase.ARMED, currentRunElapsedMs = 0L)
                        } else {
                            s
                        }
                    }
                }
            }

            _state.value = s
        }
    }

    fun onGForceSample(available: Boolean, lateralG: Float, longitudinalG: Float) {
        synchronized(lock) {
            val cur = _state.value
            if (!available) {
                if (cur.gForceAvailable) {
                    _state.value = cur.copy(gForceAvailable = false)
                }
                return
            }
            val mag = hypot(lateralG.toDouble(), longitudinalG.toDouble()).toFloat()
            _state.value = cur.copy(
                gForceAvailable = true,
                lateralG = lateralG,
                longitudinalG = longitudinalG,
                currentG = mag,
                peakG = max(cur.peakG, mag),
            )
        }
    }

    fun toggleLapRunning(nowMs: Long) {
        synchronized(lock) {
            val cur = _state.value
            if (cur.lapRunning) {
                if (lapStartBaseMs >= 0L) {
                    lapAccumulatedMs += (nowMs - lapStartBaseMs).coerceAtLeast(0L)
                }
                lapStartBaseMs = -1L
                _state.value = cur.copy(lapRunning = false, currentLapElapsedMs = lapAccumulatedMs)
            } else {
                lapStartBaseMs = nowMs
                _state.value = cur.copy(lapRunning = true)
            }
        }
    }

    fun recordLap(nowMs: Long) {
        synchronized(lock) {
            val cur = _state.value
            val elapsed = if (cur.lapRunning && lapStartBaseMs >= 0L) {
                lapAccumulatedMs + (nowMs - lapStartBaseMs).coerceAtLeast(0L)
            } else {
                lapAccumulatedMs
            }
            lapAccumulatedMs = 0L
            lapStartBaseMs = if (cur.lapRunning) nowMs else -1L
            _state.value = cur.copy(
                currentLapElapsedMs = 0L,
                lastLapMs = elapsed.takeIf { it > 0L } ?: cur.lastLapMs,
                lapCount = if (elapsed > 0L) cur.lapCount + 1 else cur.lapCount,
            )
        }
    }

    fun resetSession() {
        synchronized(lock) {
            runStartMs = -1L
            runZeroTo60Ms = null
            lapStartBaseMs = -1L
            lapAccumulatedMs = 0L
            val gAvail = _state.value.gForceAvailable
            _state.value = ClusterKartState(gForceAvailable = gAvail)
        }
    }

    companion object {
        const val STOP_THRESHOLD_KMH = 0.5
        const val LAUNCH_THRESHOLD_KMH = 1.0
        const val SPLIT_SPEED_KMH = 60.0
        const val TARGET_SPEED_KMH = 100.0

        val shared: ClusterKartEngine = ClusterKartEngine()
    }
}

/**
 * Leitor opcional do acelerômetro do dispositivo com filtro passa-baixa para o Radar de Força G.
 * Degrada graciosamente quando o sensor está ausente (exibe bloco de Picos de Potência/Regen).
 */
class ClusterGForceProvider(
    context: Context,
    private val engine: ClusterKartEngine = ClusterKartEngine.shared,
) : SensorEventListener {
    private val sensorManager = context.applicationContext.getSystemService(SensorManager::class.java)
    private val linearSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rawAccelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var registered = false
    private var gravityX = 0f
    private var gravityY = 0f
    private var filteredX = 0f
    private var filteredY = 0f

    fun isAvailable(): Boolean = linearSensor != null || rawAccelSensor != null

    fun start() {
        if (registered) return
        val sm = sensorManager ?: run {
            engine.onGForceSample(false, 0f, 0f)
            return
        }
        val target = linearSensor ?: rawAccelSensor
        if (target == null) {
            engine.onGForceSample(false, 0f, 0f)
            return
        }
        registered = sm.registerListener(this, target, SensorManager.SENSOR_DELAY_GAME)
        engine.onGForceSample(registered, filteredX, filteredY)
    }

    fun stop() {
        if (!registered) return
        sensorManager?.unregisterListener(this)
        registered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.values.size < 2) return
        val ax: Float
        val ay: Float
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            gravityX = GRAVITY_ALPHA * gravityX + (1f - GRAVITY_ALPHA) * event.values[0]
            gravityY = GRAVITY_ALPHA * gravityY + (1f - GRAVITY_ALPHA) * event.values[1]
            ax = (event.values[0] - gravityX) / GRAVITY_MS2
            ay = (event.values[1] - gravityY) / GRAVITY_MS2
        } else {
            ax = event.values[0] / GRAVITY_MS2
            ay = event.values[1] / GRAVITY_MS2
        }
        filteredX += LOW_PASS_ALPHA * (ax - filteredX)
        filteredY += LOW_PASS_ALPHA * (ay - filteredY)
        engine.onGForceSample(
            available = true,
            lateralG = filteredX.coerceIn(-1.5f, 1.5f),
            longitudinalG = filteredY.coerceIn(-1.5f, 1.5f),
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val GRAVITY_MS2 = 9.80665f
        private const val GRAVITY_ALPHA = 0.85f
        private const val LOW_PASS_ALPHA = 0.22f
    }
}
