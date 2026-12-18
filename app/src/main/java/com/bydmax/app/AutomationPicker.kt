package com.bydmax.app

import android.content.Intent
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

@Composable internal fun StepPicker(owner: MainActivity, block: AutomationBlock, initial: AutomationStep?,
                                    cancel: () -> Unit, done: (AutomationStep) -> Unit) {
    var group by remember { mutableStateOf(initial?.kind?.group) }
    var selected by remember { mutableStateOf(initial) }
    val effect = block == AutomationBlock.DO
    val kinds = AutomationKind.entries.filter {
        if (effect) it.effect else it.event && (block != AutomationBlock.IF || it != AutomationKind.SESSION_START_PARK)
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
                if (step != null) Button({ done(step) }, Modifier.fillMaxWidth(),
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
        val modes = if (block == AutomationBlock.IF) mapOf(0 to "Estar no local", 1 to "Fora do local")
            else mapOf(0 to "Ao chegar", 1 to "Ao sair")
        Choices(modes, step.value) { update(step.copy(value = it)) }
        Button({
            val fix = owner.lastKnownLocation()
            if (fix == null || !fix.hasAccuracy() || SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos !in 0..15000000000L) {
                status = "Aguardando GPS · verifique a permissão e tente novamente"
                if (owner.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) owner.requestValetLocationPermission()
            } else {
                status = "Precisão · ${fix.accuracy.roundToInt()} m"
                update(step.copy(lat = fix.latitude, lng = fix.longitude, zone = null, label = ""))
            }
        }) { Text("Localização atual") }
        if (step.lat != null) Text("${step.lat}, ${step.lng}")
        Text(status)
        if (step.zone == null) {
            Text("Raio · ${step.radius} m")
            Slider(step.radius.toFloat(), { update(step.copy(radius = it.roundToInt())) }, valueRange = 10f..500f)
            Choices(listOf(10, 25, 50, 100).associateWith { "$it m" }, step.radius) { update(step.copy(radius = it)) }
        } else Text("Local salvo · ${step.label}")
        return
    }
    if (k == AutomationKind.NOTICE) {
        OutlinedTextField(step.text, { update(step.copy(text = it)) }, label = { Text("Mensagem no carro") },
            placeholder = { Text("Carregar") })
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
                .filter { (pkg, label) ->
                    when (k) {
                        AutomationKind.RADIO -> Regex("r[aá]dio|\\bfm\\b", RegexOption.IGNORE_CASE).containsMatchIn("$pkg $label")
                        AutomationKind.BLUETOOTH -> Regex("bluetooth|btmusic|btaudio", RegexOption.IGNORE_CASE).containsMatchIn("$pkg $label")
                        else -> true
                    }
                }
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
        if (k == AutomationKind.WINDOW) positions[0] = "Todos"
        if (k == AutomationKind.DOOR || k == AutomationKind.MOVE_DOOR) positions[6] = "Porta-malas"
        Choices(positions, step.area) { update(step.copy(area = it)) }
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
