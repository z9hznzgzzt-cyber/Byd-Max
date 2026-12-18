package com.bydmax.app.cluster

import android.os.IBinder
import android.os.Parcel
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/** Contrato de transporte para `AutoContainer.sendInfo(type, infoInt, infoStr)`. */
interface AutoContainerTransport {
    fun isServiceAvailable(): Boolean
    fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult
}

/** Contrato de inspeção do display secundário (cluster virtual). */
fun interface SecondaryDisplayInspector {
    fun inspect(): SecondaryDisplayInfo
}

/**
 * Libera hidden APIs no processo do daemon (`app_process64`) via `VMRuntime.setHiddenApiExemptions`.
 * Falhas são ignoradas de forma segura fora do runtime Android (ex.: testes JVM).
 */
object HiddenApiExemption {
    private val EXEMPTIONS = arrayOf("Landroid/", "Lcom/android/", "Ljava/lang/")

    fun exempt(): Boolean {
        return try {
            val vmRuntimeClass = Class.forName("dalvik.system.VMRuntime")
            val getRuntime = vmRuntimeClass.getDeclaredMethod("getRuntime")
            val runtime = getRuntime.invoke(null)
            val setExemptions = vmRuntimeClass.getDeclaredMethod(
                "setHiddenApiExemptions",
                Array<String>::class.java,
            )
            setExemptions.invoke(runtime, EXEMPTIONS)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Transporte real do serviço `AutoContainer` dentro do daemon `app_process64`:
 * 1. Tenta chamada direta via Binder (`ServiceManager.getService("AutoContainer")`, transação #2).
 * 2. Se a reflexão ou Binder falhar, faz fallback automático para
 *    `service call AutoContainer 2 i32 1000 i32 <cmd> s16 ""`.
 */
class AndroidAutoContainerTransport(
    private val shellRunner: (List<String>) -> ShellOutput = ::defaultShellRunner,
) : AutoContainerTransport {

    init {
        HiddenApiExemption.exempt()
    }

    override fun isServiceAvailable(): Boolean {
        if (resolveBinder() != null) return true
        val check = shellRunner(listOf("service", "check", SERVICE_NAME))
        return check.exitCode == 0 && !check.stdout.contains("not found", ignoreCase = true)
    }

    override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
        val binder = resolveBinder()
        if (binder != null) {
            val binderResult = transactBinder(binder, type, infoInt, infoStr)
            if (binderResult.success) return binderResult
        }
        return sendViaShellFallback(type, infoInt, infoStr)
    }

    private fun resolveBinder(): IBinder? {
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val getService = sm.getMethod("getService", String::class.java)
            getService.invoke(null, SERVICE_NAME) as? IBinder
        } catch (_: Throwable) {
            null
        }
    }

    private fun transactBinder(
        binder: IBinder,
        type: Int,
        infoInt: Int,
        infoStr: String,
    ): AutoContainerCallResult {
        var data: Parcel? = null
        var reply: Parcel? = null
        return try {
            data = Parcel.obtain()
            reply = Parcel.obtain()
            val descriptor = try {
                binder.interfaceDescriptor
            } catch (_: Throwable) {
                null
            }
            if (!descriptor.isNullOrBlank()) {
                data.writeInterfaceToken(descriptor)
            }
            data.writeInt(type)
            data.writeInt(infoInt)
            data.writeString(infoStr)
            val ok = binder.transact(TRANSACTION_SEND_INFO, data, reply, 0)
            if (ok) {
                reply.readException()
                AutoContainerCallResult(success = true, viaShellFallback = false)
            } else {
                AutoContainerCallResult(success = false, detail = "Binder transact retornou false")
            }
        } catch (t: Throwable) {
            AutoContainerCallResult(
                success = false,
                detail = "Falha Binder (${t.javaClass.simpleName}): ${t.message}",
            )
        } finally {
            try {
                data?.recycle()
            } catch (_: Throwable) {
            }
            try {
                reply?.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    private fun sendViaShellFallback(
        type: Int,
        infoInt: Int,
        infoStr: String,
    ): AutoContainerCallResult {
        val command = listOf(
            "service",
            "call",
            SERVICE_NAME,
            TRANSACTION_SEND_INFO.toString(),
            "i32",
            type.toString(),
            "i32",
            infoInt.toString(),
            "s16",
            infoStr,
        )
        val output = shellRunner(command)
        val combined = (output.stdout + "\n" + output.stderr).trim()
        val unavailable = combined.contains("not found", ignoreCase = true) ||
            combined.contains("does not exist", ignoreCase = true)
        return if (output.exitCode == 0 && !unavailable) {
            AutoContainerCallResult(
                success = true,
                viaShellFallback = true,
                detail = combined.take(120).ifEmpty { "ok" },
            )
        } else {
            AutoContainerCallResult(
                success = false,
                viaShellFallback = true,
                detail = combined.take(160).ifEmpty { "service call falhou (exit=${output.exitCode})" },
            )
        }
    }

    data class ShellOutput(val exitCode: Int, val stdout: String, val stderr: String)

    companion object {
        const val SERVICE_NAME = "AutoContainer"
        const val TRANSACTION_SEND_INFO = 2

        fun defaultShellRunner(command: List<String>): ShellOutput {
            return try {
                val proc = ProcessBuilder(command).start()
                val finished = proc.waitFor(3, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return ShellOutput(-1, "", "Timeout ao executar ${command.firstOrNull()}")
                }
                val stdout = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
                val stderr = BufferedReader(InputStreamReader(proc.errorStream)).use { it.readText() }
                ShellOutput(proc.exitValue(), stdout, stderr)
            } catch (t: Throwable) {
                ShellOutput(-1, "", t.message ?: t.javaClass.simpleName)
            }
        }
    }
}

/**
 * Inspeciona displays secundários (`displayId != 0`, ex.: `fission_bg_xdjaVirtualSurface`)
 * sem depender de `Context`, degradando de forma graciosa quando não há display secundário.
 */
class AndroidSecondaryDisplayInspector(
    private val dumpsysRunner: () -> String? = ::defaultDumpsysDisplay,
) : SecondaryDisplayInspector {

    override fun inspect(): SecondaryDisplayInfo {
        val viaReflection = inspectViaDisplayManagerGlobal()
        if (viaReflection != null) return viaReflection
        val dump = dumpsysRunner()
        if (!dump.isNullOrBlank()) {
            val parsed = parseDumpsysDisplay(dump)
            if (parsed != null) return parsed
        }
        return SecondaryDisplayInfo.unavailable("Display secundário ausente neste dispositivo")
    }

    private fun inspectViaDisplayManagerGlobal(): SecondaryDisplayInfo? {
        return try {
            val dmgClass = Class.forName("android.hardware.display.DisplayManagerGlobal")
            val getInstance = dmgClass.getMethod("getInstance")
            val dmg = getInstance.invoke(null) ?: return null
            val getDisplayIds = dmgClass.getMethod("getDisplayIds")
            val ids = getDisplayIds.invoke(dmg) as? IntArray ?: return null
            val getDisplayInfo = dmgClass.getMethod("getDisplayInfo", Int::class.javaPrimitiveType)
            var fallback: SecondaryDisplayInfo? = null
            for (id in ids) {
                if (id == 0) continue
                val infoObj = getDisplayInfo.invoke(dmg, id) ?: continue
                val infoClass = infoObj.javaClass
                val name = runCatching { infoClass.getField("name").get(infoObj) as? String }.getOrNull()
                val width = runCatching { infoClass.getField("logicalWidth").getInt(infoObj) }.getOrNull()
                val height = runCatching { infoClass.getField("logicalHeight").getInt(infoObj) }.getOrNull()
                val dpi = runCatching { infoClass.getField("logicalDensityDpi").getInt(infoObj) }.getOrNull()
                val candidate = SecondaryDisplayInfo(
                    available = true,
                    displayId = id,
                    name = name,
                    width = width,
                    height = height,
                    dpi = dpi,
                )
                if (name != null && (name.contains("fission", ignoreCase = true) ||
                        name.contains("VirtualSurface", ignoreCase = true))) {
                    return candidate
                }
                if (fallback == null) fallback = candidate
            }
            fallback
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private val DISPLAY_HEADER_REGEX = Regex("""DisplayInfo\{"([^"]+)",\s*displayId\s+(\d+)""")
        private val REAL_SIZE_REGEX = Regex("""real\s+(\d+)\s*x\s*(\d+)""")
        private val DENSITY_REGEX = Regex("""density\s+(\d+)""")

        fun parseDumpsysDisplay(dump: String): SecondaryDisplayInfo? {
            var fallback: SecondaryDisplayInfo? = null
            for (line in dump.lineSequence()) {
                val header = DISPLAY_HEADER_REGEX.find(line) ?: continue
                val name = header.groupValues[1]
                val id = header.groupValues[2].toIntOrNull() ?: continue
                if (id == 0) continue
                val sizeMatch = REAL_SIZE_REGEX.find(line)
                val dpiMatch = DENSITY_REGEX.find(line)
                val candidate = SecondaryDisplayInfo(
                    available = true,
                    displayId = id,
                    name = name,
                    width = sizeMatch?.groupValues?.get(1)?.toIntOrNull(),
                    height = sizeMatch?.groupValues?.get(2)?.toIntOrNull(),
                    dpi = dpiMatch?.groupValues?.get(1)?.toIntOrNull(),
                )
                if (name.contains("fission", ignoreCase = true) ||
                    name.contains("VirtualSurface", ignoreCase = true)) {
                    return candidate
                }
                if (fallback == null) fallback = candidate
            }
            return fallback
        }

        private fun defaultDumpsysDisplay(): String? {
            val out = AndroidAutoContainerTransport.defaultShellRunner(listOf("dumpsys", "display"))
            return if (out.exitCode == 0) out.stdout else null
        }
    }
}
