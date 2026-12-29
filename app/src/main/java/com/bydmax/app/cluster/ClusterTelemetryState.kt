package com.bydmax.app.cluster

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

/** Severidade da faixa discreta de alerta condicional (exibida apenas no Modo 16). */
enum class ClusterAlertSeverity {
    WARNING,
    CRITICAL,
}

/** Alerta condicional exibido no topo/rodapé do cluster em Modo 16. */
data class ClusterAlert(
    val message: String,
    val severity: ClusterAlertSeverity = ClusterAlertSeverity.WARNING,
)

/** Leituras de uma viagem parcial (Trip A ou Trip B). */
data class ClusterTripReading(
    val distanceKm: Double = 0.0,
    val elapsedSec: Long = 0L,
    val avgSpeedKmh: Int = 0,
) {
    fun formatElapsed(): String {
        val totalMin = (elapsedSec / 60L).coerceAtLeast(0L)
        val hours = totalMin / 60L
        val mins = totalMin % 60L
        return if (hours > 0L) "${hours}h%02d".format(mins) else "${mins}m"
    }
}

/** Leituras TPMS nas 4 rodas em PSI (convertidas de kPa quando necessário). */
data class ClusterTpmsState(
    val frontLeftPsi: Int? = null,
    val frontRightPsi: Int? = null,
    val rearLeftPsi: Int? = null,
    val rearRightPsi: Int? = null,
) {
    val hasAny: Boolean
        get() = frontLeftPsi != null || frontRightPsi != null || rearLeftPsi != null || rearRightPsi != null

    val hasAlert: Boolean
        get() = listOfNotNull(frontLeftPsi, frontRightPsi, rearLeftPsi, rearRightPsi)
            .any { it < LOW_PSI_THRESHOLD || it > HIGH_PSI_THRESHOLD }

    val statusLabel: String
        get() = when {
            !hasAny -> ""
            hasAlert -> "PSI · ALERTA"
            else -> "PSI · NORMAL"
        }

    companion object {
        const val LOW_PSI_THRESHOLD = 28
        const val HIGH_PSI_THRESHOLD = 45
        private const val KPA_TO_PSI = 0.1450377377
        private const val BAR_TO_PSI = 14.50377377

        fun fromRawKpaOrPsi(raw: Double?): Int? {
            val clean = ClusterTelemetrySanitizer.sanitize(raw, 0.5, 600.0) ?: return null
            // Leituras HAL BYD podem vir em kPa (~200-300), PSI (~28-45) ou bar (~2.0-3.5).
            val psi = when {
                clean > 80.0 -> clean * KPA_TO_PSI
                clean <= 8.0 -> clean * BAR_TO_PSI
                else -> clean
            }
            return psi.roundToInt().takeIf { it in 10..80 }
        }
    }
}

/** Utilitário multi-veículo para filtrar sentinelas inválidas (`NOT_SUPPORT`, `NaN`, fora de faixa). */
object ClusterTelemetrySanitizer {
    private val SENTINELS = setOf(65535.0, -10011.0, -10013.0, 32767.0, -32768.0)

    fun sanitize(value: Double?, min: Double, max: Double): Double? {
        if (value == null || !value.isFinite()) return null
        if (value in SENTINELS) return null
        if (value < min || value > max) return null
        return value
    }

    fun sanitizeInt(value: Double?, min: Int, max: Int): Int? =
        sanitize(value, min.toDouble(), max.toDouble())?.roundToInt()

    fun isSentinel(value: Double?): Boolean =
        value == null || !value.isFinite() || value in SENTINELS
}

/**
 * Snapshot reativo de telemetria normalizada consumido por todas as skins do cluster.
 * Multi-veículo: distingue automaticamente BEV puro vs DM-i/PHEV e omite sensores ausentes.
 */
data class ClusterTelemetryState(
    val speedKmh: Double? = null,
    val powerKw: Double? = null,
    val batteryPowerKw: Double? = null,
    val engineRpm: Int? = null,
    val iceRunning: Boolean = false,
    val socPercent: Double? = null,
    val fuelPercent: Double? = null,
    val electricRangeKm: Int? = null,
    val fuelRangeKm: Int? = null,
    val gearLabel: String = "P",
    val driveModeLabel: String? = null,
    val powertrainBadgeLabel: String? = null,
    val flowStateLabel: String? = null,
    val regenLevelLabel: String? = null,
    val outsideTempC: Int? = null,
    val hvBatteryTempC: Int? = null,
    val coolantTempC: Int? = null,
    val avgElectricKwhPer100: Double? = null,
    val avgFuelLitersPer100: Double? = null,
    val last50KmElectricKwhPer100: Double? = null,
    val last50KmFuelLitersPer100: Double? = null,
    val last50KmElectricSamples: List<Double> = emptyList(),
    val last50KmFuelSamples: List<Double> = emptyList(),
    val instantElectricKwhPer100: Double? = null,
    val instantFuelLitersPer100: Double? = null,
    val tripA: ClusterTripReading = ClusterTripReading(),
    val tripB: ClusterTripReading = ClusterTripReading(),
    val tpms: ClusterTpmsState = ClusterTpmsState(),
    val isBevOnly: Boolean = false,
    val openDoorLabel: String? = null,
    val activeAlert: ClusterAlert? = null,
    val isSimulated: Boolean = false,
    val anyDoorOpen: Boolean = false,
    val turnSignalLeft: Boolean = false,
    val turnSignalRight: Boolean = false,
    val energyModeLabel: String? = null,
) {
    /** Verdadeiro quando qualquer porta, capô ou porta-malas estiver aberto. */
    val isAnyDoorOpen: Boolean
        get() = anyDoorOpen || !openDoorLabel.isNullOrBlank()

    val totalRangeKm: Int?
        get() = when {
            isBevOnly -> electricRangeKm
            electricRangeKm != null && fuelRangeKm != null -> electricRangeKm + fuelRangeKm
            electricRangeKm != null -> electricRangeKm
            fuelRangeKm != null -> fuelRangeKm
            else -> null
        }

    /** Páginas disponíveis para rotação na Tela Central (omite TPMS automaticamente quando ausente). */
    fun availableCenterPages(): List<ClusterCenterPage> = buildList {
        add(ClusterCenterPage.RANGE)
        add(ClusterCenterPage.AVG_CONSUMPTION)
        add(ClusterCenterPage.INSTANT_CONSUMPTION)
        add(ClusterCenterPage.TRIP_AB)
        if (tpms.hasAny) {
            add(ClusterCenterPage.TPMS)
        }
    }

    /** Garante que a página ativa seja válida para o veículo atual. */
    fun resolveCenterPage(requested: ClusterCenterPage): ClusterCenterPage {
        val available = availableCenterPages()
        return if (requested in available) requested else available.first()
    }

    companion object {
        fun evaluateAlert(
            openDoorLabel: String?,
            socPercent: Double?,
            fuelPercent: Double?,
            isBevOnly: Boolean,
            tpms: ClusterTpmsState,
        ): ClusterAlert? {
            if (!openDoorLabel.isNullOrBlank()) {
                return ClusterAlert("Porta aberta: $openDoorLabel", ClusterAlertSeverity.CRITICAL)
            }
            if (tpms.hasAlert) {
                return ClusterAlert("Alerta TPMS: verifique pressão dos pneus", ClusterAlertSeverity.CRITICAL)
            }
            if (socPercent != null && socPercent <= 12.0) {
                return ClusterAlert("Bateria baixa (${socPercent.roundToInt()}%)", ClusterAlertSeverity.WARNING)
            }
            if (!isBevOnly && fuelPercent != null && fuelPercent <= 10.0) {
                return ClusterAlert("Combustível baixo (${fuelPercent.roundToInt()}%)", ClusterAlertSeverity.WARNING)
            }
            return null
        }

        /** Amostra realista usada na prévia visual ou em modo Simular. */
        fun demoSample(speedKmh: Double = 88.0, bevOnly: Boolean = false): ClusterTelemetryState {
            val power = if (speedKmh <= 0.5) 0.0 else ((speedKmh * 0.42) - 9.0).coerceIn(-35.0, 138.0)
            val isRegen = power < -1.0
            val fuelPct = if (bevOnly) null else 62.0
            val fuelKm = if (bevOnly) null else 608
            val rpm = if (bevOnly) null else if (speedKmh > 95.0) 2480 else 0
            val flow = when {
                isRegen -> "REGEN"
                bevOnly -> "EV"
                rpm != null && rpm > 0 -> "HEV"
                else -> "EV"
            }
            val badge = when {
                isRegen -> "REGEN"
                bevOnly -> "BEV"
                rpm != null && rpm > 0 -> "HEV"
                else -> "EV"
            }
            return ClusterTelemetryState(
                speedKmh = speedKmh,
                powerKw = power,
                batteryPowerKw = power,
                engineRpm = rpm,
                iceRunning = rpm != null && rpm > 0,
                socPercent = 74.0,
                fuelPercent = fuelPct,
                electricRangeKm = 81,
                fuelRangeKm = fuelKm,
                gearLabel = if (speedKmh <= 0.5) "P" else "D",
                driveModeLabel = "NORMAL",
                powertrainBadgeLabel = badge,
                flowStateLabel = flow,
                regenLevelLabel = "Alta",
                outsideTempC = 28,
                hvBatteryTempC = 32,
                coolantTempC = if (bevOnly) null else 84,
                avgElectricKwhPer100 = 13.4,
                avgFuelLitersPer100 = if (bevOnly) null else 4.8,
                last50KmElectricKwhPer100 = 12.8,
                last50KmFuelLitersPer100 = if (bevOnly) null else 4.5,
                last50KmElectricSamples = listOf(14.2, 13.5, 12.1, 11.8, 13.0, 14.6, 12.9, 12.2, 11.9, 12.6),
                last50KmFuelSamples = if (bevOnly) {
                    emptyList()
                } else {
                    listOf(18.2, 19.5, 21.0, 22.4, 20.1, 17.8, 21.5, 23.0, 22.1, 21.8)
                },
                instantElectricKwhPer100 = if (speedKmh > 2.0) (abs(power) / speedKmh * 100.0).coerceIn(0.0, 60.0) else 0.0,
                instantFuelLitersPer100 = if (bevOnly) null else if (rpm != null && rpm > 0) 5.1 else 0.0,
                tripA = ClusterTripReading(distanceKm = 42.6, elapsedSec = 2880L, avgSpeedKmh = 53),
                tripB = ClusterTripReading(distanceKm = 318.4, elapsedSec = 18720L, avgSpeedKmh = 61),
                tpms = ClusterTpmsState(36, 36, 35, 35),
                isBevOnly = bevOnly,
                isSimulated = true,
            )
        }
    }
}

/** Controlador persistente de Trip A e Trip B baseado no odômetro ou integração de velocidade. */
class ClusterTripTracker(private val prefs: SharedPreferences) {
    private val lock = Any()
    private val _tripA = MutableStateFlow(loadTrip("a"))
    private val _tripB = MutableStateFlow(loadTrip("b"))

    val tripA: StateFlow<ClusterTripReading> = _tripA.asStateFlow()
    val tripB: StateFlow<ClusterTripReading> = _tripB.asStateFlow()

    private var lastSampleTimeMs: Long = -1L
    private var lastOdometerKm: Double? = null
    private var lastPersistMs: Long = 0L

    fun onSample(speedKmh: Double?, odometerKm: Double?, nowMs: Long) {
        synchronized(lock) {
            if (lastSampleTimeMs < 0L) {
                lastSampleTimeMs = nowMs
                lastOdometerKm = odometerKm
                return
            }
            val dtMs = (nowMs - lastSampleTimeMs).coerceIn(0L, 10_000L)
            lastSampleTimeMs = nowMs
            if (dtMs <= 0L) return

            val deltaKm = when {
                odometerKm != null && lastOdometerKm != null && odometerKm >= lastOdometerKm!! -> {
                    val diff = odometerKm - lastOdometerKm!!
                    if (diff in 0.0..5.0) diff else 0.0
                }
                speedKmh != null && speedKmh > 0.5 -> speedKmh * (dtMs / 3_600_000.0)
                else -> 0.0
            }
            lastOdometerKm = odometerKm

            val moving = (speedKmh != null && speedKmh > 0.5) || deltaKm > 0.0005
            val dtSec = if (moving) dtMs / 1000L else 0L
            if (deltaKm > 0.0 || dtSec > 0L) {
                _tripA.value = accumulate(_tripA.value, deltaKm, dtSec)
                _tripB.value = accumulate(_tripB.value, deltaKm, dtSec)
                if (nowMs - lastPersistMs >= 10_000L) {
                    lastPersistMs = nowMs
                    persist("a", _tripA.value)
                    persist("b", _tripB.value)
                }
            }
        }
    }

    fun resetTripA() {
        synchronized(lock) {
            _tripA.value = ClusterTripReading()
            persist("a", _tripA.value)
        }
    }

    fun resetTripB() {
        synchronized(lock) {
            _tripB.value = ClusterTripReading()
            persist("b", _tripB.value)
        }
    }

    private fun accumulate(cur: ClusterTripReading, deltaKm: Double, dtSec: Long): ClusterTripReading {
        val nextDist = cur.distanceKm + deltaKm
        val nextSec = cur.elapsedSec + dtSec
        val avg = if (nextSec >= 5L) ((nextDist / (nextSec / 3600.0)).roundToInt()).coerceIn(0, 300) else cur.avgSpeedKmh
        return ClusterTripReading(distanceKm = nextDist, elapsedSec = nextSec, avgSpeedKmh = avg)
    }

    private fun loadTrip(suffix: String): ClusterTripReading {
        val dist = prefs.getFloat("trip_${suffix}_km", 0f).toDouble().coerceAtLeast(0.0)
        val sec = prefs.getLong("trip_${suffix}_sec", 0L).coerceAtLeast(0L)
        val avg = if (sec >= 5L) ((dist / (sec / 3600.0)).roundToInt()).coerceIn(0, 300) else 0
        return ClusterTripReading(distanceKm = dist, elapsedSec = sec, avgSpeedKmh = avg)
    }

    private fun persist(suffix: String, reading: ClusterTripReading) {
        prefs.edit()
            .putFloat("trip_${suffix}_km", reading.distanceKm.toFloat())
            .putLong("trip_${suffix}_sec", reading.elapsedSec)
            .apply()
    }

    companion object {
        private val lock = Any()

        @Volatile
        private var instance: ClusterTripTracker? = null

        @JvmStatic
        fun shared(context: Context): ClusterTripTracker {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: ClusterTripTracker(
                    context.applicationContext.getSharedPreferences("bydmax_cluster_trips", Context.MODE_PRIVATE),
                ).also { instance = it }
            }
        }
    }
}
