package com.bydmax.app.cluster

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/** Gera e valida tokens efêmeros de sessão (256 bits) usados na autenticação IPC em 127.0.0.1. */
object EphemeralTokenGenerator {
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        val sb = StringBuilder(64)
        for (b in bytes) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    fun constantTimeEquals(expected: String, candidate: String?): Boolean {
        if (expected.isEmpty() || candidate.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            candidate.toByteArray(StandardCharsets.UTF_8),
        )
    }
}

/** Requisição NDJSON enviada do app para o daemon em `127.0.0.1`. */
data class ClusterIpcRequest(
    val token: String?,
    val cmd: String,
    val mode: Int? = null,
    val rawCode: Int? = null,
    val force: Boolean = false,
    val payloadHex: String? = null,
    val fileName: String? = null,
)

/** Resposta NDJSON devolvida pelo daemon ao app. */
data class ClusterIpcResponse(
    val ok: Boolean,
    val error: String? = null,
    val detail: String? = null,
    val mode: ClusterMode = ClusterMode.UNKNOWN,
    val sentCommands: List<Int> = emptyList(),
    val serviceAvailable: Boolean = false,
    val displayInfo: SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable(),
    val watchdogRemainingMs: Long = 0L,
    val naviTypeValue: Int? = null,
    val rccFiles: List<String> = emptyList(),
)

/**
 * Serializador/parser NDJSON minimalista sem dependências Android/GMS.
 * Funciona tanto no processo isolado `app_process64` quanto em testes JVM puros.
 */
object ClusterIpcProtocol {
    const val CMD_HEARTBEAT = "heartbeat"
    const val CMD_STATUS = "status"
    const val CMD_SET_MODE = "set_mode"
    const val CMD_RAW_CMD = "raw_cmd"
    const val CMD_REGISTER_CALLBACK = "register_callback"
    const val CMD_DUMP_SIGNATURES = "dump_signatures"
    const val CMD_PROJECTION_INFO = "projection_info"
    const val CMD_SEND_INFO2 = "send_info2"
    const val CMD_READ_NAVI_TYPE = "read_navi_type"
    const val CMD_RESTORE_NAVI_TYPE = "restore_navi_type"
    const val CMD_SET_OVERLAY_TRIGGER = "set_overlay_trigger"
    const val CMD_RCC_STATUS = "rcc_status"
    const val CMD_RCC_INSTALL = "rcc_install"
    const val CMD_RCC_ROLLBACK = "rcc_rollback"
    const val CMD_SHUTDOWN = "shutdown"

    fun encodeRequest(req: ClusterIpcRequest): String {
        val parts = mutableListOf<String>()
        if (req.token != null) parts.add("\"token\":${quote(req.token)}")
        parts.add("\"cmd\":${quote(req.cmd)}")
        if (req.mode != null) parts.add("\"mode\":${req.mode}")
        if (req.rawCode != null) parts.add("\"rawCode\":${req.rawCode}")
        if (req.force) parts.add("\"force\":true")
        if (req.payloadHex != null) parts.add("\"payloadHex\":${quote(req.payloadHex)}")
        if (req.fileName != null) parts.add("\"fileName\":${quote(req.fileName)}")
        return "{${parts.joinToString(",")}}"
    }

    fun decodeRequest(line: String): ClusterIpcRequest? {
        val fields = parseFlatObject(line) ?: return null
        val cmd = fields["cmd"] ?: return null
        return ClusterIpcRequest(
            token = fields["token"],
            cmd = cmd,
            mode = fields["mode"]?.toIntOrNull(),
            rawCode = fields["rawCode"]?.toIntOrNull(),
            force = fields["force"] == "true",
            payloadHex = fields["payloadHex"],
            fileName = fields["fileName"],
        )
    }

    fun encodeResponse(resp: ClusterIpcResponse): String {
        val parts = mutableListOf<String>()
        parts.add("\"ok\":${resp.ok}")
        if (resp.error != null) parts.add("\"error\":${quote(resp.error)}")
        if (resp.detail != null) parts.add("\"detail\":${quote(resp.detail)}")
        parts.add("\"mode\":${resp.mode.code}")
        parts.add("\"sent\":${quote(resp.sentCommands.joinToString(","))}")
        parts.add("\"serviceAvailable\":${resp.serviceAvailable}")
        parts.add("\"displayAvailable\":${resp.displayInfo.available}")
        resp.displayInfo.displayId?.let { parts.add("\"displayId\":$it") }
        resp.displayInfo.name?.let { parts.add("\"displayName\":${quote(it)}") }
        resp.displayInfo.width?.let { parts.add("\"displayWidth\":$it") }
        resp.displayInfo.height?.let { parts.add("\"displayHeight\":$it") }
        resp.displayInfo.dpi?.let { parts.add("\"displayDpi\":$it") }
        resp.displayInfo.detail?.let { parts.add("\"displayDetail\":${quote(it)}") }
        parts.add("\"watchdogRemainingMs\":${resp.watchdogRemainingMs}")
        resp.naviTypeValue?.let { parts.add("\"naviTypeValue\":$it") }
        if (resp.rccFiles.isNotEmpty()) {
            parts.add("\"rccFiles\":${quote(resp.rccFiles.joinToString(","))}")
        }
        return "{${parts.joinToString(",")}}"
    }

    fun decodeResponse(line: String): ClusterIpcResponse? {
        val fields = parseFlatObject(line) ?: return null
        val ok = fields["ok"]?.toBooleanStrictOrNull() ?: return null
        val sent = fields["sent"]
            ?.takeIf { it.isNotBlank() }
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?: emptyList()
        val rccFiles = fields["rccFiles"]
            ?.takeIf { it.isNotBlank() }
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val displayAvailable = fields["displayAvailable"] == "true"
        val displayInfo = SecondaryDisplayInfo(
            available = displayAvailable,
            displayId = fields["displayId"]?.toIntOrNull(),
            name = fields["displayName"],
            width = fields["displayWidth"]?.toIntOrNull(),
            height = fields["displayHeight"]?.toIntOrNull(),
            dpi = fields["displayDpi"]?.toIntOrNull(),
            detail = fields["displayDetail"],
        )
        return ClusterIpcResponse(
            ok = ok,
            error = fields["error"],
            detail = fields["detail"],
            mode = ClusterMode.fromCode(fields["mode"]?.toIntOrNull() ?: -1),
            sentCommands = sent,
            serviceAvailable = fields["serviceAvailable"] == "true",
            displayInfo = displayInfo,
            watchdogRemainingMs = fields["watchdogRemainingMs"]?.toLongOrNull() ?: 0L,
            naviTypeValue = fields["naviTypeValue"]?.toIntOrNull(),
            rccFiles = rccFiles,
        )
    }

    private fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** Parser leve para objeto JSON plano (sem aninhamento) no formato NDJSON. */
    private fun parseFlatObject(raw: String): Map<String, String>? {
        val s = raw.trim()
        if (s.length < 2 || s.first() != '{' || s.last() != '}') return null
        val map = LinkedHashMap<String, String>()
        var i = 1
        val end = s.length - 1
        while (i < end) {
            while (i < end && (s[i].isWhitespace() || s[i] == ',')) i++
            if (i >= end) break
            if (s[i] != '"') return null
            val (key, nextAfterKey) = readJsonString(s, i) ?: return null
            i = nextAfterKey
            while (i < end && s[i].isWhitespace()) i++
            if (i >= end || s[i] != ':') return null
            i++
            while (i < end && s[i].isWhitespace()) i++
            if (i >= end) return null
            if (s[i] == '"') {
                val (value, nextAfterVal) = readJsonString(s, i) ?: return null
                map[key] = value
                i = nextAfterVal
            } else {
                val start = i
                while (i < end && s[i] != ',' && !s[i].isWhitespace()) i++
                val token = s.substring(start, i)
                if (token != "null") {
                    map[key] = token
                }
            }
        }
        return map
    }

    private fun readJsonString(s: String, startQuote: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = startQuote + 1
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\') {
                if (i + 1 >= s.length) return null
                when (val esc = s[i + 1]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(esc)
                }
                i += 2
            } else if (ch == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(ch)
                i++
            }
        }
        return null
    }
}
