package com.bydmax.app.ui.apps

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.bydmax.app.R
import com.bydmax.app.ThemeManager
import com.bydmax.app.flags.DashboardFeatureFlags
import java.text.Collator
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.roundToInt

internal class LauncherCatalog(private val context: Context) {
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    private fun favorites() = prefs.getStringSet("pinned", emptySet()).orEmpty().toMutableSet()

    fun toggle(id: String) {
        val pins = favorites()
        if (!pins.add(id)) pins.remove(id)
        prefs.edit().putStringSet("pinned", pins).apply()
    }

    fun ordered(entries: List<DashboardAppItem>): List<DashboardAppItem> {
        val pins = favorites()
        val collator = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply {
            strength = Collator.PRIMARY
        }
        return entries.asSequence()
            .filter { it.id.substringBefore('/') != context.packageName }
            .distinctBy { it.id }
            .map { it.copy(pinned = it.id in pins) }
            .sortedWith(compareByDescending<DashboardAppItem> { it.pinned }
                .thenComparator { a,b -> collator.compare(a.label,b.label) }
                .thenBy { it.id })
            .toList()
    }

    // Somente no executor. Cada componente lançável tem sua própria identidade.
    fun scan(): List<DashboardAppItem> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val size = (context.resources.displayMetrics.density * 48).roundToInt().coerceIn(48,192)
        return pm.queryIntentActivities(query, 0).mapNotNull { result ->
            if (Thread.currentThread().isInterrupted) return emptyList()
            val info = result.activityInfo ?: return@mapNotNull null
            if (!info.enabled || !info.exported || info.packageName == context.packageName) return@mapNotNull null
            val component = ComponentName(info.packageName,info.name)
            val label = runCatching { result.loadLabel(pm).toString().trim() }
                .getOrNull().orEmpty().ifBlank { info.packageName }
            val icon = try {
                val drawable = result.loadIcon(pm) ?: pm.defaultActivityIcon
                Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888).also {
                    drawable.setBounds(0,0,size,size)
                    drawable.draw(Canvas(it))
                }
            } catch (_: RuntimeException) { null }
            DashboardAppItem(component.flattenToString(),label,icon)
        }
    }
}

class AppLauncher(private val activity: Activity, page: View) {
    private val catalog = LauncherCatalog(activity.applicationContext)
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val grid = page.findViewById<LinearLayout>(R.id.launcher_grid)
    private val hint = page.findViewById<TextView>(R.id.launcher_hint)
    private val compose = DashboardFeatureFlags.isAppsComposeEnabled()
    private var palette: ThemeManager.Palette? = null
    private var job: Future<*>? = null
    private var generation = 0
    private var registered = false
    private var active = false
    private var columns = 0
    var state by mutableStateOf(DashboardAppsUiState(loading = true))
        private set

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()

    init {
        hint.setOnClickListener { reload() }
        grid.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val count = ((r-l)/dp(112)).coerceIn(1,10)
            if (count != columns) {
                columns = count
                grid.post { if (!activity.isDestroyed) render() }
            }
        }
    }

    private val refresh = Runnable { reload() }
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacks(refresh)
            handler.postDelayed(refresh,250)
        }
    }

    fun start() {
        if (active) return
        active = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        try {
            ContextCompat.registerReceiver(activity,packages,filter,ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        } catch (_: SecurityException) { /* Atualizar também a cada retorno. */ }
        reload()
    }

    fun stop() {
        active = false
        generation++
        handler.removeCallbacks(refresh)
        job?.cancel(true)
        if (registered) {
            activity.unregisterReceiver(packages)
            registered = false
        }
    }

    fun close() {
        stop()
        executor.shutdownNow()
    }

    fun reload() {
        if (!active) return
        val ticket = ++generation
        job?.cancel(true)
        job = executor.submit {
            val apps = try { catalog.scan() } catch (_: RuntimeException) { null }
            handler.post {
                if (active && ticket == generation) {
                    state = DashboardAppsUiState(items = catalog.ordered(apps ?: state.items), error = apps == null)
                    render()
                }
            }
        }
    }

    fun toggle(item: DashboardAppItem) {
        catalog.toggle(item.id)
        state = state.copy(items = catalog.ordered(state.items))
        render()
        activity.findViewById<ScrollView>(R.id.page_scroll).scrollTo(0,0)
        Toast.makeText(activity, if (item.pinned) "App desafixado" else "App fixado", Toast.LENGTH_SHORT).show()
    }

    fun launch(item: DashboardAppItem) {
        val component = ComponentName.unflattenFromString(item.id) ?: return
        if (component.packageName == activity.packageName) return
        try {
            activity.startActivity(Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: RuntimeException) {
            try {
                val fallback = activity.packageManager.getLaunchIntentForPackage(component.packageName)
                if (fallback != null && fallback.component != component) {
                    activity.startActivity(fallback)
                    return
                }
            } catch (_: RuntimeException) { /* Removido ou bloqueado pela central. */ }
        }
        Toast.makeText(activity,"Não foi possível abrir " + item.label,Toast.LENGTH_LONG).show()
        reload()
    }

    fun applyPalette(colors: ThemeManager.Palette) {
        palette = colors
        render()
    }

    private fun render() {
        if (compose) return
        val p = palette ?: return
        hint.text = state.hint
        hint.isClickable = state.error || state.items.isEmpty()
        if (columns == 0) return
        grid.removeAllViews()
        state.items.chunked(columns).forEach { row ->
            val line = LinearLayout(activity).apply { weightSum = columns.toFloat() }
            grid.addView(line, -1, -2)
            for (item in row) {
                val tile = TextView(activity).apply {
                    tag = item.id
                    gravity = Gravity.CENTER
                    text = (if (item.pinned) "★ " else "") + item.label
                    contentDescription = item.label + if (item.pinned) ", fixado" else ""
                    setTextColor(if (item.pinned) p.accent else p.text)
                    textSize = 14f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(6),dp(8),dp(6),dp(8))
                    val icon = item.icon?.let { android.graphics.drawable.BitmapDrawable(resources,it) }
                        ?: context.getDrawable(android.R.drawable.sym_def_app_icon)
                    icon?.setBounds(0,0,dp(44),dp(44))
                    setCompoundDrawables(null,icon,null,null)
                    compoundDrawablePadding = dp(7)
                    val shape = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(p.button)
                        if (item.pinned) setStroke(dp(1),p.accent)
                    }
                    background = RippleDrawable(ColorStateList.valueOf(p.border),shape,null)
                    setOnClickListener { launch(item) }
                    setOnLongClickListener { toggle(item); true }
                }
                val height = dp(74) + (38 * activity.resources.displayMetrics.scaledDensity).roundToInt()
                line.addView(tile,LinearLayout.LayoutParams(0,height,1f).apply {
                    setMargins(dp(4),dp(4),dp(4),dp(4))
                })
            }
        }
    }
}
