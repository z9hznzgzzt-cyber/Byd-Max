package com.bydmax.app.cluster.lab

import com.bydmax.app.BuildConfig
import com.bydmax.app.cluster.AndroidAutoContainerTransport
import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.AutoContainerTransport
import com.bydmax.app.cluster.ClusterIpcProtocol
import com.bydmax.app.cluster.ClusterIpcRequest
import com.bydmax.app.cluster.ClusterIpcServer
import com.bydmax.app.cluster.ClusterMode
import com.bydmax.app.cluster.ClusterWatchdog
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

class Version074ClusterLabTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun versionMetadataIs074Code43AndExpectedClusterPathMappingMatchesSpec() {
        assertTrue(BuildConfig.VERSION_NAME.startsWith("0.7."))
        assertTrue(BuildConfig.VERSION_CODE >= 43)

        // Di3.0* / 6125f* / Di4.0* -> /sdcard/.cluster
        for (v in listOf("Di3.0_SongPro_2025", "6125f_240815", "Di4.0_Seal_2024")) {
            val res = ClusterLabPaths.resolveExpectedClusterPath(v)
            assertEquals("Esperado /sdcard/.cluster para $v", "/sdcard/.cluster", res.expectedPath)
        }
        // DiLink50F_LC* / Di5.0* / Di6.0* / DiLink100f* -> /cluster
        for (v in listOf("DiLink50F_LC_2501", "Di5.0_Dolphin", "Di6.0_Tang", "DiLink100f_Pro")) {
            val res = ClusterLabPaths.resolveExpectedClusterPath(v)
            assertEquals("Esperado /cluster para $v", "/cluster", res.expectedPath)
        }
        assertEquals("DESCONHECIDO", ClusterLabPaths.resolveExpectedClusterPath("").expectedPath)
    }

    @Test
    fun clusterToPadResDecodingFormattingErrorCodesAndPhase1ReadOnlyGuard() {
        // 1. Decodifica todos os 13 slots (intParam1..5, strParam1..5, arrayParam)
        val rawArr = byteArrayOf(0x01, 0x2A, 0x7F, 0xFF.toByte(), 0x10)
        val original = ClusterToPadRes(
            cmdId = IntercomFlatBufferCodec.CMD_QUERY_RESPOND,
            subId = IntercomFlatBufferCodec.SUBID_QUERY_SKIN,
            intParam1 = 0,
            intParam2 = 12,
            intParam3 = 34,
            intParam4 = 56,
            intParam5 = 78,
            strParam1 = "skin_default.rcc",
            strParam2 = "v20250425",
            strParam3 = "active",
            strParam4 = "slot4",
            strParam5 = "ok",
            arrayParamSize = rawArr.size,
        )
        val encoded = ClusterToPadResCodec.encodeFull(original, rawArr)
        val decoded = ClusterToPadResCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(1001, decoded!!.cmdId)
        assertEquals(1, decoded.subId)
        assertEquals(0, decoded.intParam1)
        assertEquals(12, decoded.intParam2)
        assertEquals(34, decoded.intParam3)
        assertEquals(56, decoded.intParam4)
        assertEquals(78, decoded.intParam5)
        assertEquals("skin_default.rcc", decoded.strParam1)
        assertEquals("v20250425", decoded.strParam2)
        assertEquals("active", decoded.strParam3)
        assertEquals("slot4", decoded.strParam4)
        assertEquals("ok", decoded.strParam5)
        assertEquals(5, decoded.arrayParamSize)
        assertEquals("012A7FFF10", decoded.arrayParamPreviewHex)

        val formatted = decoded.formatCompact()
        assertTrue(formatted.contains("cmd=1001/SKIN(1)"))
        assertTrue(formatted.contains("status=0(OK)"))
        assertTrue(formatted.contains("arrLen=5"))
        assertTrue(formatted.contains("s1=\"skin_default.rcc\""))

        // 2. Mapeamento completo de códigos de erro -1..-8 e 9001..9012 (9008 = sucesso idempotente na Fase 2)
        for (errCode in (-8..-1).toList() + (9001..9012).toList()) {
            val info = ClusterToPadResCodec.describeStatus(errCode)
            assertEquals(errCode, info.code)
            if (errCode == 9008) {
                assertFalse("Código 9008 deve ser sucesso idempotente", info.isError)
            } else {
                assertTrue("Código $errCode deve ser marcado como erro", info.isError)
            }
            assertTrue(info.name.isNotBlank())
            assertTrue(info.description.isNotBlank())
        }
        val okInfo = ClusterToPadResCodec.describeStatus(0)
        assertFalse(okInfo.isError)
        assertEquals("OK", okInfo.name)

        // 3. Trava Fase 1 (100% somente-leitura no Canal 8): permite APENAS CMDID_1_QUERY (subId=0..4)
        for (subId in 0..4) {
            val q = ClusterToPadResCodec.encodeReadOnlyQuery(subId)
            assertNull("CMD_QUERY subId=$subId deve ser aceito", ClusterToPadResCodec.validatePhase1ReadOnlyChannel8(q))
        }
        // Proíbe CMDID_2_SET_SKIN, CMDID_3_SET_CARBODY, CMDID_4_SET_NFC, CMDID_5_SET_TRANSLATE
        val sentPayloads = mutableListOf<ByteArray>()
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(true, returnCode = 0)
                override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                    sentPayloads.add(payload)
                    return AutoContainerCallResult(true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = {},
        )
        for (forbiddenCmd in listOf(
            IntercomFlatBufferCodec.CMD_SET_SKIN,
            IntercomFlatBufferCodec.CMD_SET_CARBODY,
            IntercomFlatBufferCodec.CMD_SET_NFC,
            IntercomFlatBufferCodec.CMD_SET_TRANSLATE,
        )) {
            val writePayload = IntercomFlatBufferCodec.encode(IntercomMessage(cmdId = forbiddenCmd, subId = 1))
            assertNotNull(ClusterToPadResCodec.validatePhase1ReadOnlyChannel8(writePayload))
            val res = controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, writePayload)
            assertFalse("AutoContainerController deve bloquear cmdId=$forbiddenCmd no Canal 8", res.success)
        }
        assertTrue("Nenhum comando de escrita pode atingir o transporte no Canal 8", sentPayloads.isEmpty())

        // Permite CMD_QUERY (subId=0) no Canal 8
        val allowedQuery = ClusterToPadResCodec.encodeReadOnlyQuery(0)
        assertTrue(controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, allowedQuery).success)
        assertEquals(1, sentPayloads.size)
    }

    @Test
    fun passiveRingBufferBoundsTo200AndResolvesSerializedChannel8QueriesWithTimeout() {
        val ring = PassiveChannel8RingBuffer(capacity = 5)
        repeat(8) { idx ->
            ring.record(channel = 8, methodName = "onRecv2", payload = byteArrayOf(idx.toByte()))
        }
        assertEquals(5, ring.size())
        assertEquals(listOf(4L, 5L, 6L, 7L, 8L), ring.snapshot().map { it.seq })

        // Fila serializada 0..4: responde subId 0 e 1, e sofre timeout nos demais
        val liveRing = PassiveChannel8RingBuffer(capacity = 200)
        val probes = ClusterLabProbes(clusterRoots = emptyList())
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(true, returnCode = 0)
                override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                    val req = ClusterToPadResCodec.decode(payload)!!
                    if (req.subId == 0 || req.subId == 1) {
                        val replyBytes = ClusterToPadResCodec.encodeFull(
                            ClusterToPadRes(
                                cmdId = IntercomFlatBufferCodec.CMD_QUERY_RESPOND,
                                subId = req.subId,
                                intParam1 = if (req.subId == 0) 0 else 9004,
                                strParam1 = "resp_${req.subId}",
                            ),
                        )
                        Thread {
                            Thread.sleep(15L)
                            liveRing.record(
                                channel = IntercomFlatBufferCodec.CHANNEL_INTERCOM,
                                methodName = "onCallback2",
                                payload = replyBytes,
                            )
                        }.start()
                    }
                    return AutoContainerCallResult(true, returnCode = 0, detail = "sent")
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = {},
        )

        val results = probes.queryChannel8AllReadOnly(
            controller = controller,
            passiveBuffer = liveRing,
            perQueryTimeoutMs = 80L,
        )
        assertEquals(5, results.size)
        assertTrue(results[0].responded)
        assertEquals("resp_0", results[0].response?.strParam1)
        assertTrue(results[1].responded)
        assertEquals(9004, results[1].response?.intParam1)
        assertTrue(results[1].statusSummary.contains("9004"))
        assertTrue(results[2].timedOut)
        assertTrue(results[3].timedOut)
        assertTrue(results[4].timedOut)
    }

    @Test
    fun snapshotDiffEngineDetectsFilesPropsNaviTypeChannel8AndDisplays() {
        val snapA = ClusterLabSnapshot(
            id = "snap_A",
            label = "Antes DashArc",
            capturedAtMs = 1_000L,
            capturedAtIso = "2026-12-22T10:00:00",
            env = SystemEnvInfo(
                inswver = "Di3.0_SongPro",
                fissionSingleOs = "0",
                expectedClusterPath = "/sdcard/.cluster",
            ),
            instrumentNaviType = InstrumentNaviTypeInfo(
                available = true,
                rawValue = 1,
                label = InstrumentNaviTypeInfo.labelForValue(1),
            ),
            displays = listOf(
                DisplaySummaryEntry(1, "fission_bg_xdjaVirtualSurface", 1280, 480, 320, "FLAG_PRESENTATION", "com.byd.container"),
            ),
            clusterWindows = listOf(
                WindowStackEntry(1, "StatusBarCluster", "com.byd.cluster", "TYPE_SYSTEM_OVERLAY", true),
            ),
            inventories = listOf(
                LabRootInventory(
                    rootPath = "/sdcard/.cluster",
                    rootStatus = LabDirStatus.EXISTS_FILES,
                    subfolders = listOf(
                        LabSubfolderStatus("skin", LabDirStatus.EXISTS_FILES, 2, 200L),
                        LabSubfolderStatus("carbody", LabDirStatus.EXISTS_EMPTY, 0, 0L),
                    ),
                    files = listOf(
                        LabFileEntry("skin/base.rcc", 100L, 10L, "aaa111"),
                        LabFileEntry("skin/old.rcc", 100L, 10L, "bbb222"),
                    ),
                ),
            ),
            channel8Queries = listOf(
                Channel8QueryResult(
                    subId = 1,
                    subIdName = "SKIN",
                    sentOk = true,
                    responded = true,
                    response = ClusterToPadRes(1001, 1, intParam1 = 0, strParam1 = "default_theme"),
                ),
            ),
        )

        val snapB = snapA.copy(
            id = "snap_B",
            label = "Durante DashArc",
            capturedAtMs = 2_000L,
            env = snapA.env.copy(fissionSingleOs = "1"),
            instrumentNaviType = InstrumentNaviTypeInfo(
                available = true,
                rawValue = 4,
                label = InstrumentNaviTypeInfo.labelForValue(4),
            ),
            displays = listOf(
                DisplaySummaryEntry(1, "fission_bg_xdjaVirtualSurface", 1280, 720, 320, "FLAG_PRESENTATION", "com.byd.container"),
            ),
            clusterWindows = listOf(
                WindowStackEntry(1, "DashArcPresentation", "com.dasharc.app", "TYPE_APPLICATION_OVERLAY", true),
            ),
            inventories = listOf(
                LabRootInventory(
                    rootPath = "/sdcard/.cluster",
                    rootStatus = LabDirStatus.EXISTS_FILES,
                    subfolders = listOf(
                        LabSubfolderStatus("skin", LabDirStatus.EXISTS_FILES, 2, 250L),
                        LabSubfolderStatus("carbody", LabDirStatus.EXISTS_FILES, 1, 50L),
                    ),
                    files = listOf(
                        LabFileEntry("skin/base.rcc", 150L, 20L, "ccc333"), // MODIFIED
                        LabFileEntry("carbody/dasharc.rcc", 50L, 20L, "ddd444"), // ADDED
                        // skin/old.rcc REMOVED
                    ),
                ),
            ),
            channel8Queries = listOf(
                Channel8QueryResult(
                    subId = 1,
                    subIdName = "SKIN",
                    sentOk = true,
                    responded = true,
                    response = ClusterToPadRes(1001, 1, intParam1 = 0, strParam1 = "dasharc_nobars"),
                ),
            ),
        )

        val report = ClusterLabDiffEngine.diff(snapA, snapB, nowMs = 3_000L)
        assertTrue(report.hasAnyDifference)
        // Props
        assertEquals(1, report.propDiffs.size)
        assertEquals("ro.build.system.fission_single_os", report.propDiffs[0].field)
        // INSTRUMENT_NAVI_TYPE
        assertNotNull(report.naviTypeDiff)
        assertTrue(report.naviTypeDiff!!.valueA.contains("1 = Off"))
        assertTrue(report.naviTypeDiff!!.valueB.contains("4 = Full"))
        // Arquivos: 1 ADDED, 1 REMOVED, 1 MODIFIED
        assertEquals(3, report.fileDiffs.size)
        assertEquals(FileChangeType.ADDED, report.fileDiffs.first { it.relativePath == "carbody/dasharc.rcc" }.changeType)
        assertEquals(FileChangeType.MODIFIED, report.fileDiffs.first { it.relativePath == "skin/base.rcc" }.changeType)
        assertEquals(FileChangeType.REMOVED, report.fileDiffs.first { it.relativePath == "skin/old.rcc" }.changeType)
        // Canal 8
        assertEquals(1, report.channel8Diffs.size)
        assertEquals("strParam1", report.channel8Diffs[0].field)
        assertEquals("default_theme", report.channel8Diffs[0].valueA)
        assertEquals("dasharc_nobars", report.channel8Diffs[0].valueB)
        // Displays & janelas
        assertEquals(1, report.displayDiffs.size)
        assertTrue(report.displayDiffs[0].contains("1280x720"))
        assertEquals(2, report.windowDiffs.size)

        // Exportação JSON válida e round-trip de Snapshot
        val exported = ClusterLabDiffEngine.exportDiffToDir(report, tempFolder.newFolder("lab_export"))
        assertTrue(exported.exists() && exported.length() > 50L)
        val parsedDiff = LabJson.parseObject(exported.readText(StandardCharsets.UTF_8))
        assertNotNull(parsedDiff)
        assertEquals(true, parsedDiff!!["hasAnyDifference"])

        val roundTripSnap = ClusterLabSnapshot.fromJson(snapB.toJson())
        assertEquals(snapB.id, roundTripSnap?.id)
        assertEquals(snapB.instrumentNaviType.rawValue, roundTripSnap?.instrumentNaviType?.rawValue)
        assertEquals(snapB.channel8Queries.first().response?.strParam1, roundTripSnap?.channel8Queries?.first()?.response?.strParam1)
    }

    @Test
    fun backupManifestSha256CreationVerificationCorruptionDetectionAndSafeRestore() {
        val sdCluster = tempFolder.newFolder("sdcard_cluster")
        val sysCluster = tempFolder.newFolder("sys_cluster")
        val backupRoot = tempFolder.newFolder("backups")

        val skinFile = File(sdCluster, "skin/theme.rcc").apply {
            parentFile!!.mkdirs()
            writeText("ORIGINAL_SKIN_PAYLOAD_001", StandardCharsets.UTF_8)
        }
        val nfcFile = File(sysCluster, "nfc/card.bin").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(10, 20, 30, 40, 50))
        }
        val origSkinSha = ClusterLabPaths.computeSha256(skinFile).sha256!!
        val origNfcSha = ClusterLabPaths.computeSha256(nfcFile).sha256!!

        val mgr = ClusterLabBackupManager(
            backupRootDir = backupRoot,
            sdcardClusterDir = sdCluster,
            systemClusterDir = sysCluster,
            clockMs = { 1_700_000_000_000L },
        )

        // 1. Cria backup 1-clique com verificação SHA-256 pós-cópia
        val (ok, manifest) = mgr.createOneClickBackup()
        assertTrue(ok)
        assertNotNull(manifest)
        assertEquals(2, manifest!!.totalFiles)
        assertTrue(manifest.verifiedAfterCopy)
        assertEquals(origSkinSha, manifest.files.first { it.relativePath == "skin/theme.rcc" }.sha256)
        assertEquals(origNfcSha, manifest.files.first { it.relativePath == "nfc/card.bin" }.sha256)

        // Origem intacta
        assertEquals("ORIGINAL_SKIN_PAYLOAD_001", skinFile.readText(StandardCharsets.UTF_8))

        // 2. Verificação íntegra
        val verifyOk = mgr.verifyBackup(manifest.backupId)
        assertTrue(verifyOk.ok)
        assertEquals(2, verifyOk.verifiedFiles)

        // 3. Modifica arquivos de origem e restaura com validação pré/pós SHA-256
        skinFile.writeText("MODIFIED_BY_EXPERIMENT", StandardCharsets.UTF_8)
        nfcFile.delete()
        val restoreOk = mgr.restoreBackup(manifest.backupId)
        assertTrue(restoreOk.ok)
        assertTrue(restoreOk.preVerifyOk)
        assertEquals(2, restoreOk.restoredFiles)
        assertEquals(2, restoreOk.postVerifiedFiles)
        assertEquals("ORIGINAL_SKIN_PAYLOAD_001", skinFile.readText(StandardCharsets.UTF_8))
        assertEquals(origNfcSha, ClusterLabPaths.computeSha256(nfcFile).sha256)

        // 4. Corrompe um arquivo dentro do backup -> pré-validação deve abortar SEM tocar na origem
        val backupSkinCopy = File(File(backupRoot, manifest.backupId), "sdcard_cluster/skin/theme.rcc")
        backupSkinCopy.writeText("CORRUPTED_BACKUP_DATA", StandardCharsets.UTF_8)
        skinFile.writeText("KEEP_CURRENT_ORIGIN", StandardCharsets.UTF_8)

        val verifyBad = mgr.verifyBackup(manifest.backupId)
        assertFalse(verifyBad.ok)
        assertEquals(1, verifyBad.corruptedFiles.size)

        val restoreAborted = mgr.restoreBackup(manifest.backupId)
        assertFalse(restoreAborted.ok)
        assertFalse(restoreAborted.preVerifyOk)
        assertEquals(0, restoreAborted.restoredFiles)
        assertEquals("KEEP_CURRENT_ORIGIN", skinFile.readText(StandardCharsets.UTF_8))
    }

    @Test
    fun journalWriteBeforeSendBlocksOnFailedRestoreCleansOnRc0AndRecoversOnStartupAndDeadMan() {
        val journalFile = File(tempFolder.root, "bydmax_cluster_journal.json")
        var nowMs = 10_000L
        val sleeps = mutableListOf<Long>()
        val journal = ClusterLabJournalManager(
            journalFile = journalFile,
            clockMs = { nowMs },
            sleeper = { ms ->
                sleeps.add(ms)
                nowMs += ms
            },
            logSink = {},
        )

        // Estado inicial CLEAN
        assertEquals(ClusterJournalState.CLEAN, journal.current().state)
        assertTrue(journal.canActivateProjection().first)

        // 1. Write-before-send: persiste DIRTY em disco ANTES de enviar projeção
        val (marked, err) = journal.markDirtyBeforeSend("setMode:16", "test_projection")
        assertTrue(marked)
        assertNull(err)
        assertTrue(journalFile.exists())
        val persistedDirty = ClusterJournalRecord.fromJson(journalFile.readText(StandardCharsets.UTF_8))
        assertEquals(ClusterJournalState.DIRTY, persistedDirty?.state)
        assertEquals("setMode:16", persistedDirty?.lastCommand)

        // 2. Falha na restauração (rc != 0) mantém DIRTY e BLOQUEIA novas ativações
        val failSent = mutableListOf<Int>()
        val failedRestore = journal.executeValidatedSafeReturn(
            sendCommand = { cmd ->
                failSent.add(cmd)
                AutoContainerCallResult(success = false, returnCode = -4, detail = "sem callback")
            },
            reason = "test_fail",
        )
        assertFalse(failedRestore.ok)
        assertEquals(-4, failedRestore.returnCode)
        assertEquals(ClusterJournalState.DIRTY, journal.current().state)
        assertTrue(journal.current().restoreBlocked)

        val (canActivateAfterFail, blockMsg) = journal.canActivateProjection()
        assertFalse(canActivateAfterFail)
        assertNotNull(blockMsg)
        assertFalse(journal.markDirtyBeforeSend("setMode:16", "should_be_blocked").first)

        // 3. Retorno seguro 18 -> 1100 ms -> 0 com rc=0 limpa journal para CLEAN e desbloqueia
        val okSent = mutableListOf<Int>()
        sleeps.clear()
        val okRestore = journal.executeValidatedSafeReturn(
            sendCommand = { cmd ->
                okSent.add(cmd)
                AutoContainerCallResult(success = true, returnCode = 0, detail = "ok")
            },
            reason = "test_recover_ok",
        )
        assertTrue(okRestore.ok)
        assertEquals(0, okRestore.returnCode)
        assertEquals(listOf(18, 0), okSent)
        assertEquals(listOf(1_100L), sleeps)
        assertEquals(ClusterJournalState.CLEAN, journal.current().state)
        assertFalse(journal.current().restoreBlocked)
        assertTrue(journal.canActivateProjection().first)

        // 4. Simula crash/reboot com journal DIRTY em disco -> nova instância recupera automaticamente no startup
        assertTrue(journal.markDirtyBeforeSend("setMode:16", "before_crash").first)
        val startupSent = mutableListOf<Int>()
        val startupSleeps = mutableListOf<Long>()
        val rebootedJournal = ClusterLabJournalManager(
            journalFile = journalFile,
            clockMs = { nowMs },
            sleeper = { ms -> startupSleeps.add(ms) },
            logSink = {},
        )
        val recoveryRes = rebootedJournal.recoverIfDirtyOnStartup(
            serviceAvailable = { true },
            sendCommand = { cmd ->
                startupSent.add(cmd)
                AutoContainerCallResult(success = true, returnCode = 0)
            },
        )
        assertNotNull(recoveryRes)
        assertTrue(recoveryRes!!.ok)
        assertEquals(listOf(18, 0), startupSent)
        assertEquals(listOf(1_100L), startupSleeps)
        assertEquals(ClusterJournalState.CLEAN, rebootedJournal.current().state)
        assertEquals(1, rebootedJournal.current().recoveryCount)

        // 5. Dead-man switch dispara automaticamente após timeout quando DIRTY
        rebootedJournal.configureDeadMan(enabled = true, timeoutMs = 15_000L)
        assertTrue(rebootedJournal.markDirtyBeforeSend("setMode:17", "abandoned_session").first)
        nowMs += 10_000L
        assertNull(
            "Antes do timeout não deve disparar",
            rebootedJournal.checkDeadManAndRecover({ true }, { AutoContainerCallResult(true, returnCode = 0) }),
        )
        nowMs += 6_000L // total 16s >= 15s
        val dmSent = mutableListOf<Int>()
        val dmRes = rebootedJournal.checkDeadManAndRecover(
            serviceAvailable = { true },
            sendCommand = { cmd ->
                dmSent.add(cmd)
                AutoContainerCallResult(true, returnCode = 0)
            },
        )
        assertNotNull(dmRes)
        assertTrue(dmRes!!.ok)
        assertEquals(listOf(18, 0), dmSent)
        assertEquals(ClusterJournalState.CLEAN, rebootedJournal.current().state)
        assertEquals(2, rebootedJournal.current().recoveryCount)
    }

    @Test
    fun filesystemInventoryReportsRootAndSubfolderStatusesAndRespectsHashLimit() {
        val sdRoot = tempFolder.newFolder("inv_sdcard")
        val missingRoot = File(tempFolder.root, "inv_missing_root")
        File(sdRoot, "skin").mkdirs()
        File(sdRoot, "carbody").mkdirs()
        File(sdRoot, "skin/a.rcc").writeText("hello", StandardCharsets.UTF_8)
        File(sdRoot, "skin/big.rcc").writeBytes(ByteArray(200))

        val probes = ClusterLabProbes(
            clusterRoots = listOf(sdRoot, missingRoot),
            maxHashBytes = 100L, // força SKIPPED_OVER_LIMIT em big.rcc
        )
        val inventories = probes.scanAllClusterRoots()
        assertEquals(2, inventories.size)

        val sdInv = inventories[0]
        assertEquals(LabDirStatus.EXISTS_FILES, sdInv.rootStatus)
        assertEquals(LabDirStatus.EXISTS_FILES, sdInv.subfolders.first { it.name == "skin" }.status)
        assertEquals(LabDirStatus.EXISTS_EMPTY, sdInv.subfolders.first { it.name == "carbody" }.status)
        assertEquals(LabDirStatus.MISSING, sdInv.subfolders.first { it.name == "nfc" }.status)
        assertEquals(LabDirStatus.MISSING, sdInv.subfolders.first { it.name == "translate" }.status)

        val small = sdInv.files.first { it.relativePath == "skin/a.rcc" }
        assertEquals("OK", small.sha256Status)
        assertNotNull(small.sha256)
        val big = sdInv.files.first { it.relativePath == "skin/big.rcc" }
        assertEquals("SKIPPED_OVER_LIMIT", big.sha256Status)
        assertNull(big.sha256)

        val missingInv = inventories[1]
        assertEquals(LabDirStatus.MISSING, missingInv.rootStatus)
        assertTrue(missingInv.subfolders.all { it.status == LabDirStatus.MISSING })
    }

    @Test
    fun daemonBridgeIpcHandlesJournalSafeReturnAndBackupEndToEnd() {
        val sent = mutableListOf<Int>()
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
                    sent.add(infoInt)
                    return AutoContainerCallResult(true, returnCode = 0, detail = "ok")
                }
            },
            displayInspector = SecondaryDisplayInspector {
                SecondaryDisplayInfo(true, 1, "fission_bg_xdjaVirtualSurface", 1280, 480, 320)
            },
            sleeper = {},
        )
        val journal = ClusterLabJournalManager(
            journalFile = File(tempFolder.root, "bridge_journal.json"),
            sleeper = {},
            logSink = {},
        )
        val bridge = ClusterLabDaemonBridge(
            controller = controller,
            storageDir = tempFolder.newFolder("bridge_storage"),
            probes = ClusterLabProbes(
                propReader = { k -> if (k == "apps.setting.product.inswver") "Di3.0_SongPro" else "" },
                shellRunner = { AndroidAutoContainerTransport.ShellOutput(0, "", "") },
                clusterRoots = listOf(tempFolder.newFolder("bridge_sd"), File(tempFolder.root, "bridge_sys_missing")),
                naviTypeReader = { InstrumentNaviTypeInfo(true, rawValue = 3, label = "3 = Small", methodUsed = "mock") },
            ),
            backupManager = ClusterLabBackupManager(
                backupRootDir = tempFolder.newFolder("bridge_backups"),
                sdcardClusterDir = tempFolder.newFolder("bridge_bk_sd"),
                systemClusterDir = File(tempFolder.root, "bridge_bk_sys"),
            ),
            journalManager = journal,
        )
        bridge.attachToDaemon()

        val server = ClusterIpcServer(
            port = 0,
            sessionToken = "secret",
            controller = controller,
            watchdog = ClusterWatchdog(onTimeout = {}),
            onShutdownRequested = {},
            labHandler = { action, arg -> bridge.handleAction(action, arg) },
        )

        // Ativar modo 16 grava DIRTY antes de enviar
        val modeRes = controller.setMode(ClusterMode.FULLSCREEN)
        assertTrue(modeRes.success)
        assertEquals(ClusterJournalState.DIRTY, journal.current().state)

        // Via IPC CMD_LAB -> journal_test_safe_return executa 18 -> 0 e limpa para CLEAN
        val reqLine = ClusterIpcProtocol.encodeRequest(
            ClusterIpcRequest(
                token = "secret",
                cmd = ClusterIpcProtocol.CMD_LAB,
                labAction = ClusterLabDaemonBridge.ACTION_JOURNAL_TEST_SAFE_RETURN,
            ),
        )
        val ipcResp = server.processLine(reqLine)
        assertTrue(ipcResp.ok)
        assertNotNull(ipcResp.labData)
        assertEquals(ClusterJournalState.CLEAN, journal.current().state)
        assertTrue(sent.takeLast(2) == listOf(18, 0))

        bridge.detachFromDaemon()
    }

    @Test
    fun sendRawCommandEnforcesMonotonicRateLimitOf1100MsBetweenType1000Calls() {
        var nowMs = 5_000L
        val sleeps = mutableListOf<Long>()
        val sent = mutableListOf<Int>()
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
                    sent.add(infoInt)
                    return AutoContainerCallResult(success = true, returnCode = 0)
                }
            },
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = { ms ->
                sleeps.add(ms)
                nowMs += ms
            },
            monotonicMs = { nowMs },
        )

        // 1º envio não aguarda
        assertTrue(controller.sendRawCommand(16).success)
        assertEquals(listOf(16), sent)
        assertTrue(sleeps.isEmpty())

        // 2º envio após 300 ms -> deve aguardar exatamente 800 ms (total 1100 ms)
        nowMs += 300L
        assertTrue(controller.sendRawCommand(35).success)
        assertEquals(listOf(16, 35), sent)
        assertEquals(listOf(800L), sleeps)

        // 3º envio após 1200 ms -> já respeitou intervalo, não deve aguardar
        nowMs += 1_200L
        assertTrue(controller.sendRawCommand(18).success)
        assertEquals(listOf(800L), sleeps)

        // 4º envio imediato (0 ms) -> deve aguardar 1100 ms completos
        assertTrue(controller.sendRawCommand(0).success)
        assertEquals(listOf(800L, 1_100L), sleeps)
        assertEquals(listOf(16, 35, 18, 0), sent)

        // Comando proibido não dispara sleeper nem atinge o transporte
        assertFalse(controller.sendRawCommand(1).success)
        assertEquals(listOf(800L, 1_100L), sleeps)
        assertEquals(4, sent.size)
    }

    @Test
    fun fileWatcherRecordsHeaderHexAndAsciiForQresRccAndHandlesMissingFilesGracefully() {
        val watchRoot = tempFolder.newFolder("watch_cluster")
        val storageDir = tempFolder.newFolder("watch_storage")

        // Teste direto do helper readFileHeader com magic Qt "qres" (16+ bytes)
        val qresBytes = byteArrayOf(
            'q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(),
            0x00, 0x00, 0x00, 0x03,
            0x00, 0x00, 0x01, 0x20,
            'B'.code.toByte(), 'Y'.code.toByte(), 'D'.code.toByte(), 0x7F,
            0xAA.toByte(), 0xBB.toByte(), // extra além de 16 bytes não entra no header
        )
        val directFile = File(watchRoot, "direct.rcc").apply { writeBytes(qresBytes) }
        val (hex, ascii) = ClusterLabSessionRecorder.readFileHeader(directFile)
        assertEquals("7172657300000003000001204259447F", hex)
        assertEquals("qres....... BYD.", ascii)

        // Arquivo inexistente -> (null, null) sem exceção
        val (missHex, missAscii) = ClusterLabSessionRecorder.readFileHeader(File(watchRoot, "gone.rcc"))
        assertNull(missHex)
        assertNull(missAscii)

        // Teste no loop ao vivo do gravador + serialização JSON
        val recorder = ClusterLabSessionRecorder(
            probes = ClusterLabProbes(
                propReader = { "" },
                shellRunner = { AndroidAutoContainerTransport.ShellOutput(0, "", "") },
                clusterRoots = emptyList(),
                naviTypeReader = { InstrumentNaviTypeInfo.unavailable("mock") },
            ),
            passiveBuffer = PassiveChannel8RingBuffer(capacity = 10),
            storageDir = storageDir,
            watchRoots = listOf(watchRoot),
            fileWatchIntervalMs = 100L,
            sampleIntervalMs = 10_000L,
            enableLogcatProcess = false,
        )

        recorder.start("qres_header_test")
        Thread.sleep(160L)

        // Cria novo arquivo .rcc com cabeçalho qres durante a captura
        val liveRcc = File(watchRoot, "skin/dasharc.rcc").apply {
            parentFile!!.mkdirs()
            writeBytes(qresBytes)
        }
        assertTrue(liveRcc.exists())

        val deadline = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < deadline && recorder.status().fileEventsCount == 0) {
            Thread.sleep(60L)
        }
        val finalStatus = recorder.stop("test_done")
        val createdEv = finalStatus.recentFileEvents.firstOrNull { it.relativePath == "skin/dasharc.rcc" }
        assertNotNull("File watcher deve capturar criação de skin/dasharc.rcc", createdEv)
        assertEquals("CREATED", createdEv!!.changeType)
        assertEquals("7172657300000003000001204259447F", createdEv.headerHex)
        assertEquals("qres....... BYD.", createdEv.headerAscii)
        assertNotNull(createdEv.sha256)

        // Confirma persistência de headerHex e headerAscii no JSON da sessão
        val jsonPath = finalStatus.savedJsonPath
        assertNotNull(jsonPath)
        val jsonText = File(jsonPath!!).readText(StandardCharsets.UTF_8)
        assertTrue(jsonText.contains("\"headerHex\": \"7172657300000003000001204259447F\""))
        assertTrue(jsonText.contains("\"headerAscii\": \"qres....... BYD.\""))
    }

    @Test
    fun systemEnvRecordsServiceChecksAndNativeMarkersAndTransportFallsBackToLowercaseService() {
        val probes = ClusterLabProbes(
            propReader = { k -> if (k == "apps.setting.product.inswver") "Di3.0_SongPro" else "" },
            shellRunner = { cmd ->
                when {
                    cmd == listOf("service", "check", "AutoContainer") ->
                        AndroidAutoContainerTransport.ShellOutput(0, "Service AutoContainer: not found", "no-AutoContainerNative")
                    cmd == listOf("service", "check", "auto_container") ->
                        AndroidAutoContainerTransport.ShellOutput(0, "Service auto_container: found", "")
                    else -> AndroidAutoContainerTransport.ShellOutput(0, "", "")
                }
            },
            clusterRoots = emptyList(),
        )
        val env = probes.readSystemEnv()
        assertEquals("Service AutoContainer: not found | no-AutoContainerNative", env.serviceChecks["service check AutoContainer"])
        assertEquals("Service auto_container: found", env.serviceChecks["service check auto_container"])
        assertTrue(env.autoContainerMarkers.contains("no-AutoContainerNative"))

        // Round-trip JSON preserva serviceChecks e autoContainerMarkers
        val roundTrip = SystemEnvInfo.fromMap(env.toMap())
        assertEquals(env.serviceChecks, roundTrip.serviceChecks)
        assertEquals(env.autoContainerMarkers, roundTrip.autoContainerMarkers)

        // Fallback automático de serviço no AndroidAutoContainerTransport
        val calls = mutableListOf<List<String>>()
        val transport = AndroidAutoContainerTransport(
            shellRunner = { cmd ->
                calls.add(cmd)
                when {
                    cmd == listOf("service", "check", "AutoContainer") ->
                        AndroidAutoContainerTransport.ShellOutput(0, "Service AutoContainer: not found", "")
                    cmd == listOf("service", "check", "auto_container") ->
                        AndroidAutoContainerTransport.ShellOutput(0, "Service auto_container: found", "")
                    else -> AndroidAutoContainerTransport.ShellOutput(0, "", "")
                }
            },
            logSink = {},
        )
        assertTrue(transport.isServiceAvailable())
        assertEquals("auto_container", transport.resolvedServiceName)
        assertTrue(calls.contains(listOf("service", "check", "AutoContainer")))
        assertTrue(calls.contains(listOf("service", "check", "auto_container")))
    }
}
