package com.bydmax.app

import org.json.JSONArray
import org.json.JSONObject
import com.bydmax.app.VehicleSignalCatalog as Signal
import com.bydmax.app.AutomationStore.AutomationRule as Row

internal enum class AutomationKind(val group: String, val title: String, val range: IntRange = 0..0,
                         val options: Map<Int, String> = emptyMap()) {
    ENTER_PARK("Energia", "Entrada em P (0 km/h)"),
    SESSION_START_PARK("Energia", "Início da sessão em P"),
    LOCATION("Localização", "Localização", 0..1),
    BATTERY("Energia", "Bateria (%)", 0..100),
    WINDOW_LEVEL("Vidros", "Abertura (%)", 0..100),
    LOCKED("Travas", "Travas", 0..1, mapOf(0 to "Destravadas", 1 to "Travadas")),
    DOOR("Portas", "Porta", 0..1, mapOf(0 to "Fechada", 1 to "Aberta")),
    LIGHT("Luzes", "Faróis", 1..4, mapOf(1 to "Apagados", 2 to "Automático", 3 to "Lanternas", 4 to "Baixo")),
    AC("Climatização", "Ar-condicionado", 0..1, mapOf(0 to "Desligado", 1 to "Ligado")),
    TEMP("Climatização", "Temperatura (°C)", 17..32),
    FAN("Climatização", "Ventilação", 1..7),
    ENERGY("Modo de energia", "Modo de energia", 1..3, mapOf(3 to "HEV", 1 to "EV", 2 to "Só EV")),
    REGEN("Energia", "Regeneração", 2..3, mapOf(2 to "Padrão", 3 to "Alta")),
    DRIVE("Energia", "Condução", 0..2, mapOf(0 to "Eco", 1 to "Normal", 2 to "Sport")),
    WINDOW("Vidros", "Vidro", 1..4, mapOf(1 to "Abrir", 4 to "Meio", 2 to "Fechar")),
    LOCK("Travas", "Travas", 0..1, mapOf(0 to "Destravar", 1 to "Travar")),
    TRUNK("Portas", "Porta-malas", 0..2, mapOf(1 to "Abrir", 0 to "Fechar", 2 to "Alternar")),
    MOVE_DOOR("Portas", "Portas elétricas", 0..1, mapOf(1 to "Abrir", 0 to "Fechar")),
    LIGHT_OFF("Luzes", "Luzes internas", 1..2, mapOf(1 to "Desligar", 2 to "Ligar")),
    SOC_TARGET("Energia", "Meta de bateria (%)", 25..70),
    ROTATION("Tela", "Rotação", 1..2, mapOf(1 to "Horizontal", 2 to "Vertical")),
    ADB_BRIGHTNESS("Tela", "Brilho", 1..255),
    VOLUME("Mídia", "Volume (%)", 0..100),
    PLAY("Mídia", "Play/Pause", 0..2, mapOf(0 to "Play", 1 to "Pause", 2 to "Alternar")),
    MEDIA_MODE("Mídia", "Alterar modo", 0..1, mapOf(0 to "Alterar", 1 to "Abrir")),
    OPEN("Apps", "Abrir"),
    CLOSE("Apps", "Fechar"),
    NOTICE("Notificação", "Notificação");

    val comparison get() = this in listOf(BATTERY, WINDOW_LEVEL, TEMP, FAN)
    val mediaSource get() = this == MEDIA_MODE
    val app get() = this in listOf(OPEN, CLOSE)
    val effect get() = this !in setOf(ENTER_PARK, SESSION_START_PARK, LOCATION, BATTERY, WINDOW_LEVEL, LOCKED, DOOR, LIGHT)
    val event get() = !effect || this in setOf(AC, TEMP, FAN, ENERGY, REGEN)
}

internal data class AutomationStep(
    val kind: AutomationKind, val value: Int = kind.range.first, val area: Int = 1,
    val op: String = "=", val text: String = "", val label: String = "",
    val lat: Double? = null, val lng: Double? = null, val radius: Int = 50,
    val zone: Long? = null
) {
    fun valid() = value in kind.range && (kind.options.isEmpty() || value in kind.options) &&
        op in listOf("=", "<", ">", "<=", ">=") && (kind.comparison || op == "=") &&
        when (kind) {
            AutomationKind.WINDOW -> area in 0..4
            AutomationKind.WINDOW_LEVEL -> area in 0..4
            AutomationKind.DOOR -> area in 0..4 || area == 6
            AutomationKind.MOVE_DOOR -> area in 1..4
            AutomationKind.MEDIA_MODE -> text.isNotBlank()
            AutomationKind.NOTICE -> text.isNotBlank()
            AutomationKind.LOCATION -> zone != null || (lat != null && lat in -90.0..90.0 &&
                lng != null && lng in -180.0..180.0 && radius in 10..100)
            else -> !kind.app || text.isNotBlank()
        }

    fun locationLabel(mode: Int, condition: Boolean) = if (condition)
        listOf("Está no local", "Não está no local")[mode]
    else listOf("Ao chegar no local", "Ao sair do local")[mode]

    fun summary(condition: Boolean = false): String {
        val target = when (area) { 0 -> "Todos"; 6 -> "Porta-malas"; else -> area.toString() }
        val choice = kind.options[value]
        return when (kind) {
            AutomationKind.LOCATION -> locationLabel(value, condition) +
                if (zone != null) " · $label" else " · $radius m ($lat, $lng)"
            AutomationKind.NOTICE -> text
            AutomationKind.DOOR -> if (area != 0) "Porta · $target · $choice" else
                if (value == 0) "Todas as portas · Fechadas" else "Qualquer porta · Aberta"
            AutomationKind.MEDIA_MODE -> "$choice · ${label.ifBlank { text }}"
            AutomationKind.WINDOW, AutomationKind.MOVE_DOOR -> "${kind.title} · $target · $choice"
            AutomationKind.WINDOW_LEVEL -> if (area == 0) "Todos os vidros $op $value%" else "Vidro $area $op $value%"
            else -> when {
                kind.app -> "${kind.title} $label"
                choice != null -> "${kind.title} · $choice"
                kind.range.first != kind.range.last -> "${kind.title} $op $value"
                else -> kind.title
            }
        }
    }

    val grouped get() = area == 0 && kind in listOf(AutomationKind.DOOR, AutomationKind.WINDOW_LEVEL)

    fun evaluateSignals(read: (Signal) -> Double?): Boolean? {
        if (grouped) {
            val states = (1..4).map { read(copy(area = it).signal()!!) }
            if (kind == AutomationKind.DOOR && value == 1 && states.contains(1.0)) return true
            if (states.any { it == null }) return null
            return states.all { compare(it!!) }
        }
        if (kind == AutomationKind.LIGHT) {
            val selector = read(Signal.SELECTOR) ?: when {
                read(Signal.LOW) == 1.0 -> 4.0
                read(Signal.SIDE) == 1.0 -> 3.0
                read(Signal.LOW) == 0.0 && read(Signal.SIDE) == 0.0 -> 1.0
                else -> return null
            }
            return compare(selector)
        }
        return signal()?.let(read)?.let(::compare)
    }

    fun signal(): Signal? = when (kind) {
        AutomationKind.WINDOW_LEVEL -> if (area == 0) null else Signal.valueOf("WINDOW$area")
        AutomationKind.DOOR -> if (area == 0) null else if (area == 6) Signal.BOOT else Signal.valueOf("DOOR$area")
        AutomationKind.LOCKED -> Signal.LOCK_STATUS
        AutomationKind.LIGHT -> Signal.SELECTOR
        AutomationKind.AC -> Signal.AC
        AutomationKind.TEMP -> Signal.LEFT
        AutomationKind.FAN -> Signal.WIND
        AutomationKind.ENERGY -> Signal.ENERGY
        AutomationKind.REGEN -> Signal.REGEN
        else -> null
    }

    fun compare(n: Double) = when (op) {
        "<" -> n < value
        "<=" -> n <= value
        ">" -> n > value
        ">=" -> n >= value
        else -> n == value.toDouble()
    }

    fun json(): JSONObject = JSONObject().put("kind", kind.name).put("value", value)
        .put("area", area).put("op", op).put("text", text).put("label", label)
        .put("lat", lat).put("lng", lng).put("radius", radius).put("zone", zone)

    companion object {
        fun read(j: JSONObject): AutomationStep {
            val raw = j.getString("kind")
            if (raw == "RADIO" || raw == "BLUETOOTH") {
                val pkg = j.optString("text")
                val source = if (raw == "RADIO") "Rádio" else "Bluetooth"
                return AutomationStep(AutomationKind.MEDIA_MODE, if (pkg.isBlank()) 0 else 1,
                    text = pkg.ifBlank { source }, label = j.optString("label").ifBlank { source })
            }
            val kind = if (raw == "MOVE_DOOR" && j.getInt("area") == 6) AutomationKind.TRUNK
                else AutomationKind.valueOf(raw)
            val value = j.getInt("value")
            // A primeira versão salvava zero para a chamada sem argumentos.
            return AutomationStep(kind, if (kind == AutomationKind.LIGHT_OFF && value == 0) 1 else value,
            j.getInt("area"), j.getString("op"), j.optString("text"), j.optString("label"),
            if (j.has("lat")) j.getDouble("lat") else null,
            if (j.has("lng")) j.getDouble("lng") else null, j.optInt("radius", 50).coerceAtMost(100),
            if (j.has("zone")) j.getLong("zone") else null)
        }
    }
}

internal data class AutomationPlan(
    val id: Long = 0, val name: String = "", val trigger: AutomationStep? = null,
    val conditions: List<AutomationStep> = emptyList(), val any: Boolean = false,
    val effects: List<AutomationStep> = emptyList(), val dry: Boolean = false, val enabled: Boolean = true,
    val cooldown: Int = 60, val ask: Boolean = false, val allowInValet: Boolean = false
) {
    fun permitted(valet: Boolean) = !valet || (enabled && allowInValet)

    fun failures(test: (AutomationStep) -> Boolean): List<AutomationStep> {
        val failed = conditions.filterNot(test)
        return if (any && failed.size < conditions.size) emptyList() else failed
    }

    fun matches(test: (AutomationStep) -> Boolean) = conditions.isEmpty() ||
        if (any) conditions.any(test) else conditions.all(test)

    fun conflict(): String? = when {
        trigger in conditions -> "O gatilho não pode repetir uma condição."
        conditions.distinct().size != conditions.size -> "Essa condição já foi adicionada."
        else -> null
    }

    fun row(): Row {
        conflict()?.let { throw IllegalArgumentException(it) }
        require(name.isNotBlank()) { "Nome da automação obrigatório" }
        require(trigger != null && trigger.kind.event && trigger.valid()) { "Escolha um gatilho" }
        require(conditions.all { it.kind.event && it.valid() && it.kind != AutomationKind.SESSION_START_PARK })
        require(effects.isNotEmpty() && effects.all { it.kind.effect && it.valid() }) { "Escolha um efeito válido" }
        fun encode(items: List<AutomationStep>) = JSONArray(items.map { it.json() }).toString()
        return Row(id, name.trim(), trigger.kind.name, trigger.zone?.takeIf { it > 0 }, effects.first().kind.name,
            effects.first().value, dry, enabled, cooldown, 0, trigger.json().toString(),
            encode(conditions), if (any) "OR" else "AND", encode(effects), ask, allowInValet)
    }

    companion object {
        fun decode(r: Row, zones: List<AutomationStore.SafeZone>): AutomationPlan {
            fun steps(raw: String) = JSONArray(raw).let { a -> List(a.length()) { AutomationStep.read(a.getJSONObject(it)) } }
            val legacy = r.triggerJson == null && r.actionsJson == null
            val trigger = if (!legacy) AutomationStep.read(JSONObject(r.triggerJson)) else when (r.triggerType) {
                "ENTER_SAFE_ZONE", "EXIT_SAFE_ZONE" -> AutomationStep(AutomationKind.LOCATION,
                    if (r.triggerType.startsWith("EXIT")) 1 else 0, zone = r.zoneId ?: 0L,
                    label = zones.find { it.id == r.zoneId }?.name ?: "Qualquer local ativo")
                else -> AutomationStep(AutomationKind.valueOf(r.triggerType))
            }
            val effects = if (!legacy) steps(r.actionsJson) else listOf(when (r.actionType) {
                "WINDOWS_CLOSE_ALL" -> AutomationStep(AutomationKind.WINDOW, 2, 0).also { require(r.actionValue == 2) }
                "WINDOWS_HALF_ALL" -> AutomationStep(AutomationKind.WINDOW, 4, 0).also { require(r.actionValue == 4) }
                else -> AutomationStep(AutomationKind.valueOf(r.actionType), r.actionValue)
            })
            require(r.conditionLogic in listOf("AND", "OR"))
            return AutomationPlan(r.id, r.name, trigger, steps(r.conditionsJson), r.conditionLogic == "OR",
                effects, r.dryRun, r.enabled, r.cooldownSec, r.askBeforeRun, r.allowInValet).also { it.row() }
        }
    }
}
