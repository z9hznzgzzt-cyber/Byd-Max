package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.IntercomMessage
import com.bydmax.app.cluster.lab.LabJson.int
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.obj
import com.bydmax.app.cluster.lab.LabJson.str
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Resposta FlatBuffer completa `com.byd.fbs.cluster.skin.ClusterToPadRes` (13 slots, vtable offsets 4..28)
 * recebida no Canal 8 via `IContainerCallback`.
 */
data class ClusterToPadRes(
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
    val arrayParamSize: Int = 0,
    val arrayParamPreviewHex: String? = null,
) {
    fun statusInfo(): IntercomStatusInfo = ClusterToPadResCodec.describeStatus(intParam1)

    fun formatCompact(): String {
        val status = statusInfo()
        val strs = listOfNotNull(
            strParam1?.let { "s1=\"$it\"" },
            strParam2?.let { "s2=\"$it\"" },
            strParam3?.let { "s3=\"$it\"" },
            strParam4?.let { "s4=\"$it\"" },
            strParam5?.let { "s5=\"$it\"" },
        ).joinToString(" ")
        val strPart = if (strs.isNotEmpty()) " $strs" else ""
        return "cmd=$cmdId/${ClusterToPadResCodec.subIdLabel(subId)}($subId) " +
            "int=[$intParam1,$intParam2,$intParam3,$intParam4,$intParam5] " +
            "status=${status.code}(${status.name}) arrLen=$arrayParamSize$strPart"
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "cmdId" to cmdId,
        "subId" to subId,
        "intParam1" to intParam1,
        "intParam2" to intParam2,
        "intParam3" to intParam3,
        "intParam4" to intParam4,
        "intParam5" to intParam5,
        "strParam1" to strParam1,
        "strParam2" to strParam2,
        "strParam3" to strParam3,
        "strParam4" to strParam4,
        "strParam5" to strParam5,
        "arrayParamSize" to arrayParamSize,
        "arrayParamPreviewHex" to arrayParamPreviewHex,
        "statusCode" to statusInfo().code,
        "statusName" to statusInfo().name,
        "statusDescription" to statusInfo().description,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): ClusterToPadRes? {
            val cmdId = map.int("cmdId") ?: return null
            val subId = map.int("subId") ?: 0
            return ClusterToPadRes(
                cmdId = cmdId,
                subId = subId,
                intParam1 = map.int("intParam1") ?: 0,
                intParam2 = map.int("intParam2") ?: 0,
                intParam3 = map.int("intParam3") ?: 0,
                intParam4 = map.int("intParam4") ?: 0,
                intParam5 = map.int("intParam5") ?: 0,
                strParam1 = map.str("strParam1"),
                strParam2 = map.str("strParam2"),
                strParam3 = map.str("strParam3"),
                strParam4 = map.str("strParam4"),
                strParam5 = map.str("strParam5"),
                arrayParamSize = map.int("arrayParamSize") ?: 0,
                arrayParamPreviewHex = map.str("arrayParamPreviewHex"),
            )
        }
    }
}

data class IntercomStatusInfo(
    val code: Int,
    val name: String,
    val isError: Boolean,
    val description: String,
)

/** Resposta decodificada de `CMDID_5_SET_TRANSLATE_RESPOND` (`cmdId=1005`) no Canal 8. */
data class SetTranslateResponse(
    val cmdId: Int,
    val subId: Int,
    val stateCode: Int,
    val stateLabel: String,
    val errorCode: Int,
    val errorDescription: String,
    val isSuccess: Boolean,
    val isIdempotentAlreadyActive: Boolean,
    val rawMessage: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "cmdId" to cmdId,
        "subId" to subId,
        "stateCode" to stateCode,
        "stateLabel" to stateLabel,
        "errorCode" to errorCode,
        "errorDescription" to errorDescription,
        "isSuccess" to isSuccess,
        "isIdempotentAlreadyActive" to isIdempotentAlreadyActive,
        "rawMessage" to rawMessage,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): SetTranslateResponse = SetTranslateResponse(
            cmdId = map.int("cmdId") ?: 0,
            subId = map.int("subId") ?: 0,
            stateCode = map.int("stateCode") ?: 0,
            stateLabel = map.str("stateLabel") ?: "INVÁLIDO",
            errorCode = map.int("errorCode") ?: 0,
            errorDescription = map.str("errorDescription").orEmpty(),
            isSuccess = (map["isSuccess"] as? Boolean) ?: false,
            isIdempotentAlreadyActive = (map["isIdempotentAlreadyActive"] as? Boolean) ?: false,
            rawMessage = map.str("rawMessage").orEmpty(),
        )
    }
}

/**
 * Decodificador FlatBuffer completo para `ClusterToPadRes`, trava estrita somente-leitura
 * da Fase 1 no Canal 8 e tabela oficial de códigos de erro `-1..-8` e `9001..9012`.
 */
object ClusterToPadResCodec {
    private const val MAX_ARRAY_PREVIEW_BYTES = 32

    val ALLOWED_QUERY_SUBIDS: List<Int> = listOf(
        IntercomFlatBufferCodec.SUBID_QUERY_SKIN_CARBODY,
        IntercomFlatBufferCodec.SUBID_QUERY_SKIN,
        IntercomFlatBufferCodec.SUBID_QUERY_CARBODY,
        IntercomFlatBufferCodec.SUBID_QUERY_NFC,
        IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE,
    )

    val FORBIDDEN_WRITE_CMD_IDS: Set<Int> = setOf(
        IntercomFlatBufferCodec.CMD_SET_SKIN,
        IntercomFlatBufferCodec.CMD_SET_CARBODY,
        IntercomFlatBufferCodec.CMD_SET_NFC,
        IntercomFlatBufferCodec.CMD_SET_TRANSLATE,
    )

    /** Na Fase 2, `cmdId=2, 3, 4` permanecem estritamente BLOQUEADOS em qualquer fluxo. */
    val FORBIDDEN_PHASE2_CMD_IDS: Set<Int> = setOf(
        IntercomFlatBufferCodec.CMD_SET_SKIN,
        IntercomFlatBufferCodec.CMD_SET_CARBODY,
        IntercomFlatBufferCodec.CMD_SET_NFC,
    )

    /** Prefixo `inswver` que exige nome sem extensão `.rcc` em `CMDID_5_SET_TRANSLATE`. */
    const val STRIP_RCC_INSWVER_PREFIX = "DiLink100FZK"

    fun subIdLabel(subId: Int): String = when (subId) {
        IntercomFlatBufferCodec.SUBID_QUERY_SKIN_CARBODY -> "SKIN_CARBODY"
        IntercomFlatBufferCodec.SUBID_QUERY_SKIN -> "SKIN"
        IntercomFlatBufferCodec.SUBID_QUERY_CARBODY -> "CARBODY"
        IntercomFlatBufferCodec.SUBID_QUERY_NFC -> "NFC"
        IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE -> "TRANSLATE"
        else -> "SUB_$subId"
    }

    /**
     * Trava obrigatória da Fase 1: permite EXCLUSIVAMENTE `CMDID_1_QUERY` (`cmdId=1`, `subId=0..4`)
     * no Canal 8. Bloqueia qualquer comando de escrita (`CMDID_2..5`) ou payload inválido.
     */
    fun validatePhase1ReadOnlyChannel8(payload: ByteArray): String? {
        val decoded = decode(payload)
            ?: return "Payload FlatBuffer inválido no Canal 8 (bloqueado pela trava Fase 1)"
        if (decoded.cmdId in FORBIDDEN_WRITE_CMD_IDS) {
            return "PROIBIDO na Fase 1 (somente-leitura): cmdId=${decoded.cmdId} bloqueado no Canal 8"
        }
        if (decoded.cmdId != IntercomFlatBufferCodec.CMD_QUERY) {
            return "Apenas CMDID_1_QUERY (cmdId=1) é permitido no Canal 8 na Fase 1 (recebido cmdId=${decoded.cmdId})"
        }
        if (decoded.subId !in ALLOWED_QUERY_SUBIDS) {
            return "subId=${decoded.subId} fora da faixa permitida 0..4 para CMDID_1_QUERY"
        }
        return null
    }

    /** Codifica `CMDID_1_QUERY` reutilizando o `IntercomFlatBufferCodec` oficial do daemon. */
    fun encodeReadOnlyQuery(subId: Int): ByteArray {
        require(subId in ALLOWED_QUERY_SUBIDS) {
            "subId=$subId inválido para CMDID_1_QUERY (permitido: 0..4)"
        }
        return IntercomFlatBufferCodec.encode(
            IntercomMessage(
                cmdId = IntercomFlatBufferCodec.CMD_QUERY,
                subId = subId,
            ),
        )
    }

    /**
     * Normaliza o nome do arquivo para `CMDID_5_SET_TRANSLATE`:
     * - Remove qualquer prefixo de diretório (`/` ou `\`).
     * - Remove `.rcc` apenas quando `inswver` começa com `DiLink100FZK`.
     * - Mantém `.rcc` em `Di3.0`, `6125f` e demais firmwares.
     */
    fun normalizeTranslateFileName(fileName: String, inswver: String): String {
        val baseName = fileName.trim().substringAfterLast('/').substringAfterLast('\\')
        if (baseName.isEmpty()) return ""
        return if (inswver.trim().startsWith(STRIP_RCC_INSWVER_PREFIX, ignoreCase = true)) {
            if (baseName.endsWith(".rcc", ignoreCase = true)) {
                baseName.dropLast(4)
            } else {
                baseName
            }
        } else {
            if (baseName.endsWith(".rcc", ignoreCase = true)) {
                baseName
            } else {
                "$baseName.rcc"
            }
        }
    }

    /**
     * Codifica `PadToClusterReq` para `CMDID_5_SET_TRANSLATE` (`cmdId=5, subId=0, intParam1=0, strParam1=normalizedName`).
     */
    fun encodeSetTranslateRequest(fileName: String, inswver: String): ByteArray {
        val normalized = normalizeTranslateFileName(fileName, inswver)
        require(normalized.isNotBlank()) { "fileName inválido para CMDID_5_SET_TRANSLATE" }
        return encodeFull(
            ClusterToPadRes(
                cmdId = IntercomFlatBufferCodec.CMD_SET_TRANSLATE,
                subId = 0,
                intParam1 = 0,
                strParam1 = normalized,
            ),
        )
    }

    /**
     * Validação estrita para a porta controlada da Fase 2 (`sendPhase2SetTranslate`):
     * - Bloqueia `cmdId=2, 3, 4` permanentemente.
     * - Aceita EXCLUSIVAMENTE `cmdId=5, subId=0` com `strParam1` não vazio.
     */
    fun validatePhase2SetTranslateOnly(payload: ByteArray): String? {
        val decoded = decode(payload)
            ?: return "Payload FlatBuffer inválido para CMDID_5_SET_TRANSLATE"
        if (decoded.cmdId in FORBIDDEN_PHASE2_CMD_IDS) {
            return "BLOQUEADO permanentemente na Fase 2: cmdId=${decoded.cmdId} (apenas cmdId=5 controlado)"
        }
        if (decoded.cmdId != IntercomFlatBufferCodec.CMD_SET_TRANSLATE) {
            return "Porta controlada aceita apenas CMDID_5_SET_TRANSLATE (cmdId=5); recebido cmdId=${decoded.cmdId}"
        }
        if (decoded.subId != 0) {
            return "subId inválido para CMDID_5_SET_TRANSLATE: ${decoded.subId} (esperado 0)"
        }
        if (decoded.strParam1.isNullOrBlank()) {
            return "strParam1 vazio em CMDID_5_SET_TRANSLATE"
        }
        return null
    }

    fun setTranslateStateLabel(stateCode: Int): String = when (stateCode) {
        0 -> "inválido"
        1 -> "aplicando"
        2 -> "sucesso"
        3 -> "falha"
        4 -> "adiado/não imediato"
        5 -> "ocupado"
        else -> "estado_$stateCode"
    }

    /** Decodifica resposta `cmdId=1005` (`CMDID_5_SET_TRANSLATE_RESPOND`), tratando `9008` como sucesso idempotente. */
    fun decodeSetTranslateResponse(res: ClusterToPadRes): SetTranslateResponse {
        val stateCode = res.intParam1
        val errorCode = res.intParam3
        val stateLabel = setTranslateStateLabel(stateCode)
        val errInfo = describeStatus(errorCode)
        val isIdempotent9008 = errorCode == 9008
        val ok = (res.cmdId == IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND) &&
            (isIdempotent9008 || (stateCode == 2 && errorCode == 0))
        val msg = buildString {
            append("cmd=${res.cmdId} estado=$stateCode($stateLabel) erro=$errorCode(${errInfo.description})")
            if (isIdempotent9008) append(" [idempotente: já ativo]")
            res.strParam1?.takeIf { it.isNotBlank() }?.let { append(" s1=\"$it\"") }
        }
        return SetTranslateResponse(
            cmdId = res.cmdId,
            subId = res.subId,
            stateCode = stateCode,
            stateLabel = stateLabel,
            errorCode = errorCode,
            errorDescription = errInfo.description,
            isSuccess = ok,
            isIdempotentAlreadyActive = isIdempotent9008,
            rawMessage = msg,
        )
    }

    fun decodeSetTranslateResponse(bytes: ByteArray): SetTranslateResponse? =
        decode(bytes)?.let(::decodeSetTranslateResponse)

    /**
     * Decodifica todos os 13 slots oficiais da vtable (`offsets 4..28`) de `ClusterToPadRes` / `PadToClusterReq`:
     * - 4..16: `cmdId`, `subId`, `intParam1..5` (int32)
     * - 18..26: `strParam1..5` (FlatBuffer UTF-8 string)
     * - 28: `arrayParam` (FlatBuffer `[ubyte]` vector)
     */
    fun decode(bytes: ByteArray): ClusterToPadRes? {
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

        fun readByteVector(vtableOffset: Int): ByteArray? {
            val off = fieldOffset(vtableOffset)
            if (off == 0) return null
            val fieldPos = rootPos + off
            if (fieldPos + 4 > bytes.size) return null
            val rel = buf.getInt(fieldPos)
            if (rel <= 0) return null
            val vecPos = fieldPos + rel
            if (vecPos < 0 || vecPos + 4 > bytes.size) return null
            val len = buf.getInt(vecPos)
            if (len < 0 || vecPos + 4 + len > bytes.size) return null
            return bytes.copyOfRange(vecPos + 4, vecPos + 4 + len)
        }

        val arrayBytes = readByteVector(28)
        val previewHex = arrayBytes
            ?.takeIf { it.isNotEmpty() }
            ?.let { IntercomFlatBufferCodec.toHex(it.copyOfRange(0, minOf(it.size, MAX_ARRAY_PREVIEW_BYTES))) }

        return ClusterToPadRes(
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
            arrayParamSize = arrayBytes?.size ?: 0,
            arrayParamPreviewHex = previewHex,
        )
    }

    /**
     * Codificador FlatBuffer completo (todos os 13 slots, incluindo `strParam1..5` e `arrayParam`)
     * utilizado para testes determinísticos do decodificador `ClusterToPadRes`.
     */
    fun encodeFull(
        res: ClusterToPadRes,
        arrayParam: ByteArray = ByteArray(0),
    ): ByteArray {
        val ints = intArrayOf(
            res.cmdId,
            res.subId,
            res.intParam1,
            res.intParam2,
            res.intParam3,
            res.intParam4,
            res.intParam5,
        )
        val strings = arrayOf(
            res.strParam1,
            res.strParam2,
            res.strParam3,
            res.strParam4,
            res.strParam5,
        )
        val hasArray = arrayParam.isNotEmpty()

        val slotCount = 13
        val vtableSize = 4 + slotCount * 2 // 30 bytes
        val vtablePos = 4
        val tablePos = ((vtablePos + vtableSize + 3) / 4) * 4 // 36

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
        if (hasArray) {
            fieldOffsets[12] = cursorInTable
            cursorInTable += 4
        }
        val tableSize = cursorInTable

        // Calcula posições das strings e do vetor após a root table (alinhados em 4 bytes)
        var dataCursor = ((tablePos + tableSize + 3) / 4) * 4
        val strBytes = Array<ByteArray?>(5) { idx -> strings[idx]?.toByteArray(StandardCharsets.UTF_8) }
        val strPositions = IntArray(5) { -1 }
        for (i in 0 until 5) {
            val sb = strBytes[i] ?: continue
            strPositions[i] = dataCursor
            // length (4) + utf8 + null terminator (1), alinhado em 4
            dataCursor = ((dataCursor + 4 + sb.size + 1 + 3) / 4) * 4
        }
        val arrayPos = if (hasArray) {
            val p = dataCursor
            dataCursor = ((dataCursor + 4 + arrayParam.size + 3) / 4) * 4
            p
        } else {
            -1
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
        if (hasArray && fieldOffsets[12] != 0) {
            val fieldPos = tablePos + fieldOffsets[12]
            buf.putInt(fieldPos, arrayPos - fieldPos)
            buf.putInt(arrayPos, arrayParam.size)
            for (bIdx in arrayParam.indices) {
                buf.put(arrayPos + 4 + bIdx, arrayParam[bIdx])
            }
        }
        return buf.array()
    }

    /** Mapeia códigos de status/erro oficiais (`0`, `-1..-8` e `9001..9012`). */
    fun describeStatus(code: Int): IntercomStatusInfo = when (code) {
        0 -> IntercomStatusInfo(0, "OK", false, "Sucesso")
        -1 -> IntercomStatusInfo(-1, "ERR_GENERIC", true, "Falha genérica / serviço indisponível")
        -2 -> IntercomStatusInfo(-2, "ERR_INVALID_PARAM", true, "Parâmetro ou proxy inválido")
        -3 -> IntercomStatusInfo(-3, "ERR_NOT_SUPPORTED", true, "Método ou recurso não suportado")
        -4 -> IntercomStatusInfo(-4, "ERR_NO_CALLBACK_PERMISSION", true, "Callback IContainerCallback ausente ou sem permissão")
        -5 -> IntercomStatusInfo(-5, "ERR_TIMEOUT", true, "Tempo limite esgotado")
        -6 -> IntercomStatusInfo(-6, "ERR_INVALID_STATE", true, "Estado inválido do canal/cluster")
        -7 -> IntercomStatusInfo(-7, "ERR_IO_ERROR", true, "Erro de leitura/escrita no transporte")
        -8 -> IntercomStatusInfo(-8, "ERR_VERIFY_FAILED", true, "Falha de integridade/assinatura")
        9001 -> IntercomStatusInfo(9001, "CLUSTER_ERR_9001", true, "Erro Intercom 9001 (comando inválido)")
        9002 -> IntercomStatusInfo(9002, "CLUSTER_ERR_9002", true, "Erro Intercom 9002 (subId inválido)")
        9003 -> IntercomStatusInfo(9003, "CLUSTER_ERR_9003", true, "Erro Intercom 9003 (parâmetro inválido)")
        9004 -> IntercomStatusInfo(9004, "CLUSTER_ERR_9004", true, "Erro Intercom 9004 (recurso/arquivo ausente)")
        9005 -> IntercomStatusInfo(9005, "CLUSTER_ERR_9005", true, "Erro Intercom 9005 (falha de verificação/hash)")
        9006 -> IntercomStatusInfo(9006, "CLUSTER_ERR_9006", true, "Erro Intercom 9006 (cluster ocupado)")
        9007 -> IntercomStatusInfo(9007, "CLUSTER_ERR_9007", true, "Erro Intercom 9007 (espaço insuficiente)")
        9008 -> IntercomStatusInfo(9008, "CLUSTER_ERR_9008", false, "Já ativo (sucesso idempotente)")
        9009 -> IntercomStatusInfo(9009, "CLUSTER_ERR_9009", true, "Erro Intercom 9009 (timeout interno do cluster)")
        9010 -> IntercomStatusInfo(9010, "CLUSTER_ERR_9010", true, "Operação bloqueada fora de marcha P / não suportada")
        9011 -> IntercomStatusInfo(9011, "CLUSTER_ERR_9011", true, "Erro Intercom 9011 (permissão negada no cluster)")
        9012 -> IntercomStatusInfo(9012, "CLUSTER_ERR_9012", true, "Erro Intercom 9012 (erro interno do cluster)")
        else -> {
            val err = code < 0 || code in 9001..9999
            IntercomStatusInfo(code, "STATUS_$code", err, if (err) "Código de erro $code" else "Código $code")
        }
    }
}

/** Evento capturado no buffer circular passivo do `IContainerCallback`. */
data class PassiveChannel8Event(
    val seq: Long,
    val timestampMs: Long,
    val channel: Int,
    val methodName: String,
    val intArg: Int? = null,
    val strArg: String? = null,
    val payloadSize: Int = 0,
    val payloadHex: String? = null,
    val decoded: ClusterToPadRes? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "seq" to seq,
        "timestampMs" to timestampMs,
        "channel" to channel,
        "methodName" to methodName,
        "intArg" to intArg,
        "strArg" to strArg,
        "payloadSize" to payloadSize,
        "payloadHex" to payloadHex,
        "decoded" to decoded?.toMap(),
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): PassiveChannel8Event? {
            val seq = map.long("seq") ?: return null
            val ts = map.long("timestampMs") ?: 0L
            val channel = map.int("channel") ?: -1
            val method = map.str("methodName") ?: "callback"
            return PassiveChannel8Event(
                seq = seq,
                timestampMs = ts,
                channel = channel,
                methodName = method,
                intArg = map.int("intArg"),
                strArg = map.str("strArg"),
                payloadSize = map.int("payloadSize") ?: 0,
                payloadHex = map.str("payloadHex"),
                decoded = map.obj("decoded")?.let { ClusterToPadRes.fromMap(it) },
            )
        }
    }
}

/**
 * Buffer circular passivo thread-safe (padrão: 200 eventos) conectado ao `IContainerCallback` do daemon.
 * Captura todos os pacotes recebidos no Canal 8 (e callbacks correlatos) mesmo fora de janelas de consulta.
 */
class PassiveChannel8RingBuffer(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val seqGen = AtomicLong(0L)
    private val buffer = ArrayDeque<PassiveChannel8Event>(capacity.coerceAtLeast(1))
    private val listeners = CopyOnWriteArrayList<(PassiveChannel8Event) -> Unit>()

    fun record(
        channel: Int,
        methodName: String,
        intArg: Int? = null,
        strArg: String? = null,
        payload: ByteArray? = null,
    ): PassiveChannel8Event {
        val decoded = if (payload != null && payload.isNotEmpty() && channel == IntercomFlatBufferCodec.CHANNEL_INTERCOM) {
            ClusterToPadResCodec.decode(payload)
        } else {
            null
        }
        val hex = payload?.takeIf { it.isNotEmpty() }?.let {
            IntercomFlatBufferCodec.toHex(it.copyOfRange(0, minOf(it.size, MAX_LOGGED_PAYLOAD_BYTES)))
        }
        val event = PassiveChannel8Event(
            seq = seqGen.incrementAndGet(),
            timestampMs = clockMs(),
            channel = channel,
            methodName = methodName,
            intArg = intArg,
            strArg = strArg,
            payloadSize = payload?.size ?: 0,
            payloadHex = hex,
            decoded = decoded,
        )
        synchronized(lock) {
            while (buffer.size >= capacity) {
                buffer.removeFirst()
            }
            buffer.addLast(event)
        }
        for (listener in listeners) {
            try {
                listener(event)
            } catch (_: Throwable) {
            }
        }
        return event
    }

    fun snapshot(limit: Int = capacity): List<PassiveChannel8Event> = synchronized(lock) {
        if (limit >= buffer.size) buffer.toList() else buffer.takeLast(limit.coerceAtLeast(0))
    }

    fun since(lastSeq: Long): List<PassiveChannel8Event> = synchronized(lock) {
        buffer.filter { it.seq > lastSeq }
    }

    fun latestSeq(): Long = seqGen.get()

    fun size(): Int = synchronized(lock) { buffer.size }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
    }

    /**
     * Registra uma espera bloqueante com timeout real por uma resposta `ClusterToPadRes` (`1001/subId`)
     * disparada por uma ação [triggerSend] executada já com o listener armado (evita race condition).
     */
    fun awaitQueryResponse(
        expectedSubId: Int,
        timeoutMs: Long,
        triggerSend: () -> Unit,
    ): PassiveChannel8Event? {
        val latch = CountDownLatch(1)
        val matched = AtomicReference<PassiveChannel8Event?>(null)
        val listener: (PassiveChannel8Event) -> Unit = { event ->
            val dec = event.decoded
            if (event.channel == IntercomFlatBufferCodec.CHANNEL_INTERCOM &&
                dec != null &&
                dec.cmdId == IntercomFlatBufferCodec.CMD_QUERY_RESPOND &&
                dec.subId == expectedSubId
            ) {
                if (matched.compareAndSet(null, event)) {
                    latch.countDown()
                }
            }
        }
        listeners.add(listener)
        return try {
            triggerSend()
            latch.await(timeoutMs.coerceAtLeast(50L), TimeUnit.MILLISECONDS)
            matched.get()
        } finally {
            listeners.remove(listener)
        }
    }

    /**
     * Aguarda com timeout real uma resposta `ClusterToPadRes` de `CMDID_5_SET_TRANSLATE_RESPOND` (`cmdId=1005`).
     */
    fun awaitSetTranslateResponse(
        timeoutMs: Long,
        triggerSend: () -> Unit,
    ): PassiveChannel8Event? {
        val latch = CountDownLatch(1)
        val matched = AtomicReference<PassiveChannel8Event?>(null)
        val listener: (PassiveChannel8Event) -> Unit = { event ->
            val dec = event.decoded
            if (event.channel == IntercomFlatBufferCodec.CHANNEL_INTERCOM &&
                dec != null &&
                dec.cmdId == IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND
            ) {
                if (matched.compareAndSet(null, event)) {
                    latch.countDown()
                }
            }
        }
        listeners.add(listener)
        return try {
            triggerSend()
            latch.await(timeoutMs.coerceAtLeast(50L), TimeUnit.MILLISECONDS)
            matched.get()
        } finally {
            listeners.remove(listener)
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 200
        private const val MAX_LOGGED_PAYLOAD_BYTES = 256
    }
}
