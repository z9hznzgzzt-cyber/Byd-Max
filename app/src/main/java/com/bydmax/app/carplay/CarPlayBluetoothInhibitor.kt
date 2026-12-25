package com.bydmax.app.carplay

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build

/** Status da inibição temporária de perfis Bluetooth (`HFP`/`A2DP`) para CarPlay. */
sealed class BluetoothInhibitStatus(val summary: String) {
    data class UnsupportedApi29(
        val sdkInt: Int,
        val note: String = "API $sdkInt (DiLink 3.0 / Android <= 11): CarProjectionManager indisponível — inibição BT ignorada sem erro.",
    ) : BluetoothInhibitStatus(note)

    data class Available(
        val sdkInt: Int,
        val note: String = "API $sdkInt (31+): suporte reflexivo a CarProjectionManager (HFP=16, A2DP=11) disponível.",
    ) : BluetoothInhibitStatus(note)

    data class Inhibited(
        val profiles: List<Int>,
        val deviceAddress: String,
    ) : BluetoothInhibitStatus("Perfis BT inibidos ($profiles) para $deviceAddress.")

    data class Released(
        val profiles: List<Int>,
        val note: String = "Perfis BT liberados com segurança.",
    ) : BluetoothInhibitStatus(note)

    data class Unavailable(
        val reason: String,
    ) : BluetoothInhibitStatus("Inibição BT indisponível: $reason")
}

/** Abstração da ponte reflexiva `android.car.CarProjectionManager` para testes determinísticos em JVM. */
interface CarProjectionBridge {
    fun requestProfileInhibit(device: Any, profile: Int): Boolean
    fun releaseProfileInhibit(device: Any, profile: Int): Boolean
}

/**
 * Encapsula `CarProjectionManager` (`HFP=16`, `A2DP=11`) via reflexão segura em `android.car.Car`.
 *
 * - Estritamente atrás de `sdkInt >= 31`.
 * - Em API <= 30 (ex.: Song Pro DiLink 3.0 / API 29) retorna [BluetoothInhibitStatus.UnsupportedApi29] sem erro.
 * - `withProfileInhibit` garante `releaseBluetoothProfileInhibit` sempre em `try/finally`.
 */
class CarPlayBluetoothInhibitor(
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val bridgeFactory: () -> CarProjectionBridge? = { null },
) {
    /** Consulta a disponibilidade da inibição de perfis BT na API atual. */
    fun checkAvailability(): BluetoothInhibitStatus {
        val sdk = sdkIntProvider()
        if (sdk < MIN_SUPPORTED_SDK) {
            return BluetoothInhibitStatus.UnsupportedApi29(sdkInt = sdk)
        }
        val bridge = runCatching { bridgeFactory() }.getOrNull()
        return if (bridge != null) {
            BluetoothInhibitStatus.Available(sdkInt = sdk)
        } else {
            BluetoothInhibitStatus.Unavailable("android.car.CarProjectionManager indisponível neste dispositivo.")
        }
    }

    /**
     * Executa [block] mantendo os perfis solicitados (`HFP=16`, `A2DP=11`) inibidos enquanto durar
     * a operação e garantindo `releaseBluetoothProfileInhibit` em `try/finally`.
     *
     * Em API <= 30 retorna [BluetoothInhibitStatus.UnsupportedApi29] sem lançar exceção e executa [block].
     */
    fun withProfileInhibit(
        device: Any?,
        profiles: List<Int> = DEFAULT_PROFILES,
        block: () -> Unit,
    ): BluetoothInhibitStatus {
        val sdk = sdkIntProvider()
        if (sdk < MIN_SUPPORTED_SDK) {
            block()
            return BluetoothInhibitStatus.UnsupportedApi29(sdkInt = sdk)
        }
        if (device == null) {
            return BluetoothInhibitStatus.Unavailable("Nenhum dispositivo Bluetooth informado.")
        }
        val bridge = runCatching { bridgeFactory() }.getOrNull()
            ?: return BluetoothInhibitStatus.Unavailable("CarProjectionManager não encontrado via reflexão.")

        val acquired = mutableListOf<Int>()
        try {
            for (profile in profiles) {
                val ok = runCatching { bridge.requestProfileInhibit(device, profile) }.getOrDefault(false)
                if (ok) acquired.add(profile)
            }
            block()
        } finally {
            for (profile in acquired.asReversed()) {
                try {
                    bridge.releaseProfileInhibit(device, profile)
                } catch (_: Throwable) {
                    // Melhor esforço na liberação do perfil Bluetooth.
                }
            }
        }
        return if (acquired.isNotEmpty()) {
            BluetoothInhibitStatus.Released(
                profiles = acquired,
                note = "Perfis BT ($acquired) inibidos e liberados em finally.",
            )
        } else {
            BluetoothInhibitStatus.Unavailable("Nenhum perfil BT pôde ser inibido.")
        }
    }

    companion object {
        const val MIN_SUPPORTED_SDK = 31
        const val PROFILE_HEADSET_HFP = 16
        const val PROFILE_A2DP_SINK = 11
        val DEFAULT_PROFILES: List<Int> = listOf(PROFILE_HEADSET_HFP, PROFILE_A2DP_SINK)

        private const val CAR_CLASS = "android.car.Car"
        private const val PROJECTION_SERVICE = "projection"

        fun createAndroid(context: Context): CarPlayBluetoothInhibitor {
            val app = context.applicationContext
            return CarPlayBluetoothInhibitor(
                sdkIntProvider = { Build.VERSION.SDK_INT },
                bridgeFactory = { createReflectiveBridge(app) },
            )
        }

        private fun createReflectiveBridge(context: Context): CarProjectionBridge? {
            if (Build.VERSION.SDK_INT < MIN_SUPPORTED_SDK) return null
            return try {
                val carClass = Class.forName(CAR_CLASS)
                val createCar = carClass.getMethod("createCar", Context::class.java)
                val carInstance = createCar.invoke(null, context) ?: return null
                val getCarManager = carClass.getMethod("getCarManager", String::class.java)
                val manager = getCarManager.invoke(carInstance, PROJECTION_SERVICE) ?: return null
                val reqMethod = manager.javaClass.getMethod(
                    "requestBluetoothProfileInhibit",
                    BluetoothDevice::class.java,
                    Int::class.javaPrimitiveType,
                )
                val relMethod = manager.javaClass.getMethod(
                    "releaseBluetoothProfileInhibit",
                    BluetoothDevice::class.java,
                    Int::class.javaPrimitiveType,
                )
                object : CarProjectionBridge {
                    override fun requestProfileInhibit(device: Any, profile: Int): Boolean {
                        return (reqMethod.invoke(manager, device, profile) as? Boolean) ?: false
                    }

                    override fun releaseProfileInhibit(device: Any, profile: Int): Boolean {
                        return (relMethod.invoke(manager, device, profile) as? Boolean) ?: false
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
