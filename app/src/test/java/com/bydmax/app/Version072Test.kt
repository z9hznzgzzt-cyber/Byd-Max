package com.bydmax.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Version072Test {
    private lateinit var context: Context
    private val rule = AutomationPlan(name = "Casa", trigger = AutomationStep(AutomationKind.ENTER_PARK),
        conditions = listOf(AutomationStep(AutomationKind.BATTERY, 45, op = "<="), AutomationStep(AutomationKind.DOOR, 0)),
        effects = listOf(AutomationStep(AutomationKind.NOTICE, text = "Carregar"), AutomationStep(AutomationKind.WINDOW, 2, 0)), ask = true)

    @Test fun newDefaultsAndStoredFlags() {
        assertTrue(rule.enabled)
        assertFalse(rule.dry)
        val old = rule.copy(enabled = false, dry = true)
        assertEquals(old, AutomationPlan.decode(old.row(), emptyList()))
        val light = AutomationStep(AutomationKind.LIGHT_OFF)
        assertTrue(light.valid() && light.copy(value = 2).valid())
        assertFalse(light.copy(value = 3).valid())
        assertEquals(light, AutomationStep.read(light.json().put("value", 0)))
    }

    @Test fun localAppsWhileMovingStillBlockSimulationAndInactiveSessions() {
        val engine = LocalAutomationEngine.shared(context)
        val moving = LocalAutomationEngine.TelemetryState(false, 4.0, 60.0, 0)
        val demo = LocalAutomationEngine.TelemetryState(true, null, null, 0)
        for (kind in listOf(AutomationKind.OPEN, AutomationKind.RADIO, AutomationKind.BLUETOOTH)) {
            assertEquals(SafetyGate.Decision.ALLOWED, engine.decision(kind, moving, true))
            assertEquals(SafetyGate.Decision.SIMULATION, engine.decision(kind, demo, false))
            assertEquals(SafetyGate.Decision.DENIED, engine.decision(kind, moving, false))
            assertEquals(kind != AutomationKind.OPEN, AutomationStep(kind).valid())
        }
        assertEquals(SafetyGate.Decision.PARK_REQUIRED, engine.decision(AutomationKind.LIGHT_OFF, moving, true))
    }

    @Test fun gpsAgeBoundary() {
        val fix = android.location.Location("gps").apply { accuracy = 12f; elapsedRealtimeNanos = 1L }
        assertTrue(validGps(fix, 60_000_000_001L))
        assertFalse(validGps(fix, 60_000_000_002L))
        assertFalse(validGps(fix, 0L))
    }

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("bydmax.db")
    }

    @Test fun migrationPreservesLegacyRowsLogsAndDuplicateNames() {
        context.openOrCreateDatabase("bydmax.db", 0, null).use { old ->
            BydMaxDatabase(context).use { it.onUpgrade(old, 3, 5) }
            repeat(2) {
                old.execSQL("INSERT INTO automation_rules(name,trigger_type,action_type,action_value," +
                    "enabled,dry_run,cooldown_sec,last_triggered_at) VALUES " +
                    "('Casa','ENTER_PARK','WINDOWS_CLOSE_ALL',2,1,0,90,4321)")
            }
            old.execSQL("INSERT INTO automation_log(ts,rule_id,trigger_summary,action_summary,result) " +
                "VALUES (1,1,'P','vidros','ok')")
            old.version = 5
        }
        BydMaxDatabase(context).use { helper ->
            val db = AutomationStore(context, helper)
            assertEquals(6, helper.readableDatabase.version)
            assertEquals(2, db.listRules().size)
            val row = db.listRules().first()
            assertEquals(4321L, row.lastTriggeredAt)
            assertEquals("ok", db.listLogs(1).single().result)
            val p = AutomationPlan.decode(row, emptyList())
            assertEquals(AutomationStep(AutomationKind.WINDOW, 2, 0), p.effects.single())
            assertTrue(p.enabled && !p.dry && !p.ask && !p.any && p.conditions.isEmpty())
            assertEquals(90, p.cooldown)
            db.saveRule(p.copy(name = "Garagem").row())
            assertEquals(4321L, db.listRules().first().lastTriggeredAt)
        }
    }

    @Test fun nameAndStructuredRoundTrip() {
        BydMaxDatabase(context).use { helper ->
            val db = AutomationStore(context, helper)
            val id = db.saveRule(rule.row())
            assertThrows(IllegalArgumentException::class.java) { db.saveRule(rule.copy(name = " CASA ").row()) }
            assertThrows(IllegalArgumentException::class.java) { rule.copy(name = "  ").row() }
            assertThrows(IllegalArgumentException::class.java) { rule.copy(trigger = null).row() }
            assertThrows(IllegalArgumentException::class.java) { rule.copy(effects = emptyList()).row() }
            val p = rule.copy(id = id)
            assertEquals(p, AutomationPlan.decode(db.listRules().single(), emptyList()))
            assertFalse(p.matches { it.kind == AutomationKind.BATTERY })
            assertTrue(p.matches { true })
            db.saveRule(p.copy(any = true, name = " casa ").row())
            val or = AutomationPlan.decode(db.listRules().single(), emptyList())
            assertTrue(or.matches { it.kind == AutomationKind.DOOR })
            assertFalse(or.matches { false })
            assertTrue(or.copy(conditions = emptyList()).matches { false })
            assertTrue(or.conditions.first().compare(45.0))
            assertFalse(or.conditions.first().compare(45.1))
        }
    }

    @Test fun engineEvaluatesOneEdgeWithAndOrAndRunsInOrder() {
        BydMaxDatabase(context).use { helper ->
            val db = AutomationStore(context, helper)
            db.setMasterEnabled(true)
            val actions = mutableListOf<Int>()
            var now = 0L
            val engine = LocalAutomationEngine(db, LocalAutomationEngine.ActionExecutor { _, n ->
                actions.add(n)
                "ok"
            }, null, EffectQueue({ now }, { now += it }))
            val p = rule.copy(enabled = true, ask = false, dry = false,
                conditions = listOf(AutomationStep(AutomationKind.ENTER_PARK), AutomationStep(AutomationKind.BATTERY, 20, op = "<")),
                effects = listOf(AutomationStep(AutomationKind.ADB_BRIGHTNESS, 25), AutomationStep(AutomationKind.ADB_BRIGHTNESS, 70)))
            val id = db.saveRule(p.row())
            val driving = LocalAutomationEngine.TelemetryState(false, 4.0, 10.0, 0)
            val stopped = LocalAutomationEngine.TelemetryState(false, 1.0, 0.0, 0)
            engine.onTelemetry(driving, 1000)
            assertTrue(engine.onTelemetry(stopped, 2000).isEmpty())
            db.saveRule(p.copy(id = id, any = true).row())
            engine.onTelemetry(driving, 3000)
            assertEquals(2, engine.onTelemetry(stopped, 4000).size)
            assertTrue(engine.onTelemetry(stopped, 5000).isEmpty())
            assertEquals(listOf(25, 70), actions)
            assertEquals(2000L, now)
            db.setMasterEnabled(false)
        }
    }

    @Test fun queueWaitsTwoSecondsAfterCompletionIncludingAcrossRuns() {
        var elapsed = 0L
        val q = EffectQueue({ elapsed }, { elapsed += it })
        val seen = mutableListOf<Pair<AutomationKind, Long>>()
        repeat(2) {
            q.run(rule.effects) {
                seen.add(it.kind to elapsed)
                elapsed += 250
            }
        }
        assertEquals(listOf(AutomationKind.NOTICE to 0L, AutomationKind.WINDOW to 2250L,
            AutomationKind.NOTICE to 4500L, AutomationKind.WINDOW to 6750L), seen)
    }
}
