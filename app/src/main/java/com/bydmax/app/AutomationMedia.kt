package com.bydmax.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.SystemClock
import android.view.KeyEvent
import kotlin.math.roundToInt

internal object AutomationMedia {
    private const val CENTER = "com.byd.mediacenter"
    private val activities = mapOf(
        "Rádio" to "radio.view.RadioActivity",
        "Bluetooth" to "music.view.BTMusicActivity",
        "USB" to "main.MediaActivity"
    )
    private val builtins = listOf("Bluetooth", "Rádio", "Spotify", "USB")

    fun component(source: String): ComponentName? =
        activities[source]?.let { ComponentName(CENTER, "$CENTER.$it") }

    fun centerIntent(app: Context, source: String): Intent? {
        val name = component(source) ?: return null
        val info = runCatching { app.packageManager.getActivityInfo(name, 0) }.getOrNull() ?: return null
        if (!info.enabled || !info.exported || !info.applicationInfo.enabled) return null
        return Intent(Intent.ACTION_MAIN).setComponent(name)
    }

    private val phone = Regex("celular|telefone|phone|dialer|discador|contacts|contatos", RegexOption.IGNORE_CASE)

    fun sources(app: Context): Map<String, String> {
        val pm = app.packageManager
        val result = builtins.associateWith { it }.toMutableMap()
        // Três fontes distintas podem compartilhar o mesmo pacote na DiLink.
        val dedicated = activities.keys.filter { centerIntent(app, it) != null }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (info in pm.queryIntentActivities(launcher, 0)) {
            val pkg = info.activityInfo.packageName
            val label = info.loadLabel(pm).toString()
            val id = "$pkg $label".lowercase()
            if (phone.containsMatchIn(id) || pkg == app.packageName) continue
            val source = when {
                "spotify" in id -> "Spotify"
                "bluetooth" in id || "btmusic" in id || "btaudio" in id -> "Bluetooth"
                "radio" in id || "rádio" in id || "fmplayer" in id -> "Rádio"
                "usb" in id -> "USB"
                else -> null
            }
            if (pkg == CENTER && dedicated.isNotEmpty()) continue
            if (source != null && source in dedicated) continue
            if (source != null && result.remove(source) != null) result[pkg] = source
            else if (source != null || info.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_AUDIO ||
                Regex("music|música|audio|podcast|player").containsMatchIn(id)) result[pkg] = label
        }
        return result
    }

    fun keyCode(value: Int) = when (value) {
        0 -> KeyEvent.KEYCODE_MEDIA_PLAY
        1 -> KeyEvent.KEYCODE_MEDIA_PAUSE
        2 -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        else -> error("Tecla inválida")
    }

    fun key(app: Context, value: Int) {
        val audio = app.getSystemService(AudioManager::class.java) ?: throw UnsupportedOperationException()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
            audio.dispatchMediaKeyEvent(KeyEvent(action, keyCode(value)))
    }

    fun mode(app: Context, step: AutomationStep, active: () -> Boolean) {
        val choices = sources(app)
        val source = if (step.text in builtins) step.text else step.label
        val exact = centerIntent(app, source)
        val target = if (exact != null) CENTER else if (step.text in builtins)
            choices.entries.firstOrNull { it.value == source && it.key !in builtins }?.key
                ?: error("Fonte indisponível · $source")
        else step.text
        check(!phone.containsMatchIn("$target $source")) { "Fonte de telefonia incompatível" }
        if (step.value == 0 && target != CENTER && resumePlayer(app, target, active)) return
        val launch = exact ?: app.packageManager.getLaunchIntentForPackage(target)
            ?: error("Fonte sem app disponível")
        check(active())
        app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            Thread.sleep(500)
            check(active())
            key(app, 0)
        } finally {
            if (step.value == 0) app.startActivity(Intent(app, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }

    private fun resumePlayer(app: Context, target: String, active: () -> Boolean): Boolean {
        fun session() = runCatching {
            app.getSystemService(MediaSessionManager::class.java)
                ?.getActiveSessions(ComponentName(app, MediaAccess::class.java))
                ?.find { it.packageName == target }
        }.getOrNull()
        fun playSession(): Boolean {
            val player = session() ?: return false
            check(active())
            player.transportControls.play()
            return true
        }
        if (playSession()) return true
        val button = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(target)
        val receiver = app.packageManager.queryBroadcastReceivers(button, 0)
            .firstOrNull { it.activityInfo.exported && it.activityInfo.packageName == target }
        if (receiver != null && receiver.activityInfo.permission.isNullOrEmpty()) {
            button.component = ComponentName(target, receiver.activityInfo.name)
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                check(active())
                app.sendBroadcast(button.putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)))
            }
            repeat(5) {
                Thread.sleep(150)
                if (playSession()) return true
            }
        }
        return false
    }

    fun volumeTargets(percent: Int, field: (String) -> Int?, maximum: (Int) -> Int): Map<Int, Int> {
        require(percent in 0..100)
        val streams = linkedSetOf(AudioManager.STREAM_MUSIC)
        for ((name, fallback) in listOf("STREAM_FM" to 11, "STREAM_BT_MUSIC" to 13)) {
            val id = runCatching { field(name) }.getOrNull()
            streams.add(id?.takeIf { it > 0 } ?: fallback)
        }
        return streams.mapNotNull { stream ->
            val max = runCatching { maximum(stream) }.getOrNull() ?: return@mapNotNull null
            if (max <= 0) null else stream to (percent / 100.0 * max).roundToInt()
        }.toMap()
    }

    fun volume(app: Context, percent: Int, active: () -> Boolean) {
        val audio = app.getSystemService(AudioManager::class.java) ?: error("Áudio indisponível")
        val targets = volumeTargets(percent, { AudioManager::class.java.getField(it).getInt(null) },
            audio::getStreamMaxVolume)
        check(targets.isNotEmpty()) { "Faixa de volume indisponível" }
        fun verified(stream: Int, target: Int) = runCatching {
            audio.getStreamVolume(stream) == target && (percent == 0 || !audio.isStreamMute(stream))
        }.getOrDefault(false)

        for ((stream, target) in targets) {
            check(active())
            try {
                if (percent > 0 && audio.isStreamMute(stream))
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
                val flags = if (stream == AudioManager.STREAM_MUSIC) AudioManager.FLAG_SHOW_UI else 0
                audio.setStreamVolume(stream, target, flags)
            } catch (_: RuntimeException) {
                // A confirmação abaixo decide quais streams precisam de ADB.
            }
        }
        SystemClock.sleep(180)
        val pending = targets.filterNot { (stream, target) -> verified(stream, target) }
        if (pending.isEmpty()) return
        check(active())
        runCatching {
            LocalAdbClient("127.0.0.1", 5555, app.noBackupFilesDir).use { adb ->
                adb.connect()
                for ((stream, target) in pending) {
                    if (stream !in listOf(3, 11, 13)) continue
                    for (cmd in listOf("cmd media_session", "media")) {
                        if (verified(stream, target)) break
                        check(active())
                        try {
                            adb.run("$cmd volume --stream $stream --set $target")
                            SystemClock.sleep(180)
                        } catch (_: Exception) {
                            // Tenta a outra variante local disponível no firmware.
                        }
                    }
                }
            }
        }.onFailure { EngineeringDigest.record("Volume ADB · " + it.javaClass.simpleName) }
        val failed = targets.filterNot { (stream, target) -> verified(stream, target) }
        check(failed.isEmpty()) { "Volume não confirmado · stream e alvo: $failed" }
    }
}
