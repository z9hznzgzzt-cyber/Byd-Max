package com.bydmax.app.ui.apps

import android.app.AlertDialog
import com.bydmax.app.MainActivity
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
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

    fun showTip() = !prefs.getBoolean("tipDismissed",false)
    fun dismissTip() = prefs.edit().putBoolean("tipDismissed",true).apply()

    // IDs de componentes não contêm quebras de linha. Manter posições ocultas na lista.
    private fun order() = prefs.getString("order","").orEmpty().lines().filter { it.isNotBlank() }

    fun move(entries: List<DashboardAppItem>, from: String, to: String): Boolean {
        val rows = ordered(entries)
        val source = rows.firstOrNull { it.id == from } ?: return false
        val target = rows.firstOrNull { it.id == to } ?: return false
        if ((from == to) || (source.pinned != target.pinned)) return false
        val group = rows.asSequence().filter { it.pinned == source.pinned }.map { it.id }.toMutableList()
        val index = group.indexOf(to)
        group.remove(from)
        group.add(index,from)
        val previous = order()
        val members = group.toSet()
        val slots = previous + rows.map { it.id }.filterNot { it in previous }
        val next = group.iterator()
        val ids = slots.map { if (it in members) next.next() else it }
        prefs.edit().putString("order",ids.joinToString("\n")).apply()
        return true
    }

    private fun favorites() = prefs.getStringSet("pinned", emptySet()).orEmpty().toMutableSet()

    fun toggle(id: String) {
        val pins = favorites()
        if (!pins.add(id)) pins.remove(id)
        prefs.edit().putStringSet("pinned", pins).apply()
    }

    private fun hidden() = prefs.getStringSet("hidden", emptySet()).orEmpty().toMutableSet()

    fun hide(id: String, hide: Boolean) {
        val ids = hidden()
        if (hide) ids.add(id) else ids.remove(id)
        prefs.edit().putStringSet("hidden", ids).apply()
    }

    fun restoreAll() { prefs.edit().remove("hidden").apply() }

    private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply {
        strength = Collator.PRIMARY
    }

    fun ordered(entries: List<DashboardAppItem>, hiddenOnly: Boolean = false): List<DashboardAppItem> {
        val excluded = hidden()
        val rank = order().withIndex().associateBy({ it.value }, { it.index })
        val pins = favorites()
        return entries.asSequence()
            .filter { it.id.substringBefore('/') != context.packageName }
            .filter { (it.id in excluded) == hiddenOnly }
            .distinctBy { it.id }
            .map { it.copy(pinned = it.id in pins) }
            .sortedWith(
                compareByDescending<DashboardAppItem> { it.pinned }
                    .thenBy { rank[it.id] ?: Int.MAX_VALUE }
                    .thenComparator { a, b -> collator.compare(a.label, b.label) }
                    .thenBy { it.id },
            )
            .toList()
    }

    // Somente no executor. Cada componente lançável tem sua própria identidade.
    fun scan(): List<DashboardAppItem> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val size = (context.resources.displayMetrics.density * 76).roundToInt().coerceIn(48,192)
        return pm.queryIntentActivities(query, 0).mapNotNull { result ->
            if (Thread.currentThread().isInterrupted) return emptyList()
            val info = result.activityInfo ?: return@mapNotNull null
            if (!info.enabled || !info.exported || info.packageName == context.packageName) return@mapNotNull null
            val component = ComponentName(info.packageName,info.name)
            val label = runCatching { result.loadLabel(pm).toString().trim() }
                .getOrNull().orEmpty().ifBlank { info.packageName }
            val icon = try {
                val drawable = result.loadIcon(pm) ?: pm.defaultActivityIcon
                createBitmap(size, size).also {
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    val scale = size.toFloat() / maxOf(w,h)
                    val x = (size - (w * scale).roundToInt()) / 2
                    val y = (size - (h * scale).roundToInt()) / 2
                    drawable.setBounds(x,y,size-x,size-y)
                    val canvas = Canvas(it)
                    val bounds = android.graphics.RectF(0f,0f,size.toFloat(),size.toFloat())
                    val radius = size * .24f
                    val mask = android.graphics.Path().apply {
                        addRoundRect(bounds,radius,radius,android.graphics.Path.Direction.CW)
                    }
                    canvas.clipPath(mask)
                    drawable.draw(canvas)
                }
            } catch (_: RuntimeException) { null }
            val mask = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
            DashboardAppItem(component.flattenToString(),label,icon,
                system = (info.applicationInfo?.flags ?: mask) and mask != 0)
        }
    }
}

class AppLauncher(private val activity: MainActivity, page: View) {
    private val catalog = LauncherCatalog(activity.applicationContext)
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val grid = page.findViewById<LinearLayout>(R.id.launcher_grid)
    private val hint = page.findViewById<TextView>(R.id.launcher_hint)
    private val title = page.findViewById<TextView>(R.id.apps_title)
    private val banner = page.findViewById<View>(R.id.apps_banner)
    private val dismiss = page.findViewById<Button>(R.id.dismiss_tip)
    private val done = page.findViewById<ImageButton>(R.id.edit_done)
    private val badges = mutableListOf<View>()
    var showTip by mutableStateOf(catalog.showTip())
        private set

    fun dismissTip() {
        catalog.dismissTip()
        showTip = false
        updateHeader()
    }

    fun move(from: String, to: String) {
        if (!editing || !allowed() || from == to) return
        if (catalog.move(all,from,to)) refreshItems()
        else Toast.makeText(activity,"Mova entre apps do mesmo grupo de favoritos",Toast.LENGTH_SHORT).show()
    }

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
        grid.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val count = ((r-l)/dp(112)).coerceIn(1,10)
            if (count != columns) {
                columns = count
                grid.post { if (!activity.isDestroyed) render() }
            }
        }
    }

    private var all = emptyList<DashboardAppItem>()
    private var hiddenBody: LinearLayout? = null
    private var menu: AlertDialog? = null
    var editing by mutableStateOf(value = false)
        private set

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
        finishEditing()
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
                    if (apps != null) {
                        all = apps
                    }
                    state = DashboardAppsUiState(items = catalog.ordered(all), error = apps == null)
                    render()
                }
            }
        }
    }

    fun hiddenPage(body: LinearLayout?) {
        hiddenBody = body
        renderHidden()
    }

    private fun renderHidden() {
        val body = hiddenBody ?: return
        val p = palette ?: return
        body.removeAllViews()
        val rows = catalog.ordered(all, true)
        body.addView(TextView(activity).apply {
            text = when {
                state.loading -> "Carregando…"
                state.error -> "Falha ao consultar aplicativos"
                rows.isEmpty() -> "Nenhum app oculto"
                else -> "Apps ocultos · ${rows.size}"
            }
            setTextColor(p.text)
            textSize = 20f
            setPadding(dp(8),dp(16),dp(8),dp(12))
        })
        fun restoreButton(label: String, item: DashboardAppItem?) {
            body.addView(Button(activity).apply {
                text = label
                isAllCaps = false
                setTextColor(p.text)
                backgroundTintList = ColorStateList.valueOf(p.button)
                minHeight = dp(56)
                item?.icon?.let {
                    val icon = it.toDrawable(resources)
                    icon.setBounds(0, 0, dp(40), dp(40))
                    setCompoundDrawables(icon, null, null, null)
                }
                setOnClickListener {
                    if (!allowed()) return@setOnClickListener
                    if (item == null) catalog.restoreAll() else catalog.hide(item.id,false)
                    refreshItems()
                }
            }, -1,-2)
        }
        if (rows.isNotEmpty()) restoreButton("Restaurar todos os apps ocultos", null)
        rows.forEach { restoreButton("Restaurar · " + it.label, it) }
    }

    private fun refreshItems() {
        state = state.copy(items = catalog.ordered(all))
        render()
    }

    private fun allowed(): Boolean {
        if (!activity.moving()) return true
        finishEditing()
        Toast.makeText(activity,"Edição indisponível em movimento",Toast.LENGTH_SHORT).show()
        return false
    }

    fun edit() {
        if (!allowed() || editing) return
        editing = true
        updateHeader()
    }

    fun finishEditing() {
        menu?.dismiss()
        menu = null
        if (!editing) return
        editing = false
        updateHeader()
    }

    fun click(item: DashboardAppItem) {
        if (!editing) return launch(item)
        if (!allowed()) return
        val pkg = ComponentName.unflattenFromString(item.id)?.packageName ?: return
        if (pkg == activity.packageName) return
        val choices = mutableListOf(if (item.pinned) "Desafixar" else "Fixar nos favoritos",
            "Ocultar", "Informações do app")
        if (!item.system) choices.add("Desinstalar")
        val style = if (palette?.light == true) android.R.style.Theme_Material_Light_Dialog_Alert
            else android.R.style.Theme_Material_Dialog_Alert
        menu = AlertDialog.Builder(activity, style)
            .setTitle(item.label + if (item.system) " · App do sistema" else "")
            .setItems(choices.toTypedArray()) { _, option ->
                if (!editing || !allowed()) return@setItems
                when (option) {
                    0 -> catalog.toggle(item.id)
                    1 -> catalog.hide(item.id,true)
                    else -> {
                        if (option == 3 && item.system) return@setItems
                        val action = if (option == 2) Settings.ACTION_APPLICATION_DETAILS_SETTINGS else Intent.ACTION_DELETE
                        try {
                            activity.startActivity(Intent(action, Uri.fromParts("package", pkg, null)))
                        } catch (_: RuntimeException) {
                            Toast.makeText(activity,"Ação indisponível na central",Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                refreshItems()
            }.setNegativeButton("Cancelar", null).show()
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

    private fun pop(view: View, visible: Boolean) {
        if (view.tag == visible) return
        view.tag = visible
        view.animate().cancel()
        if (visible) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.scaleX = .6f
            view.scaleY = .6f
        }
        val scale = if (visible) 1f else .6f
        view.animate().alpha(if (visible) 1f else 0f).scaleX(scale).scaleY(scale)
            .setDuration(180).withEndAction { if (!visible) view.visibility = View.INVISIBLE }.start()
    }

    private fun updateHeader() {
        if (compose) return
        val p = palette ?: return
        val needsStatus = state.loading || state.error || state.items.isEmpty()
        banner.visibility = if (!editing && (showTip || needsStatus)) View.VISIBLE else View.GONE
        banner.background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(p.surface) }
        dismiss.visibility = if (needsStatus) View.GONE else View.VISIBLE
        dismiss.setTextColor(p.accent)
        dismiss.setOnClickListener { dismissTip() }
        hint.text = state.hint
        hint.setTextColor(p.text)
        hint.minHeight = dp(48)
        hint.gravity = Gravity.CENTER_VERTICAL
        hint.setOnClickListener { reload() }
        hint.isClickable = state.error || state.items.isEmpty()
        title.setTextColor(p.text)
        title.setShadowLayer(dp(4).toFloat(),0f,1f,p.surface)
        done.background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xff16834b.toInt())
        },dp(3))
        done.setOnClickListener { finishEditing() }
        done.isEnabled = editing
        pop(done,editing)
        badges.forEach { pop(it,editing) }
    }

    private fun render() {
        renderHidden()
        if (compose) return
        val p = palette ?: return
        badges.clear()
        updateHeader()
        if (columns == 0) return
        grid.removeAllViews()
        state.items.chunked(columns).forEach { row ->
            val line = LinearLayout(activity).apply { weightSum = columns.toFloat() }
            grid.addView(line, -1, -2)
            for (item in row) {
                val tile = LauncherTile(activity).apply {
                    tag = item.id
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    setShadowLayer(dp(3).toFloat(),0f,1f,p.surface)
                    text = if (item.pinned) context.getString(R.string.pinned_app_label, item.label) else item.label
                    contentDescription = (if (editing) "Opções de " else "") + item.label +
                        if (item.pinned) ", fixado" else ""
                    setTextColor(if (item.pinned) p.accent else p.text)
                    textSize = 14f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(6),dp(8),dp(6),dp(8))
                    val icon = item.icon?.toDrawable(resources)
                        ?: context.getDrawable(android.R.drawable.sym_def_app_icon)
                    icon?.setBounds(0,0,dp(76),dp(76))
                    setCompoundDrawables(null,icon,null,null)
                    compoundDrawablePadding = dp(7)
                    val shape = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(android.graphics.Color.TRANSPARENT)
                    }
                    background = RippleDrawable(ColorStateList.valueOf(p.border),shape,null)
                    setOnClickListener { click(item) }
                    setOnLongClickListener {
                        if (!editing) edit()
                        else if (allowed()) startDragAndDrop(null, View.DragShadowBuilder(this), item.id, 0)
                        true
                    }
                    setOnDragListener { view, event ->
                        val source = event.localState as? String
                        when (event.action) {
                            DragEvent.ACTION_DRAG_STARTED -> editing && source != null
                            DragEvent.ACTION_DRAG_ENTERED -> { view.isPressed = true; true }
                            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                                view.isPressed = false
                                true
                            }
                            DragEvent.ACTION_DROP -> {
                                if (source != null) move(source,item.id)
                                true
                            }
                            else -> true
                        }
                    }
                }
                val cell = FrameLayout(activity)
                cell.addView(tile,-1,-1)
                val badge = ImageView(activity).apply {
                    setImageResource(R.drawable.edit_close)
                    setPadding(dp(5),dp(5),dp(5),dp(5))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xffc43243.toInt())
                    }
                    translationX = dp(33).toFloat()
                    visibility = View.INVISIBLE
                }
                cell.addView(badge,FrameLayout.LayoutParams(dp(28),dp(28),Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                badges.add(badge)
                pop(badge,editing)
                val height = dp(106) + TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    38f,
                    activity.resources.displayMetrics,
                ).roundToInt()
                line.addView(cell,LinearLayout.LayoutParams(0,height,1f).apply {
                    setMargins(dp(4),dp(4),dp(4),dp(4))
                })
            }
        }
    }
}

// Deixa o ScrollView cancelar o gesto durante a rolagem.
private class LauncherTile(context: Context) : TextView(context) {
    private var held = false
    private val hold = Runnable {
        if (isAttachedToWindow) held = performLongClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                animate().scaleX(.92f).scaleY(.92f).setDuration(90).start()
                isPressed = true
                postDelayed(hold,700)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                removeCallbacks(hold)
                isPressed = false
                if (!held && event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }
}
