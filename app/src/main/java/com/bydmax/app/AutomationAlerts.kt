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
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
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
    private var overlayActive = false
    private var lastToast: Toast? = null
    private var remove: (() -> Unit)? = null
    private var expires = 0L
    private const val CHANNEL = "automation_v2"

    @JvmStatic fun attach(activity: MainActivity) { host = WeakReference(activity) }
    @JvmStatic fun detach(activity: MainActivity) {
        if (host.get() == activity) {
            host.clear()
            if (overlayActive) return
            remove?.invoke()
            remove = null
        }
    }

    fun answer(id: Int, run: Boolean) {
        if (id != current) return
        val callback = pending ?: return
        pending = null
        overlayActive = false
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
            overlayActive = Settings.canDrawOverlays(app) && banner(app.applicationContext, name, id)
            if (!overlayActive) {
                if (activity != null) banner(activity, name, id)
                notify(app, name, id, true)
            }
        }
    }

    private class BannerOwner : SavedStateRegistryOwner {
        override val lifecycle = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val savedStateRegistry get() = controller.savedStateRegistry
        init {
            controller.performRestore(null)
            lifecycle.currentState = Lifecycle.State.RESUMED
        }
    }

    private fun banner(context: Context, name: String, id: Int): Boolean {
        val owner = BannerOwner()
        val view = ComposeView(context)
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setContent {
            DashboardTheme {
                Surface(elevation = 10.dp) {
                    Row(Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), maxLines = 2)
                        TextButton({ answer(id, false) }) { Text("Ignorar") }
                        Button({ answer(id, true) }) { Text("Ativar") }
                    }
                }
            }
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(-1, -2, if (context !is MainActivity)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP
            if (context is MainActivity) token = context.window.decorView.windowToken
        }
        return runCatching {
            wm.addView(view, params)
            remove = {
                if (view.isAttachedToWindow) wm.removeViewImmediate(view)
                view.disposeComposition()
                owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            }
            true
        }.onFailure { owner.lifecycle.currentState = Lifecycle.State.DESTROYED }.getOrDefault(false)
    }

    fun toast(app: Context, message: String, showFeedback: Boolean = true) {
        main.post {
            lastToast?.cancel()
            lastToast = Toast.makeText(app.applicationContext, message, Toast.LENGTH_LONG).also { it.show() }
            if (showFeedback) feedback?.invoke(message)
        }
    }

    fun result(app: Context, step: AutomationStep, outcome: String, manual: Boolean, dry: Boolean) {
        main.post {
            val prefix = if (dry) "Dry-run · " else ""
            val message = if (step.kind == AutomationKind.NOTICE && outcome.startsWith("EXECUTADO")) step.text
                else "${prefix}Efeito: ${step.summary()}"
            val id = ++next
            toast(app, message, false)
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
