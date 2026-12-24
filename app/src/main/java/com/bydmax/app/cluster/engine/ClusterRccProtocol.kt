package com.bydmax.app.cluster.engine

import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.IntercomMessage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Resposta FlatBuffer `ClusterToPadRes` (13 slots, offsets 4..28) recebida no Canal 8. */
data class ClusterRccMessage(
    val cmdId: Int,
    val subId: Int,
    val intParam1: Int = 0,
    val intParam2: Int = 0,
    val intParam3: Int = 0,
    val intParam4: Int = 0,
    val intParam5: Int = 0,
    val strParam1: String? = null,
    val strParam2: String? = null,
    val strParam3: String? = null,
    val strParam4: String? = null,
    val strParam5: String? = null,
)

/** Resposta decodificada de `CMDID_5_SET_TRANSLATE_RESPOND` (`cmdId=1005`). */
data class SetTranslateReply(
    val cmdId: Int,
    val stateCode: Int,
    val stateLabel: String,
    val errorCode: Int,
    val isSuccess: Boolean,
    val isIdempotentAlreadyActive: Boolean,
    val detail: String,
)

/**
 * Codec FlatBuffer clean-room mínimo para consulta `1001/4` e instalação controlada `cmdId=5`.
 * Mantém `cmdId=2, 3, 4` permanentemente bloqueados.
 */
object ClusterRccProtocol {
    const val STRIP_RCC_INSWVER_PREFIX = "DiLink100FZK"

    val FORBIDDEN_CMD_IDS: Set<Int> = setOf(
        IntercomFlatBufferCodec.CMD_SET_SKIN,
        IntercomFlatBufferCodec.CMD_SET_CARBODY,
        IntercomFlatBufferCodec.CMD_SET_NFC,
    )

    fun encodeQueryTranslate(): ByteArray =
        IntercomFlatBufferCodec.encode(
            IntercomMessage(
                cmdId = IntercomFlatBufferCodec.CMD_QUERY,
                subId = IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE,
            ),
        )

    fun normalizeTranslateFileName(fileName: String, inswver: String): String {
        val baseName = fileName.trim().substringAfterLast('/').substringAfterLast('\\')
        if (baseName.isEmpty()) return ""
        return if (inswver.trim().startsWith(STRIP_RCC_INSWVER_PREFIX, ignoreCase = true)) {
            if (baseName.endsWith(".rcc", ignoreCase = true)) baseName.dropLast(4) else baseName
        } else {
            if (baseName.endsWith(".rcc", ignoreCase = true)) baseName else "$baseName.rcc"
        }
    }

    fun encodeSetTranslateRequest(fileName: String, inswver: String): ByteArray {
        val normalized = normalizeTranslateFileName(fileName, inswver)
        require(normalized.isNotBlank()) { "fileName inválido para CMDID_5_SET_TRANSLATE" }
        return encodeFull(
            ClusterRccMessage(
                cmdId = IntercomFlatBufferCodec.CMD_SET_TRANSLATE,
                subId = 0,
                intParam1 = 0,
                strParam1 = normalized,
            ),
        )
    }

    /** Trava estrita: bloqueia `cmdId=2..4` e permite apenas `cmdId=5, subId=0, strParam1` preenchido. */
    fun validateSetTranslateOnly(payload: ByteArray): String? {
        val decoded = decode(payload) ?: return "Payload FlatBuffer inválido para cmdId=5"
        if (decoded.cmdId in FORBIDDEN_CMD_IDS) {
            return "BLOQUEADO permanentemente: cmdId=${decoded.cmdId} (apenas cmdId=5 permitido)"
        }
        if (decoded.cmdId != IntercomFlatBufferCodec.CMD_SET_TRANSLATE) {
            return "Porta controlada aceita apenas cmdId=5 (recebido cmdId=${decoded.cmdId})"
        }
        if (decoded.subId != 0) {
            return "subId inválido para cmdId=5: ${decoded.subId} (esperado 0)"
        }
        if (decoded.strParam1.isNullOrBlank()) {
            return "strParam1 vazio para cmdId=5"
        }
        return null
    }

    fun decodeSetTranslateReply(msg: ClusterRccMessage): SetTranslateReply {
        val stateCode = msg.intParam1
        val errorCode = msg.intParam3
        val stateLabel = when (stateCode) {
            0 -> "inválido"
            1 -> "aplicando"
            2 -> "sucesso"
            3 -> "falha"
            4 -> "adiado"
            5 -> "ocupado"
            else -> "estado_$stateCode"
        }
        val idempotent9008 = errorCode == 9008
        val ok = msg.cmdId == IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND &&
            (idempotent9008 || ((stateCode == 2 || stateCode == 4) && errorCode == 0))
        val detail = buildString {
            append("cmd=${msg.cmdId} estado=$stateCode($stateLabel) erro=$errorCode")
            if (stateCode == 4 && errorCode == 0) append(" [aceito: aplica no próximo boot/OFF->ON]")
            if (idempotent9008) append(" [já ativo]")
            msg.strParam1?.takeIf { it.isNotBlank() }?.let { append(" s1=\"$it\"") }
        }
        return SetTranslateReply(
            cmdId = msg.cmdId,
            stateCode = stateCode,
            stateLabel = stateLabel,
            errorCode = errorCode,
            isSuccess = ok,
            isIdempotentAlreadyActive = idempotent9008,
            detail = detail,
        )
    }

    fun decode(bytes: ByteArray): ClusterRccMessage? {
        if (bytes.size < 12) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootPos = buf.getInt(0)
        if (rootPos < 4 || rootPos + 4 > bytes.size) return null
        val vtableRel = buf.getInt(rootPos)
        val vtablePos = rootPos - vtableRel
        if (vtablePos < 4 || vtablePos + 4 > bytes.size) return null
        val vtableSize = buf.getShort(vtablePos).toInt() and 0xFFFF
        if (vtableSize < 4 || vtablePos + vtableSize > bytes.size) return null

        fun fieldOffset(vtableOffset: Int): Int {
            if (vtableOffset + 2 > vtableSize) return 0
            return buf.getShort(vtablePos + vtableOffset).toInt() and 0xFFFF
        }

        fun readInt(vtableOffset: Int): Int {
            val off = fieldOffset(vtableOffset)
            if (off == 0 || rootPos + off + 4 > bytes.size) return 0
            return buf.getInt(rootPos + off)
        }

        fun readString(vtableOffset: Int): String? {
            val off = fieldOffset(vtableOffset)
            if (off == 0) return null
            val fieldPos = rootPos + off
            if (fieldPos + 4 > bytes.size) return null
            val rel = buf.getInt(fieldPos)
            if (rel <= 0) return null
            val strPos = fieldPos + rel
            if (strPos < 0 || strPos + 4 > bytes.size) return null
            val len = buf.getInt(strPos)
            if (len < 0 || strPos + 4 + len > bytes.size) return null
            return String(bytes, strPos + 4, len, StandardCharsets.UTF_8)
        }

        return ClusterRccMessage(
            cmdId = readInt(4),
            subId = readInt(6),
            intParam1 = readInt(8),
            intParam2 = readInt(10),
            intParam3 = readInt(12),
            intParam4 = readInt(14),
            intParam5 = readInt(16),
            strParam1 = readString(18),
            strParam2 = readString(20),
            strParam3 = readString(22),
            strParam4 = readString(24),
            strParam5 = readString(26),
        )
    }

    internal fun encodeFull(msg: ClusterRccMessage): ByteArray {
        val ints = intArrayOf(
            msg.cmdId,
            msg.subId,
            msg.intParam1,
            msg.intParam2,
            msg.intParam3,
            msg.intParam4,
            msg.intParam5,
        )
        val strings = arrayOf(msg.strParam1, msg.strParam2, msg.strParam3, msg.strParam4, msg.strParam5)
        val slotCount = 13
        val vtableSize = 4 + slotCount * 2
        val vtablePos = 4
        val tablePos = ((vtablePos + vtableSize + 3) / 4) * 4

        val fieldOffsets = IntArray(slotCount)
        var cursorInTable = 4
        for (i in 0 until 7) {
            if (ints[i] != 0 || i <= 1) {
                fieldOffsets[i] = cursorInTable
                cursorInTable += 4
            }
        }
        for (i in 0 until 5) {
            if (strings[i] != null) {
                fieldOffsets[7 + i] = cursorInTable
                cursorInTable += 4
            }
        }
        val tableSize = cursorInTable
        var dataCursor = ((tablePos + tableSize + 3) / 4) * 4
        val strBytes = Array<ByteArray?>(5) { idx -> strings[idx]?.toByteArray(StandardCharsets.UTF_8) }
        val strPositions = IntArray(5) { -1 }
        for (i in 0 until 5) {
            val sb = strBytes[i] ?: continue
            strPositions[i] = dataCursor
            dataCursor = ((dataCursor + 4 + sb.size + 1 + 3) / 4) * 4
        }

        val buf = ByteBuffer.allocate(dataCursor).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0, tablePos)
        buf.putShort(vtablePos, vtableSize.toShort())
        buf.putShort(vtablePos + 2, tableSize.toShort())
        for (i in 0 until slotCount) {
            buf.putShort(vtablePos + 4 + i * 2, fieldOffsets[i].toShort())
        }
        buf.putInt(tablePos, tablePos - vtablePos)
        for (i in 0 until 7) {
            val off = fieldOffsets[i]
            if (off != 0) buf.putInt(tablePos + off, ints[i])
        }
        for (i in 0 until 5) {
            val off = fieldOffsets[7 + i]
            val sb = strBytes[i]
            if (off != 0 && sb != null) {
                val fieldPos = tablePos + off
                val targetPos = strPositions[i]
                buf.putInt(fieldPos, targetPos - fieldPos)
                buf.putInt(targetPos, sb.size)
                for (bIdx in sb.indices) {
                    buf.put(targetPos + 4 + bIdx, sb[bIdx])
                }
                buf.put(targetPos + 4 + sb.size, 0)
            }
        }
        return buf.array()
    }
}

/**
 * Buffer mínimo em memória para aguardar respostas `1001/4` e `1005` do Canal 8
 * recebidas pelo proxy `IContainerCallback` dentro do daemon `uid 2000`.
 */
class Channel8ReplyBuffer {
    private val seq = AtomicLong(0L)
    private val waiters = CopyOnWriteArrayList<Waiter>()

    private class Waiter(
        val predicate: (ClusterRccMessage) -> Boolean,
        val latch: CountDownLatch = CountDownLatch(1),
        val result: AtomicReference<ClusterRccMessage?> = AtomicReference(null),
    )

    fun recordPayload(channel: Int, payload: ByteArray) {
        if (channel != IntercomFlatBufferCodec.CHANNEL_INTERCOM) return
        val decoded = ClusterRccProtocol.decode(payload) ?: return
        seq.incrementAndGet()
        for (waiter in waiters) {
            if (waiter.predicate(decoded) && waiter.result.compareAndSet(null, decoded)) {
                waiter.latch.countDown()
            }
        }
    }

    fun awaitMessage(
        timeoutMs: Long,
        predicate: (ClusterRccMessage) -> Boolean,
        trigger: () -> Unit,
    ): ClusterRccMessage? {
        val waiter = Waiter(predicate)
        waiters.add(waiter)
        return try {
            trigger()
            waiter.latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            waiter.result.get()
        } finally {
            waiters.remove(waiter)
        }
    }
}
