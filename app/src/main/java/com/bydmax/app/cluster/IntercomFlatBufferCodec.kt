package com.bydmax.app.cluster

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Mensagem FlatBuffer do schema oficial `com.byd.fbs.cluster.skin.PadToClusterReq`
 * extraído da ROM do Song Pro DM-i 2025 (`byd_cota.apk` / `byd_theme.apk`) para o canal `8`
 * (`AutoContainer.sendInfo2(8, byte[])`).
 *
 * Schema oficial (13 slots, vtable offsets 4..28):
 * - slot 0 (offset 4):  `cmdId: int`
 * - slot 1 (offset 6):  `subId: int`
 * - slot 2 (offset 8):  `intParam1: int`
 * - slot 3 (offset 10): `intParam2: int`
 * - slot 4 (offset 12): `intParam3: int`
 * - slot 5 (offset 14): `intParam4: int`
 * - slot 6 (offset 16): `intParam5: int`
 * - slot 7..11 (offsets 18..26): `strParam1..5: string`
 * - slot 12 (offset 28): `arrayParam: [ubyte]`
 */
data class IntercomMessage(
    val cmdId: Int,
    val subId: Int = 0,
    val intParam1: Int = 0,
    val intParam2: Int = 0,
    val intParam3: Int = 0,
    val intParam4: Int = 0,
    val intParam5: Int = 0,
)

/**
 * Codec FlatBuffer puro Kotlin (zero dependências externas) compatível byte a byte com
 * `com.google.flatbuffers.FlatBufferBuilder` e `com.byd.fbs.cluster.skin.PadToClusterReq`.
 */
object IntercomFlatBufferCodec {
    const val CHANNEL_INTERCOM = 8

    // Constantes oficiais de com.byd.cluster.skin.sdk.ClusterSdkConstant
    const val CMD_QUERY = 1
    const val CMD_QUERY_RESPOND = 1001
    const val CMD_SET_SKIN = 2
    const val CMD_SET_SKIN_RESPOND = 1002
    const val CMD_SET_CARBODY = 3
    const val CMD_SET_CARBODY_RESPOND = 1003
    const val CMD_SET_NFC = 4
    const val CMD_SET_NFC_RESPOND = 1004
    const val CMD_SET_TRANSLATE = 5
    const val CMD_SET_TRANSLATE_RESPOND = 1005

    const val SUB_SKIN_CARBODY = 0
    const val SUB_SKIN = 1
    const val SUB_CARBODY = 2
    const val SUB_NFC = 3
    const val SUB_TRANSLATE_FULLSCREEN = 4

    /** Payload oficial para ativar Tela Cheia Real (ocultar barras nativas BYD): `cmdId=1001, subId=4`. */
    fun encodeFullscreenHideBars(): ByteArray =
        encode(IntercomMessage(cmdId = CMD_QUERY_RESPOND, subId = SUB_TRANSLATE_FULLSCREEN))

    /** Payload de restauração/reset do canal 8 (`cmdId=1001, subId=0` — `SKIN_CARBODY`). */
    fun encodeRestoreLayout(): ByteArray =
        encode(IntercomMessage(cmdId = CMD_QUERY_RESPOND, subId = SUB_SKIN_CARBODY))

    /**
     * Serializa `PadToClusterReq` em formato FlatBuffer little-endian padrão (sem file identifier):
     * - `[0..3]`: uoffset para a root table
     * - vtable (alinhada em 2 bytes, tamanho `4 + 2 * numSlots`)
     * - root table (alinhada em 4 bytes: soffset positivo apontando para trás para a vtable + campos int32)
     */
    fun encode(msg: IntercomMessage): ByteArray {
        val values = intArrayOf(
            msg.cmdId,
            msg.subId,
            msg.intParam1,
            msg.intParam2,
            msg.intParam3,
            msg.intParam4,
            msg.intParam5,
        )
        // Mantém no mínimo 2 slots (cmdId e subId) ou até o último campo não-zero
        var lastSlot = 1
        for (i in values.indices.reversed()) {
            if (values[i] != 0) {
                lastSlot = maxOf(lastSlot, i)
                break
            }
        }
        val slotCount = lastSlot + 1
        val vtableSize = 4 + slotCount * 2
        val vtablePos = 4
        // Alinha início da root table em múltiplo de 4 bytes
        val tablePos = ((vtablePos + vtableSize + 3) / 4) * 4

        val fieldOffsets = IntArray(slotCount)
        var cursorInTable = 4 // primeiros 4 bytes da table são o soffset da vtable
        for (i in 0 until slotCount) {
            if (values[i] != 0 || i <= 1) {
                fieldOffsets[i] = cursorInTable
                cursorInTable += 4
            } else {
                fieldOffsets[i] = 0
            }
        }
        val tableSize = cursorInTable
        val totalSize = tablePos + tableSize

        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        // Root table uoffset
        buf.putInt(0, tablePos)
        // VTable header
        buf.putShort(vtablePos, vtableSize.toShort())
        buf.putShort(vtablePos + 2, tableSize.toShort())
        for (i in 0 until slotCount) {
            buf.putShort(vtablePos + 4 + i * 2, fieldOffsets[i].toShort())
        }
        // Root table: soffset = tablePos - vtablePos (positivo = vtable está antes da table)
        buf.putInt(tablePos, tablePos - vtablePos)
        for (i in 0 until slotCount) {
            val off = fieldOffsets[i]
            if (off != 0) {
                buf.putInt(tablePos + off, values[i])
            }
        }
        return buf.array()
    }

    /** Desserializa um payload FlatBuffer `PadToClusterReq` lendo a vtable pelos offsets oficiais (4..16). */
    fun decode(bytes: ByteArray): IntercomMessage? {
        if (bytes.size < 12) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootPos = buf.getInt(0)
        if (rootPos < 4 || rootPos + 4 > bytes.size) return null
        val vtableRel = buf.getInt(rootPos)
        val vtablePos = rootPos - vtableRel
        if (vtablePos < 4 || vtablePos + 4 > bytes.size) return null
        val vtableSize = buf.getShort(vtablePos).toInt() and 0xFFFF
        if (vtableSize < 4 || vtablePos + vtableSize > bytes.size) return null

        fun readIntField(vtableOffset: Int): Int {
            if (vtableOffset + 2 > vtableSize) return 0
            val fieldOff = buf.getShort(vtablePos + vtableOffset).toInt() and 0xFFFF
            if (fieldOff == 0 || rootPos + fieldOff + 4 > bytes.size) return 0
            return buf.getInt(rootPos + fieldOff)
        }

        return IntercomMessage(
            cmdId = readIntField(4),
            subId = readIntField(6),
            intParam1 = readIntField(8),
            intParam2 = readIntField(10),
            intParam3 = readIntField(12),
            intParam4 = readIntField(14),
            intParam5 = readIntField(16),
        )
    }

    fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it) }

    fun fromHex(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}

/** Detecta suporte Dual-OS (`ro.build.system.fission_single_os != "1"`). */
object DualOsDetector {
    const val PROP_FISSION_SINGLE_OS = "ro.build.system.fission_single_os"

    fun isDualOs(propertyReader: (String) -> String = ::readSystemProperty): Boolean {
        val value = propertyReader(PROP_FISSION_SINGLE_OS).trim()
        return value != "1"
    }

    fun readSystemProperty(key: String): String {
        return try {
            val sp = Class.forName("android.os.SystemProperties")
            val get = sp.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, key, "") as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }
}
