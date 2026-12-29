package com.bydmax.app.ui.shell

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

enum class ShellRoute {
    HOME,
    CARPLAY,
}

@Immutable
data class HomeShellUiState(
    val activeRoute: ShellRoute = ShellRoute.HOME,
    val clockText: String = "14:32",
    val gearLabel: String = "P",
    val driveModeLabel: String = "EV",
    val speedKmh: Int? = null,
    val speedUnitLabel: String = "km/h",
    val distanceUnitLabel: String = "km",
    /** Nome do dispositivo conectado via CarPlay ou Bluetooth; nulo/vazio oculta o item na barra. */
    val connectedDeviceName: String? = null,
    val connectedViaCarPlay: Boolean = false,
    val outsideTempText: String = "—",
    /** Veículo híbrido (DM-i/PHEV): substitui `%` por autonomia combinada na barra superior. */
    val isHybrid: Boolean = false,
    val batteryPercent: Int? = null,
    val combinedRange: Int? = null,
    val isCharging: Boolean = false,
    val wifiConnected: Boolean = false,
    val wifiSignalLevel: Int = 3,
    val bluetoothEnabled: Boolean = false,
    val gpsEnabled: Boolean = false,
    val cellConnected: Boolean = false,
    val cellSignalLevel: Int = 4,
    val airplaneMode: Boolean = false,
    val valetActive: Boolean = false,
    // Climatização (Cápsula 2)
    val dualZone: Boolean = true,
    val climateKnown: Boolean = false,
    val fanLevel: Int = 0,
    val driverTemp: Int = 22,
    val passengerTemp: Int = 22,
    val tempUnitFahrenheit: Boolean = false,
    val acOn: Boolean = false,
    val defrostOn: Boolean = false,
    val recirculateOn: Boolean = false,
    // Mídia (Cápsula 3)
    val mediaTitle: String = "",
    val mediaPlaying: Boolean = false,
) {
    val showSpeedInTopBar: Boolean
        get() = shouldShowTopBarSpeed(gearLabel, speedKmh)

    val displayConnectedDevice: String?
        get() = resolveConnectedDeviceLabel(connectedDeviceName)

    val displayMediaTitle: String
        get() = resolveDisplayMediaTitle(mediaTitle)

    val driverTempText: String
        get() = formatClimateTemp(driverTemp, climateKnown, fanLevel, tempUnitFahrenheit)

    val passengerTempText: String
        get() = formatClimateTemp(passengerTemp, climateKnown, fanLevel, tempUnitFahrenheit)

    val energyText: String
        get() = formatTopBarEnergy(
            isHybrid = isHybrid,
            batteryPercent = batteryPercent,
            combinedRange = combinedRange,
            distanceUnitLabel = distanceUnitLabel,
        )
}

fun shouldShowTopBarSpeed(gearLabel: String, speedKmh: Int?): Boolean =
    gearLabel == "D" && speedKmh != null && speedKmh >= 0

fun resolveConnectedDeviceLabel(rawName: String?): String? =
    rawName?.trim()?.takeIf { it.isNotEmpty() }

fun formatTopBarEnergy(
    isHybrid: Boolean,
    batteryPercent: Int?,
    combinedRange: Int?,
    distanceUnitLabel: String,
): String = if (isHybrid) {
    combinedRange?.coerceAtLeast(0)?.let { "$it $distanceUnitLabel" } ?: "—"
} else {
    batteryPercent?.coerceIn(0, 100)?.let { "$it%" } ?: "—"
}

fun resolveCombinedRange(electricRange: Double?, fuelRange: Double?): Double? {
    val ev = electricRange?.takeIf { it.isFinite() && it >= 0.0 }
    val fuel = fuelRange?.takeIf { it.isFinite() && it >= 0.0 }
    return when {
        ev != null && fuel != null -> ev + fuel
        ev != null -> ev
        fuel != null -> fuel
        else -> null
    }
}

fun resolveDisplayMediaTitle(rawTitle: String?): String =
    rawTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "Sem música"

fun formatClimateTemp(
    celsius: Int,
    known: Boolean,
    fanLevel: Int,
    fahrenheit: Boolean,
): String {
    if (!known) return "—"
    if (fanLevel == 0) return "OFF"
    return if (fahrenheit) {
        val f = (celsius * 9.0 / 5.0 + 32.0).roundToInt()
        "$f°"
    } else {
        "$celsius°"
    }
}

fun resolveGearLabel(rawGear: Double?): String = when (rawGear?.roundToInt()) {
    1 -> "P"
    2 -> "R"
    3 -> "N"
    4 -> "D"
    else -> "—"
}

fun resolveDriveModeLabel(dmiModeLabel: String?, rawEnergy: Double?): String {
    val label = dmiModeLabel?.trim().orEmpty()
    if (label.startsWith("HEV", ignoreCase = true)) return "HEV"
    if (label.startsWith("EV", ignoreCase = true) || label.startsWith("Regen EV", ignoreCase = true)) return "EV"
    return when (rawEnergy?.roundToInt()) {
        2, 5 -> "EV"
        8, 12, 15, 30 -> "HEV"
        else -> ""
    }
}

fun sampleHomeShellState(
    dualZone: Boolean = true,
    gear: String = "D",
    mode: String = "EV",
    speed: Int? = 64,
    isHybrid: Boolean = false,
    isCharging: Boolean = false,
    connectedDeviceName: String? = "iPhone 15 Pro",
    connectedViaCarPlay: Boolean = true,
): HomeShellUiState = HomeShellUiState(
    activeRoute = ShellRoute.HOME,
    clockText = "14:32",
    gearLabel = gear,
    driveModeLabel = mode,
    speedKmh = speed,
    connectedDeviceName = connectedDeviceName,
    connectedViaCarPlay = connectedViaCarPlay,
    outsideTempText = "24°",
    isHybrid = isHybrid,
    batteryPercent = 78,
    combinedRange = if (isHybrid) 740 else null,
    isCharging = isCharging,
    wifiConnected = true,
    wifiSignalLevel = 3,
    bluetoothEnabled = true,
    gpsEnabled = true,
    cellConnected = true,
    cellSignalLevel = 4,
    dualZone = dualZone,
    climateKnown = true,
    fanLevel = 3,
    driverTemp = 22,
    passengerTemp = 23,
    acOn = true,
    defrostOn = false,
    recirculateOn = true,
    mediaTitle = "Midnight Drive",
    mediaPlaying = true,
)
