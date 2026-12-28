package com.bydmax.app.cluster

import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.roundToInt

/** Estado normalizado das setas (esquerda/direita) para exibição no cluster. */
data class ClusterTurnSignalState(
    val left: Boolean = false,
    val right: Boolean = false,
)

/**
 * Decodifica os sinais de seta/pisca-alerta já coletados pelo `VehicleFeed` (BYD HAL):
 * - `VehicleSignalCatalog.TURN` (`getTurnLightFlashState` / `950009900`): `2` = esquerda, `4` = direita, `6` = alerta (ambas).
 * - `VehicleSignalCatalog.WARN` (`bodywork` / `692060190`): `1` = pisca-alerta ligado (ambas).
 */
fun decodeClusterTurnSignals(
    turnFlashRaw: Double?,
    hazardWarnRaw: Double?,
): ClusterTurnSignalState {
    val hazardActive = hazardWarnRaw != null && hazardWarnRaw.isFinite() && hazardWarnRaw.roundToInt() == 1
    val turnCode = turnFlashRaw?.takeIf { it.isFinite() }?.roundToInt()
    val left = hazardActive || turnCode == 2 || turnCode == 6
    val right = hazardActive || turnCode == 4 || turnCode == 6
    return ClusterTurnSignalState(left = left, right = right)
}

/**
 * Decodifica o modo de energia do `VehicleSignalCatalog.ENERGY` (`getEnergyMode` / `874512420`):
 * `1` = `"EV"`, `2` = `"SÓ EV"`, `3` = `"HEV"`.
 */
fun decodeClusterEnergyMode(energyModeRaw: Double?): String? {
    val code = energyModeRaw?.takeIf { it.isFinite() }?.roundToInt() ?: return null
    return when (code) {
        1 -> "EV"
        2 -> "SÓ EV"
        3 -> "HEV"
        else -> null
    }
}

/**
 * Enriquece `ClusterTelemetryState` lendo apenas o `VehicleSnapshot` já existente em memória
 * (`VehicleCommandController.shared.current`) sem criar polling duplicado de `BYDAuto*Device`.
 */
object ClusterVehicleSignalEnricher {
    private data class ReflectionHandles(
        val sharedController: Any,
        val demoField: Field,
        val currentField: Field,
        val valueMethod: Method,
        val turnEnum: Any?,
        val warnEnum: Any?,
        val energyEnum: Any?,
        val doorEnums: List<Any>,
    )

    @Volatile
    private var handlesResolved = false

    @Volatile
    private var handles: ReflectionHandles? = null

    fun enrich(base: ClusterTelemetryState): ClusterTelemetryState {
        if (base.isSimulated) return base
        val h = resolveHandles() ?: return base
        return try {
            val isDemo = h.demoField.getBoolean(h.sharedController)
            if (isDemo) return base
            val snapshot = h.currentField.get(h.sharedController) ?: return base
            val turnRaw = h.turnEnum?.let { h.valueMethod.invoke(snapshot, it) as? Double }
            val warnRaw = h.warnEnum?.let { h.valueMethod.invoke(snapshot, it) as? Double }
            val energyRaw = h.energyEnum?.let { h.valueMethod.invoke(snapshot, it) as? Double }
            val turns = decodeClusterTurnSignals(turnFlashRaw = turnRaw, hazardWarnRaw = warnRaw)
            val energyMode = decodeClusterEnergyMode(energyRaw) ?: base.energyModeLabel
            val doorOpenFromSnapshot = h.doorEnums.any { enumKey ->
                val raw = h.valueMethod.invoke(snapshot, enumKey) as? Double
                raw != null && raw.isFinite() && raw.roundToInt() == 1
            }
            val mergedDoorOpen = base.isAnyDoorOpen || doorOpenFromSnapshot
            if (
                base.turnSignalLeft == turns.left &&
                base.turnSignalRight == turns.right &&
                base.anyDoorOpen == mergedDoorOpen &&
                base.energyModeLabel == energyMode
            ) {
                base
            } else {
                base.copy(
                    anyDoorOpen = mergedDoorOpen,
                    turnSignalLeft = turns.left,
                    turnSignalRight = turns.right,
                    energyModeLabel = energyMode,
                )
            }
        } catch (_: Throwable) {
            base
        }
    }

    private fun resolveHandles(): ReflectionHandles? {
        if (handlesResolved) return handles
        return synchronized(this) {
            if (handlesResolved) return@synchronized handles
            handles = try {
                val controllerClass = Class.forName("com.bydmax.app.VehicleCommandController")
                val sharedField = controllerClass.getDeclaredField("shared").apply { isAccessible = true }
                val sharedObj = sharedField.get(null)
                if (sharedObj == null) {
                    null
                } else {
                    val demoField = controllerClass.getDeclaredField("demo").apply { isAccessible = true }
                    val currentField = controllerClass.getDeclaredField("current").apply { isAccessible = true }
                    val snapshotClass = Class.forName("com.bydmax.app.VehicleSnapshot")
                    val catalogClass = Class.forName("com.bydmax.app.VehicleSignalCatalog")
                    val valueMethod = snapshotClass.getDeclaredMethod("value", catalogClass).apply { isAccessible = true }
                    val enumMap = (catalogClass.enumConstants ?: emptyArray()).associateBy { (it as Enum<*>).name }
                    val doorEnums = listOfNotNull(
                        enumMap["DOOR1"],
                        enumMap["DOOR2"],
                        enumMap["DOOR3"],
                        enumMap["DOOR4"],
                        enumMap["BOOT"],
                    )
                    ReflectionHandles(
                        sharedController = sharedObj,
                        demoField = demoField,
                        currentField = currentField,
                        valueMethod = valueMethod,
                        turnEnum = enumMap["TURN"],
                        warnEnum = enumMap["WARN"],
                        energyEnum = enumMap["ENERGY"],
                        doorEnums = doorEnums,
                    )
                }
            } catch (_: Throwable) {
                null
            }
            handlesResolved = true
            handles
        }
    }
}
