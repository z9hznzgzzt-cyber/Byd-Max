package com.bydmax.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.bydmax.app.cluster.ClusterTelemetrySanitizer
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.ClusterTpmsState
import com.bydmax.app.cluster.ClusterTripTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Consumer
import kotlin.math.abs

/**
 * Ponte reativa que consome exclusivamente o `VehicleFeed` já existente no app
 * (zero polling duplicado de `BYDAuto*Device`) e publica `ClusterTelemetryState`.
 */
class ClusterTelemetryBridge private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val tripTracker = ClusterTripTracker.shared(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val feedRefs = AtomicInteger(0)
    private val keepAliveObserver = Consumer<VehicleSnapshot> { snap ->
        if (!VehicleCommandController.shared.demo) {
            _telemetry.value = mapSnapshot(snap)
        }
    }

    private val _telemetry = MutableStateFlow(ClusterTelemetryState.demoSample(speedKmh = 0.0))
    val telemetry: StateFlow<ClusterTelemetryState> = _telemetry.asStateFlow()

    /** Mantém o `VehicleFeed` ativo (incluindo TPMS) enquanto o cluster ou a tela de controle estiverem abertos. */
    fun acquireClusterFeed() {
        if (feedRefs.incrementAndGet() == 1) {
            mainHandler.post { VehicleFeed.from(appContext).subscribe(keepAliveObserver) }
        }
    }

    fun releaseClusterFeed() {
        if (feedRefs.decrementAndGet().coerceAtLeast(0) == 0) {
            feedRefs.set(0)
            mainHandler.post { VehicleFeed.from(appContext).unsubscribe(keepAliveObserver) }
        }
    }

    // Acumuladores simples da sessão para consumo médio (kWh/100km e L/100km)
    private var lastSampleMs: Long = -1L
    private var totalDistanceKm: Double = 0.0
    private var totalEnergyKwh: Double = 0.0
    private var totalFuelLiters: Double = 0.0

    init {
        val feed = VehicleFeed.from(appContext)
        scope.launch {
            feed.snapshots().collect { snap ->
                if (VehicleCommandController.shared.demo) {
                    val simSpeed = VehicleCommandController.shared.current?.speed ?: 88.0
                    _telemetry.value = ClusterTelemetryState.demoSample(speedKmh = simSpeed)
                } else if (snap != null) {
                    _telemetry.value = mapSnapshot(snap)
                }
            }
        }
    }

    fun resetTripA() {
        tripTracker.resetTripA()
        _telemetry.value = _telemetry.value.copy(tripA = tripTracker.tripA.value)
    }

    fun resetTripB() {
        tripTracker.resetTripB()
        _telemetry.value = _telemetry.value.copy(tripB = tripTracker.tripB.value)
    }

    // [CLUSTER-LAB-0.7.4] Resultado diagnóstico da leitura fail-closed de marcha real
    data class RealGearReadout(
        val isPark: Boolean,
        val rawValue: Int?,
        val source: String,
        val detail: String,
    )

    // [CLUSTER-LAB-0.7.4] Conecta ao leitor comprovado de marcha do BYD Max (BydVehicleRepository -> BYDAutoGearboxDevice)
    // com fallback passivo para VehicleFeed; permanece estritamente fail-closed quando ausente/erro/não-P.
    fun readRealGearFailClosed(): RealGearReadout {
        if (VehicleCommandController.shared.demo) {
            return RealGearReadout(
                isPark = false,
                rawValue = null,
                source = "demo_mode",
                detail = "Modo Simular ativo (marcha real indisponível)",
            )
        }

        // 1) Leitor comprovado usado por BydCommandPort / AutomationCommands / AcProbe:
        //    gearbox.BYDAutoGearboxDevice -> getGearboxAutoModeType() (1=P,2=R,3=N,4=D)
        //    fallback interno: getCurrentGear() (3->P, 1->R, 2->D)
        try {
            val repo = BydVehicleRepository(appContext)
            val gearbox = repo.device("gearbox.BYDAutoGearboxDevice")
            if (gearbox != null) {
                val directMode = tryReadRawGearInt(gearbox, "getGearboxAutoModeType")
                if (directMode != null && directMode in 1..4) {
                    val label = VehicleSignalCatalog.GEAR.format(directMode.toDouble())
                    return if (directMode == 1) {
                        RealGearReadout(
                            isPark = true,
                            rawValue = directMode,
                            source = "BYDAutoGearboxDevice.getGearboxAutoModeType",
                            detail = "Marcha P confirmada (raw=1)",
                        )
                    } else {
                        RealGearReadout(
                            isPark = false,
                            rawValue = directMode,
                            source = "BYDAutoGearboxDevice.getGearboxAutoModeType",
                            detail = "Marcha atual: $label (raw=$directMode — exige P)",
                        )
                    }
                }
                val fallbackGear = tryReadRawGearInt(gearbox, "getCurrentGear")
                if (fallbackGear != null) {
                    val mapped = when (fallbackGear) {
                        3 -> 1 // P
                        1 -> 2 // R
                        2 -> 4 // D
                        else -> null
                    }
                    if (mapped != null) {
                        val label = VehicleSignalCatalog.GEAR.format(mapped.toDouble())
                        return if (mapped == 1) {
                            RealGearReadout(
                                isPark = true,
                                rawValue = fallbackGear,
                                source = "BYDAutoGearboxDevice.getCurrentGear",
                                detail = "Marcha P confirmada (currentGear=$fallbackGear -> P)",
                            )
                        } else {
                            RealGearReadout(
                                isPark = false,
                                rawValue = fallbackGear,
                                source = "BYDAutoGearboxDevice.getCurrentGear",
                                detail = "Marcha atual: $label (currentGear=$fallbackGear — exige P)",
                            )
                        }
                    }
                }
                // Também tenta o método unificado scalar() do BydVehicleRepository
                val scalarVal = runCatching { repo.scalar(gearbox, VehicleSignalCatalog.GEAR) }.getOrNull()?.toInt()
                if (scalarVal != null && scalarVal in 1..4) {
                    val label = VehicleSignalCatalog.GEAR.format(scalarVal.toDouble())
                    return RealGearReadout(
                        isPark = scalarVal == 1,
                        rawValue = scalarVal,
                        source = "BydVehicleRepository.scalar(GEAR)",
                        detail = if (scalarVal == 1) "Marcha P confirmada (raw=1)" else "Marcha atual: $label (raw=$scalarVal — exige P)",
                    )
                }
                val rawInfo = "autoMode=${directMode ?: "null"}, currentGear=${fallbackGear ?: "null"}"
                // Cai para fallback passivo no VehicleFeed antes de desistir
                readGearFromVehicleFeed()?.let { return it }
                return RealGearReadout(
                    isPark = false,
                    rawValue = directMode ?: fallbackGear,
                    source = "BYDAutoGearboxDevice",
                    detail = "Leitura inválida/ausente ($rawInfo)",
                )
            }
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            readGearFromVehicleFeed()?.let { return it }
            return RealGearReadout(
                isPark = false,
                rawValue = null,
                source = "BYDAutoGearboxDevice:error",
                detail = "Erro ao ler marcha: ${cause.javaClass.simpleName}: ${cause.message}",
            )
        }

        // 2) Fallback passivo: último snapshot válido já entregue pelo VehicleFeed
        readGearFromVehicleFeed()?.let { return it }
        return RealGearReadout(
            isPark = false,
            rawValue = null,
            source = "VehicleFeed+BYDAutoGearboxDevice",
            detail = "Dispositivo BYDAutoGearboxDevice e VehicleFeed indisponíveis (fail-closed)",
        )
    }

    private fun readGearFromVehicleFeed(): RealGearReadout? {
        val snap = VehicleFeed.from(appContext).snapshots().value ?: return null
        val rawGear = snap.gear?.toInt() ?: return null
        if (rawGear !in 1..4) return null
        val label = VehicleSignalCatalog.GEAR.format(rawGear.toDouble())
        return RealGearReadout(
            isPark = rawGear == 1,
            rawValue = rawGear,
            source = "VehicleFeed.snapshots.gear",
            detail = if (rawGear == 1) "Marcha P confirmada (raw=1)" else "Marcha atual: $label (raw=$rawGear — exige P)",
        )
    }

    private fun tryReadRawGearInt(device: Any, methodName: String): Int? = try {
        val m = device.javaClass.getMethod(methodName)
        val raw = m.invoke(device)
        (raw as? Number)?.toInt()
    } catch (_: Throwable) {
        null
    }

    fun refreshFromCurrentState() {
        if (VehicleCommandController.shared.demo) {
            val simSpeed = VehicleCommandController.shared.current?.speed ?: 88.0
            _telemetry.value = ClusterTelemetryState.demoSample(speedKmh = simSpeed)
        } else {
            val snap = VehicleFeed.from(appContext).snapshots().value
            if (snap != null) {
                _telemetry.value = mapSnapshot(snap)
            }
        }
    }

    private fun mapSnapshot(snap: VehicleSnapshot): ClusterTelemetryState {
        val nowMs = SystemClock.elapsedRealtime()
        val speed = ClusterTelemetrySanitizer.sanitize(snap.speed, 0.0, 300.0)
        val soc = ClusterTelemetrySanitizer.sanitize(snap.battery, 0.0, 100.0)
        val fuel = ClusterTelemetrySanitizer.sanitize(snap.fuel, 0.0, 100.0)
        val evRange = ClusterTelemetrySanitizer.sanitizeInt(snap.electricRange, 0, 2000)
        val fuelRange = ClusterTelemetrySanitizer.sanitizeInt(snap.fuelRange, 0, 3000)
        val odo = ClusterTelemetrySanitizer.sanitize(snap.odometer, 0.0, 9_999_999.0)

        val dmi = snap.dmi
        val powerKw = ClusterTelemetrySanitizer.sanitize(
            dmi?.totalPowerKw ?: dmi?.batteryPowerKw ?: snap.value(VehicleSignalCatalog.POWER),
            -200.0,
            500.0,
        )
        val batteryKw = ClusterTelemetrySanitizer.sanitize(dmi?.batteryPowerKw, -200.0, 400.0)
        val rawRpm = ClusterTelemetrySanitizer.sanitizeInt(
            dmi?.engineRpm ?: snap.value(VehicleSignalCatalog.RPM),
            0,
            12000,
        )

        val isBevOnly = fuel == null && fuelRange == null && rawRpm == null &&
            (dmi == null || dmi.mode == DmiPowertrainMapper.Mode.UNKNOWN || dmi.mode == DmiPowertrainMapper.Mode.EV || dmi.mode == DmiPowertrainMapper.Mode.REGEN_EV) &&
            (snap.value(VehicleSignalCatalog.ODO_HEV) == null)

        val engineRpm = if (isBevOnly) null else rawRpm
        val iceRunning = engineRpm != null && engineRpm > 50

        val gearLabel = snap.gear?.let { VehicleSignalCatalog.GEAR.format(it) }
            ?.takeIf { it in setOf("P", "R", "N", "D") } ?: "P"

        val driveModeLabel = snap.value(VehicleSignalCatalog.DRIVE)?.let {
            when (it.toInt()) {
                1 -> "ECO"
                2 -> "SPORT"
                else -> "NORMAL"
            }
        }

        val flowStateLabel = when {
            powerKw != null && powerKw < -1.0 -> "REGEN"
            isBevOnly -> "EV"
            dmi != null && dmi.mode != DmiPowertrainMapper.Mode.UNKNOWN -> {
                when (dmi.mode) {
                    DmiPowertrainMapper.Mode.EV -> "EV"
                    DmiPowertrainMapper.Mode.REGEN_EV, DmiPowertrainMapper.Mode.REGEN_HEV -> "REGEN"
                    else -> "HEV"
                }
            }
            iceRunning -> "HEV"
            else -> "EV"
        }

        val powertrainBadge = when {
            isBevOnly && flowStateLabel == "REGEN" -> "REGEN"
            isBevOnly -> "BEV"
            else -> flowStateLabel
        }

        val regenLevel = snap.value(VehicleSignalCatalog.REGEN)?.let {
            when (it.toInt()) {
                2 -> "Padrão"
                3 -> "Alta"
                else -> null
            }
        }

        val outsideTemp = ClusterTelemetrySanitizer.sanitizeInt(
            snap.value(VehicleSignalCatalog.OUTSIDE),
            -40,
            75,
        )

        val tpms = ClusterTpmsState(
            frontLeftPsi = ClusterTpmsState.fromRawKpaOrPsi(snap.value(VehicleSignalCatalog.TYRE1)),
            frontRightPsi = ClusterTpmsState.fromRawKpaOrPsi(snap.value(VehicleSignalCatalog.TYRE2)),
            rearLeftPsi = ClusterTpmsState.fromRawKpaOrPsi(snap.value(VehicleSignalCatalog.TYRE3)),
            rearRightPsi = ClusterTpmsState.fromRawKpaOrPsi(snap.value(VehicleSignalCatalog.TYRE4)),
        )

        val openDoor = listOf(
            VehicleSignalCatalog.DOOR1 to "Motorista",
            VehicleSignalCatalog.DOOR2 to "Passageiro",
            VehicleSignalCatalog.DOOR3 to "Tras. Esq.",
            VehicleSignalCatalog.DOOR4 to "Tras. Dir.",
            VehicleSignalCatalog.BOOT to "Porta-malas",
        ).firstOrNull { (key, _) -> snap.value(key) == 1.0 }?.second

        val instantFuel = if (isBevOnly) {
            null
        } else {
            ClusterTelemetrySanitizer.sanitize(snap.value(VehicleSignalCatalog.INSTANT_FUEL), 0.0, 99.9)
        }

        val instantElec = if (speed != null && speed > 2.0 && batteryKw != null) {
            (batteryKw / speed * 100.0).coerceIn(-60.0, 99.9)
        } else if (batteryKw != null) {
            0.0
        } else {
            null
        }

        // Acumula médias de consumo e Trip A/B
        tripTracker.onSample(speed, odo, nowMs)
        if (lastSampleMs > 0L) {
            val dtHours = ((nowMs - lastSampleMs).coerceIn(0L, 5_000L)) / 3_600_000.0
            if (speed != null && speed > 1.0 && dtHours > 0.0) {
                val distKm = speed * dtHours
                totalDistanceKm += distKm
                if (batteryKw != null) {
                    totalEnergyKwh += batteryKw * dtHours
                }
                if (instantFuel != null) {
                    totalFuelLiters += (instantFuel / 100.0) * distKm
                }
            }
        }
        lastSampleMs = nowMs

        val avgElec = if (totalDistanceKm >= 0.2) {
            (totalEnergyKwh / totalDistanceKm * 100.0).coerceIn(0.0, 99.9)
        } else {
            null
        }
        val avgFuel = if (!isBevOnly && totalDistanceKm >= 0.2 && totalFuelLiters > 0.0) {
            (totalFuelLiters / totalDistanceKm * 100.0).coerceIn(0.0, 99.9)
        } else {
            null
        }

        val alert = ClusterTelemetryState.evaluateAlert(
            openDoorLabel = openDoor,
            socPercent = soc,
            fuelPercent = fuel,
            isBevOnly = isBevOnly,
            tpms = tpms,
        )

        return ClusterTelemetryState(
            speedKmh = speed,
            powerKw = powerKw,
            batteryPowerKw = batteryKw,
            engineRpm = engineRpm,
            iceRunning = iceRunning,
            socPercent = soc,
            fuelPercent = fuel,
            electricRangeKm = evRange,
            fuelRangeKm = fuelRange,
            gearLabel = gearLabel,
            driveModeLabel = driveModeLabel,
            powertrainBadgeLabel = powertrainBadge,
            flowStateLabel = flowStateLabel,
            regenLevelLabel = regenLevel,
            outsideTempC = outsideTemp,
            hvBatteryTempC = null,
            coolantTempC = null,
            avgElectricKwhPer100 = avgElec,
            avgFuelLitersPer100 = avgFuel,
            instantElectricKwhPer100 = instantElec?.let { if (abs(it) < 0.05) 0.0 else it },
            instantFuelLitersPer100 = instantFuel,
            tripA = tripTracker.tripA.value,
            tripB = tripTracker.tripB.value,
            tpms = tpms,
            isBevOnly = isBevOnly,
            openDoorLabel = openDoor,
            activeAlert = alert,
            isSimulated = false,
        )
    }

    companion object {
        private val lock = Any()

        @Volatile
        private var instance: ClusterTelemetryBridge? = null

        @JvmStatic
        fun shared(context: Context): ClusterTelemetryBridge {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: ClusterTelemetryBridge(context.applicationContext).also { instance = it }
            }
        }
    }
}
