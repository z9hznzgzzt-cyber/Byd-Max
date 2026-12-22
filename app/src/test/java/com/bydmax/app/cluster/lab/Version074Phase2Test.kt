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
    }
}
