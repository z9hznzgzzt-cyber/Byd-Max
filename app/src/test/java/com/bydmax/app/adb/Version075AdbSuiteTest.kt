package com.bydmax.app.adb

import com.bydmax.app.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Version075AdbSuiteTest {

    @Test
    fun versionMetadataIs075Code44() {
        assertTrue(BuildConfig.VERSION_NAME.matches(Regex("\\d+\\.\\d+\\.\\d+.*")))
        assertTrue(BuildConfig.VERSION_CODE >= 44)
    }

    @Test
    fun portDiscoveryReadsValidPortAndFallsBackTo5555() {
        assertEquals(5557, AdbPortDiscovery.discoverTcpPort { "5557\n" })
        assertEquals(43210, AdbPortDiscovery.discoverTcpPort { " 43210 " })
        assertEquals(5555, AdbPortDiscovery.discoverTcpPort { "" })
        assertEquals(5555, AdbPortDiscovery.discoverTcpPort { null })
        assertEquals(5555, AdbPortDiscovery.discoverTcpPort { "0" })
        assertEquals(5555, AdbPortDiscovery.discoverTcpPort { "70000" })
        assertEquals(5555, AdbPortDiscovery.discoverTcpPort { "not-a-port" })
        assertEquals("running", AdbPortDiscovery.readAdbdServiceState { "running " })
    }

    @Test
    fun endpointPolicyStrictlyRequiresIpv4Loopback() {
        AdbEndpointPolicy.validateLoopback("127.0.0.1", 5555)
        AdbEndpointPolicy.validateLoopback("127.0.0.1", 1)
        AdbEndpointPolicy.validateLoopback("127.0.0.1", 65535)
        for (badHost in listOf("localhost", "::1", "127.0.0.2", "10.0.0.1", "192.168.0.1", null)) {
            assertThrowsIAE { AdbEndpointPolicy.validateLoopback(badHost, 5555) }
        }
        for (badPort in listOf(-1, 0, 65536)) {
            assertThrowsIAE { AdbEndpointPolicy.validateLoopback("127.0.0.1", badPort) }
        }
    }

    @Test
    fun adbdReviveRespectsSafetyGatePermissionAndRepairsInterruptedToggle() {
        val env = FakeReviveEnv()
        val transport = FakeShellTransport(portOpenAfterProbeCount = 2)
        var moving = true
        val manager = AdbdReviveManager(
            env = env,
            transport = transport,
            safetyProvider = { AdbSafetyStatus(moving = moving, simulation = false) },
            sleeper = {},
        )

        // Bloqueado em movimento
        val blocked = manager.reviveIfNeeded(5555)
        assertEquals(AdbdReviveStatus.BLOCKED_BY_SAFETY, blocked.status)
        assertTrue(env.writes.isEmpty())

        // Sem permissão WRITE_SECURE_SETTINGS
        moving = false
        env.hasPermission = false
        val noPerm = manager.reviveIfNeeded(5555)
        assertEquals(AdbdReviveStatus.NO_PERMISSION, noPerm.status)
        assertTrue(env.writes.isEmpty())

        // Reparo de toggle interrompido + revive bem-sucedido
        env.hasPermission = true
        env.pendingFlag = true
        val revived = manager.reviveIfNeeded(5555)
        assertEquals(AdbdReviveStatus.REVIVED, revived.status)
        assertTrue(revived.repairedInterruptedToggle)
        assertFalse(env.pendingFlag)
        assertTrue(env.wakeLockAcquired)
        assertTrue(env.wakeLockReleased)
        assertEquals(listOf("1", "0", "1"), env.writes)
        assertEquals(0, env.attempts)
    }

    @Test
    fun byd100fDetectorAndReadbackApplierVerifyAllThreeKeys() {
        val fp = Byd100fQuirkDetector.EXPECTED_FINGERPRINT
        assertTrue(Byd100fQuirkDetector.isByd100f(sdkInt = 34, fingerprint = fp, hasAbsBydDevice = { true }))
        assertFalse(Byd100fQuirkDetector.isByd100f(sdkInt = 29, fingerprint = fp, hasAbsBydDevice = { true }))
        assertFalse(Byd100fQuirkDetector.isByd100f(sdkInt = 34, fingerprint = "other", hasAbsBydDevice = { true }))
        assertFalse(Byd100fQuirkDetector.isByd100f(sdkInt = 34, fingerprint = fp, hasAbsBydDevice = { false }))

        val store = FakeByd100fStore(
            values = mutableMapOf(
                Byd100fRecoveryApplier.KEY_ADB_ENABLED to "1",
                Byd100fRecoveryApplier.KEY_WIRESS_ENABLE to "false",
                Byd100fRecoveryApplier.KEY_WIRESS_CONNECT to "0",
            ),
            forceMismatchKey = Byd100fRecoveryApplier.KEY_WIRESS_CONNECT,
        )

        val report = Byd100fRecoveryApplier.applyAll(
            store = store,
            hasPermission = true,
            lastAttemptElapsedMs = 0L,
            nowElapsedMs = 10_000L,
        )
        assertFalse(report.throttled)
        assertFalse(report.allSatisfied)
        val states = report.results.associate { it.key to it.state }
        assertEquals(Byd100fReadbackState.NO_OP, states[Byd100fRecoveryApplier.KEY_ADB_ENABLED])
        assertEquals(Byd100fReadbackState.CONFIRMED, states[Byd100fRecoveryApplier.KEY_WIRESS_ENABLE])
        assertEquals(Byd100fReadbackState.MISMATCH, states[Byd100fRecoveryApplier.KEY_WIRESS_CONNECT])

        // Throttle de 5 s
        val throttled = Byd100fRecoveryApplier.applyAll(
            store = store,
            hasPermission = true,
            lastAttemptElapsedMs = 10_000L,
            nowElapsedMs = 12_000L,
        )
        assertTrue(throttled.throttled)

        // Auditoria truncada em 96 chars
        val longResult = Byd100fKeyResult("k", "a".repeat(200), "b".repeat(200), true, Byd100fReadbackState.CONFIRMED)
        val json = Byd100fRecoveryApplier.toAuditJson(listOf(longResult))
        assertTrue(json.contains("a".repeat(96)))
        assertFalse(json.contains("a".repeat(97)))
    }

    @Test
    fun recoveryProviderAuthorizesOnlyShellAndOwnUid() {
        assertTrue(AdbRecoveryProvider.isAuthorizedCaller(callingUid = 2000, ownUid = 10200))
        assertTrue(AdbRecoveryProvider.isAuthorizedCaller(callingUid = 10200, ownUid = 10200))
        assertFalse(AdbRecoveryProvider.isAuthorizedCaller(callingUid = 10123, ownUid = 10200))
        assertFalse(AdbRecoveryProvider.isAuthorizedCaller(callingUid = 0, ownUid = 10200))
    }

    @Test
    fun sessionLatchesAndPermissionsExcludeUnsafeMagicGuardCommands() {
        val transport = FakeShellTransport(portOpenAfterProbeCount = 0)
        val session = AdbSession(transport = transport)
        session.armDaemonLatchViaAdb()
        session.clearDaemonLatchViaAdb()
        session.killDaemonsViaAdb()

        val all = transport.executedCommands.joinToString("\n")
        assertTrue(all.contains("/data/local/tmp/bydmax_want_down"))
        assertTrue(all.contains("bydmax_cluster_daemon"))
        assertFalse(all.contains("magicguard"))
        assertFalse(all.contains("777"))
        assertFalse(all.contains("stop adbd"))
        assertFalse(all.contains("com.android.vending"))
        assertFalse(all.contains("oom_score_adj"))

        val declared = AdbSetupBootstrapper.DECLARED_RUNTIME_AND_PRIV_PERMISSIONS
        for (forbidden in listOf("CAMERA", "CALL_PHONE", "WRITE_MEDIA_STORAGE", "MOUNT_UNMOUNT_FILESYSTEMS", "BYDAUTO_OTA_GET")) {
            assertFalse("Permissão não declarada incluída: $forbidden", declared.any { it.endsWith(forbidden) })
        }
    }

    @Test
    fun fullChecklistMarksGreenOnSuccessAndRedOnExactFailingStep() {
        val transport = FakeShellTransport(
            portOpenAfterProbeCount = 0,
            failCommandSubstring = "SYSTEM_ALERT_WINDOW",
        )
        val repo = AdbBootstrapRepository(
            transport = transport,
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            scheduler = SyncScheduler(),
            platformHooks = object : AdbPlatformHooks {
                override fun isDevToolsInstalled() = true
                override fun isAppStartMgmtInstalled() = true
                override fun isByd100f() = false
                override fun readAdbdServiceState() = "running"
                override fun myUid() = 10234
                override fun diagnoseRevive() = AdbdReviveResult(AdbdReviveStatus.NOT_NEEDED, "ok")
            },
        )

        repo.runFullSetupChecklist()
        val snap = repo.snapshot()
        assertEquals(AdbBootstrapState.CONNECTED, snap.state)
        assertFalse(snap.setupRunning)

        val byId = snap.checklist.associateBy { it.id }
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.DEV_TOOLS_READY]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.PORT_DISCOVERY]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.TCP_PORT_OPEN]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.RSA_KEY_READY]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.ADB_HANDSHAKE]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.ADBD_REVIVE_READY]?.status)
        assertEquals(AdbStepStatus.SKIPPED, byId[AdbChecklistStepId.BYD100F_PERSISTENCE]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.PERMISSIONS_GRANTED]?.status)
        assertEquals(AdbStepStatus.FAIL, byId[AdbChecklistStepId.APPOPS_CONFIGURED]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.BATTERY_NET_WHITELIST]?.status)
        assertEquals(AdbStepStatus.PASS, byId[AdbChecklistStepId.ACCESSIBILITY_MEDIA]?.status)
        assertEquals(1, snap.failedStepsCount)
        assertTrue(snap.passedStepsCount >= 9)
    }

    @Test
    fun devToolsLauncherTargetsAreOrderedCorrectly() {
        val classes = BydDevToolsLauncher.DEV_TOOLS_COMPONENTS.map { it.second }
        assertEquals(
            listOf(
                "com.byd.byddevelopmenttools.MainActivity",
                "com.byd.byddevelopmenttools.FactoryActivity",
                "com.byd.byddevelopmenttools.VerificationActivity",
            ),
            classes,
        )
        assertEquals("Development.verify.requestCode", BydDevToolsLauncher.EXTRA_VERIFY_REQUEST_CODE)
        assertEquals(1, BydDevToolsLauncher.VERIFY_REQUEST_CODE_VALUE)
    }

    private fun assertThrowsIAE(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Era esperada IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // ok
        }
    }

    private class FakeReviveEnv : AdbdReviveEnv {
        var hasPermission = true
        var pendingFlag = false
        var attempts = 0
        var lastAttemptMs = 0L
        var wakeLockAcquired = false
        var wakeLockReleased = false
        val writes = mutableListOf<String>()

        override fun hasWriteSecureSettings() = hasPermission
        override fun readAdbdServiceState() = "stopped"
        override fun readAdbEnabled() = writes.lastOrNull() ?: "0"
        override fun writeAdbEnabled(value: String): Boolean {
            writes.add(value)
            return true
        }
        override fun isPending() = pendingFlag
        override fun setPending(pending: Boolean) { this.pendingFlag = pending }
        override fun readAttempts() = attempts
        override fun readLastAttemptMs() = lastAttemptMs
        override fun saveAttempt(attempts: Int, timestampMs: Long) {
            this.attempts = attempts
            this.lastAttemptMs = timestampMs
        }
        override fun resetAttempts() {
            attempts = 0
            lastAttemptMs = 0L
        }
        override fun acquireWakeLock(timeoutMs: Long): () -> Unit {
            wakeLockAcquired = true
            return { wakeLockReleased = true }
        }
    }

    private class FakeByd100fStore(
        private val values: MutableMap<String, String>,
        private val forceMismatchKey: String? = null,
    ) : Byd100fPropertyStore {
        override fun read(key: String): String? = values[key]
        override fun write(key: String, value: String): Boolean {
            if (key != forceMismatchKey) {
                values[key] = value
            }
            return true
        }
    }

    private class FakeShellTransport(
        private val portOpenAfterProbeCount: Int,
        private val failCommandSubstring: String? = null,
    ) : LocalAdbTransport {
        private var probes = 0
        val executedCommands = mutableListOf<String>()

        override fun ensureKeyPair() = AdbKeyInfo(ready = true, fingerprint = "11:22:33:44")
        override fun discoverPort() = 5557
        override fun probePort(host: String, port: Int, timeoutMs: Int): Boolean {
            probes++
            return probes >= portOpenAfterProbeCount
        }
        override fun connectAndEcho(host: String, port: Int, timeoutMs: Int) = AdbEchoResult.Success("ok")
        override fun runShell(host: String, port: Int, command: String, timeoutMs: Int): AdbShellResult {
            executedCommands.add(command)
            if (failCommandSubstring != null && command.contains(failCommandSubstring)) {
                return AdbShellResult(exitCode = 1, stderr = "denied")
            }
            return AdbShellResult(exitCode = 0, stdout = "")
        }
    }

    private class SyncScheduler : AdbRecoveryScheduler {
        override fun schedule(delayMs: Long, task: Runnable) = object : AdbRecoveryScheduler.Cancellable {
            override fun cancel() {}
        }
        override fun execute(task: Runnable) {
            task.run()
        }
    }
}
