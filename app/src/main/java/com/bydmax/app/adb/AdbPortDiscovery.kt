package com.bydmax.app.adb

/**
 * Política central de endpoint ADB local: estritamente loopback IPv4 (`127.0.0.1`)
 * e porta TCP válida (`1..65535`).
 */
object AdbEndpointPolicy {
    const val LOCAL_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 5555
    const val MIN_PORT = 1
    const val MAX_PORT = 65535

    @JvmStatic
    fun validateLoopback(host: String?, port: Int) {
        require(host == LOCAL_HOST) { "Somente loopback IPv4 (127.0.0.1)" }
        require(port in MIN_PORT..MAX_PORT) { "Porta ADB local inválida: $port" }
    }

    @JvmStatic
    fun parsePort(raw: String?): Int? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toIntOrNull() ?: return null
        return parsed.takeIf { it in MIN_PORT..MAX_PORT }
    }
}

/**
 * Acesso reflexivo seguro a `android.os.SystemProperties` (sem exigir API oculta em tempo de compilação).
 */
object SystemPropertiesAccessor {
    @JvmStatic
    fun get(key: String): String? {
        return try {
            val cls = Class.forName("android.os.SystemProperties")
            val method = cls.getMethod("get", String::class.java)
            (method.invoke(null, key) as? String)?.trim()?.ifEmpty { null }
        } catch (_: Throwable) {
            null
        }
    }

    @JvmStatic
    fun set(key: String, value: String): Boolean {
        return try {
            val cls = Class.forName("android.os.SystemProperties")
            val method = cls.getMethod("set", String::class.java, String::class.java)
            method.invoke(null, key, value)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Descoberta dinâmica da porta TCP do `adbd` via `service.adb.tcp.port` (fallback `5555`)
 * e leitura do estado de `init.svc.adbd`.
 */
object AdbPortDiscovery {
    const val PROP_TCP_PORT = "service.adb.tcp.port"
    const val PROP_ADBD_STATE = "init.svc.adbd"

    @JvmStatic
    @JvmOverloads
    fun discoverTcpPort(propReader: (String) -> String? = SystemPropertiesAccessor::get): Int {
        val raw = runCatching { propReader(PROP_TCP_PORT) }.getOrNull()
        return AdbEndpointPolicy.parsePort(raw) ?: AdbEndpointPolicy.DEFAULT_PORT
    }

    @JvmStatic
    @JvmOverloads
    fun readAdbdServiceState(propReader: (String) -> String? = SystemPropertiesAccessor::get): String? {
        return runCatching { propReader(PROP_ADBD_STATE) }.getOrNull()?.trim()?.ifEmpty { null }
    }
}
