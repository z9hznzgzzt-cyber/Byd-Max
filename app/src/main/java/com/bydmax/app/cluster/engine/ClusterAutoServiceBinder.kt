package com.bydmax.app.cluster.engine

import android.os.IBinder
import android.os.Parcel
import com.bydmax.app.cluster.AutoContainerCallResult

/** Estado estruturado de `INSTRUMENT_NAVI_TYPE` (`device 1007`). */
data class InstrumentNaviTypeInfo(
    val available: Boolean,
    val deviceId: Int = ClusterAutoServiceBinder.DEVICE_INSTRUMENT,
    val featureId: Int = ClusterAutoServiceBinder.FEATURE_INSTRUMENT_NAVI_TYPE,
    val rawValue: Int? = null,
    val label: String = "Indisponível",
    val methodUsed: String = ClusterAutoServiceBinder.METHOD_BINDER_TXN5,
    val detail: String = "",
) {
    companion object {
        fun labelForValue(value: Int?): String = when (value) {
            1 -> "Off (1)"
            2 -> "Turn on by navi (2)"
            3 -> "Small (3)"
            4 -> "Full (4)"
            null -> "Indisponível"
            else -> "Desconhecido ($value)"
        }

        fun unavailable(detail: String, methodUsed: String = ClusterAutoServiceBinder.METHOD_BINDER_TXN5) =
            InstrumentNaviTypeInfo(available = false, detail = detail, methodUsed = methodUsed)
    }
}

/**
 * Helper de transação Binder direta para `autoservice` (`android.gui.BYDAutoServer`) sob UID 2000.
 *
 * Usado em produção exclusivamente para salvar (`Txn 5`) e restaurar (`Txn 6`)
 * `INSTRUMENT_NAVI_TYPE` (`device 1007`, read `0x40C03032`, write `0x4C10A018`).
 */
object ClusterAutoServiceBinder {
    const val SERVICE_NAME = "autoservice"
    const val INTERFACE_TOKEN = "android.gui.BYDAutoServer"

    const val DEVICE_INSTRUMENT = 1007
    const val FEATURE_INSTRUMENT_NAVI_TYPE = 0x40C03032
    const val FEATURE_INSTRUMENT_NAVI_TYPE_SET = 0x4C10A018

    const val DEVICE_GEARBOX = 1011
    const val FEATURE_GEAR_AUTO_MODE = 0x21200038
    const val GEARBOX_AUTO_MODE_P = 1

    const val TXN_READ_INT = 5
    const val TXN_WRITE_INT = 6

    const val METHOD_BINDER_TXN5 = "autoservice:binder_txn5"
    const val METHOD_BINDER_TXN6 = "autoservice:binder_txn6"

    data class GearReadResult(
        val isPark: Boolean,
        val rawValue: Int?,
        val source: String,
        val detail: String,
    )

    private fun resolveServiceBinder(): IBinder? = try {
        val sm = Class.forName("android.os.ServiceManager")
        val getService = sm.getMethod("getService", String::class.java)
        getService.invoke(null, SERVICE_NAME) as? IBinder
    } catch (_: Throwable) {
        null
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
            if (!ok) return null to "autoservice Txn 5 retornou false"
            reply.readException()
            if (reply.dataAvail() < 4) return null to "autoservice Txn 5 respondeu sem payload int"
            val raw = reply.readInt()
            if (!isValidBydAutoInt(raw)) return null to "autoservice Txn 5 retornou sentinela/erro=$raw"
            raw to "Txn 5 ok (raw=$raw)"
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            null to "autoservice Txn 5 exceção ${cause.javaClass.simpleName}: ${cause.message}"
        } finally {
            try { data?.recycle() } catch (_: Throwable) {}
            try { reply?.recycle() } catch (_: Throwable) {}
        }
    }

    /** Lê `INSTRUMENT_NAVI_TYPE` (device 1007, feature 0x40C03032) via Txn 5. */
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
                rawValue = raw,
                label = InstrumentNaviTypeInfo.labelForValue(raw),
                methodUsed = METHOD_BINDER_TXN5,
                detail = detail,
            )
        } else {
            InstrumentNaviTypeInfo.unavailable(detail = detail, methodUsed = METHOD_BINDER_TXN5)
        }
    }

    /** Restaura `INSTRUMENT_NAVI_TYPE_SET` (device 1007, feature 0x4C10A018) via Txn 6 (somente `1..4`). */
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

    /** Revalidação independente de marcha P no daemon (`uid 2000`, fail-closed) via `autoservice` Txn 5. */
    fun readGearIsParkDirect(
        binderProvider: () -> IBinder? = ::resolveServiceBinder,
    ): GearReadResult {
        val deviceId = findIntField(
            classNames = listOf(
                "android.hardware.bydauto.BYDAutoConstants",
                "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice",
            ),
            fieldNames = listOf("BYDAUTO_DEVICE_GEARBOX", "DEVICE_GEARBOX"),
        ) ?: DEVICE_GEARBOX
        val featureId = findIntField(
            classNames = listOf(
                "android.hardware.bydauto.BYDAutoFeatureIds",
                "android.hardware.bydauto.BYDAutoFeatureIds\$Gearbox",
            ),
            fieldNames = listOf("GEARBOX_AUTO_MODE_TYPE", "GEARBOX_AUTO_MODE"),
        ) ?: FEATURE_GEAR_AUTO_MODE
        val source = "$METHOD_BINDER_TXN5($deviceId,0x${featureId.toString(16).uppercase()})"
        val (raw, detail) = readIntDirect(deviceId, featureId, binderProvider)
        if (raw == null || !isValidBydAutoInt(raw)) {
            return GearReadResult(
                isPark = false,
                rawValue = raw,
                source = source,
                detail = if (raw == null) detail else "Valor inválido/sentinela no daemon (raw=$raw) · $detail",
            )
        }
        return if (raw == GEARBOX_AUTO_MODE_P) {
            GearReadResult(isPark = true, rawValue = raw, source = source, detail = "Marcha P confirmada (raw=1)")
        } else {
            GearReadResult(isPark = false, rawValue = raw, source = source, detail = "Marcha não é P (raw=$raw — exige 1)")
        }
    }

    private fun findIntField(classNames: List<String>, fieldNames: List<String>): Int? {
        for (className in classNames) {
            try {
                val clazz = Class.forName(className)
                for (fieldName in fieldNames) {
                    val field = clazz.fields.firstOrNull { f ->
                        f.type == Int::class.javaPrimitiveType && f.name == fieldName
                    } ?: continue
                    return field.getInt(null)
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    internal fun isValidBydAutoInt(value: Int): Boolean =
        value in 0..1000 && value != 65535 && value != -10011 && value != -10013
}
