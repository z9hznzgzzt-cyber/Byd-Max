package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.AutoContainerTransport
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.IntercomMessage
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.SecondaryDisplayInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class Version074Phase2Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encodeSetTranslateKeepsRccFor6125fAndStripsForDiLink100FZK() {
        val rawName = "Di3F_DynastyOceanTranslate_V0001_custom.rcc"

        // 6125f* / Di3.0* mantêm extensão .rcc
        val payload6125 = ClusterToPadResCodec.encodeSetTranslateRequest(rawName, "6125f_240815")
        val decoded6125 = ClusterToPadResCodec.decode(payload6125)
        assertNotNull(decoded6125)
        assertEquals(IntercomFlatBufferCodec.CMD_SET_TRANSLATE, decoded6125!!.cmdId)
        assertEquals(0, decoded6125.subId)
        assertEquals(0, decoded6125.intParam1)
        assertEquals(rawName, decoded6125.strParam1)
        assertNull(ClusterToPadResCodec.validatePhase2SetTranslateOnly(payload6125))

        // Di3.0* sem extensão adiciona .rcc
        val payloadDi3 = ClusterToPadResCodec.encodeSetTranslateRequest("Di3F_DynastyOceanTranslate_V0001_custom", "Di3.0_SongPro")
        assertEquals(rawName, ClusterToPadResCodec.decode(payloadDi3)!!.strParam1)

        // DiLink100FZK* remove extensão .rcc
        val payload100 = ClusterToPadResCodec.encodeSetTranslateRequest(rawName, "DiLink100FZK_2505")
        val decoded100 = ClusterToPadResCodec.decode(payload100)
        assertNotNull(decoded100)
        assertEquals(5, decoded100!!.cmdId)
        assertEquals("Di3F_DynastyOceanTranslate_V0001_custom", decoded100.strParam1)
        assertNull(ClusterToPadResCodec.validatePhase2SetTranslateOnly(payload100))

        // Path traversal / diretório removido na normalização
        val payloadStripped = ClusterToPadResCodec.encodeSetTranslateRequest("/sdcard/BYDMax/cluster_rcc/$rawName", "6125f_240815")
        assertEquals(rawName, ClusterToPadResCodec.decode(payloadStripped)!!.strParam1)
    }

    @Test
    fun decodeSetTranslateResponseHandlesStates9008IdempotentAnd9010OutOfPark() {
        // Sucesso normal: state=2, error=0
        val okBytes = ClusterToPadResCodec.encodeFull(
            ClusterToPadRes(cmdId = 1005, subId = 0, intParam1 = 2, intParam3 = 0, strParam1 = "ok.rcc"),
        )
        val okResp = ClusterToPadResCodec.decodeSetTranslateResponse(okBytes)!!
        assertTrue(okResp.isSuccess)
        assertFalse(okResp.isIdempotentAlreadyActive)
        assertEquals("sucesso", okResp.stateLabel)
        assertEquals(0, okResp.errorCode)

        // 9008 (já ativo) tratado como sucesso idempotente mesmo com state=3
        val idemBytes = ClusterToPadResCodec.encodeFull(
            ClusterToPadRes(cmdId = 1005, subId = 0, intParam1 = 3, intParam3 = 9008),
        )
        val idemResp = ClusterToPadResCodec.decodeSetTranslateResponse(idemBytes)!!
        assertTrue("9008 deve ser sucesso idempotente", idemResp.isSuccess)
        assertTrue(idemResp.isIdempotentAlreadyActive)
        assertEquals(9008, idemResp.errorCode)

        // 9010 (fora de marcha P) deve falhar
        val pErrBytes = ClusterToPadResCodec.encodeFull(
            ClusterToPadRes(cmdId = 1005, subId = 0, intParam1 = 3, intParam3 = 9010),
        )
        val pErrResp = ClusterToPadResCodec.decodeSetTranslateResponse(pErrBytes)!!
        assertFalse(pErrResp.isSuccess)
        assertEquals(9010, pErrResp.errorCode)
        assertTrue(pErrResp.errorDescription.contains("marcha P", ignoreCase = true))

        // Rótulos de estado 0..5
        assertEquals("inválido", ClusterToPadResCodec.setTranslateStateLabel(0))
        assertEquals("aplicando", ClusterToPadResCodec.setTranslateStateLabel(1))
        assertEquals("sucesso", ClusterToPadResCodec.setTranslateStateLabel(2))
        assertEquals("falha", ClusterToPadResCodec.setTranslateStateLabel(3))
        assertEquals("adiado/não imediato", ClusterToPadResCodec.setTranslateStateLabel(4))
        assertEquals("ocupado", ClusterToPadResCodec.setTranslateStateLabel(5))
    }

    @Test
    fun failClosedLocksBlockNonParkBadMagicWrongUiVersionAndCmdIds2To4() {
        val userDir = tempFolder.newFolder("user_rcc")
        val sdCluster = tempFolder.newFolder("sd_cluster")
        val translateDest = File(sdCluster, "translate").apply { mkdirs() }
        val backupRoot = tempFolder.newFolder("backups")
        val journalFile = File(tempFolder.root, "phase2_journal.json")

        val oldActiveRcc = File(translateDest, "Di3F_DynastyOceanTranslate_V0001_orig.rcc").apply {
            writeBytes(byteArrayOf(0x71, 0x72, 0x65, 0x73, 0x01, 0x02))
        }
        assertTrue(oldActiveRcc.exists())

        val validName = "Di3F_DynastyOceanTranslate_V0001_nobars.rcc"
        val validBytes = byteArrayOf(0x71, 0x72, 0x65, 0x73, 0x00, 0x00, 0x00, 0x03)
        File(userDir, validName).writeBytes(validBytes)
        File(userDir, "Di3F_DynastyOceanTranslate_V0001_badmagic.rcc").writeBytes("NOTQRES!".toByteArray(StandardCharsets.UTF_8))
        File(userDir, "WrongVersion_V9999_nobars.rcc").writeBytes(validBytes)

        val ring = PassiveChannel8RingBuffer(capacity = 50)
        val sentPayloads = mutableListOf<ByteArray>()
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(true, returnCode = 0)
                override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                    sentPayloads.add(payload)
                    val req = ClusterToPadResCodec.decode(payload)!!
                    if (req.cmdId == 1 && req.subId == 4) {
                        val reply = ClusterToPadResCodec.encodeFull(
                            ClusterToPadRes(
                                cmdId = 1001,
                                subId = 4,
                                strParam1 = "Di3F_DynastyOceanTranslate_V0001",
                                strParam3 = "/data/cells/cell2-rw/data/media/0/.cluster/translate/orig.rcc",
                            ),
                        )
                        Thread {
                            Thread.sleep(10L)
                            ring.record(8, "onCallback2", payload = reply)
                        }.start()
                    } else if (req.cmdId == 5) {
                        val reply = ClusterToPadResCodec.encodeFull(
                            ClusterToPadRes(cmdId = 1005, subId = 0, intParam1 = 3, intParam3 = 9008),
                        )
                        Thread {
                            Thread.sleep(10L)
                            ring.record(8, "onCallback2", payload = reply)
                        }.start()
                    }
                    return AutoContainerCallResult(true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = {},
        )

        // Bloqueio permanente de cmdId=2, 3, 4 mesmo na porta controlada da Fase 2
        for (forbidden in listOf(2, 3, 4)) {
            val payload = IntercomFlatBufferCodec.encode(IntercomMessage(cmdId = forbidden, subId = 0))
            assertFalse(controller.sendInfo2(8, payload).success)
            assertFalse(controller.sendPhase2SetTranslate(payload).success)
            assertNotNull(ClusterToPadResCodec.validatePhase2SetTranslateOnly(payload))
        }
        assertTrue(sentPayloads.isEmpty())

        // Comando 31 bloqueado pela whitelist em 1280x480
        assertFalse(AutoContainerController.isCommandAllowed(31))
        assertTrue(AutoContainerController.validateCommand(31)!!.contains("31"))

        val backupMgr = ClusterLabBackupManager(
            backupRootDir = backupRoot,
            sdcardClusterDir = sdCluster,
            systemClusterDir = File(tempFolder.root, "sys_missing"),
        )
        val journalMgr = ClusterLabJournalManager(journalFile = journalFile, sleeper = {}, logSink = {})
        val phase2 = ClusterPhase2Controller(
            controller = controller,
            passiveBuffer = ring,
            backupManager = backupMgr,
            journalManager = journalMgr,
            userRccDir = userDir,
            translateDestDir = translateDest,
            propReader = { k -> if (k == "apps.setting.product.inswver") "6125f_240815" else "" },
            parkGearVerifier = {
                ClusterAutoServiceBinder.GearReadResult(
                    isPark = true,
                    rawValue = 1,
                    source = "mock_daemon_park",
                    detail = "Marcha P confirmada (mock)",
                )
            },
            sleeper = {},
            logSink = {},
        )

        // 1. Bloqueio sem confirmação manual
        val noManual = phase2.installTranslateRcc(validName, isParkConfirmed = true, manualConfirmed = false)
        assertFalse(noManual.ok)
        assertNotNull(noManual.blockedReason)

        // 2. Bloqueio fora de marcha P
        val notPark = phase2.installTranslateRcc(validName, isParkConfirmed = false, parkDetail = "D", manualConfirmed = true)
        assertFalse(notPark.ok)
        assertTrue(notPark.blockedReason!!.contains("marcha P", ignoreCase = true))

        // 3. Bloqueio sem header "qres"
        val badMagic = phase2.installTranslateRcc(
            "Di3F_DynastyOceanTranslate_V0001_badmagic.rcc",
            isParkConfirmed = true,
            manualConfirmed = true,
        )
        assertFalse(badMagic.ok)
        assertTrue(badMagic.blockedReason!!.contains("qres", ignoreCase = true))

        // 4. Bloqueio com uiVersion incompatível
        val badVer = phase2.installTranslateRcc(
            "WrongVersion_V9999_nobars.rcc",
            isParkConfirmed = true,
            manualConfirmed = true,
        )
        assertFalse(badVer.ok)
        assertTrue(badVer.blockedReason!!.contains("uiVersion", ignoreCase = true))

        // Nenhum arquivo novo copiado e nenhum cmdId=5 enviado após os bloqueios
        assertFalse(File(translateDest, validName).exists())
        assertTrue(sentPayloads.none { ClusterToPadResCodec.decode(it)?.cmdId == 5 })

        // 5. Caminho válido completo -> cria backup SHA-256, grava DIRTY, copia, envia cmdId=5, recebe 9008 -> CLEAN
        val okRes = phase2.installTranslateRcc(
            validName,
            inswver = "6125f_240815",
            isParkConfirmed = true,
            manualConfirmed = true,
        )
        assertTrue("Instalação válida deve passar: ${okRes.detail}", okRes.ok)
        assertNotNull(okRes.backupId)
        assertTrue(okRes.response!!.isIdempotentAlreadyActive)
        assertEquals(ClusterJournalState.CLEAN, journalMgr.current().state)
        assertTrue(File(translateDest, validName).exists())
        assertTrue(backupMgr.verifyBackup(okRes.backupId!!).ok)
    }

    @Test
    fun controlledProjectionTwoStageRestoreAndDeadManSwitchWorkDeterministically() {
        val journalFile = File(tempFolder.root, "phase2_proj_journal.json")
        var nowMs = 10_000L
        val sleeps = mutableListOf<Long>()
        val sentType1000 = mutableListOf<Int>()
        val sentCmd5Count = mutableListOf<Int>()
        val restoredNaviValues = mutableListOf<Int>()
        var failRestore = false
        val ring = PassiveChannel8RingBuffer(capacity = 50)

        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
                    if (failRestore && infoInt == 18) {
                        return AutoContainerCallResult(false, detail = "erro simulado 18", returnCode = -4)
                    }
                    sentType1000.add(infoInt)
                    return AutoContainerCallResult(true, returnCode = 0)
                }
                override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                    val req = ClusterToPadResCodec.decode(payload)!!
                    if (req.cmdId == 5) sentCmd5Count.add(5)
                    if (req.cmdId == 1 && req.subId == 4) {
                        val reply = ClusterToPadResCodec.encodeFull(
                            ClusterToPadRes(
                                cmdId = 1001,
                                subId = 4,
                                strParam1 = "Di3F_DynastyOceanTranslate_V0001",
                                strParam3 = "/data/cells/cell2-rw/data/media/0/.cluster/translate/active.rcc",
                            ),
                        )
                        Thread {
                            Thread.sleep(10L)
                            ring.record(8, "onCallback2", payload = reply)
                        }.start()
                    }
                    return AutoContainerCallResult(true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = { ms ->
                sleeps.add(ms)
                nowMs += ms
            },
            monotonicMs = { nowMs },
        )

        val journalMgr = ClusterLabJournalManager(journalFile = journalFile, clockMs = { nowMs }, sleeper = {}, logSink = {})
        val phase2 = ClusterPhase2Controller(
            controller = controller,
            passiveBuffer = ring,
            backupManager = ClusterLabBackupManager(
                backupRootDir = tempFolder.newFolder("p2_bk"),
                sdcardClusterDir = tempFolder.newFolder("p2_sd"),
                systemClusterDir = File(tempFolder.root, "p2_sys"),
            ),
            journalManager = journalMgr,
            naviTypeReader = { InstrumentNaviTypeInfo(true, rawValue = 2, label = "2 = Turn on by navi", methodUsed = "autoservice:binder_txn5") },
            naviTypeWriter = { v ->
                restoredNaviValues.add(v)
                AutoContainerCallResult(true, detail = "txn6 ok ($v)", returnCode = 0)
            },
            clockMs = { nowMs },
            sleeper = { ms ->
                sleeps.add(ms)
                nowMs += ms
            },
            logSink = {},
        )

        // 1. startControlledProjection(): 1001/4 -> Txn 5 -> DIRTY -> 16 -> >=1100ms -> 35
        val startRes = phase2.startControlledProjection()
        assertTrue(startRes.ok)
        assertEquals(listOf(16, 35), startRes.sentCommands)
        assertEquals(2, startRes.previousNaviType)
        assertTrue(sleeps.all { it >= 1_100L } && sleeps.isNotEmpty())
        assertEquals(ClusterJournalState.DIRTY, journalMgr.current().state)
        assertEquals("PROJECTING", journalMgr.current().stage)
        assertEquals(2, journalMgr.current().previousNaviType)
        assertEquals("/data/cells/cell2-rw/data/media/0/.cluster/translate/active.rcc", journalMgr.current().activeRccPath)

        // 2. stopAndRestoreTwoStage(): 18 -> >=1100ms -> 0 -> Txn 6(2) -> CLEAN
        sleeps.clear()
        sentType1000.clear()
        val restoreRes = phase2.stopAndRestoreTwoStage(isAutoRecovery = false)
        assertTrue(restoreRes.ok)
        assertEquals(listOf(18, 0), sentType1000)
        assertTrue(sleeps.any { it >= 1_100L })
        assertTrue(restoreRes.naviRestored)
        assertEquals(listOf(2), restoredNaviValues)
        assertEquals(ClusterJournalState.CLEAN, journalMgr.current().state)
        assertNull(journalMgr.current().previousNaviType)

        // 3. Dead-Man Switch com journal DIRTY: executa restauração 2 etapas (sem cmdId=5) e marca CLEAN
        journalMgr.markDirtyForPhase2(
            stage = "PROJECTING",
            commandLabel = "16->35",
            reason = "simulated_crash",
            previousNaviType = 4,
            activeRccPath = "/sdcard/.cluster/translate/test.rcc",
        )
        sentType1000.clear()
        restoredNaviValues.clear()
        val dmOk = phase2.runDeadManSwitchIfDirty()
        assertNotNull(dmOk)
        assertTrue(dmOk!!.ok)
        assertEquals(listOf(18, 0), sentType1000)
        assertEquals(listOf(4), restoredNaviValues)
        assertTrue("Dead-Man Switch nunca pode enviar cmdId=5", sentCmd5Count.isEmpty())
        assertEquals(ClusterJournalState.CLEAN, journalMgr.current().state)

        // 4. Dead-Man Switch com falha na restauração marca RECOVERY_NEEDED
        journalMgr.markDirtyForPhase2(
            stage = "PROJECTING",
            commandLabel = "16->35",
            reason = "simulated_crash_fail",
            previousNaviType = 3,
        )
        failRestore = true
        val dmFail = phase2.runDeadManSwitchIfDirty()
        assertNotNull(dmFail)
        assertFalse(dmFail!!.ok)
        assertEquals(ClusterJournalState.RECOVERY_NEEDED, journalMgr.current().state)
        assertTrue(journalMgr.current().restoreBlocked)
    }

    @Test
    fun autoServiceBinderDegradesGracefullyWithoutAndroidService() {
        val navi = ClusterAutoServiceBinder.readInstrumentNaviType { null }
        assertFalse(navi.available)
        assertEquals(ClusterAutoServiceBinder.METHOD_BINDER_TXN5, navi.methodUsed)

        val badValue = ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(9) { null }
        assertFalse(badValue.success)

        val noService = ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(2) { null }
        assertFalse(noService.success)

        val gearFailClosed = ClusterAutoServiceBinder.readGearIsParkDirect { null }
        assertFalse(gearFailClosed.isPark)
    }

    @Test
    fun auditFixA_restoreTwoStageStaysDirtyWhenTxn6FailsOrThrows() {
        val journalFile = File(tempFolder.root, "audit_txn6_journal.json")
        var nowMs = 1_000L
        val sent = mutableListOf<Int>()
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
                    sent.add(infoInt)
                    return AutoContainerCallResult(true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = { nowMs += it },
            monotonicMs = { nowMs },
        )
        val journalMgr = ClusterLabJournalManager(journalFile = journalFile, clockMs = { nowMs }, sleeper = {}, logSink = {})
        journalMgr.markDirtyForPhase2(
            stage = "PROJECTING",
            commandLabel = "16->35",
            reason = "test",
            previousNaviType = 3,
        )

        // Txn 6 retorna falha explícita -> NÃO pode retornar ok=true nem limpar para CLEAN
        val phase2Fail = ClusterPhase2Controller(
            controller = controller,
            passiveBuffer = PassiveChannel8RingBuffer(10),
            backupManager = ClusterLabBackupManager(tempFolder.newFolder("a_bk1"), tempFolder.newFolder("a_sd1"), File(tempFolder.root, "a_sys1")),
            journalManager = journalMgr,
            naviTypeWriter = { AutoContainerCallResult(false, detail = "Txn 6 permission denied", returnCode = -5) },
            clockMs = { nowMs },
            sleeper = { nowMs += it },
            logSink = {},
        )
        val resFail = phase2Fail.stopAndRestoreTwoStage(isAutoRecovery = false)
        assertFalse(resFail.ok)
        assertFalse(resFail.naviRestored)
        assertEquals(ClusterJournalState.DIRTY, journalMgr.current().state)
        assertTrue(journalMgr.current().restoreBlocked)
        assertTrue(resFail.detail.contains("Txn 6 permission denied"))

        // Txn 6 lança exceção -> também mantém DIRTY e reporta exceção
        val phase2Throw = ClusterPhase2Controller(
            controller = controller,
            passiveBuffer = PassiveChannel8RingBuffer(10),
            backupManager = ClusterLabBackupManager(tempFolder.newFolder("a_bk2"), tempFolder.newFolder("a_sd2"), File(tempFolder.root, "a_sys2")),
            journalManager = journalMgr,
            naviTypeWriter = { throw SecurityException("denied") },
            clockMs = { nowMs },
            sleeper = { nowMs += it },
            logSink = {},
        )
        val resThrow = phase2Throw.stopAndRestoreTwoStage(isAutoRecovery = false)
        assertFalse(resThrow.ok)
        assertEquals(ClusterJournalState.DIRTY, journalMgr.current().state)
        assertTrue(resThrow.detail.contains("SecurityException"))
    }

    @Test
    fun auditFixesBCDAndE_preservePrevNaviCleanupOnFailureRegisterCallbackWithOverrideAndDaemonParkRecheck() {
        val userDir = tempFolder.newFolder("audit_user_rcc")
        val sdCluster = tempFolder.newFolder("audit_sd")
        val translateDest = File(sdCluster, "translate").apply { mkdirs() }
        val backupRoot = tempFolder.newFolder("audit_bk")
        val journalFile = File(tempFolder.root, "audit_install_journal.json")

        val preExisting = File(translateDest, "Di3F_V0001_preexisting.rcc").apply {
            writeBytes(byteArrayOf(0x71, 0x72, 0x65, 0x73, 0x99.toByte()))
        }
        val newName = "Di3F_V0001_new.rcc"
        val qresBytes = byteArrayOf(0x71, 0x72, 0x65, 0x73, 0x00, 0x00, 0x00, 0x03)
        File(userDir, newName).writeBytes(qresBytes)

        var registerCallbackCalls = 0
        var replyErrorCode = 0
        var replyStateCode = 2
        var sendReply = true
        val ring = PassiveChannel8RingBuffer(capacity = 20)

        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun registerCallback(): AutoContainerCallResult {
                    registerCallbackCalls++
                    return AutoContainerCallResult(true, returnCode = 0)
                }
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(true, returnCode = 0)
                override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                    val req = ClusterToPadResCodec.decode(payload)!!
                    if (req.cmdId == 5 && sendReply) {
                        val reply = ClusterToPadResCodec.encodeFull(
                            ClusterToPadRes(cmdId = 1005, subId = 0, intParam1 = replyStateCode, intParam3 = replyErrorCode),
                        )
                        Thread {
                            Thread.sleep(10L)
                            ring.record(8, "onCallback2", payload = reply)
                        }.start()
                    }
                    return AutoContainerCallResult(true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = {},
        )

        val journalMgr = ClusterLabJournalManager(journalFile = journalFile, sleeper = {}, logSink = {})
        val backupMgr = ClusterLabBackupManager(backupRoot, sdCluster, File(tempFolder.root, "audit_sys"))

        // Fix (e): IPC envia isParkConfirmed=true, mas daemon revalida como D -> BLOQUEIA sem copiar nem enviar
        val phase2BlockedByDaemon = ClusterPhase2Controller(
            controller = controller,
            passiveBuffer = ring,
            backupManager = backupMgr,
            journalManager = journalMgr,
            userRccDir = userDir,
            translateDestDir = translateDest,
            parkGearVerifier = {
                ClusterAutoServiceBinder.GearReadResult(false, 4, "autoservice:mock", "Marcha D no daemon")
            },
            sleeper = {},
            logSink = {},
        )
        val blockedRes = phase2BlockedByDaemon.installTranslateRcc(
            fileName = newName,
            inswver = "6125f_240815",
            isParkConfirmed = true, // IPC mentiu/ficou desatualizado
            manualConfirmed = true,
            expectedUiVersionOverride = "Di3F_V0001",
        )
        assertFalse(blockedRes.ok)
        assertTrue(blockedRes.blockedReason!!.contains("revalidação do daemon", ignoreCase = true))
        assertFalse(File(translateDest, newName).exists())
        assertTrue(preExisting.exists())

        // Prepara previousNaviType=2 no journal para validar Fix (b)
        journalMgr.markDirtyForPhase2(
            stage = "PROJECTING",
            commandLabel = "16->35",
            reason = "preexisting_navi",
            previousNaviType = 2,
        )

        val phase2Ok = ClusterPhase2Controller(
            controller = controller,
            passiveBuffer = ring,
            backupManager = backupMgr,
            journalManager = journalMgr,
            userRccDir = userDir,
            translateDestDir = translateDest,
            parkGearVerifier = {
                ClusterAutoServiceBinder.GearReadResult(true, 1, "autoservice:mock", "Marcha P ok")
            },
            sleeper = {},
            logSink = {},
        )

        // Fix (c) + (d): timeout com expectedUiVersionOverride -> chamou registerCallback() E removeu arquivo recém-copiado
        sendReply = false
        val timeoutRes = phase2Ok.installTranslateRcc(
            fileName = newName,
            inswver = "6125f_240815",
            isParkConfirmed = true,
            manualConfirmed = true,
            expectedUiVersionOverride = "Di3F_V0001",
            responseTimeoutMs = 80L,
        )
        assertFalse(timeoutRes.ok)
        assertTrue("registerCallback() deve ser chamado mesmo com expectedUiVersionOverride", registerCallbackCalls >= 1)
        assertFalse("Arquivo recém-copiado deve ser removido no timeout", File(translateDest, newName).exists())
        assertTrue("Arquivo pré-existente nunca pode ser removido", preExisting.exists())
        assertTrue("Backup SHA-256 deve continuar íntegro", backupMgr.verifyBackup(timeoutRes.backupId!!).ok)

        // Fix (c): rejeição 9010 também remove arquivo recém-copiado e preserva pré-existente
        sendReply = true
        replyStateCode = 3
        replyErrorCode = 9010
        val rejectedRes = phase2Ok.installTranslateRcc(
            fileName = newName,
            inswver = "6125f_240815",
            isParkConfirmed = true,
            manualConfirmed = true,
            expectedUiVersionOverride = "Di3F_V0001",
        )
        assertFalse(rejectedRes.ok)
        assertFalse("Arquivo recém-copiado deve ser removido na rejeição 9010", File(translateDest, newName).exists())
        assertTrue(preExisting.exists())

        // Fix (b) + (d): sucesso com override -> preserva previousNaviType=2 e registra CMDID_5_SET_TRANSLATE + nome + SHA-256
        val cbBefore = registerCallbackCalls
        replyStateCode = 2
        replyErrorCode = 0
        val successRes = phase2Ok.installTranslateRcc(
            fileName = newName,
            inswver = "6125f_240815",
            isParkConfirmed = true,
            manualConfirmed = true,
            expectedUiVersionOverride = "Di3F_V0001",
        )
        assertTrue("Instalação válida deve passar: ${successRes.detail}", successRes.ok)
        assertTrue(registerCallbackCalls > cbBefore)
        assertTrue(File(translateDest, newName).exists())
        assertEquals(ClusterJournalState.CLEAN, journalMgr.current().state)
        assertEquals("previousNaviType deve ser preservado após cmdId=5", 2, journalMgr.current().previousNaviType)
        assertTrue(journalMgr.current().lastCommand.contains("CMDID_5_SET_TRANSLATE"))
        assertTrue(journalMgr.current().lastCommand.contains(newName))
        assertTrue(journalMgr.current().lastCommand.contains("sha256="))
        assertFalse(journalMgr.current().lastCommand.contains("18->1100ms->0"))
    }

    @Test
    fun gearboxNumericFallbacksAndStrictFailClosed() {
        // Sem BYDAutoConstants / BYDAutoFeatureIds no classpath JVM, deve resolver 1011 e 0x21200038
        assertEquals(1011, ClusterAutoServiceBinder.resolveGearboxDeviceId())
        assertEquals(0x21200038, ClusterAutoServiceBinder.resolveGearboxAutoModeFeatureId())
        assertEquals(555745336, ClusterAutoServiceBinder.FEATURE_GEAR_AUTO_MODE)
        assertEquals(1, ClusterAutoServiceBinder.GEARBOX_AUTO_MODE_P)

        val devResolved = ClusterAutoServiceBinder.resolveGearboxDeviceIdResolved()
        val featResolved = ClusterAutoServiceBinder.resolveGearboxAutoModeFeatureIdResolved()
        assertEquals("deviceFallback=1011", devResolved.origin)
        assertEquals("featureFallback=0x21200038", featResolved.origin)

        // Somente raw == 1 pode confirmar marcha P (fail-closed)
        val park = ClusterAutoServiceBinder.readGearIsParkWithReader { dev, feat ->
            assertEquals(1011, dev)
            assertEquals(0x21200038, feat)
            1 to "mock_ok"
        }
        assertTrue(park.isPark)
        assertEquals(1, park.rawValue)
        assertEquals("autoservice:binder_txn5(1011,0x21200038)", park.source)

        for (nonPark in listOf(null, 0, 2, 3, 4, -1, 65535)) {
            val res = ClusterAutoServiceBinder.readGearIsParkWithReader { _, _ -> nonPark to "mock" }
            assertFalse("raw=$nonPark não pode confirmar marcha P", res.isPark)
            assertEquals(nonPark, res.rawValue)
        }
    }

    @Test
    fun telemetryBridgeGearPriorityAndFailClosedFallback() {
        // 1) Demo sempre fail-closed
        val demoRes = com.bydmax.app.ClusterTelemetryBridge.resolveGearFailClosed(
            demo = true,
            bydGearboxReader = {
                com.bydmax.app.ClusterTelemetryBridge.RealGearReadout(true, 1, "BYDAutoGearboxDevice.getGearboxAutoModeType", "P")
            },
            directBinderReader = { ClusterAutoServiceBinder.GearReadResult(true, 1, "binder", "P") },
            feedReader = {
                com.bydmax.app.ClusterTelemetryBridge.RealGearReadout(true, 1, "feed", "P")
            },
        )
        assertFalse(demoRes.isPark)
        assertEquals("demo_mode", demoRes.source)

        // 2) BYDAutoGearboxDevice.getGearboxAutoModeType tem prioridade (inclusive para bloquear não-P)
        var binderCalled = false
        val primaryNonPark = com.bydmax.app.ClusterTelemetryBridge.resolveGearFailClosed(
            demo = false,
            bydGearboxReader = {
                com.bydmax.app.ClusterTelemetryBridge.RealGearReadout(false, 4, "BYDAutoGearboxDevice.getGearboxAutoModeType", "D")
            },
            directBinderReader = {
                binderCalled = true
                ClusterAutoServiceBinder.GearReadResult(true, 1, "binder", "P")
            },
            feedReader = { null },
        )
        assertFalse(primaryNonPark.isPark)
        assertEquals(4, primaryNonPark.rawValue)
        assertEquals("BYDAutoGearboxDevice.getGearboxAutoModeType", primaryNonPark.source)
        assertFalse("Binder não deve sobrescrever leitura válida não-P do BYDAutoGearboxDevice", binderCalled)

        // 3) Quando BYDAutoGearboxDevice retorna null, cai no fallback ClusterAutoServiceBinder
        val binderPark = com.bydmax.app.ClusterTelemetryBridge.resolveGearFailClosed(
            demo = false,
            bydGearboxReader = { null },
            directBinderReader = {
                ClusterAutoServiceBinder.GearReadResult(true, 1, "autoservice:binder_txn5(1011,0x21200038)", "P ok")
            },
            feedReader = { null },
        )
        assertTrue(binderPark.isPark)
        assertEquals(1, binderPark.rawValue)
        assertEquals("autoservice:binder_txn5(1011,0x21200038)", binderPark.source)

        // 4) Se ambos falham e Binder retorna raw=null, mantém fail-closed
        val unavailable = com.bydmax.app.ClusterTelemetryBridge.resolveGearFailClosed(
            demo = false,
            bydGearboxReader = { null },
            directBinderReader = {
                ClusterAutoServiceBinder.GearReadResult(false, null, "autoservice:binder_txn5(1011,0x21200038)", "sem binder")
            },
            feedReader = { null },
        )
        assertFalse(unavailable.isPark)
        assertNull(unavailable.rawValue)
        assertTrue(unavailable.source.contains("BYDAutoGearboxDevice"))
        assertTrue(unavailable.source.contains("1011"))
    }
}
