package com.bydmax.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.material.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bydmax.app.ui.theme.DashboardTheme
import java.lang.ref.WeakReference

class AutomationAnswer : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutomationAlerts.answer(intent.getIntExtra("id", -1), intent.getBooleanExtra("run", false))
    }
}

internal object AutomationAlerts {
    private val main = Handler(Looper.getMainLooper())
    private var host = WeakReference<MainActivity>(null)
    private var next = java.util.Random().nextInt(1_000_000_000) + 7200
    private var pending: ((Boolean) -> Unit)? = null
    private var current = 0
    private var fallback: (() -> Unit)? = null
    private var remove: (() -> Unit)? = null
    private var expires = 0L
    private const val CHANNEL = "automation_v2"

    @JvmStatic fun attach(activity: MainActivity) { host = WeakReference(activity) }
    @JvmStatic fun detach(activity: MainActivity) {
        if (host.get() == activity) {
            host.clear()
            fallback?.invoke()
            fallback = null
            remove?.invoke()
            remove = null
        }
    }

    fun answer(id: Int, run: Boolean) {
        if (id != current) return
        val callback = pending ?: return
        pending = null
        fallback = null
        remove?.invoke()
        remove = null
        callback(run && SystemClock.elapsedRealtime() < expires)
    }

    fun ask(app: Context, name: String, callback: (Boolean) -> Unit) {
        main.post {
            if (pending != null) {
                callback(false)
                return@post
            }
            val id = ++next
            remove?.invoke()
            remove = null
            current = id
            expires = SystemClock.elapsedRealtime() + 15000
            pending = { run ->
                app.getSystemService(NotificationManager::class.java)?.cancel(id)
                callback(run)
            }
            main.postDelayed({ answer(id, false) }, 15000)
            val activity = host.get()
            val overlay = activity != null && Settings.canDrawOverlays(activity) &&
                banner(activity, name, id, true)
            if (overlay) {
                fallback = { notify(app, name, id, true) }
            } else {
                if (activity != null) banner(activity, name, id, false)
                notify(app, name, id, true)
            }
        }
    }

    private fun banner(activity: MainActivity, name: String, id: Int, overlay: Boolean, effect: Boolean = false): Boolean {
        val view = ComposeView(activity)
        view.setViewTreeLifecycleOwner(activity)
        view.setViewTreeSavedStateRegistryOwner(activity)
        view.setContent {
            DashboardTheme {
                Surface(elevation = 10.dp) {
                    if (effect) Text(name, Modifier.fillMaxWidth().clickable { dismissEffect(id) }.padding(18.dp),
                        style = MaterialTheme.typography.h6)
                    else Row(Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), maxLines = 2)
                        TextButton({ answer(id, false) }) { Text("Ignorar") }
                        Button({ answer(id, true) }) { Text("Ativar") }
                    }
                }
            }
        }
        val wm = activity.windowManager
        val params = WindowManager.LayoutParams(-1, -2, if (overlay)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP
            if (!overlay) token = activity.window.decorView.windowToken
        }
        return runCatching {
            wm.addView(view, params)
            remove = {
                if (view.isAttachedToWindow) wm.removeViewImmediate(view)
                view.disposeComposition()
            }
            true
        }.getOrDefault(false)
    }

    private fun dismissEffect(id: Int) {
        if (pending != null || current != id) return
        remove?.invoke()
        remove = null
    }

    fun result(app: Context, step: AutomationStep, outcome: String, manual: Boolean, dry: Boolean) {
        main.post {
            val prefix = if (dry) "Dry-run · " else ""
            val message = if (step.kind == AutomationKind.NOTICE && outcome.startsWith("EXECUTADO")) step.text
                else "${prefix}Efeito: ${step.summary()}"
            val id = ++next
            host.get()?.takeIf { pending == null }?.let { activity ->
                dismissEffect(current)
                current = id
                if (!Settings.canDrawOverlays(activity) || !banner(activity, message, id, true, true))
                    banner(activity, message, id, false, true)
                main.postDelayed({ dismissEffect(id) }, 4000)
            }
            notify(app, message, id, false, if (manual || !outcome.startsWith("EXECUTADO")) outcome else null)
            if (manual) feedback?.invoke("$prefix${step.summary()} · $outcome")
        }
    }

    var feedback: ((String) -> Unit)? = null

    private fun notify(app: Context, message: String, id: Int, ask: Boolean, detail: String? = null) {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Automações", NotificationManager.IMPORTANCE_HIGH))
            val b = Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_via_central)
                .setContentTitle(message).setContentText(detail)
                .setTimeoutAfter(if (ask) (expires - SystemClock.elapsedRealtime()).coerceAtLeast(1) else 4000)
                .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            if (ask) for (run in listOf(true, false)) {
                val intent = Intent(app, AutomationAnswer::class.java).putExtra("id", id).putExtra("run", run)
                val action = PendingIntent.getBroadcast(app, id * 2 + if (run) 1 else 0, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                b.addAction(Notification.Action.Builder(null, if (run) "Ativar" else "Ignorar", action).build())
            }
            nm.notify(id, b.build())
        }.onFailure { EngineeringDigest.record("Notificação local · " + it.javaClass.simpleName) }
    }
}
