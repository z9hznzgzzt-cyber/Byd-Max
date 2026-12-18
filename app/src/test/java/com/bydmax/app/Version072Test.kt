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

    @Test fun manualConditionsAndLocationLabels() {
        val point = AutomationStep(AutomationKind.LOCATION, lat = 0.0, lng = 0.0)
        assertTrue(point.summary().startsWith("Ao chegar no local"))
        assertTrue(point.summary(true).startsWith("Está no local"))
        assertTrue(point.copy(value = 1).summary().startsWith("Ao sair do local"))
        assertTrue(point.copy(value = 1).summary(true).startsWith("Não está no local"))
        val p = rule.copy(conditions = listOf(rule.conditions.first(), point))
        assertEquals(listOf(point), p.failures { it.kind == AutomationKind.BATTERY })
        assertTrue(p.copy(any = true).failures { it.kind == AutomationKind.BATTERY }.isEmpty())
        assertEquals(p.conditions, p.copy(any = true).failures { false })
        assertTrue(p.copy(conditions = emptyList()).failures { false }.isEmpty())
    }

    @Test fun valetRequiresBothFlagsAndCountsOnlyAuthorizedRules() {
        BydMaxDatabase(context).use { helper ->
            val db = AutomationStore(context, helper)
            assertFalse(rule.allowInValet)
            assertFalse(rule.permitted(true))
            assertTrue(rule.permitted(false))
            val authorized = rule.copy(allowInValet = true)
            assertTrue(authorized.permitted(true))
            assertFalse(authorized.copy(enabled = false).permitted(true))
            val id = db.saveRule(authorized.row())
            db.saveRule(rule.copy(name = "Normal").row())
            assertEquals(1, db.valetCount())
            assertTrue(AutomationPlan.decode(db.listRules().first(), emptyList()).allowInValet)
            assertEquals("1 automação autorizada no modo valet", ValetUi.valetCountLabel(1))
            assertEquals("2 automações autorizadas no modo valet", ValetUi.valetCountLabel(2))
            db.setEnabled(id, false)
            assertEquals(0, db.valetCount())
            assertTrue(ValetUi.valetCountLabel(0).startsWith("Nenhuma"))
        }
    }

    @Test fun openExistingV6AddsPermissionOnlyOnce() {
        context.openOrCreateDatabase("bydmax.db", 0, null).use { old ->
            BydMaxDatabase(context).use { it.onUpgrade(old, 3, 5) }
            old.execSQL("INSERT INTO automation_rules(name,trigger_type,action_type,action_value) " +
                "VALUES ('Antiga','ENTER_PARK','WINDOWS_CLOSE_ALL',2)")
            old.version = 6
        }
        repeat(2) {
            BydMaxDatabase(context).use { helper ->
                helper.readableDatabase.rawQuery("SELECT name,allow_in_valet FROM automation_rules", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("Antiga", it.getString(0))
                    assertEquals(0, it.getInt(1))
                }
            }
        }
    }

    @Test fun manualExecutionChecksValetAndGpsBeforeQueue() {
        ValetManager.resetShared()
        val prefs = context.getSharedPreferences("bydmax_valet", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("valet_active", true).commit()
        VehicleCommandController.shared.demo = false
        try {
            BydMaxDatabase(context).use { helper ->
                val db = AutomationStore(context, helper)
                val engine = LocalAutomationEngine(db, null, context.applicationContext as android.app.Application,
                    EffectQueue({ 0L }, {}))
                val point = AutomationStep(AutomationKind.LOCATION, lat = 0.0, lng = 0.0)
                val p = rule.copy(conditions = listOf(point), dry = true, effects = rule.effects.take(1))
                val saved = p.copy(allowInValet = true)
                val authorized = saved.copy(id = db.saveRule(saved.row()))
                val fix = android.location.Location("gps").apply {
                    accuracy = 10f
                    elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
                }
                fun activate(plan: AutomationPlan, gps: android.location.Location?): String {
                    val count = db.listLogs(10).size
                    engine.play(plan, gps)
                    repeat(300) {
                        val logs = db.listLogs(10)
                        if (logs.size > count) return logs.first().result
                        Thread.sleep(10)
                    }
                    error("Ativação sem registro")
                }
                assertTrue(activate(p, fix).contains("Valet"))
                assertTrue(activate(authorized, null).contains("Está no local"))
                assertTrue(activate(authorized, fix).contains("DRY-RUN"))
            }
        } finally {
            prefs.edit().remove("valet_active").commit()
            ValetManager.resetShared()
        }
    }

    @Test fun monitorPolicy() {
        assertTrue(AutomationMonitorService.needed(false, true, false, false))
        assertTrue(AutomationMonitorService.needed(false, false, true, true))
        assertFalse(AutomationMonitorService.needed(false, false, false, true))
        assertFalse(AutomationMonitorService.needed(false, false, true, false))
        assertFalse(AutomationMonitorService.needed(true, true, true, true))
    }

    @Test fun diLinkComponentsAreDistinctAndUseMain() {
        val pkg = "com.byd.mediacenter"
        val expected = mapOf("Rádio" to "radio.view.RadioActivity",
            "Bluetooth" to "music.view.BTMusicActivity", "USB" to "main.MediaActivity")
        val pm = org.robolectric.Shadows.shadowOf(context.packageManager)
        for ((source, path) in expected) {
            val component = android.content.ComponentName(pkg, "$pkg.$path")
            assertEquals(component, AutomationMedia.component(source))
            assertNull(AutomationMedia.centerIntent(context, source))
            pm.addOrUpdateActivity(android.content.pm.ActivityInfo().apply {
                packageName = pkg
                name = component.className
                enabled = true
                exported = true
                applicationInfo = android.content.pm.ApplicationInfo().apply {
                    packageName = pkg
                    enabled = true
                }
            })
            val intent = AutomationMedia.centerIntent(context, source)
            assertEquals(component, intent?.component)
            assertEquals(android.content.Intent.ACTION_MAIN, intent?.action)
        }
        assertNull(AutomationMedia.component("Spotify"))
    }

    @Test fun volumeTargetsUseEachRangeAndIgnoreAbsentStreams() {
        assertEquals(mapOf(3 to 20, 11 to 20, 13 to 20),
            AutomationMedia.volumeTargets(50, { null }, { 39 }))
        assertEquals(mapOf(3 to 15, 21 to 39),
            AutomationMedia.volumeTargets(100, { if (it == "STREAM_FM") 21 else null },
                { when (it) { 3 -> 15; 21 -> 39; else -> error("ausente") } }))
        assertEquals(mapOf(3 to 0), AutomationMedia.volumeTargets(0, { null }, { if (it == 3) 39 else 0 }))
    }

    @Test fun adbAllowsOnlyMediaFmAndBluetoothVolume() {
        for (cmd in listOf("media", "cmd media_session")) {
            for (stream in listOf("3", "11", "13", "0", "1", "2", "4", "10", "12", "14", "03", "-1", "3;id")) {
                assertEquals(stream in setOf("3", "11", "13"),
                    LocalAdbClient.approved("$cmd volume --stream $stream --set 39"))
            }
            assertFalse(LocalAdbClient.approved("$cmd volume --stream 13 --set 20;id"))
        }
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
