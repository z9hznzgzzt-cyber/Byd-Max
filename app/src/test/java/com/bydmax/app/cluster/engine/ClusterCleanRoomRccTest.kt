package com.bydmax.app.cluster.engine

import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.AutoContainerTransport
import com.bydmax.app.cluster.ClusterIpcProtocol
import com.bydmax.app.cluster.ClusterIpcRequest
import com.bydmax.app.cluster.ClusterIpcResponse
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.SecondaryDisplayInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ClusterCleanRoomRccTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun overlayTriggerWritesValidAtomicPngAndNeverTouchesDashArcFiles() {
        val dir = tempFolder.newFolder("translate")
        val sentinel = File(dir, "dasharc-modo.png").apply { writeText("do-not-touch") }

        assertFalse(ClusterOverlayTrigger.isTriggerEnabled(dir))

        val onRes = ClusterOverlayTrigger.writeTrigger(enabled = true, translateDir = dir)
        assertTrue(onRes.ok)
        assertTrue(onRes.enabled)
        assertEquals(2, ClusterOverlayTrigger.readPngWidth(File(dir, "bydmax_mode.png").readBytes()))
        assertTrue(ClusterOverlayTrigger.isTriggerEnabled(dir))

        val offRes = ClusterOverlayTrigger.writeTrigger(enabled = false, translateDir = dir)
        assertTrue(offRes.ok)
        assertFalse(offRes.enabled)
        assertEquals(1, ClusterOverlayTrigger.readPngWidth(File(dir, "bydmax_mode.png").readBytes()))
        assertFalse(ClusterOverlayTrigger.isTriggerEnabled(dir))

        assertTrue(sentinel.exists())
        assertEquals("do-not-touch", sentinel.readText())
    }

    @Test
    fun overlayTriggerFailClosedWhenDirMissing() {
        val missing = File(tempFolder.root, "does_not_exist")
        val offRes = ClusterOverlayTrigger.writeTrigger(enabled = false, translateDir = missing)
        assertTrue(offRes.ok)
        assertFalse(offRes.enabled)

        val onRes = ClusterOverlayTrigger.writeTrigger(enabled = true, translateDir = missing)
        assertFalse(onRes.ok)
        assertFalse(onRes.enabled)
    }

    @Test
    fun orchestratorTogglesOverlayTriggerAcrossLifecycle() {
        var nowMs = 1_000L
        val prefs = InMemoryClusterEnginePrefs()
        val triggerEvents = mutableListOf<Pair<Boolean, String>>()
        val transport = object : ClusterTransportStrategy {
            override val id = "fake"
            override val label = "Fake"
            override val supportsSplitScreen = true
            override fun isAvailable() = true
            override fun start(mode: ClusterMode) = TransportResult(ok = true, displayId = 1)
            override fun switchMode(mode: ClusterMode) = TransportResult(ok = true, displayId = 1)
            override fun stop(reason: String) = TransportResult(ok = true, displayId = -1)
        }
        val orchestrator = ClusterProjectionOrchestrator(
            prefs = prefs,
            transportProvider = { transport },
            setOverlayTrigger = { enabled, reason -> triggerEvents.add(enabled to reason) },
            elapsedClockMs = { nowMs },
            logSink = {},
        )

        assertTrue(orchestrator.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "ui").ok)
        assertTrue(triggerEvents.last().first)
        assertTrue(orchestrator.currentState().overlayTriggerActive)

        assertTrue(orchestrator.switchMode(ClusterMode.SPLIT_SCREEN).ok)
        assertFalse(triggerEvents.last().first)
        assertFalse(orchestrator.currentState().overlayTriggerActive)

        assertTrue(orchestrator.switchMode(ClusterMode.FULL_SCREEN).ok)
        assertTrue(triggerEvents.last().first)

        orchestrator.onAccOff(nowMs + 2_000L)
        assertFalse(triggerEvents.last().first)
        assertFalse(orchestrator.currentState().overlayTriggerActive)

        assertTrue(orchestrator.stop("user").ok)
        assertFalse(triggerEvents.last().first)
    }

    @Test
    fun rccProtocolRoundTripsAndBlocksForbiddenCommands() {
        assertEquals(
            "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax05.rcc",
            ClusterRccProtocol.normalizeTranslateFileName(
                "/sdcard/BYDMax/cluster_rcc/Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax05.rcc",
                "6125f_1for2_USER_SIGN_SX328",
            ),
        )
        assertEquals(
            "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax05",
            ClusterRccProtocol.normalizeTranslateFileName(
                "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax05.rcc",
                "DiLink100FZK_2025",
            ),
        )

        val setReq = ClusterRccProtocol.encodeSetTranslateRequest(
            "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax05.rcc",
            "6125f_1for2",
        )
        assertNull(ClusterRccProtocol.validateSetTranslateOnly(setReq))

        for (forbidden in listOf(
            IntercomFlatBufferCodec.CMD_SET_SKIN,
            IntercomFlatBufferCodec.CMD_SET_CARBODY,
            IntercomFlatBufferCodec.CMD_SET_NFC,
        )) {
            val bad = ClusterRccProtocol.encodeFull(ClusterRccMessage(cmdId = forbidden, subId = 0, strParam1 = "x.rcc"))
            assertNotNull(ClusterRccProtocol.validateSetTranslateOnly(bad))
        }

        val okReply = ClusterRccProtocol.decodeSetTranslateReply(
            ClusterRccMessage(cmdId = IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND, subId = 0, intParam1 = 2, intParam3 = 0),
        )
        assertTrue(okReply.isSuccess)

        val deferredReply = ClusterRccProtocol.decodeSetTranslateReply(
            ClusterRccMessage(cmdId = IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND, subId = 0, intParam1 = 4, intParam3 = 0),
        )
        assertTrue(deferredReply.isSuccess)

        val idempotentReply = ClusterRccProtocol.decodeSetTranslateReply(
            ClusterRccMessage(cmdId = IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND, subId = 0, intParam1 = 3, intParam3 = 9008),
        )
        assertTrue(idempotentReply.isSuccess)
        assertTrue(idempotentReply.isIdempotentAlreadyActive)
    }

    @Test
    fun rccInstallerEnforcesParkHeaderVersionBackupAndRollback() {
        val userDir = tempFolder.newFolder("user_rcc")
        val translateDir = tempFolder.newFolder("dest_translate")
        val backupDir = tempFolder.newFolder("backups")
        val uiVer = "Di3F_DynastyOceanTranslate_V0001"
        val rccName = "${uiVer}_Translate_BYDMax05.rcc"
        val oemName = "${uiVer}_Translate_OEMRestore01.rcc"

        File(userDir, rccName).writeBytes(byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 1, 2, 3))
        File(userDir, oemName).writeBytes(byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 9, 8, 7))
        File(userDir, "bad_magic.rcc").writeBytes(byteArrayOf(0, 1, 2, 3, 4))
        File(userDir, "WRONG_Translate_Test.rcc").writeBytes(byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 5))
        File(translateDir, "existing.rcc").writeBytes(byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 42))

        val replyBuffer = Channel8ReplyBuffer()
        val sentCmds = mutableListOf<Int>()
        val transport = object : AutoContainerTransport {
            override fun isServiceAvailable() = true
            override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(true, returnCode = 0)
            override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                val msg = ClusterRccProtocol.decode(payload)!!
                sentCmds.add(msg.cmdId)
                if (msg.cmdId == IntercomFlatBufferCodec.CMD_SET_TRANSLATE) {
                    val reply = ClusterRccProtocol.encodeFull(
                        ClusterRccMessage(
                            cmdId = IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND,
                            subId = 0,
                            intParam1 = 2,
                            intParam3 = 0,
                            strParam1 = msg.strParam1,
                        ),
                    )
                    Thread {
                        Thread.sleep(20)
                        replyBuffer.recordPayload(IntercomFlatBufferCodec.CHANNEL_INTERCOM, reply)
                    }.start()
                }
                return AutoContainerCallResult(true, returnCode = 0)
            }
        }
        val controller = AutoContainerController(
            transport = transport,
            displayInspector = { SecondaryDisplayInfo.unavailable() },
        )
        var isPark = false
        val installer = ClusterRccInstaller(
            controller = controller,
            replyBuffer = replyBuffer,
            userRccDir = userDir,
            translateDestDir = translateDir,
            backupRootDir = backupDir,
            propReader = { "6125f_1for2" },
            parkGearChecker = { isPark to if (isPark) "P" else "D" },
        )

        // Manual confirm obrigatório
        assertFalse(installer.installRcc(rccName, manualConfirmed = false, expectedUiVersionOverride = uiVer).ok)
        // Marcha P obrigatória
        assertFalse(installer.installRcc(rccName, manualConfirmed = true, expectedUiVersionOverride = uiVer).ok)

        isPark = true
        // Path traversal bloqueado
        assertFalse(installer.installRcc("../$rccName", manualConfirmed = true, expectedUiVersionOverride = uiVer).ok)
        // Magic inválido bloqueado
        assertFalse(installer.installRcc("bad_magic.rcc", manualConfirmed = true, expectedUiVersionOverride = uiVer).ok)
        // uiVersion incompatível bloqueado
        assertFalse(installer.installRcc("WRONG_Translate_Test.rcc", manualConfirmed = true, expectedUiVersionOverride = uiVer).ok)
        // sendInfo2 padrão continua bloqueando cmdId=5!
        val rawSet = ClusterRccProtocol.encodeSetTranslateRequest(rccName, "6125f_1for2")
        assertFalse(controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, rawSet).success)

        // Instalação válida cria backup e envia cmdId=5 pela porta controlada
        val installRes = installer.installRcc(rccName, manualConfirmed = true, expectedUiVersionOverride = uiVer)
        assertTrue(installRes.detail, installRes.ok)
        assertTrue(File(translateDir, rccName).exists())
        assertNotNull(installRes.backupDir)
        assertTrue(File(installRes.backupDir!!, "existing.rcc").exists())
        assertEquals(listOf(IntercomFlatBufferCodec.CMD_SET_TRANSLATE), sentCmds)

        // Ativa gatilho e executa rollback OEM
        assertTrue(ClusterOverlayTrigger.writeTrigger(true, translateDir).ok)
        assertTrue(ClusterOverlayTrigger.isTriggerEnabled(translateDir))
        val rbRes = installer.rollbackToOem(
            installOemRccIfPresent = true,
            manualConfirmed = true,
            expectedUiVersionOverride = uiVer,
        )
        assertTrue(rbRes.detail, rbRes.ok)
        assertFalse(ClusterOverlayTrigger.isTriggerEnabled(translateDir))
        assertTrue(File(translateDir, oemName).exists())
    }

    @Test
    fun ipcProtocolRoundTripsNewRccFields() {
        val req = ClusterIpcRequest(
            token = "abc",
            cmd = ClusterIpcProtocol.CMD_RCC_INSTALL,
            force = true,
            fileName = "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax06Diag.rcc",
        )
        val decoded = ClusterIpcProtocol.decodeRequest(ClusterIpcProtocol.encodeRequest(req))
        assertNotNull(decoded)
        assertEquals(ClusterIpcProtocol.CMD_RCC_INSTALL, decoded!!.cmd)
        assertEquals(req.fileName, decoded.fileName)
        assertTrue(decoded.force)

        val resp = ClusterIpcResponse(
            ok = true,
            detail = "ok",
            rccFiles = listOf(
                "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax06.rcc",
                "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax06Diag.rcc",
                "Di3F_DynastyOceanTranslate_V0001_Translate_OEMRestore01.rcc",
            ),
        )
        val decodedResp = ClusterIpcProtocol.decodeResponse(ClusterIpcProtocol.encodeResponse(resp))
        assertNotNull(decodedResp)
        assertEquals(resp.rccFiles, decodedResp!!.rccFiles)
    }

    @Test
    fun rccInstallerKeepsCopiedFileOnTimeoutAndNeverDeletesSource() {
        val userDir = tempFolder.newFolder("user_rcc_timeout")
        val translateDir = tempFolder.newFolder("dest_translate_timeout")
        val backupDir = tempFolder.newFolder("backups_timeout")
        val uiVer = "Di3F_DynastyOceanTranslate_V0001"
        val rccName = "${uiVer}_Translate_BYDMax06Diag.rcc"
        val srcFile = File(userDir, rccName).apply {
            writeBytes(byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 1, 2, 3))
        }

        val replyBuffer = Channel8ReplyBuffer()
        val transport = object : AutoContainerTransport {
            override fun isServiceAvailable() = true
            override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(true, returnCode = 0)
            override fun sendInfo2(type: Int, payload: ByteArray) = AutoContainerCallResult(true, returnCode = 0)
        }
        val controller = AutoContainerController(
            transport = transport,
            displayInspector = { SecondaryDisplayInfo.unavailable() },
        )
        val installer = ClusterRccInstaller(
            controller = controller,
            replyBuffer = replyBuffer,
            userRccDir = userDir,
            translateDestDir = translateDir,
            backupRootDir = backupDir,
            propReader = { "6125f_1for2" },
            parkGearChecker = { true to "P" },
        )

        val res = installer.installRcc(
            fileName = rccName,
            manualConfirmed = true,
            expectedUiVersionOverride = uiVer,
            responseTimeoutMs = 50L,
        )
        assertFalse(res.ok)
        assertTrue(srcFile.exists())
        assertTrue(File(translateDir, rccName).exists())
        assertNotNull(res.copiedPath)
    }

    @Test
    fun rccInstallerAutoProvisionsBundledRccFromApkWithoutOverwritingUserFiles() {
        val userDir = tempFolder.newFolder("user_rcc_bundled")
        val translateDir = tempFolder.newFolder("dest_translate_bundled")
        val backupDir = tempFolder.newFolder("backups_bundled")
        val fakeApk = tempFolder.newFile("fake.apk")
        val bundledBytes = byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 7, 7, 7)
        val oemBytes = byteArrayOf('q'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 1, 1, 1)

        ZipOutputStream(FileOutputStream(fakeApk)).use { zos ->
            zos.putNextEntry(ZipEntry("assets/cluster_rcc/Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax07.rcc"))
            zos.write(bundledBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/cluster_rcc/Di3F_DynastyOceanTranslate_V0001_Translate_OEMRestore01.rcc"))
            zos.write(oemBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/cluster_rcc/ignored.txt"))
            zos.write("ignore".toByteArray())
            zos.closeEntry()
        }
        val customUserFile = File(userDir, "custom_user.rcc").apply { writeText("keep-me") }

        val transport = object : AutoContainerTransport {
            override fun isServiceAvailable() = false
            override fun sendInfo(type: Int, infoInt: Int, infoStr: String) = AutoContainerCallResult(false)
        }
        val controller = AutoContainerController(
            transport = transport,
            displayInspector = { SecondaryDisplayInfo.unavailable() },
        )
        val installer = ClusterRccInstaller(
            controller = controller,
            replyBuffer = Channel8ReplyBuffer(),
            userRccDir = userDir,
            translateDestDir = translateDir,
            backupRootDir = backupDir,
            apkPathProvider = { fakeApk.absolutePath },
        )

        val extractedFirst = installer.provisionBundledRccAssets()
        assertEquals(2, extractedFirst)
        assertTrue(File(userDir, "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax07.rcc").readBytes().contentEquals(bundledBytes))
        assertTrue(File(userDir, "Di3F_DynastyOceanTranslate_V0001_Translate_OEMRestore01.rcc").readBytes().contentEquals(oemBytes))
        assertFalse(File(userDir, "ignored.txt").exists())
        assertEquals("keep-me", customUserFile.readText())

        // Segunda execução é idempotente (0 arquivos regravados)
        assertEquals(0, installer.provisionBundledRccAssets())
    }
}
