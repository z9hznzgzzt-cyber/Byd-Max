package com.bydmax.app.cluster

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

/** Contrato de transporte para `AutoContainer` (checagem, dump de assinaturas, callback Binder e `sendInfo`). */
interface AutoContainerTransport {
    fun isServiceAvailable(): Boolean
    fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult
    fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult =
        AutoContainerCallResult(success = true, detail = "sendInfo2 noop", returnCode = 0)
    fun dumpInterfaceSignatures(): List<String> = emptyList()
    fun registerCallback(): AutoContainerCallResult = AutoContainerCallResult(success = true, detail = "callback noop", returnCode = 0)
    fun queryProjectionDisplayInfo(): AutoContainerCallResult = AutoContainerCallResult(success = true, detail = "projectionInfo noop", returnCode = 0)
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
 * 1. Verifica disponibilidade via `ServiceManager.getService("AutoContainer")` antes de qualquer envio.
 * 2. Faz dump por reflexão dos métodos/assinaturas de `android.os.IAutoContainer`.
 * 3. Registra callback Binder (`checkCallbackPermission`) via proxy/stub detectado por reflexão.
 * 4. Executa `sendInfo(type, infoInt, infoStr)` lendo retorno bruto Binder (`0`, `-4`, etc.).
 */
class AndroidAutoContainerTransport(
    private val shellRunner: (List<String>) -> ShellOutput = ::defaultShellRunner,
    private val logSink: (String) -> Unit = { line -> ClusterDiagnosticLog.shared.append(line) },
) : AutoContainerTransport {

    @Volatile
    private var registeredCallbackStub: Any? = null

    @Volatile
    private var cachedProxy: Any? = null

    // [CLUSTER-LAB-0.7.4] Gancho somente-leitura para capturar pacotes recebidos no IContainerCallback
    @Volatile
    var onCallbackPacket: ((channel: Int, methodName: String, intArg: Int?, strArg: String?, payload: ByteArray?) -> Unit)? = null

    // [CLUSTER-LAB-0.7.4] Nome do serviço Binder resolvido ("AutoContainer" ou fallback "auto_container")
    @Volatile
    var resolvedServiceName: String? = null
        private set

    init {
        HiddenApiExemption.exempt()
    }

    override fun isServiceAvailable(): Boolean {
        if (resolveBinder() != null) return true
        // [CLUSTER-LAB-0.7.4] Fallback para serviço "auto_container" se "AutoContainer" não responder
        for (name in listOf(SERVICE_NAME, SERVICE_NAME_FALLBACK)) {
            val check = shellRunner(listOf("service", "check", name))
            if (check.exitCode == 0 && !check.stdout.contains("not found", ignoreCase = true)) {
                if (resolvedServiceName != name) {
                    resolvedServiceName = name
                    logSink("[IAutoContainer] service check respondeu via '$name'")
                }
                return true
            }
        }
        return false
    }

    override fun dumpInterfaceSignatures(): List<String> {
        val binder = resolveBinder()
        val descriptor = runCatching { binder?.interfaceDescriptor }.getOrNull()
        val interfaceClass = resolveInterfaceClass(descriptor)
        if (interfaceClass == null) {
            val msg = "IAutoContainer indisponível por reflexão (descriptor=${descriptor ?: "null"})"
            logSink("[IAutoContainer] $msg")
            return listOf(msg)
        }
        val methods = interfaceClass.declaredMethods
            .sortedBy { it.name }
            .map { m ->
                val params = m.parameterTypes.joinToString(", ") { it.simpleName }
                "${m.name}($params): ${m.returnType.simpleName}"
            }
        logSink("[IAutoContainer] descriptor=${descriptor ?: interfaceClass.name} methods=${methods.size}")
        methods.forEach { sig -> logSink("[IAutoContainer]   $sig") }
        return methods
    }

    override fun registerCallback(): AutoContainerCallResult {
        val binder = resolveBinder()
        if (binder == null) {
            val detail = "Serviço AutoContainer indisponível no ServiceManager"
            logSink("[IAutoContainer] registerCallback FALHA: $detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -1)
        }
        if (registeredCallbackStub != null) {
            return AutoContainerCallResult(success = true, detail = "Callback já registrado nesta sessão", returnCode = 0)
        }

        val descriptor = runCatching { binder.interfaceDescriptor }.getOrNull()
        val interfaceClass = resolveInterfaceClass(descriptor)
        val proxy = resolveAsInterface(binder, interfaceClass)
        if (interfaceClass == null || proxy == null) {
            val detail = "IAutoContainer.Stub.asInterface indisponível (descriptor=${descriptor ?: "null"})"
            logSink("[IAutoContainer] registerCallback FALHA: $detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -2)
        }

        val regMethod = interfaceClass.methods.firstOrNull { m ->
            val lower = m.name.lowercase()
            (lower.contains("register") || lower.contains("callback") || lower.contains("listener")) &&
                !lower.contains("unregister") &&
                m.parameterTypes.size in 1..2
        }
        if (regMethod == null) {
            val detail = "Nenhum método registerCallback encontrado em ${interfaceClass.name}"
            logSink("[IAutoContainer] registerCallback FALHA: $detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -3)
        }

        return try {
            val args = regMethod.parameterTypes.map { paramType ->
                createCallbackArgument(paramType)
            }.toTypedArray()
            val ret = regMethod.invoke(proxy, *args)
            val rc = (ret as? Number)?.toInt() ?: 0
            val ok = rc >= 0
            if (ok) {
                registeredCallbackStub = args.firstOrNull()
                cachedProxy = proxy
            }
            val detail = "${regMethod.name}(${regMethod.parameterTypes.joinToString(",") { it.simpleName }}) -> rc=$rc"
            logSink("[IAutoContainer] $detail")
            AutoContainerCallResult(success = ok, viaShellFallback = false, detail = detail, returnCode = rc)
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            val detail = "${regMethod.name} exceção ${cause.javaClass.simpleName}: ${cause.message}"
            logSink("[IAutoContainer] $detail")
            AutoContainerCallResult(success = false, viaShellFallback = false, detail = detail, returnCode = -1)
        }
    }

    override fun queryProjectionDisplayInfo(): AutoContainerCallResult {
        val binder = resolveBinder()
        if (binder == null) {
            val detail = "AutoContainer indisponível para getProjectionDisplayInfo"
            logSink("[IAutoContainer] $detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -1)
        }
        val descriptor = runCatching { binder.interfaceDescriptor }.getOrNull()
        val interfaceClass = resolveInterfaceClass(descriptor)
        val proxy = cachedProxy ?: resolveAsInterface(binder, interfaceClass)
        if (interfaceClass == null || proxy == null) {
            val detail = "IAutoContainer proxy indisponível para getProjectionDisplayInfo"
            logSink("[IAutoContainer] $detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -2)
        }
        val method = interfaceClass.methods.firstOrNull {
            it.name == "getProjectionDisplayInfo" && it.parameterTypes.size == 1
        }
        if (method == null) {
            val detail = "Método getProjectionDisplayInfo(1) não encontrado em ${interfaceClass.name}"
            logSink("[IAutoContainer] $detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -3)
        }
        return try {
            val parcelType = method.parameterTypes[0]
            val ctor = parcelType.getDeclaredConstructor().apply { isAccessible = true }
            val parcelObj = ctor.newInstance()
            val ret = method.invoke(proxy, parcelObj)
            val rc = (ret as? Number)?.toInt() ?: 0
            val fieldsSummary = reflectNonNullFields(parcelObj)
            val detail = "getProjectionDisplayInfo(${parcelType.simpleName}) rc=$rc fields={$fieldsSummary}"
            logSink("[IAutoContainer] $detail")
            AutoContainerCallResult(success = rc >= 0, detail = detail, returnCode = rc)
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            val detail = "getProjectionDisplayInfo exceção ${cause.javaClass.simpleName}: ${cause.message}"
            logSink("[IAutoContainer] $detail")
            AutoContainerCallResult(success = false, detail = detail, returnCode = -1)
        }
    }

    private fun reflectNonNullFields(target: Any): String {
        val items = mutableListOf<String>()
        var cls: Class<*>? = target.javaClass
        while (cls != null && cls != Any::class.java) {
            for (field in cls.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                try {
                    field.isAccessible = true
                    val value = field.get(target) ?: continue
                    items.add("${field.name}=$value")
                } catch (_: Throwable) {
                }
            }
            cls = cls.superclass
        }
        return if (items.isEmpty()) "nenhum" else items.joinToString(", ")
    }

    override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
        val decoded = IntercomFlatBufferCodec.decode(payload)
        val hex = IntercomFlatBufferCodec.toHex(payload)
        val binder = resolveBinder()
        if (binder == null) {
            val detail = "AutoContainer indisponível para sendInfo2(ch=$type)"
            logSink("[IAutoContainer] sendInfo2(ch=$type, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex) rc=-1 ok=false detail=$detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -1)
        }
        // ClusterApiManager exige registerCallback(IContainerCallback) antes de sendInfo2(8, byte[])
        if (registeredCallbackStub == null) {
            registerCallback()
        }
        val descriptor = runCatching { binder.interfaceDescriptor }.getOrNull()
        val interfaceClass = resolveInterfaceClass(descriptor)
        val proxy = cachedProxy ?: resolveAsInterface(binder, interfaceClass)
        if (interfaceClass == null || proxy == null) {
            val detail = "IAutoContainer proxy indisponível para sendInfo2"
            logSink("[IAutoContainer] sendInfo2(ch=$type, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex) rc=-2 ok=false detail=$detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -2)
        }
        val method = interfaceClass.methods.firstOrNull {
            it.name == "sendInfo2" &&
                it.parameterTypes.size == 2 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                it.parameterTypes[1] == ByteArray::class.java
        }
        if (method == null) {
            val detail = "Método sendInfo2(int, byte[]) não encontrado em ${interfaceClass.name}"
            logSink("[IAutoContainer] sendInfo2(ch=$type, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex) rc=-3 ok=false detail=$detail")
            return AutoContainerCallResult(success = false, detail = detail, returnCode = -3)
        }
        return try {
            val ret = method.invoke(proxy, type, payload)
            val rc = (ret as? Number)?.toInt() ?: 0
            val ok = rc == 0
            val detail = "sendInfo2(ch=$type, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex) rc=$rc"
            logSink("[IAutoContainer] $detail ok=$ok")
            AutoContainerCallResult(success = ok, viaShellFallback = false, detail = detail, returnCode = rc)
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            val detail = "sendInfo2 exceção ${cause.javaClass.simpleName}: ${cause.message}"
            logSink("[IAutoContainer] sendInfo2(ch=$type, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex) rc=-1 ok=false detail=$detail")
            AutoContainerCallResult(success = false, viaShellFallback = false, detail = detail, returnCode = -1)
        }
    }

    override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
        if (type == AutoContainerController.SEND_INFO_TYPE) {
            val rejection = AutoContainerController.validateCommand(infoInt)
            if (rejection != null) {
                logSink("[IAutoContainer] sendInfo(type=$type, cmd=$infoInt) BLOQUEADO: $rejection")
                return AutoContainerCallResult(success = false, detail = rejection, returnCode = -1)
            }
        }
        val safeData = infoStr
        val binder = resolveBinder()
        if (binder != null) {
            val binderResult = transactBinder(binder, type, infoInt, safeData)
            logSink(
                "[IAutoContainer] sendInfo(type=$type, cmd=$infoInt, data=\"$safeData\") via=Binder ok=${binderResult.success} rc=${binderResult.returnCode}",
            )
            if (binderResult.success) return binderResult
            // Se o Binder respondeu com código explícito (ex: -4 sem callback), preserva o rc em vez de mascarar.
            if (binderResult.returnCode != null && binderResult.returnCode < 0) {
                return binderResult
            }
        }
        val fallback = sendViaShellFallback(type, infoInt, safeData)
        logSink(
            "[IAutoContainer] sendInfo(type=$type, cmd=$infoInt, data=\"$safeData\") via=shell ok=${fallback.success} rc=${fallback.returnCode}",
        )
        return fallback
    }

    // [CLUSTER-LAB-0.7.4] Resolve "AutoContainer" e faz fallback automático para "auto_container" se nulo
    private fun resolveBinder(): IBinder? {
        val candidates = listOf(SERVICE_NAME, SERVICE_NAME_FALLBACK)
        for (name in candidates) {
            val binder = try {
                val sm = Class.forName("android.os.ServiceManager")
                val getService = sm.getMethod("getService", String::class.java)
                getService.invoke(null, name) as? IBinder
            } catch (_: Throwable) {
                null
            }
            if (binder != null) {
                if (resolvedServiceName != name) {
                    resolvedServiceName = name
                    logSink("[IAutoContainer] Serviço Binder resolvido via '$name'")
                }
                return binder
            }
        }
        return null
    }

    private fun resolveInterfaceClass(descriptor: String?): Class<*>? {
        val candidates = buildList {
            if (!descriptor.isNullOrBlank()) add(descriptor)
            add("android.os.IAutoContainer")
        }
        for (name in candidates) {
            try {
                return Class.forName(name)
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun resolveAsInterface(binder: IBinder, interfaceClass: Class<*>?): Any? {
        if (interfaceClass == null) return null
        return try {
            val stubClass = Class.forName("${interfaceClass.name}\$Stub")
            val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
            asInterface.invoke(null, binder)
        } catch (_: Throwable) {
            null
        }
    }

    private fun createCallbackArgument(paramType: Class<*>): Any? {
        if (paramType == IBinder::class.java) {
            return Binder()
        }
        if (paramType == String::class.java) {
            return ClusterDaemonLauncher.PACKAGE_NAME
        }
        if (paramType == Int::class.javaPrimitiveType || paramType == Int::class.java) {
            return 0
        }
        if (paramType.isInterface) {
            // [CLUSTER-LAB-0.7.4] Mapeia códigos de transação de IContainerCallback$Stub para decodificar callbacks reais do Canal 8
            val txnMethods = resolveCallbackTransactionMethods(paramType)
            val localBinder = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    return try {
                        if (code == INTERFACE_TRANSACTION) {
                            reply?.writeString(paramType.name)
                            true
                        } else {
                            dispatchIncomingCallbackParcel(paramType, code, data, txnMethods)
                            reply?.writeNoException()
                            true
                        }
                    } catch (_: Throwable) {
                        super.onTransact(code, data, reply, flags)
                    }
                }
            }
            return Proxy.newProxyInstance(
                paramType.classLoader,
                arrayOf(paramType),
            ) { proxy, method, args ->
                when (method.name) {
                    "asBinder" -> localBinder
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> args != null && args.isNotEmpty() && proxy === args[0]
                    "toString" -> "BydMaxAutoContainerCallback"
                    else -> {
                        dispatchIncomingCallbackInvoke(method.name, args)
                        defaultReturnValue(method.returnType)
                    }
                }
            }
        }
        return null
    }

    // [CLUSTER-LAB-0.7.4] Introspecção passiva de IContainerCallback$Stub (TRANSACTION_*) para captura real de ClusterToPadRes
    private fun resolveCallbackTransactionMethods(iface: Class<*>): Map<Int, java.lang.reflect.Method> {
        val map = HashMap<Int, java.lang.reflect.Method>()
        try {
            val stubClass = Class.forName("${iface.name}\$Stub")
            val byName = iface.declaredMethods.associateBy { it.name }
            for (field in stubClass.declaredFields) {
                if (!field.name.startsWith("TRANSACTION_")) continue
                if (field.type != Int::class.javaPrimitiveType) continue
                field.isAccessible = true
                val txnCode = runCatching { field.getInt(null) }.getOrNull() ?: continue
                val methodName = field.name.removePrefix("TRANSACTION_")
                val method = byName[methodName] ?: iface.declaredMethods.firstOrNull {
                    it.name.equals(methodName, ignoreCase = true)
                }
                if (method != null) map[txnCode] = method
            }
        } catch (_: Throwable) {
        }
        return map
    }

    // [CLUSTER-LAB-0.7.4] Decodifica Parcel recebido em IContainerCallback.onTransact sem jamais quebrar o Binder
    private fun dispatchIncomingCallbackParcel(
        iface: Class<*>,
        code: Int,
        data: Parcel,
        txnMethods: Map<Int, java.lang.reflect.Method>,
    ) {
        val sink = onCallbackPacket ?: return
        try {
            data.enforceInterface(iface.name)
            val method = txnMethods[code]
            if (method != null) {
                val types = method.parameterTypes
                when {
                    types.size == 2 && types[0] == Int::class.javaPrimitiveType && types[1] == ByteArray::class.java -> {
                        val ch = data.readInt()
                        val bytes = data.createByteArray()
                        sink(ch, method.name, null, null, bytes)
                    }
                    types.size == 3 && types[0] == Int::class.javaPrimitiveType &&
                        types[1] == Int::class.javaPrimitiveType && types[2] == String::class.java -> {
                        val ch = data.readInt()
                        val intArg = data.readInt()
                        val strArg = data.readString()
                        sink(ch, method.name, intArg, strArg, null)
                    }
                    types.size == 2 && types[0] == Int::class.javaPrimitiveType && types[1] == String::class.java -> {
                        val ch = data.readInt()
                        val strArg = data.readString()
                        sink(ch, method.name, null, strArg, null)
                    }
                    types.size == 1 && types[0] == ByteArray::class.java -> {
                        val bytes = data.createByteArray()
                        sink(IntercomFlatBufferCodec.CHANNEL_INTERCOM, method.name, null, null, bytes)
                    }
                    else -> {
                        val firstInt = if (data.dataAvail() >= 4) data.readInt() else -1
                        sink(firstInt, method.name, null, "params=${types.size}", null)
                    }
                }
            } else {
                // Fallback heurístico quando Stub não expõe TRANSACTION_*
                val ch = if (data.dataAvail() >= 4) data.readInt() else -1
                var payload: ByteArray? = null
                if (data.dataAvail() >= 4) {
                    val mark = data.dataPosition()
                    val maybeLen = data.readInt()
                    if (maybeLen in 1..65536 && maybeLen <= data.dataAvail()) {
                        data.setDataPosition(mark)
                        payload = data.createByteArray()
                    }
                }
                sink(ch, "txn_$code", null, null, payload)
            }
        } catch (_: Throwable) {
        }
    }

    // [CLUSTER-LAB-0.7.4] Encaminha invocações locais do proxy de callback para o buffer passivo
    private fun dispatchIncomingCallbackInvoke(methodName: String, args: Array<out Any?>?) {
        val sink = onCallbackPacket ?: return
        if (args == null) return
        try {
            val ch = (args.firstOrNull() as? Number)?.toInt() ?: -1
            val bytes = args.firstOrNull { it is ByteArray } as? ByteArray
            val intArg = if (args.size >= 2 && args[1] is Number) (args[1] as Number).toInt() else null
            val strArg = args.firstOrNull { it is String } as? String
            sink(ch, methodName, intArg, strArg, bytes)
        } catch (_: Throwable) {
        }
    }

    private fun defaultReturnValue(type: Class<*>): Any? = when (type) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        else -> null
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
                val rc = if (reply.dataAvail() >= 4) reply.readInt() else 0
                val succeeded = rc >= 0
                AutoContainerCallResult(
                    success = succeeded,
                    viaShellFallback = false,
                    detail = if (succeeded) "ok (rc=$rc)" else "Binder retornou rc=$rc",
                    returnCode = rc,
                )
            } else {
                AutoContainerCallResult(success = false, detail = "Binder transact retornou false", returnCode = -1)
            }
        } catch (t: Throwable) {
            AutoContainerCallResult(
                success = false,
                detail = "Falha Binder (${t.javaClass.simpleName}): ${t.message}",
                returnCode = -1,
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
        // [CLUSTER-LAB-0.7.4] Usa o serviço resolvido ou tenta fallback "auto_container" se "AutoContainer" não existir
        val primary = resolvedServiceName ?: SERVICE_NAME
        val candidates = if (primary == SERVICE_NAME) listOf(SERVICE_NAME, SERVICE_NAME_FALLBACK) else listOf(primary)
        var lastOutput = ShellOutput(-1, "", "")
        var lastCombined = ""
        for (serviceName in candidates) {
            val command = listOf(
                "service",
                "call",
                serviceName,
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
            if (output.exitCode == 0 && !unavailable) {
                if (resolvedServiceName != serviceName) {
                    resolvedServiceName = serviceName
                    logSink("[IAutoContainer] service call respondeu via '$serviceName'")
                }
                return AutoContainerCallResult(
                    success = true,
                    viaShellFallback = true,
                    detail = combined.take(120).ifEmpty { "ok" },
                    returnCode = 0,
                )
            }
            lastOutput = output
            lastCombined = combined
        }
        return AutoContainerCallResult(
            success = false,
            viaShellFallback = true,
            detail = lastCombined.take(160).ifEmpty { "service call falhou (exit=${lastOutput.exitCode})" },
            returnCode = lastOutput.exitCode,
        )
    }

    data class ShellOutput(val exitCode: Int, val stdout: String, val stderr: String)

    companion object {
        const val SERVICE_NAME = "AutoContainer"
        const val SERVICE_NAME_FALLBACK = "auto_container" // [CLUSTER-LAB-0.7.4]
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
                if (name != null && (name.startsWith("fission_", ignoreCase = true) ||
                        name.contains("fission", ignoreCase = true) ||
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
