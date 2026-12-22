package com.bydmax.app.cluster.lab

import android.os.IBinder
import android.os.Parcel
import com.bydmax.app.cluster.AutoContainerCallResult

/**
 * Helper de transação Binder direta para `autoservice` (`android.gui.BYDAutoServer`) sob UID 2000.
 *
 * Protocolo validado no BYD Song Pro DM-i 2025 (DiLink 3.0 / Android 10):
 * - Leitura (Txn 5): `writeInterfaceToken("android.gui.BYDAutoServer")`, `writeInt(1007)`, `writeInt(0x40C03032)`
 * - Escrita/Restauração (Txn 6): `writeInterfaceToken("android.gui.BYDAutoServer")`, `writeInt(1007)`, `writeInt(0x4C10A018)`, `writeInt(value)`
 */
object ClusterAutoServiceBinder {
    const val SERVICE_NAME = "autoservice"
    const val INTERFACE_TOKEN = "android.gui.BYDAutoServer"

    const val DEVICE_INSTRUMENT = 1007
    /** `BYDAUTO_DEVICE_GEARBOX` validado via `service call autoservice 5 i32 1011 i32 555745336`. */
    const val DEVICE_GEARBOX = 1011
    const val FEATURE_INSTRUMENT_NAVI_TYPE = 0x40C03032 // 1086337074
    const val FEATURE_INSTRUMENT_NAVI_TYPE_SET = 0x4C10A018 // 1276157976
    /** `BYDAutoFeatureIds.GEARBOX_AUTO_MODE_TYPE` (1=P, 2=R, 3=N, 4=D; validado em `VehicleSignalCatalog.GEAR`). */
    const val FEATURE_GEAR_AUTO_MODE = 0x21200038 // 555745336
    const val GEARBOX_AUTO_MODE_P = 1

    const val TXN_READ_INT = 5
    const val TXN_WRITE_INT = 6

    const val METHOD_BINDER_TXN5 = "autoservice:binder_txn5"
    const val METHOD_BINDER_TXN6 = "autoservice:binder_txn6"

    /** Resultado estruturado da revalidação de marcha P no daemon (fail-closed). */
    data class GearReadResult(
        val isPark: Boolean,
        val rawValue: Int?,
        val source: String,
        val detail: String,
    )

    private fun resolveServiceBinder(): IBinder? {
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val getService = sm.getMethod("getService", String::class.java)
            getService.invoke(null, SERVICE_NAME) as? IBinder
        } catch (_: Throwable) {
            null
        }
    }

    /** Executa transação Binder direta Txn 5 (somente-leitura). */
    fun readIntDirect(
        deviceId: Int,
        featureId: Int,
        binderProvider: () -> IBinder? = ::resolveServiceBinder,
    ): Pair<Int?, String> {
        val binder = binderProvider()
            ?: return null to "Serviço autoservice ausente no ServiceManager"
        var data: Parcel? = null
        var reply: Parcel? = null
        return try {
            data = Parcel.obtain()
            reply = Parcel.obtain()
            data.writeInterfaceToken(INTERFACE_TOKEN)
            data.writeInt(deviceId)
            data.writeInt(featureId)
            val ok = binder.transact(TXN_READ_INT, data, reply, 0)
            if (!ok) {
                return null to "autoservice Txn 5 retornou false"
            }
            reply.readException()
            if (reply.dataAvail() < 4) {
                return null to "autoservice Txn 5 respondeu sem payload int"
            }
            val raw = reply.readInt()
            if (!isValidBydAutoInt(raw)) {
                return null to "autoservice Txn 5 retornou sentinela/erro=$raw"
            }
            raw to "Transação Binder direta Txn 5 ok (raw=$raw)"
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            null to "autoservice Txn 5 exceção ${cause.javaClass.simpleName}: ${cause.message}"
        } finally {
            try { data?.recycle() } catch (_: Throwable) {}
            try { reply?.recycle() } catch (_: Throwable) {}
        }
    }

    /** Lê `INSTRUMENT_NAVI_TYPE` (device 1007, feature 0x40C03032) via transação Binder direta Txn 5. */
    fun readInstrumentNaviType(
        binderProvider: () -> IBinder? = ::resolveServiceBinder,
    ): InstrumentNaviTypeInfo {
        val (raw, detail) = readIntDirect(
            deviceId = DEVICE_INSTRUMENT,
            featureId = FEATURE_INSTRUMENT_NAVI_TYPE,
            binderProvider = binderProvider,
        )
        return if (raw != null) {
            InstrumentNaviTypeInfo(
                available = true,
                deviceId = DEVICE_INSTRUMENT,
                featureId = FEATURE_INSTRUMENT_NAVI_TYPE,
                rawValue = raw,
                label = InstrumentNaviTypeInfo.labelForValue(raw),
                methodUsed = METHOD_BINDER_TXN5,
                detail = detail,
            )
        } else {
            InstrumentNaviTypeInfo.unavailable(
                detail = detail,
                methodUsed = METHOD_BINDER_TXN5,
            )
        }
    }

    /**
     * Escreve `INSTRUMENT_NAVI_TYPE_SET` (device 1007, feature 0x4C10A018) via transação Binder direta Txn 6.
     * Uso EXCLUSIVO no fluxo de restauração para devolver o `previousNaviType` salvo anteriormente (`1..4`).
     */
    fun writeInstrumentNaviTypeForRestore(
        value: Int,
        binderProvider: () -> IBinder? = ::resolveServiceBinder,
    ): AutoContainerCallResult {
        if (value !in 1..4) {
            return AutoContainerCallResult(
                success = false,
                detail = "Valor inválido para restauração de INSTRUMENT_NAVI_TYPE: $value (esperado 1..4)",
                returnCode = -2,
            )
        }
        val binder = binderProvider()
            ?: return AutoContainerCallResult(
                success = false,
                detail = "Serviço autoservice ausente no ServiceManager para restauração Txn 6",
                returnCode = -1,
            )
        var data: Parcel? = null
        var reply: Parcel? = null
        return try {
            data = Parcel.obtain()
            reply = Parcel.obtain()
            data.writeInterfaceToken(INTERFACE_TOKEN)
            data.writeInt(DEVICE_INSTRUMENT)
            data.writeInt(FEATURE_INSTRUMENT_NAVI_TYPE_SET)
            data.writeInt(value)
            val ok = binder.transact(TXN_WRITE_INT, data, reply, 0)
            if (!ok) {
                return AutoContainerCallResult(
                    success = false,
                    detail = "$METHOD_BINDER_TXN6 retornou false",
                    returnCode = -1,
                )
            }
            reply.readException()
            val rc = if (reply.dataAvail() >= 4) reply.readInt() else 0
            AutoContainerCallResult(
                success = rc >= 0,
                detail = "$METHOD_BINDER_TXN6(1007, 0x4C10A018, $value) -> rc=$rc",
                returnCode = rc,
            )
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            AutoContainerCallResult(
                success = false,
                detail = "$METHOD_BINDER_TXN6 exceção ${cause.javaClass.simpleName}: ${cause.message}",
                returnCode = -1,
            )
        } finally {
            try { data?.recycle() } catch (_: Throwable) {}
            try { reply?.recycle() } catch (_: Throwable) {}
        }
    }

    internal data class ResolvedConstant(
        val value: Int,
        val origin: String,
    )

    /**
     * Revalidação independente de marcha P no daemon (`uid 2000`, fail-closed) via `autoservice` Txn 5.
     * Tenta resolver `BYDAUTO_DEVICE_GEARBOX` e `GEARBOX_AUTO_MODE_TYPE` via reflexão em
     * `BYDAutoConstants` / `BYDAutoFeatureIds` (campo direto e inner class `$Gearbox`) e usa
     * fallback para as constantes numéricas oficiais (`1011` / `0x21200038`) no `app_process`.
     */
    fun readGearIsParkDirect(
        binderProvider: () -> IBinder? = ::resolveServiceBinder,
    ): GearReadResult = readGearIsParkWithReader { deviceId, featureId ->
        readIntDirect(
            deviceId = deviceId,
            featureId = featureId,
            binderProvider = binderProvider,
        )
    }

    internal fun readGearIsParkWithReader(
        intReader: (deviceId: Int, featureId: Int) -> Pair<Int?, String>,
    ): GearReadResult {
        val resolvedDevice = resolveGearboxDeviceIdResolved()
        val resolvedFeature = resolveGearboxAutoModeFeatureIdResolved()
        val deviceId = resolvedDevice.value
        val featureId = resolvedFeature.value
        val source = "$METHOD_BINDER_TXN5($deviceId,0x${featureId.toString(16).uppercase()})"
        val originNote = "${resolvedDevice.origin}; ${resolvedFeature.origin}"
        val (raw, detail) = intReader(deviceId, featureId)
        return evaluateGearReadResult(raw, source, "$detail [$originNote]")
    }

    internal fun evaluateGearReadResult(
        raw: Int?,
        source: String,
        detail: String,
    ): GearReadResult {
        if (raw == null || !isValidBydAutoInt(raw)) {
            return GearReadResult(
                isPark = false,
                rawValue = raw,
                source = source,
                detail = if (raw == null) detail else "Valor inválido/sentinela no daemon (raw=$raw) · $detail",
            )
        }
        return if (raw == GEARBOX_AUTO_MODE_P) {
            GearReadResult(
                isPark = true,
                rawValue = raw,
                source = source,
                detail = "Marcha P confirmada no daemon (raw=1) · $detail",
            )
        } else {
            GearReadResult(
                isPark = false,
                rawValue = raw,
                source = source,
                detail = "Marcha no daemon não é P (raw=$raw — exige 1) · $detail",
            )
        }
    }

    internal fun resolveGearboxDeviceId(): Int = resolveGearboxDeviceIdResolved().value

    internal fun resolveGearboxDeviceIdResolved(): ResolvedConstant {
        val fieldVal = findIntField(
            classNames = listOf(
                "android.hardware.bydauto.BYDAutoConstants",
                "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice",
            ),
            fieldNames = listOf("BYDAUTO_DEVICE_GEARBOX", "DEVICE_GEARBOX"),
        )
        return fieldVal ?: ResolvedConstant(DEVICE_GEARBOX, "deviceFallback=$DEVICE_GEARBOX")
    }

    internal fun resolveGearboxAutoModeFeatureId(): Int = resolveGearboxAutoModeFeatureIdResolved().value

    internal fun resolveGearboxAutoModeFeatureIdResolved(): ResolvedConstant {
        val fieldVal = findIntField(
            classNames = listOf(
                "android.hardware.bydauto.BYDAutoFeatureIds",
                "android.hardware.bydauto.BYDAutoFeatureIds\$Gearbox",
            ),
            fieldNames = listOf("GEARBOX_AUTO_MODE_TYPE", "GEARBOX_AUTO_MODE"),
        )
        return fieldVal ?: ResolvedConstant(
            FEATURE_GEAR_AUTO_MODE,
            "featureFallback=0x${FEATURE_GEAR_AUTO_MODE.toString(16).uppercase()}",
        )
    }

    private fun findIntField(classNames: List<String>, fieldNames: List<String>): ResolvedConstant? {
        for (className in classNames) {
            try {
                val clazz = Class.forName(className)
                for (fieldName in fieldNames) {
                    val field = clazz.fields.firstOrNull { f ->
                        f.type == Int::class.javaPrimitiveType && f.name == fieldName
                    } ?: continue
                    return ResolvedConstant(
                        value = field.getInt(null),
                        origin = "${clazz.simpleName}.${field.name}",
                    )
                }
            } catch (_: Throwable) {
                // Continua para a próxima classe / fallback numérico
            }
        }
        return null
    }

    internal fun isValidBydAutoInt(value: Int): Boolean =
        value in 0..1000 && value != 65535 && value != -10011 && value != -10013
}
