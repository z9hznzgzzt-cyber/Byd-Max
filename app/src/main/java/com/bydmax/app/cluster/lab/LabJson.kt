package com.bydmax.app.cluster.lab

/**
 * Serializador e parser JSON puro Kotlin (zero dependências Android/GMS) para uso compartilhado
 * entre o daemon `app_process64` (uid 2000), o processo do app e testes unitários JVM puros.
 */
object LabJson {
    fun encode(value: Any?): String {
        val sb = StringBuilder()
        writeValue(sb, value, pretty = false, indent = 0)
        return sb.toString()
    }

    fun encodePretty(value: Any?): String {
        val sb = StringBuilder()
        writeValue(sb, value, pretty = true, indent = 0)
        return sb.toString()
    }

    fun parseObject(raw: String): Map<String, Any?>? = parse(raw) as? Map<String, Any?>

    fun parseArray(raw: String): List<Any?>? = parse(raw) as? List<Any?>

    fun parse(raw: String): Any? {
        val parser = Parser(raw)
        val result = parser.parseValue() ?: return null
        parser.skipWhitespace()
        return if (parser.isAtEnd()) result else null
    }

    fun Map<String, Any?>.str(key: String): String? = this[key] as? String
    fun Map<String, Any?>.strOrEmpty(key: String): String = (this[key] as? String).orEmpty()
    fun Map<String, Any?>.int(key: String): Int? = (this[key] as? Number)?.toInt()
    fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()
    fun Map<String, Any?>.bool(key: String): Boolean? = this[key] as? Boolean

    @Suppress("UNCHECKED_CAST")
    fun Map<String, Any?>.obj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    fun Map<String, Any?>.arr(key: String): List<Any?>? = this[key] as? List<Any?>

    @Suppress("UNCHECKED_CAST")
    private fun writeValue(sb: StringBuilder, value: Any?, pretty: Boolean, indent: Int) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int, is Long, is Short, is Byte -> sb.append(value.toString())
            is Double -> {
                if (value.isNaN() || value.isInfinite()) sb.append("null") else sb.append(value.toString())
            }
            is Float -> {
                if (value.isNaN() || value.isInfinite()) sb.append("null") else sb.append(value.toString())
            }
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                val entries = value.entries.toList()
                if (entries.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append('{')
                if (pretty) sb.append('\n')
                for (idx in entries.indices) {
                    val (k, v) = entries[idx]
                    if (pretty) appendIndent(sb, indent + 2)
                    writeString(sb, k.toString())
                    sb.append(if (pretty) ": " else ":")
                    writeValue(sb, v, pretty, indent + 2)
                    if (idx + 1 < entries.size) sb.append(',')
                    if (pretty) sb.append('\n')
                }
                if (pretty) appendIndent(sb, indent)
                sb.append('}')
            }
            is Iterable<*> -> {
                val list = value.toList()
                if (list.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append('[')
                if (pretty) sb.append('\n')
                for (idx in list.indices) {
                    if (pretty) appendIndent(sb, indent + 2)
                    writeValue(sb, list[idx], pretty, indent + 2)
                    if (idx + 1 < list.size) sb.append(',')
                    if (pretty) sb.append('\n')
                }
                if (pretty) appendIndent(sb, indent)
                sb.append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun appendIndent(sb: StringBuilder, count: Int) {
        repeat(count) { sb.append(' ') }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> if (consumeLiteral("true")) true else null
                'f' -> if (consumeLiteral("false")) false else null
                'n' -> if (consumeLiteral("null")) NULL_SENTINEL else null
                '-', in '0'..'9' -> parseNumber()
                else -> null
            }?.let { if (it === NULL_SENTINEL) null else it }
        }

        private fun parseValueInternal(): Pair<Boolean, Any?> {
            skipWhitespace()
            if (pos >= src.length) return false to null
            return when (src[pos]) {
                '{' -> {
                    val o = parseObject() ?: return false to null
                    true to o
                }
                '[' -> {
                    val a = parseArray() ?: return false to null
                    true to a
                }
                '"' -> {
                    val s = parseString() ?: return false to null
                    true to s
                }
                't' -> if (consumeLiteral("true")) true to true else false to null
                'f' -> if (consumeLiteral("false")) true to false else false to null
                'n' -> if (consumeLiteral("null")) true to null else false to null
                '-', in '0'..'9' -> {
                    val n = parseNumber() ?: return false to null
                    true to n
                }
                else -> false to null
            }
        }

        private fun parseObject(): Map<String, Any?>? {
            if (pos >= src.length || src[pos] != '{') return null
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWhitespace()
                val key = parseString() ?: return null
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') return null
                pos++
                val (ok, value) = parseValueInternal()
                if (!ok) return null
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) return null
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseArray(): List<Any?>? {
            if (pos >= src.length || src[pos] != '[') return null
            pos++
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                val (ok, value) = parseValueInternal()
                if (!ok) return null
                list.add(value)
                skipWhitespace()
                if (pos >= src.length) return null
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseString(): String? {
            if (pos >= src.length || src[pos] != '"') return null
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) return null
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) return null
                                val hex = src.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            return null
        }

        private fun parseNumber(): Number? {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            var hasDigit = false
            while (pos < src.length && src[pos] in '0'..'9') {
                hasDigit = true
                pos++
            }
            if (!hasDigit) return null
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                var fracDigit = false
                while (pos < src.length && src[pos] in '0'..'9') {
                    fracDigit = true
                    pos++
                }
                if (!fracDigit) return null
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                var expDigit = false
                while (pos < src.length && src[pos] in '0'..'9') {
                    expDigit = true
                    pos++
                }
                if (!expDigit) return null
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDoubleOrNull() else token.toLongOrNull() ?: token.toDoubleOrNull()
        }

        private fun consumeLiteral(lit: String): Boolean {
            if (!src.startsWith(lit, pos)) return false
            pos += lit.length
            return true
        }

        companion object {
            private val NULL_SENTINEL = Any()
        }
    }
}
