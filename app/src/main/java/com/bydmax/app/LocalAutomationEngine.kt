package com.bydmax.app

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.*
import com.bydmax.app.VehicleSignalCatalog as Signal
import com.bydmax.app.SafetyGate.Decision

/** A fila de comandos nunca bloqueia a atualização da telemetria. */
internal class EffectQueue(private val clock: () -> Long = SystemClock::elapsedRealtime,
                           private val waitMs: (Long) -> Unit = Thread::sleep) {
    private var next = 0L
    @Synchronized fun run(items: List<AutomationStep>, execute: (AutomationStep) -> Unit) {
        for (step in items) {
            val pause = next - clock()
            if (pause > 0) waitMs(pause)
            try { execute(step) } finally { next = clock() + 2000 }
        }
    }
}

internal class LocalAutomationEngine(
    private val db: AutomationStore, private val executor: ActionExecutor?, private val app: android.app.Application?,
    private val queue: EffectQueue = EffectQueue()
) {
    constructor(store: AutomationStore, executor: ActionExecutor) : this(store, executor, null)

    enum class TriggerType { ENTER_PARK, SESSION_START_PARK, ENTER_SAFE_ZONE, EXIT_SAFE_ZONE }
    enum class ActionType { WINDOWS_CLOSE_ALL, WINDOWS_HALF_ALL, ADB_BRIGHTNESS, ROTATION, REGEN, SOC_TARGET }
    fun interface ActionExecutor { fun execute(action: ActionType, value: Int): String }
    class TelemetryState(val demo: Boolean, val gear: Double?, val speed: Double?, val ageNs: Long) {
        fun gate() = SafetyGate.bodywork(demo, true, gear, speed, ageNs)
    }

    companion object {
        private var instance: LocalAutomationEngine? = null
        @JvmStatic @Synchronized fun shared(context: Context): LocalAutomationEngine =
            instance ?: LocalAutomationEngine(AutomationStore(context.applicationContext), null,
                context.applicationContext as android.app.Application).also { instance = it }

        @JvmStatic fun hysteresisMeters(radius: Double) = max(25.0, radius * .20)
        @JvmStatic fun distanceMeters(lat: Double, lng: Double, otherLat: Double, otherLng: Double): Double {
            val a = sin(Math.toRadians(otherLat - lat) / 2).pow(2) +
                cos(Math.toRadians(lat)) * cos(Math.toRadians(otherLat)) *
                sin(Math.toRadians(otherLng - lng) / 2).pow(2)
            return 12742000 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }
    }

    private val inputs = Executors.newSingleThreadExecutor()
    private val outputs = Executors.newSingleThreadExecutor()
    private val edges = mutableMapOf<Pair<Long, AutomationStep>, Boolean>()
    private val inside = mutableMapOf<AutomationStep, Boolean>()
    private var parked: Boolean? = null
    private var started = false
    private var gpsAt = -1L
    @Volatile private var snapshot: VehicleSnapshot? = null
    private var state = TelemetryState(true, null, null, Long.MAX_VALUE)
    private val controller get() = VehicleCommandController.shared
    fun store() = db

    fun dispatchVehicleSnapshot(v: VehicleSnapshot?, demo: Boolean) {
        snapshot = if (demo) null else v
        inputs.execute {
            if (v == null || demo || controller.demo) {
                parked = null
                started = false
                edges.clear()
                inside.clear()
            } else onTelemetry(telemetry(v), System.currentTimeMillis())
        }
    }

    private fun telemetry(v: VehicleSnapshot?): TelemetryState {
        val samples = listOf(v?.readings?.get(Signal.GEAR), v?.readings?.get(Signal.SPEED))
        val age = if (samples.any { it == null || it.source == null || it.source == SignalValue.Source.DEMO ||
                it.status != SignalValue.Status.VALID || it.startNanos <= 0 } ||
            samples.first()?.connectionGenerationId != samples.last()?.connectionGenerationId) Long.MAX_VALUE
        else SystemClock.elapsedRealtimeNanos() - samples.minOf { it!!.startNanos }
        return TelemetryState(controller.demo, v?.gear, v?.speed, age)
    }

    fun dispatchGpsFix(lat: Double, lng: Double) {
        inputs.execute { if (!controller.demo) onGpsFix(lat, lng, telemetry(snapshot), System.currentTimeMillis()) }
    }

    fun onTelemetry(s: TelemetryState, now: Long): List<String> {
        state = s
        if (s.demo) return emptyList()
        val inP = s.gate() == Decision.ALLOWED
        val session = !started && inP
        val entry = parked == false && inP
        if (inP) started = true
        if (s.gate() != Decision.INVALID) parked = inP
        return evaluate(s, now) { p, step ->
            when (step.kind) {
                AutomationKind.SESSION_START_PARK -> session
                AutomationKind.ENTER_PARK -> entry
                AutomationKind.LOCATION -> false
                else -> edge(p, step, test(step, s))
            }
        }
    }

    private fun edge(plan: AutomationPlan, step: AutomationStep, value: Boolean?): Boolean {
        if (value == null) return false
        return edges.put(plan.id to step, value) == false && value
    }

    fun onGpsFix(lat: Double, lng: Double, s: TelemetryState?, now: Long): List<String> {
        if (s != null) state = s
        if (state.demo || !db.isMasterEnabled || lat !in -90.0..90.0 || lng !in -180.0..180.0) return emptyList()
        gpsAt = SystemClock.elapsedRealtime()
        val zones = db.activeZones()
        val changed = mutableSetOf<AutomationStep>()
        fun update(step: AutomationStep) {
            val was = inside[step]
            val radius = step.radius.toDouble()
            val margin = if (step.zone != null) hysteresisMeters(radius) else max(2.0, radius * .2)
            val current = distanceMeters(lat, lng, step.lat!!, step.lng!!) <=
                radius + if (was == true) margin else 0.0
            inside[step] = current
            if (was != null && current != was) changed.add(step)
        }
        for (z in zones) update(AutomationStep(AutomationKind.LOCATION, lat = z.lat, lng = z.lng,
            radius = z.radiusM.roundToInt(), zone = z.id))
        return evaluate(state, now) { p, step ->
            for (point in p.conditions + step) {
                if (point.kind == AutomationKind.LOCATION && point.zone == null) update(point)
            }
            if (step.kind != AutomationKind.LOCATION) false
            else if (step.zone == null) edge(p, step, test(step, state))
            else changed.any { it.zone != null && (step.zone == 0L || step.zone == it.zone) &&
                inside[it] == (step.value == 0) }
        }
    }

    private fun test(step: AutomationStep, s: TelemetryState): Boolean? {
        return when (step.kind) {
            AutomationKind.ENTER_PARK -> s.gate() == Decision.ALLOWED
            AutomationKind.LOCATION -> if (gpsAt < 0 || SystemClock.elapsedRealtime() - gpsAt > 15000) null
                else inside[step]?.let { it == (step.value == 0) }
            else -> {
                val v = snapshot ?: return null
                if (step.grouped || step.kind == AutomationKind.LIGHT) return step.evaluateSignals { v.value(it) }
                val n = if (step.kind == AutomationKind.BATTERY) v.battery else step.signal()?.let { v.value(it) }
                n?.takeIf { it.isFinite() && !VehicleCapabilities.absent(it) && it >= 0 }?.let(step::compare)
            }
        }
    }

    fun evaluateTrigger(trigger: TriggerType, zoneId: Long?, summary: String, s: TelemetryState, now: Long) =
        evaluate(s, now, summary) { _, step ->
            if (step.kind == AutomationKind.LOCATION) step.zone == zoneId &&
                trigger == (if (step.value == 0) TriggerType.ENTER_SAFE_ZONE else TriggerType.EXIT_SAFE_ZONE)
            else step.kind.name == trigger.name
        }

    private var revision = -1L
    private var plans = emptyList<Pair<AutomationPlan, Long>>()

    private fun enabledPlans(): List<Pair<AutomationPlan, Long>> {
        val current = db.revision.get()
        if (revision != current) {
            val zones by lazy { db.listZones() }
            plans = db.listRules().filter { it.enabled }.mapNotNull { row ->
                runCatching {
                    AutomationPlan.decode(row, if (row.zoneId != null) zones else emptyList()) to row.lastTriggeredAt
                }.onFailure {
                    db.appendLog(System.currentTimeMillis(), row.id, "Leitura", row.name, "Regra inválida")
                }.getOrNull()
            }
            edges.keys.retainAll(plans.map { it.first.id to it.first.trigger!! }.toSet())
            revision = current
        }
        return plans
    }

    private fun evaluate(s: TelemetryState, now: Long, summary: String? = null,
                         fired: (AutomationPlan, AutomationStep) -> Boolean): List<String> {
        if (!db.isMasterEnabled) {
            edges.clear()
            inside.clear()
            gpsAt = -1L
            return emptyList()
        }
        val results = mutableListOf<String>()
        for ((p, last) in enabledPlans()) {
            if (!p.permitted(app?.let { ValetManager.shared(it).isActive } == true)) continue
            val trigger = p.trigger!!
            if (!fired(p, trigger) || !p.matches { test(it, s) == true }) continue
            if (last > 0 && now - last < p.cooldown * 1000L) continue
            val source = summary ?: trigger.summary()
            val epoch = controller.epoch()
            if (app == null) {
                queue.run(p.effects) { step ->
                    val outcome = perform(p, step, s, epoch) { true }
                    if (!outcome.startsWith("BLOQUEADO")) db.updateRuleLastTriggered(p.id, now)
                    db.appendLog(now, p.id, source, p.name + " · " + step.summary(), outcome)
                    results.add(outcome)
                }
            } else {
                db.updateRuleLastTriggered(p.id, now)
                if (!p.ask) submit(p, source, epoch, false)
                else AutomationAlerts.ask(app, p.name) { ok ->
                    inputs.execute {
                        if (ok && p.matches { test(it, telemetry(snapshot)) == true })
                            submit(p, source, epoch, false)
                        else db.appendLog(System.currentTimeMillis(), p.id, source, p.name, "Ignorada")
                    }
                }
            }
        }
        return results
    }

    fun play(p: AutomationPlan, fix: android.location.Location?) {
        val context = app ?: return
        val epoch = controller.epoch()
        inputs.execute {
            val s = telemetry(snapshot)
            val failed = p.failures { step ->
                if (step.kind != AutomationKind.LOCATION) test(step, s) == true
                else if (fix == null || !validGps(fix, SystemClock.elapsedRealtimeNanos()) ||
                    step.lat == null || step.lng == null) false
                else (distanceMeters(fix.latitude, fix.longitude, step.lat, step.lng) <= step.radius) == (step.value == 0)
            }
            val reason = when {
                !p.permitted(ValetManager.shared(context).isActive) -> "Bloqueada no Modo Valet"
                failed.isNotEmpty() -> "Condição não atendida: " + failed.joinToString(" · ") { it.summary(true) }
                else -> null
            }
            if (reason == null) submit(p, "Ativação manual", epoch, true)
            else {
                db.appendLog(System.currentTimeMillis(), p.id.takeIf { it > 0 }, "Ativação manual", p.name, reason)
                AutomationAlerts.toast(context, reason)
            }
        }
    }

    private fun submit(p: AutomationPlan, source: String, epoch: Long, manual: Boolean) {
        val context = app ?: return
        outputs.execute {
            fun active(): Boolean {
                if (controller.demo || controller.epoch() != epoch) return false
                val valet = ValetManager.shared(context).isActive
                if (!p.permitted(valet)) return false
                if (manual && !valet) return true
                if (!manual && !db.isMasterEnabled) return false
                val row = db.listRules().find { it.id == p.id && it.enabled } ?: return false
                return runCatching { AutomationPlan.decode(row, db.listZones()) == p }.getOrDefault(false)
            }
            queue.run(p.effects) { step ->
                val outcome = perform(p, step, telemetry(snapshot), epoch, ::active)
                val title = step.summary()
                db.appendLog(System.currentTimeMillis(), p.id.takeIf { it > 0 },
                    source, "${p.name} · $title", outcome)
                AutomationAlerts.result(context, step, outcome, manual, p.dry)
            }
        }
    }

    fun decision(kind: AutomationKind, s: TelemetryState, active: Boolean): Decision = when {
        !active && !s.demo -> Decision.DENIED
        kind.mediaSource || kind in listOf(AutomationKind.OPEN, AutomationKind.NOTICE,
            AutomationKind.PLAY, AutomationKind.VOLUME, AutomationKind.ADB_BRIGHTNESS) ->
            SafetyGate.automationLocal(s.demo)
        else -> s.gate()
    }

    private fun perform(p: AutomationPlan, step: AutomationStep, s: TelemetryState, epoch: Long, active: () -> Boolean): String {
        try {
            require(step.kind.effect && step.valid()) { "Efeito inválido" }
            val gate = decision(step.kind, s, active())
            if (gate != Decision.ALLOWED) return "BLOQUEADO pelo SafetyGate · ${gate.message}"
            if (p.dry) return "DRY-RUN · simulado"
            val detail = if (executor != null) {
                val type = if (step.kind == AutomationKind.WINDOW) {
                    if (step.value == 2) ActionType.WINDOWS_CLOSE_ALL else ActionType.WINDOWS_HALF_ALL
                } else ActionType.valueOf(step.kind.name)
                executor.execute(type, step.value)
            } else AutomationCommands.execute(app!!, step, epoch, active)
            return "EXECUTADO · Sucesso · $detail"
        } catch (_: UnsupportedOperationException) {
            return "Não suportado neste veículo"
        } catch (e: BydCommandPort.Blocked) {
            return "BLOQUEADO pelo SafetyGate · ${e.message}"
        } catch (e: Exception) {
            return "Erro · ${e.cause?.message ?: e.message ?: e.javaClass.simpleName}"
        } catch (e: LinkageError) {
            return "Erro · ${e.javaClass.simpleName}"
        }
    }
}
