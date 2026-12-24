package com.bydmax.app.adb

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbBootstrapTest {

    @Test
    fun backoffPolicyIsExponentialCappedAndBounded() {
        val policy = AdbBackoffPolicy(baseDelayMs = 2_000L, maxDelayMs = 30_000L, maxAttempts = 5)

        assertNull(policy.delayForAttempt(0))
        assertEquals(2_000L, policy.delayForAttempt(1))
        assertEquals(4_000L, policy.delayForAttempt(2))
        assertEquals(8_000L, policy.delayForAttempt(3))
        assertEquals(16_000L, policy.delayForAttempt(4))
        assertEquals(30_000L, policy.delayForAttempt(5))
        assertNull(policy.delayForAttempt(6))
        assertFalse(policy.hasMoreAttempts(5))
    }

    @Test
    fun stateMachineTransitionsPortClosedThenManualSuccess() {
        val transport = FakeTransport(portOpen = false, echoResult = AdbEchoResult.PortClosed("Porta fechada"))
        val scheduler = FakeScheduler()
        var now = 10_000L
        val transitions = mutableListOf<AdbBootstrapState>()

        val repo = AdbBootstrapRepository(
            transport = transport,
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            scheduler = scheduler,
            clockMs = { now },
        )
        repo.addListener { transitions.add(it.state) }

        assertEquals(AdbBootstrapState.IDLE, repo.snapshot().state)

        // Manual com porta fechada -> PROBING_PORT -> NEEDS_MANUAL_ENABLE (sem loop)
        repo.testOrReconnectManual()
        assertEquals(AdbBootstrapState.NEEDS_MANUAL_ENABLE, repo.snapshot().state)
        assertFalse(repo.snapshot().portOpen)
        assertFalse(repo.snapshot().rsaAuthorized)
        assertEquals(0, scheduler.pendingCount())
        assertTrue(transitions.contains(AdbBootstrapState.PROBING_PORT))

        // Usuário ativa porta 5555 e autoriza RSA -> CONNECTED
        transport.portOpen = true
        transport.echoResult = AdbEchoResult.Success("ok")
        now += 5_000L
        repo.testOrReconnectManual()

        val snap = repo.snapshot()
        assertEquals(AdbBootstrapState.CONNECTED, snap.state)
        assertTrue(snap.portOpen)
        assertTrue(snap.rsaKeyReady)
        assertTrue(snap.rsaAuthorized)
        assertEquals("ok", snap.lastEchoOutput)
        assertEquals(now, snap.lastSuccessAtMs)
        assertEquals(0, snap.retryAttempt)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun awaitingAuthRetriesWithBackoffAndTransitionsToConnectedOnceAccepted() {
        val transport = FakeTransport(
            portOpen = true,
            echoResult = AdbEchoResult.AwaitingAuth("Aguardando aceite RSA"),
        )
        val scheduler = FakeScheduler()
        val policy = AdbBackoffPolicy(baseDelayMs = 2_000L, maxDelayMs = 16_000L, maxAttempts = 3)

        val repo = AdbBootstrapRepository(
            transport = transport,
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            scheduler = scheduler,
            backoffPolicy = policy,
        )

        repo.testOrReconnectManual()
        assertEquals(AdbBootstrapState.AWAITING_AUTH, repo.snapshot().state)
        assertTrue(repo.snapshot().portOpen)
        assertFalse(repo.snapshot().rsaAuthorized)
        assertEquals(2_000L, repo.snapshot().nextRetryDelayMs)
        assertEquals(listOf(2_000L), scheduler.scheduledDelays)

        // Usuário aceita o prompt RSA antes do próximo retry
        transport.echoResult = AdbEchoResult.Success("ok")
        scheduler.runNextScheduled()

        assertEquals(AdbBootstrapState.CONNECTED, repo.snapshot().state)
        assertTrue(repo.snapshot().rsaAuthorized)
        assertEquals("ok", repo.snapshot().lastEchoOutput)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun autoRecoveryStopsAfterMaxAttemptsPreventingInfiniteLoop() {
        val transport = FakeTransport(portOpen = false, echoResult = AdbEchoResult.PortClosed("Fechada"))
        val scheduler = FakeScheduler()
        val policy = AdbBackoffPolicy(baseDelayMs = 2_000L, maxDelayMs = 30_000L, maxAttempts = 3)

        val repo = AdbBootstrapRepository(
            transport = transport,
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            scheduler = scheduler,
            backoffPolicy = policy,
        )

        // BOOT_COMPLETED dispara tentativa inicial (0) -> agenda retry 1 (2s)
        repo.requestAutoRecovery(AdbBootstrapTrigger.BOOT_COMPLETED)
        assertEquals(AdbBootstrapState.NEEDS_MANUAL_ENABLE, repo.snapshot().state)
        assertFalse(repo.snapshot().recoveryExhausted)
        assertEquals(listOf(2_000L), scheduler.scheduledDelays)

        // Retry 1 -> agenda retry 2 (4s)
        scheduler.runNextScheduled()
        assertEquals(1, repo.snapshot().retryAttempt)
        assertEquals(listOf(2_000L, 4_000L), scheduler.scheduledDelays)

        // Retry 2 -> agenda retry 3 (8s)
        scheduler.runNextScheduled()
        assertEquals(2, repo.snapshot().retryAttempt)
        assertEquals(listOf(2_000L, 4_000L, 8_000L), scheduler.scheduledDelays)

        // Retry 3 -> atinge maxAttempts=3, para e marca recoveryExhausted=true
        scheduler.runNextScheduled()
        assertEquals(3, repo.snapshot().retryAttempt)
        assertTrue(repo.snapshot().recoveryExhausted)
        assertEquals(0L, repo.snapshot().nextRetryDelayMs)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun safetyGateBlocksActionsWhileMovingAndCancelsPendingRetries() {
        var moving = false
        val transport = FakeTransport(portOpen = true, echoResult = AdbEchoResult.Failure("Erro IO"))
        val scheduler = FakeScheduler()

        val repo = AdbBootstrapRepository(
            transport = transport,
            safetyProvider = { AdbSafetyStatus(moving = moving, simulation = false) },
            scheduler = scheduler,
        )

        repo.requestAutoRecovery(AdbBootstrapTrigger.SCREEN_WAKE)
        assertEquals(AdbBootstrapState.ERROR, repo.snapshot().state)
        assertEquals(1, scheduler.pendingCount())

        // Veículo entrou em movimento (speed > 0) -> cancela retry pendente e bloqueia novas ações
        moving = true
        repo.refreshSafetyStatus()
        assertTrue(repo.snapshot().blockedByMotion)
        assertEquals(0, scheduler.pendingCount())

        val callsBefore = transport.probeCalls
        repo.testOrReconnectManual()
        assertEquals(callsBefore, transport.probeCalls)
        assertTrue(repo.snapshot().blockedByMotion)
    }

    @Test
    fun dadbLocalTransportValidatesEndpointAndPersistsRsaKeyPair() {
        DadbLocalTransport.validateEndpoint("127.0.0.1", 5555)
        DadbLocalTransport.validateEndpoint("127.0.0.1", 5556)
        assertThrowsIllegalArgument { DadbLocalTransport.validateEndpoint("192.168.0.116", 5555) }
        assertThrowsIllegalArgument { DadbLocalTransport.validateEndpoint("127.0.0.1", 0) }
        assertThrowsIllegalArgument { DadbLocalTransport.validateEndpoint("127.0.0.1", 70_000) }

        val tempDir = Files.createTempDirectory("bydmax-adb-keys").toFile()
        try {
            val transport = DadbLocalTransport(tempDir)
            val first = transport.ensureKeyPair()
            assertTrue(first.ready)
            assertNotNull(first.fingerprint)
            assertTrue(File(tempDir, DadbLocalTransport.PRIVATE_KEY_NAME).isFile)
            assertTrue(File(tempDir, DadbLocalTransport.PUBLIC_KEY_NAME).isFile)

            // Reutiliza o mesmo par de chaves em chamadas subsequentes
            val second = transport.ensureKeyPair()
            assertTrue(second.ready)
            assertEquals(first.fingerprint, second.fingerprint)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Era esperada IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // ok
        }
    }

    private class FakeTransport(
        var portOpen: Boolean,
        var echoResult: AdbEchoResult,
    ) : LocalAdbTransport {
        var probeCalls = 0

        override fun ensureKeyPair(): AdbKeyInfo = AdbKeyInfo(ready = true, fingerprint = "AA:BB:CC:DD")

        override fun probePort(host: String, port: Int, timeoutMs: Int): Boolean {
            probeCalls++
            return portOpen
        }

        override fun connectAndEcho(host: String, port: Int, timeoutMs: Int): AdbEchoResult = echoResult
    }

    private class FakeScheduler : AdbRecoveryScheduler {
        private class Entry(val task: Runnable, var cancelled: Boolean = false)

        private val queue = ArrayDeque<Entry>()
        val scheduledDelays = mutableListOf<Long>()

        override fun schedule(delayMs: Long, task: Runnable): AdbRecoveryScheduler.Cancellable {
            scheduledDelays.add(delayMs)
            val entry = Entry(task)
            queue.addLast(entry)
            return object : AdbRecoveryScheduler.Cancellable {
                override fun cancel() {
                    entry.cancelled = true
                }
            }
        }

        override fun execute(task: Runnable) {
            task.run()
        }

        fun pendingCount(): Int = queue.count { !it.cancelled }

        fun runNextScheduled() {
            while (queue.isNotEmpty()) {
                val entry = queue.removeFirst()
                if (!entry.cancelled) {
                    entry.task.run()
                    return
                }
            }
        }
    }
}
