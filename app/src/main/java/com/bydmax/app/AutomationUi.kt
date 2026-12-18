package com.bydmax.app

import android.widget.LinearLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.bydmax.app.ui.theme.DashboardTheme
import com.bydmax.app.ui.theme.DashboardShapes

internal object AutomationUi {
    @JvmStatic fun render(owner: MainActivity, parent: LinearLayout) {
        val view = ComposeView(owner)
        val scroll = owner.findViewById<android.view.View>(R.id.detail_scroll)
        val inset = ThemeViews.dp(parent, 26)
        parent.addView(view, -1, (scroll.height - inset).coerceAtLeast(1))
        val listener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val height = (scroll.height - inset).coerceAtLeast(1)
            if (view.layoutParams.height != height) view.layoutParams = view.layoutParams.apply { this.height = height }
        }
        scroll.addOnLayoutChangeListener(listener)
        view.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) {
                scroll.removeOnLayoutChangeListener(listener)
            }
        })
        view.setContent { DashboardTheme { Automations(owner) } }
    }
}

@Composable private fun Automations(owner: MainActivity) {
    val engine = remember { LocalAutomationEngine.shared(owner) }
    val store = engine.store()
    var master by remember { mutableStateOf(store.isMasterEnabled) }
    var rows by remember { mutableStateOf<List<AutomationStore.AutomationRule>>(store.listRules()) }
    var draft by remember { mutableStateOf<AutomationPlan?>(null) }
    var logs by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val feedback = remember { mutableStateListOf<String>() }
    DisposableEffect(Unit) {
        AutomationAlerts.feedback = { feedback.add(0, it) }
        onDispose { AutomationAlerts.feedback = null }
    }
    fun play(p: AutomationPlan) {
        feedback.clear()
        error = ""
        if (p.effects.isEmpty()) error = "Adicione pelo menos um efeito"
        else {
            feedback.add(if (p.dry) "Ativação manual · Dry-run" else "Ativação manual · verificando condições")
            engine.play(p, owner.lastKnownLocation())
        }
    }
    fun finish() {
        draft = null
        error = ""
        rows = store.listRules(); AutomationMonitorService.sync(owner)
    }
    BackHandler(draft != null || logs) { if (logs) logs = false else finish() }
    Surface(Modifier.fillMaxSize(), shape = DashboardShapes.CardShape) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            val p = draft
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colors.error)
            if (feedback.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).heightIn(max = 84.dp).verticalScroll(rememberScrollState())) {
                    feedback.forEach { Text(it, style = MaterialTheme.typography.body2) }
                }
                TextButton({ feedback.clear() }) { Text("Ocultar") }
            }
            if (p == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Automação local", Modifier.weight(1f), style = MaterialTheme.typography.h6)
                    TextButton({ logs = true }) { Text("Histórico") }
                    Switch(master, { master = it; store.setMasterEnabled(it); AutomationMonitorService.sync(owner) })
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (rows.isEmpty()) Text("Sem automação", style = MaterialTheme.typography.h6)
                    else LazyColumn(Modifier.fillMaxSize()) {
                        items(rows, key = { it.id }) { row ->
                            fun read() = runCatching { AutomationPlan.decode(row, store.listZones()) }
                                .onFailure { error = "Regra inválida · ${row.name}" }.getOrNull()
                            Row(Modifier.fillMaxWidth().clickable { draft = read() }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(row.name, Modifier.weight(1f))
                                TextButton({ read()?.let(::play) }) { Text("▶ Ativar") }
                                Switch(row.enabled, { store.setEnabled(row.id, it); rows = store.listRules(); AutomationMonitorService.sync(owner) })
                            }
                            Divider()
                        }
                    }
                }
                Button({ draft = AutomationPlan(); error = "" }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("Nova automação")
                }
            } else {
                Editor(owner, p, { draft = it; error = "" }, ::finish, { play(p) }, {
                    runCatching { store.saveRule(p.row()) }.onSuccess { finish() }
                        .onFailure { error = it.message ?: "Erro ao salvar" }
                }, { store.deleteRule(p.id); finish() })
            }
        }
    }
    if (logs) Dialog({ logs = false }) {
        Surface(shape = DashboardShapes.CardShape) {
            Column(Modifier.padding(16.dp)) {
                Text("Histórico local", style = MaterialTheme.typography.h6)
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(store.listLogs(100)) {
                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.ts)),
                            style = MaterialTheme.typography.caption)
                        Text("${it.triggerSummary} · ${it.actionSummary}\n${it.result}")
                        Divider(Modifier.padding(vertical = 8.dp))
                    }
                }
                TextButton({ logs = false }) { Text("Fechar") }
            }
        }
    }
}

internal enum class AutomationBlock(val title: String) { WHEN("Ao..."), IF("Se..."), DO("Fazer...") }

@Composable private fun ColumnScope.Editor(owner: MainActivity, p: AutomationPlan, change: (AutomationPlan) -> Unit,
                                          back: () -> Unit, play: () -> Unit, save: () -> Unit, delete: () -> Unit) {
    var picker by remember { mutableStateOf<Pair<AutomationBlock, Int>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var cooldown by remember { mutableStateOf(p.cooldown.toString()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(back) { Text("Voltar") }
        Text(if (p.id == 0L) "Nova Automação" else "Editar automação", Modifier.weight(1f),
            style = MaterialTheme.typography.h6)
        TextButton(play) { Text("▶ Ativar") }
    }
    fun steps(block: AutomationBlock) = when (block) {
        AutomationBlock.WHEN -> listOfNotNull(p.trigger)
        AutomationBlock.IF -> p.conditions
        AutomationBlock.DO -> p.effects
    }
    fun update(block: AutomationBlock, index: Int, step: AutomationStep?) {
        val items = steps(block).toMutableList()
        if (step == null) items.removeAt(index) else if (index in items.indices) items[index] = step else items.add(step)
        change(when (block) {
            AutomationBlock.WHEN -> p.copy(trigger = items.singleOrNull())
            AutomationBlock.IF -> p.copy(conditions = items)
            AutomationBlock.DO -> p.copy(effects = items)
        })
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(p.name, { change(p.copy(name = it)) }, Modifier.fillMaxWidth(),
            label = { Text("Nome da automação") }, singleLine = true)
        for (block in AutomationBlock.entries) {
            val list = steps(block)
            Card(shape = DashboardShapes.ButtonShape, border = BorderStroke(1.dp, MaterialTheme.colors.primary.copy(alpha = .4f))) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(block.title, Modifier.weight(1f), style = MaterialTheme.typography.h6)
                        if (block == AutomationBlock.IF && list.size >= 2) {
                            Choices(mapOf(false to "E", true to "OU"), p.any) { change(p.copy(any = it)) }
                        }
                        if (block != AutomationBlock.WHEN || list.isEmpty())
                            TextButton({ picker = block to list.size }) { Text("+", style = MaterialTheme.typography.h5) }
                    }
                    list.forEachIndexed { index, step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(step.summary(condition = block == AutomationBlock.IF), Modifier.weight(1f)
                                .clickable { picker = block to index }.padding(vertical = 14.dp))
                            TextButton({ update(block, index, null) }) { Text("Remover") }
                        }
                    }
                }
            }
        }
        Toggle("Permitir no Modo Valet", p.allowInValet) { change(p.copy(allowInValet = it)) }
        Text("Desligado por padrão. No Valet, só executa com esta autorização e a regra habilitada.",
            style = MaterialTheme.typography.caption)
        Toggle("Perguntar antes de ativar", p.ask) { change(p.copy(ask = it)) }
        OutlinedTextField(cooldown, { raw ->
            cooldown = raw.filter(Char::isDigit).take(8)
            change(p.copy(cooldown = cooldown.toIntOrNull() ?: 0))
        }, label = { Text("Cooldown mínimo (s)") }, singleLine = true, isError = p.cooldown < 60)
        Text("Tempo entre disparos · mínimo de 60 s", style = MaterialTheme.typography.caption)
        Toggle("Dry-run", p.dry) { change(p.copy(dry = it)) }
        Text("Simula e registra sem enviar comandos.", style = MaterialTheme.typography.caption)
        if (p.id > 0) TextButton({ confirm = true }) { Text("Excluir automação", color = MaterialTheme.colors.error) }
    }
    Button(save, Modifier.fillMaxWidth(), enabled = p.cooldown >= 60) { Text("Salvar") }
    picker?.let { (block, index) ->
        StepPicker(owner, block, steps(block).getOrNull(index), { candidate ->
            when (block) {
                AutomationBlock.WHEN -> p.copy(trigger = candidate).conflict()
                AutomationBlock.IF -> p.copy(conditions = p.conditions.filterIndexed { i, _ -> i != index } + candidate).conflict()
                AutomationBlock.DO -> null
            }
        }, { picker = null }) {
            update(block, index, it)
            picker = null
        }
    }
    if (confirm) AlertDialog({ confirm = false }, title = { Text("Excluir ${p.name}?") },
        confirmButton = { Button(delete) { Text("Excluir") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } })
}

@Composable private fun Toggle(title: String, checked: Boolean, update: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked, update)
    }
}
