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
        for (kind in listOf(AutomationKind.OPEN, AutomationKind.MEDIA_MODE)) {
            assertEquals(SafetyGate.Decision.ALLOWED, engine.decision(kind, moving, true))
            assertEquals(SafetyGate.Decision.SIMULATION, engine.decision(kind, demo, false))
            assertEquals(SafetyGate.Decision.DENIED, engine.decision(kind, moving, false))
            assertTrue(AutomationStep(kind, text = "Spotify").valid())
        }
        assertEquals(SafetyGate.Decision.PARK_REQUIRED, engine.decision(AutomationKind.LIGHT_OFF, moving, true))
    }

    @Test fun gpsAgeBoundary() {
        val fix = android.location.Location("gps").apply { accuracy = 12f; elapsedRealtimeNanos = 1L }
        assertTrue(validGps(fix, 60_000_000_001L))
        assertFalse(validGps(fix, 60_000_000_002L))
        assertFalse(validGps(fix, 0L))
    }

    @Test fun themeAndConflicts() {
        val type = com.bydmax.app.ui.theme.DashboardMaterialTypography
        for (style in listOf(type.h5, type.body2, type.button))
            assertEquals(androidx.compose.ui.graphics.Color.Unspecified, style.color)
        val window = AutomationStep(AutomationKind.WINDOW_LEVEL, 16, 4)
        assertThrows(IllegalArgumentException::class.java) { rule.copy(conditions = listOf(window, window)).row() }
        assertThrows(IllegalArgumentException::class.java) {
            rule.copy(trigger = window, conditions = listOf(window)).row()
        }
    }

    @Test fun groupsAndLights() {
        val w = AutomationStep(AutomationKind.WINDOW_LEVEL, 16, 0, ">=")
        val d = AutomationStep(AutomationKind.DOOR, 0, 0)
        assertTrue(w.valid() && d.valid())
        assertEquals(true, w.evaluateSignals { 16.0 })
        assertEquals(false, w.evaluateSignals { if (it == VehicleSignalCatalog.WINDOW4) 15.0 else 17.0 })
        assertEquals(true, d.evaluateSignals { 0.0 })
        assertEquals(false, d.evaluateSignals { 1.0 })
        assertEquals(true, d.copy(value = 1).evaluateSignals { if (it == VehicleSignalCatalog.DOOR2) 1.0 else null })
        assertEquals(true, AutomationStep(AutomationKind.LIGHT, 4).evaluateSignals {
            if (it == VehicleSignalCatalog.LOW) 1.0 else null
        })
    }

    @Test fun trunkAndRadius() {
        for (n in 0..1) {
            assertEquals(n, AutomationCommands.trunkCommand(n, null))
            assertEquals(1 - n, AutomationCommands.trunkCommand(2, n.toDouble()))
        }
        assertThrows(IllegalStateException::class.java) { AutomationCommands.trunkCommand(2, null) }
        val old = AutomationStep(AutomationKind.MOVE_DOOR, 1, 6)
        assertEquals(AutomationKind.TRUNK, AutomationStep.read(old.json()).kind)
        val point = AutomationStep(AutomationKind.LOCATION, lat = 1.0, lng = 2.0)
        for (r in listOf(9, 10, 100, 101)) assertEquals(r in 10..100, point.copy(radius = r).valid())
        assertEquals(100, AutomationStep.read(point.copy(radius = 500).json()).radius)
    }

    @Test fun mediaModesAndWhitelist() {
        assertEquals(listOf(126, 127, 85), (0..2).map(AutomationMedia::keyCode))
        for (kind in listOf("RADIO", "BLUETOOTH")) {
            for (pkg in listOf("", "com.example.music")) {
                val step = AutomationStep.read(AutomationStep(AutomationKind.PLAY).json()
                    .put("kind", kind).put("text", pkg))
                assertEquals(AutomationKind.MEDIA_MODE, step.kind)
                assertEquals(if (pkg.isEmpty()) 0 else 1, step.value)
                assertTrue(step.valid())
                assertEquals(step, AutomationStep.read(step.json()))
            }
        }
        assertTrue(AutomationMedia.sources(context).values.containsAll(listOf("Bluetooth", "Rádio", "Spotify", "USB")))
        val prefix = "media volume --stream 3 --set "
        assertTrue(LocalAdbClient.approved(prefix + "20"))
        for (bad in listOf("-1", "256", "1;id", "2 3")) assertFalse(LocalAdbClient.approved(prefix + bad))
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
                trigger = AutomationStep(AutomationKind.LOCATION, lat = 0.0, lng = 0.0),
                conditions = listOf(AutomationStep(AutomationKind.ENTER_PARK), AutomationStep(AutomationKind.BATTERY, 20, op = "<")),
                effects = listOf(AutomationStep(AutomationKind.ADB_BRIGHTNESS, 25), AutomationStep(AutomationKind.ADB_BRIGHTNESS, 70)))
            val id = db.saveRule(p.row())
            val driving = LocalAutomationEngine.TelemetryState(false, 4.0, 10.0, 0)
            val stopped = LocalAutomationEngine.TelemetryState(false, 1.0, 0.0, 0)
            engine.onGpsFix(0.01, 0.0, driving, 1000)
            assertTrue(engine.onGpsFix(0.0, 0.0, stopped, 2000).isEmpty())
            db.saveRule(p.copy(id = id, any = true).row())
            engine.onGpsFix(0.01, 0.0, driving, 3000)
            assertEquals(2, engine.onGpsFix(0.0, 0.0, stopped, 4000).size)
            assertTrue(engine.onGpsFix(0.0, 0.0, stopped, 5000).isEmpty())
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
