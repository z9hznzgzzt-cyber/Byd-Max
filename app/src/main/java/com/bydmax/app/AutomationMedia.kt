package com.bydmax.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.SystemClock
import android.view.KeyEvent
import java.lang.reflect.Modifier
import kotlin.math.roundToInt

internal object AutomationMedia {
    private const val AUDIO = "audio.BYDAutoAudioDevice"
    private val builtins = linkedMapOf("Bluetooth" to "BLUETOOTH", "Rádio" to "RADIO",
        "Spotify" to "SPOTIFY", "USB" to "USB")
    private val phone = Regex("celular|telefone|phone|dialer|discador|contacts|contatos", RegexOption.IGNORE_CASE)

    fun sources(app: Context): Map<String, String> {
        val pm = app.packageManager
        val result = builtins.keys.associateWith { it }.toMutableMap()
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

    private fun write(target: Any, method: String, n: Int): Boolean {
        val setter = target.javaClass.getMethod(method, Integer.TYPE)
        if (Modifier.isStatic(setter.modifiers) || setter.returnType !in listOf(Integer.TYPE, Void.TYPE)) return false
        val result = setter.invoke(target, n)
        return result == null || result == 0
    }

    fun mode(app: Context, step: AutomationStep, active: () -> Boolean) {
        val choices = sources(app)
        val pkg = if (step.text in builtins) choices.entries.find { it.value == step.text }?.key else step.text
        val label = choices[pkg] ?: step.label
        check(!phone.containsMatchIn("$pkg $label")) { "Fonte de telefonia incompatível" }
        if (step.value == 1) {
            val launch = pkg?.let { app.packageManager.getLaunchIntentForPackage(it) }
                ?: error("App da fonte indisponível")
            check(active())
            app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Thread.sleep(500)
            check(active())
            key(app, 0)
            return
        }
        val target = pkg ?: error("Fonte indisponível")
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
        if (playSession()) return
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
                if (playSession()) return
            }
        }
        val launch = app.packageManager.getLaunchIntentForPackage(target) ?: error("Fonte sem app disponível")
        check(active())
        app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            Thread.sleep(500)
            check(active())
            key(app, 0)
        } finally {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }

    fun volume(app: Context, percent: Int, active: () -> Boolean) {
        require(percent in 0..100)
        val hal = BydVehicleRepository(app).device(AUDIO)
        if (hal != null && runCatching {
            fun read(name: String) = hal.javaClass.getMethod(name).invoke(hal) as Int
            val max = read("getMaxVolume")
            val min = runCatching { read("getMinVolume") }.getOrDefault(0)
            require(min >= 0 && max in (min + 1)..255)
            val target = min + ((max - min) * percent / 100.0).roundToInt()
            check(active() && write(hal, "setVolume", target))
            SystemClock.sleep(180)
            read("getVolume") == target
        }.getOrDefault(false)) return

        val audio = app.getSystemService(AudioManager::class.java) ?: error("Áudio indisponível")
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream)
        check(max > 0) { "Faixa de volume indisponível" }
        val target = (percent * max / 100.0).roundToInt()
        fun verified(): Boolean {
            SystemClock.sleep(180)
            return audio.getStreamVolume(stream) == target
        }
        check(active())
        if (runCatching {
            audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
            verified()
        }.getOrDefault(false)) return
        val confirmed = runCatching {
            LocalAdbClient("127.0.0.1", 5555, app.noBackupFilesDir).use { adb ->
                adb.connect()
                listOf("cmd media_session", "media").any { cmd ->
                    active() && runCatching {
                        adb.run("$cmd volume --stream 3 --set $target")
                        verified()
                    }.getOrDefault(false)
                }
            }
        }.getOrDefault(false)
        check(confirmed) { "Volume não confirmado · esperado $target, atual ${audio.getStreamVolume(stream)}" }
    }
}
