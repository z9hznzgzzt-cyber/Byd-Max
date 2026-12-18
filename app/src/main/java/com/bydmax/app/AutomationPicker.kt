package com.bydmax.app

import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.LocationListener
import android.os.Looper
import kotlinx.coroutines.delay
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bydmax.app.ui.theme.DashboardShapes
import kotlin.math.roundToInt

@Composable internal fun <T> Choices(items: Map<T, String>, selected: T, update: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (key, title) ->
            if (selected == key) Button({ update(key) }) { Text(title) }
            else OutlinedButton({ update(key) }) { Text(title) }
        }
    }
}

@Composable internal fun StepPicker(owner: MainActivity, block: AutomationBlock, initial: AutomationStep?, validate: (AutomationStep) -> String?,
                                    cancel: () -> Unit, done: (AutomationStep) -> Unit) {
    var group by remember { mutableStateOf(initial?.kind?.group) }
    var selected by remember { mutableStateOf(initial) }
    val effect = block == AutomationBlock.DO
    var error by remember(selected) { mutableStateOf<String?>(null) }
    val kinds = AutomationKind.entries.filter {
        if (effect) it.effect && (it != AutomationKind.MOVE_DOOR || VehicleCapabilities.flag(owner, "ELECTRIC_DOOR") == 1) else it.event && (block != AutomationBlock.IF || it != AutomationKind.SESSION_START_PARK)
    }
    val vehicle = VehicleCommandController.shared
    var snapshot by remember { mutableStateOf(vehicle.current) }
    DisposableEffect(vehicle) {
        val listener = Runnable { snapshot = vehicle.current }
        vehicle.listen(listener)
        onDispose { vehicle.remove(listener) }
    }
    fun available(step: AutomationStep) = AutomationCommands.supported(owner, step, effect, snapshot)
    Dialog(cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(20.dp).widthIn(max = 740.dp).fillMaxWidth().fillMaxHeight(.92f),
            shape = DashboardShapes.CardShape) {
            Column(Modifier.padding(16.dp)) {
                Row {
                    Text(group ?: block.title, Modifier.weight(1f), style = MaterialTheme.typography.h6)
                    if (group != null) TextButton({ group = null; selected = null }) { Text("Categorias") }
                    TextButton(cancel) { Text("Cancelar") }
                }
                val step = selected
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (group == null) {
                        kinds.map { it.group }.distinct().chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { title ->
                                    OutlinedButton({ group = title }, Modifier.weight(1f).heightIn(min = 72.dp),
                                        shape = DashboardShapes.ButtonShape) { Text(title) }
                                }
                            }
                        }
                    } else {
                        kinds.filter { it.group == group }.forEach { kind ->
                            val choice = AutomationStep(kind)
                            val multi = kind in listOf(AutomationKind.DOOR, AutomationKind.WINDOW, AutomationKind.WINDOW_LEVEL, AutomationKind.MOVE_DOOR)
                            val enabled = multi || available(choice)
                            OutlinedButton({ selected = choice }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                enabled = enabled) {
                                Text(kind.title + if (enabled) "" else " · indisponível neste veículo")
                            }
                        }
                        if (step != null) key(step.kind) {
                            Controls(owner, step, block) { selected = it }
                            if (!available(step)) Text("Não suportado neste veículo")
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colors.error) }
                if (step != null) Button({ error = validate(step); if (error == null) done(step) }, Modifier.fillMaxWidth(),
                    enabled = step.valid() && available(step)) { Text("Confirmar") }
            }
        }
    }
}

@Composable private fun Controls(owner: MainActivity, step: AutomationStep, block: AutomationBlock, update: (AutomationStep) -> Unit) {
    val k = step.kind
    val effect = block == AutomationBlock.DO
    if (k == AutomationKind.LOCATION) {
        var status by remember { mutableStateOf("") }
        val modes = (0..1).associateWith { step.locationLabel(it, block == AutomationBlock.IF) }
        Choices(modes, step.value) { update(step.copy(value = it)) }
        var waiting by remember { mutableStateOf(false) }
        val current by rememberUpdatedState(step)
        val applyStep by rememberUpdatedState(update)
        fun capture(fix: Location?): Boolean {
            if (fix == null || !validGps(fix, SystemClock.elapsedRealtimeNanos())) return false
            val age = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000_000L
            status = "Precisão · ${fix.accuracy.roundToInt()} m · há $age s"
            waiting = false
            applyStep(current.copy(lat = fix.latitude, lng = fix.longitude, zone = null, label = ""))
            return true
        }
        Button({
            if (owner.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
                status = "Autorize o GPS e toque novamente"
                owner.requestValetLocationPermission()
            } else if (!capture(owner.lastKnownLocation())) {
                waiting = true
                status = "Buscando sinal GPS…"
            }
        }, enabled = !waiting) { Text("Localização atual") }
        if (waiting) {
            LaunchedEffect(Unit) {
                delay(30000)
                status = "Sem posição recente · tente novamente"
                waiting = false
            }
            DisposableEffect(owner) {
                val gps = owner.getSystemService(LocationManager::class.java)
                val listener = LocationListener { if (waiting) capture(it) }
                try {
                    if (gps == null || !gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        status = "Ative o GPS"
                        waiting = false
                    } else if (owner.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        if (!capture(gps.getLastKnownLocation(LocationManager.GPS_PROVIDER))) {
                            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
                        }
                    }
                } catch (_: RuntimeException) {
                    waiting = false
                    status = "GPS indisponível · verifique a permissão"
                }
                onDispose { gps?.removeUpdates(listener) }
            }
        }
        if (step.lat != null) Text("${step.lat}, ${step.lng}")
        Text(status)
        if (step.zone == null) {
            Text("Raio · ${step.radius} m")
            Slider(step.radius.toFloat(), { update(step.copy(radius = it.roundToInt())) }, valueRange = 10f..100f)
            Choices(listOf(10, 25, 50, 100).associateWith { "$it m" }, step.radius) { update(step.copy(radius = it)) }
        } else Text("Local salvo · ${step.label}")
        return
    }
    if (k == AutomationKind.NOTICE) {
        OutlinedTextField(step.text, { update(step.copy(text = it)) }, label = { Text("Mensagem no carro") },
            placeholder = { Text("Carregar") })
        return
    }
    if (k.mediaSource) {
        val sources = remember { AutomationMedia.sources(owner) }
        Text("Ação")
        Choices(k.options, step.value) { update(step.copy(value = it)) }
        Text("Fonte")
        Choices(sources, step.text) { update(step.copy(text = it, label = sources.getValue(it))) }
        return
    }
    if (k.app) {
        val packages = remember(k) {
            val pm = owner.packageManager
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(query, 0).filter { info ->
                info.activityInfo.packageName != owner.packageName && (k != AutomationKind.CLOSE ||
                    info.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0)
            }.associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        }
        if (packages.isEmpty()) Text("Nenhum app compatível")
        packages.toList().sortedBy { it.second }.forEach { (pkg, label) ->
            TextButton({ update(step.copy(text = pkg, label = label)) }, Modifier.fillMaxWidth()) {
                Text(if (step.text == pkg) "✓ $label" else label)
            }
        }
        return
    }
    if (k in listOf(AutomationKind.WINDOW, AutomationKind.WINDOW_LEVEL, AutomationKind.DOOR, AutomationKind.MOVE_DOOR)) {
        val positions = (1..4).associateWith { it.toString() }.toMutableMap()
        if (k == AutomationKind.WINDOW || k == AutomationKind.WINDOW_LEVEL) positions[0] = "Todos"
        if (k == AutomationKind.DOOR) {
            positions[0] = "Todas"
            positions[6] = "Porta-malas"
        }
        Choices(positions, step.area) { update(step.copy(area = it)) }
        if (k == AutomationKind.DOOR && step.area == 0) {
            Choices(mapOf(0 to "Todas fechadas", 1 to "Qualquer aberta"), step.value) { update(step.copy(value = it)) }
            return
        }
    }
    if (!effect && k.comparison) Choices(listOf("<=", "<", ">=", ">", "=").associateWith { it }, step.op) {
        update(step.copy(op = it))
    }
    if (k.options.isNotEmpty()) Choices(k.options, step.value) { update(step.copy(value = it)) }
    else if (k.range.first != k.range.last) {
        Text(step.summary())
        Slider(step.value.toFloat(), { update(step.copy(value = it.roundToInt())) },
            valueRange = k.range.first.toFloat()..k.range.last.toFloat())
    }
}

internal fun validGps(fix: Location, now: Long): Boolean =
    fix.elapsedRealtimeNanos > 0 && now - fix.elapsedRealtimeNanos in 0L..60_000_000_000L &&
        fix.hasAccuracy() && fix.accuracy.isFinite() && fix.accuracy >= 0 &&
        fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0
