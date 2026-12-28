package com.bydmax.app.carplay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Checkbox
import androidx.compose.material.CheckboxDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.DashboardShapes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val MIN_TOUCH_TARGET = 56.dp

/**
 * Painel multi-provedor de Apple CarPlay (v0.7.7) em Jetpack Compose.
 *
 * - Reusa `DashboardTheme` / `DashboardShapes` com alvos de toque `>= 56.dp`.
 * - Bloco 1: Provedor do CarPlay (`CarPlay Nativo`, `CarPlay Atualizado`, `Outros`) + descrição fixa.
 * - Bloco 2: Status & Ação Principal (`Integrado` / `App externo` / `Nativo`).
 * - Bloco 3: Configurações Avançadas do CarPlay (visível quando `CarPlay Atualizado` está selecionado).
 * - Rodapé fixo: `Restaurar CarPlay Original` sempre visível, desabilitado (cinza) no Nativo original intacto.
 */
@Composable
fun CarPlayBridgeScreen(
    state: CarPlayProviderUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSelectProvider: (CarPlayProviderType) -> Unit,
    onSelectOtherApp: (InstalledCarPlayApp) -> Unit,
    onRequestHideNative: () -> Unit,
    onConfirmHideNativeFromSwitch: () -> Unit,
    onCancelHideNativeFromSwitch: () -> Unit,
    onConfirmHideNativeExplain: () -> Unit,
    onConfirmRestoreNativeOnSwitch: () -> Unit,
    onDismissDialog: () -> Unit,
    onOpenCarPlay: () -> Unit,
    onToggleConnection: () -> Unit,
    onOpenCompanionSettings: () -> Unit,
    onApplyConfig: (CompanionConfig) -> Unit,
    onGrantWriteSettings: () -> Unit,
    onRestoreOriginalCarPlay: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val actionsEnabled = !state.busy

    // Pop-ups obrigatórios
    when (val dialog = state.activeDialog) {
        is CarPlayDialog.ConfirmHideNativeOnSwitch -> {
            AlertDialog(
                onDismissRequest = onCancelHideNativeFromSwitch,
                backgroundColor = colors.surface,
                title = {
                    Text(
                        text = "Ocultar CarPlay Nativo?",
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Text(
                        text = if (dialog.isFirstConnect) {
                            "O CarPlay Nativo (com.byd.carplay.ui) ainda está ativo. " +
                                "Deseja ocultá-lo agora para evitar conflito de áudio, Bluetooth ou conexão? " +
                                "Se cancelar, ele ficará como está e o botão \"Ocultar CarPlay Original\" ficará disponível."
                        } else {
                            "Ao trocar para ${dialog.targetType.label}, deseja ocultar o CarPlay Nativo " +
                                "(com.byd.carplay.ui) para evitar conflitos? " +
                                "Se cancelar, o nativo ficará ativo e o botão \"Ocultar CarPlay Original\" aparecerá na tela."
                        },
                        color = colors.onSurface.copy(alpha = 0.88f),
                        fontSize = 14.sp,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmHideNativeFromSwitch,
                        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_dialog_hide_native_confirm"),
                    ) {
                        Text("Ocultar Nativo", color = colors.secondary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onCancelHideNativeFromSwitch,
                        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_dialog_hide_native_cancel"),
                    ) {
                        Text("Cancelar", color = colors.onSurface)
                    }
                },
            )
        }

        CarPlayDialog.ConfirmHideNativeExplain -> {
            var acknowledged by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = onDismissDialog,
                backgroundColor = colors.surface,
                title = {
                    Text(
                        text = "Ocultar CarPlay Original",
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Esta ação pausa o pacote com.byd.carplay.ui apenas para o usuário 0 " +
                                "(sem alterar /system) para evitar conflito de áudio, Bluetooth ou conexão " +
                                "com o app alternativo.\n\n" +
                                "A operação é reversível a qualquer momento pelo botão \"Restaurar CarPlay Original\". " +
                                "Nota: o serviço carplayserv (root) continua em memória até reiniciar a multimídia.",
                            color = colors.onSurface.copy(alpha = 0.88f),
                            fontSize = 14.sp,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH_TARGET),
                        ) {
                            Checkbox(
                                checked = acknowledged,
                                onCheckedChange = { acknowledged = it },
                                colors = CheckboxDefaults.colors(checkedColor = colors.primary),
                                modifier = Modifier.testTag("carplay_hide_explain_checkbox"),
                            )
                            Text(
                                text = "Li e entendi os efeitos",
                                color = colors.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmHideNativeExplain,
                        enabled = acknowledged,
                        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_hide_explain_confirm"),
                    ) {
                        Text(
                            text = "Ocultar agora",
                            color = if (acknowledged) colors.secondary else mutedColor,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissDialog,
                        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_hide_explain_cancel"),
                    ) {
                        Text("Cancelar", color = colors.onSurface)
                    }
                },
            )
        }

        CarPlayDialog.ConfirmRestoreNativeOnSwitch -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                backgroundColor = colors.surface,
                title = {
                    Text(
                        text = "Restaurar CarPlay Original?",
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Text(
                        text = "Deseja restaurar o CarPlay Original (com.byd.carplay.ui)? " +
                            "O BYD Max encerrará o app alternativo (chamando prepareHandoverToStock() " +
                            "no CarPlay Atualizado, se ativo), restaurará o nativo e reiniciará o Bluetooth " +
                            "por 3 s sem apagar seus pareamentos.",
                        color = colors.onSurface.copy(alpha = 0.88f),
                        fontSize = 14.sp,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmRestoreNativeOnSwitch,
                        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_dialog_restore_confirm"),
                    ) {
                        Text("Restaurar Original", color = colors.primary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissDialog,
                        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_dialog_restore_cancel"),
                    ) {
                        Text("Cancelar", color = colors.onSurface)
                    }
                },
            )
        }

        null -> Unit
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag("carplay_bridge_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Apple CarPlay",
                    color = colors.onBackground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "BYD Max 0.7.7 · seleção de provedor local e offline",
                    color = mutedColor,
                    fontSize = 13.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = actionsEnabled,
                    modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET).testTag("carplay_refresh_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                ) {
                    Text("Atualizar", color = colors.onSurface)
                }
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET).testTag("carplay_back_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                ) {
                    Text("Voltar", color = colors.onSurface)
                }
            }
        }

        // BLOCO 1 — Provedor do CarPlay
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_provider_block"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Provedor do CarPlay",
                    color = colors.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CarPlayProviderType.entries.forEach { provider ->
                        val selected = state.selection.type == provider
                        val tag = when (provider) {
                            CarPlayProviderType.NATIVE -> "carplay_provider_native"
                            CarPlayProviderType.UPDATED -> "carplay_provider_updated"
                            CarPlayProviderType.OTHER -> "carplay_provider_other"
                        }
                        if (selected) {
                            Button(
                                onClick = { onSelectProvider(provider) },
                                enabled = actionsEnabled,
                                modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET).testTag(tag),
                                shape = DashboardShapes.ButtonShape,
                                colors = ButtonDefaults.buttonColors(
                                    backgroundColor = colors.primary,
                                    contentColor = colors.onPrimary,
                                ),
                            ) {
                                Text(
                                    text = provider.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onSelectProvider(provider) },
                                enabled = actionsEnabled,
                                modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET).testTag(tag),
                                shape = DashboardShapes.ButtonShape,
                                border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.28f)),
                            ) {
                                Text(
                                    text = provider.label,
                                    color = colors.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Descrição fixa obrigatória logo abaixo dos 3 botões
                Text(
                    text = "Para algumas funções do app é necessário utilizar o CarPlay Atualizado. " +
                        "Em caso de erro, basta usar Restaurar CarPlay Original.",
                    color = mutedColor,
                    fontSize = 13.sp,
                    modifier = Modifier.testTag("carplay_provider_description"),
                )

                // Seletor de app externo quando "Outros" está selecionado
                if (state.selection.type == CarPlayProviderType.OTHER) {
                    OtherAppSelector(
                        apps = state.otherApps,
                        selectedPackage = state.selection.resolvedPackage(),
                        enabled = actionsEnabled,
                        onSelectApp = onSelectOtherApp,
                    )
                }

                // Botão condicional "Ocultar CarPlay Original"
                if (state.showHideNativeButton) {
                    OutlinedButton(
                        onClick = onRequestHideNative,
                        enabled = actionsEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_hide_original_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.5.dp, colors.secondary.copy(alpha = 0.85f)),
                    ) {
                        Text(
                            text = "Ocultar CarPlay Original",
                            color = colors.secondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // BLOCO 2 — Status & Ação Principal
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_status_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Status & Ação Principal",
                        color = colors.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(DashboardShapes.ButtonShape)
                            .background(
                                when (state.integrationMode) {
                                    CarPlayIntegrationMode.INTEGRATED -> colors.primary.copy(alpha = 0.22f)
                                    CarPlayIntegrationMode.EXTERNAL_HANDOFF -> colors.primaryVariant.copy(alpha = 0.22f)
                                    CarPlayIntegrationMode.NATIVE -> colors.onSurface.copy(alpha = 0.12f)
                                },
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("carplay_integration_badge"),
                    ) {
                        Text(
                            text = state.integrationMode.label,
                            color = if (state.integrationMode == CarPlayIntegrationMode.INTEGRATED) {
                                colors.primary
                            } else {
                                colors.onSurface
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                BridgeStatusLine(
                    label = "Provedor selecionado",
                    value = state.selection.resolvedLabel(),
                    mutedColor = mutedColor,
                )
                BridgeStatusLine(
                    label = "CarPlay Nativo (com.byd.carplay.ui)",
                    value = state.stockCarPlayStatus.label,
                    mutedColor = mutedColor,
                )
                BridgeStatusLine(
                    label = "ADB local",
                    value = "${state.adbStatusLabel} · 127.0.0.1:${state.adbPort}",
                    mutedColor = mutedColor,
                )

                if (state.selection.type == CarPlayProviderType.UPDATED) {
                    val updatedLabel = if (state.updatedAppInstalled) {
                        val ver = state.updatedAppVersion?.takeIf { it.isNotBlank() } ?: "instalado"
                        "${state.companionConnection.label} · $ver"
                    } else {
                        "Não instalado (${CarPlayProviders.UPDATED_CARPLAY_PACKAGE})"
                    }
                    BridgeStatusLine(
                        label = "CarPlay Atualizado (IPC v1)",
                        value = updatedLabel,
                        mutedColor = mutedColor,
                    )
                }

                if (state.isIntegrated) {
                    val session = state.companionSession
                    val sessionDetail = buildString {
                        append(CarPlayBridgeContract.sessionStateLabel(session.state))
                        if (session.phoneName.isNotBlank()) append(" · ${session.phoneName}")
                    }
                    BridgeStatusLine(label = "Sessão", value = sessionDetail, mutedColor = mutedColor)

                    if (state.companionNowPlaying.hasTrack) {
                        val media = state.companionNowPlaying
                        val trackLabel = listOf(media.title, media.artist)
                            .filter { it.isNotBlank() }.joinToString(" — ")
                        BridgeStatusLine(
                            label = if (media.isPlaying) "Tocando agora" else "Mídia pausada",
                            value = trackLabel,
                            mutedColor = mutedColor,
                        )
                    }

                    if (state.companionTurn.active) {
                        val turn = state.companionTurn
                        val road = turn.nextRoad.ifBlank { turn.currentRoad }.ifBlank { "Em navegação" }
                        val dist = if (turn.distanceMeters >= 0) " · ${turn.distanceMeters} m" else ""
                        BridgeStatusLine(
                            label = "TURN",
                            value = "$road$dist",
                            mutedColor = mutedColor,
                        )
                    }

                    state.companionWarning?.let { warning ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().testTag("carplay_health_warning_banner"),
                            shape = DashboardShapes.ButtonShape,
                            color = colors.secondary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.55f)),
                            elevation = 0.dp,
                        ) {
                            Text(
                                text = "Aviso (${warning.code}): ${warning.message}",
                                color = colors.secondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                Text(
                    text = state.bluetoothInhibitStatus.summary,
                    color = mutedColor,
                    fontSize = 12.sp,
                )

                state.lastSnapshot?.let { snap ->
                    val ts = remember(snap.capturedAtMs) {
                        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(snap.capturedAtMs))
                    }
                    val ws = snap.diPlayWriteSettingsModeBefore?.let { " · WRITE_SETTINGS: $it" }.orEmpty()
                    Text(
                        text = "Snapshot salvo ($ts): CarPlay nativo era ${snap.stockStatusBefore.label}$ws",
                        color = mutedColor,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("carplay_snapshot_label"),
                    )
                }

                if (!state.lastMessage.isNullOrBlank()) {
                    Text(
                        text = state.lastMessage,
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (!state.lastError.isNullOrBlank()) {
                    Text(
                        text = state.lastError,
                        color = colors.secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = onOpenCarPlay,
                        enabled = actionsEnabled,
                        modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_open_button"),
                        shape = DashboardShapes.ButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                    ) {
                        Text(
                            text = "Abrir CarPlay",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (state.isIntegrated) {
                        val isActiveSession = state.companionSession.isConnected || state.companionSession.isTransitioning
                        OutlinedButton(
                            onClick = onToggleConnection,
                            enabled = actionsEnabled,
                            modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET)
                                .testTag("carplay_connect_toggle_button"),
                            shape = DashboardShapes.ButtonShape,
                            border = BorderStroke(
                                1.5.dp,
                                if (isActiveSession) colors.secondary else colors.primary,
                            ),
                        ) {
                            Text(
                                text = if (isActiveSession) "Desconectar" else "Conectar",
                                color = if (isActiveSession) colors.secondary else colors.primary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                if (state.isDiPlaySelected && state.adbConnected) {
                    OutlinedButton(
                        onClick = onGrantWriteSettings,
                        enabled = actionsEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH_TARGET)
                            .testTag("carplay_grant_write_settings_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = "Conceder WRITE_SETTINGS ao DiPlay",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // BLOCO 3 — Configurações Avançadas do CarPlay (visível apenas quando CarPlay Atualizado está selecionado)
        if (state.selection.type == CarPlayProviderType.UPDATED) {
            CompanionAdvancedConfigCard(
                config = state.companionConfig,
                capabilities = state.companionCapabilities,
                integrated = state.isIntegrated,
                enabled = actionsEnabled,
                onApplyConfig = onApplyConfig,
                onOpenCompanionSettings = onOpenCompanionSettings,
            )
        }

        // FIM DA PÁGINA — Restaurar CarPlay Original (sempre visível)
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_restore_footer"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val restoreEnabled = state.isRestoreOriginalEnabled
                Button(
                    onClick = onRestoreOriginalCarPlay,
                    enabled = restoreEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH_TARGET)
                        .testTag("carplay_restore_stock_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                        disabledBackgroundColor = colors.onSurface.copy(alpha = 0.14f),
                        disabledContentColor = colors.onSurface.copy(alpha = 0.38f),
                    ),
                ) {
                    Text(
                        text = "Restaurar CarPlay Original",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = if (restoreEnabled) {
                        "Encerra o app alternativo (prepareHandoverToStock() se integrado), restaura e reinicia " +
                            "com.byd.carplay.ui e reinicia o Bluetooth por 3 s sem apagar pareamentos."
                    } else {
                        "CarPlay Nativo original intacto. Este botão é habilitado automaticamente caso você " +
                            "troque o provedor ou oculte o nativo."
                    },
                    color = mutedColor,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun OtherAppSelector(
    apps: List<InstalledCarPlayApp>,
    selectedPackage: String,
    enabled: Boolean,
    onSelectApp: (InstalledCarPlayApp) -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    Column(
        modifier = Modifier.fillMaxWidth().testTag("carplay_other_app_selector"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Escolha o app externo (handoff simples):",
            color = mutedColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (apps.isEmpty()) {
            Text(
                text = "Nenhum app externo encontrado. Instale o DiPlay ou outro app compatível.",
                color = mutedColor,
                fontSize = 12.sp,
            )
        } else {
            apps.take(8).forEach { app ->
                val selected = app.packageName == selectedPackage
                OutlinedButton(
                    onClick = { onSelectApp(app) },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH_TARGET)
                        .testTag("carplay_other_app_${app.packageName}"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.22f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.displayLabel(),
                                color = if (selected) colors.primary else colors.onSurface,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.packageName,
                                color = mutedColor,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (selected) {
                            Text(
                                text = "Selecionado",
                                color = colors.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompanionAdvancedConfigCard(
    config: CompanionConfig,
    capabilities: CompanionCapabilities?,
    integrated: Boolean,
    enabled: Boolean,
    onApplyConfig: (CompanionConfig) -> Unit,
    onOpenCompanionSettings: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    var draft by remember(config) { mutableStateOf(config) }
    LaunchedEffect(config) { draft = config }

    val generationLabel = CarPlayBridgeContract.generationLabel(capabilities?.generation.orEmpty())
    val allowedRoutes = capabilities?.allowedRoutes.orEmpty()
    val controlsEnabled = enabled && integrated

    Surface(
        modifier = Modifier.fillMaxWidth().testTag("carplay_advanced_config_card"),
        shape = DashboardShapes.CardShape,
        color = colors.surface,
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Configurações Avançadas do CarPlay",
                color = colors.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (integrated) {
                    "Sincronizado via IPC com CarPlay Atualizado · Geração BYD: $generationLabel"
                } else {
                    "Vincule ao CarPlay Atualizado (${CarPlayProviders.UPDATED_CARPLAY_PACKAGE}) para editar e sincronizar ajustes."
                },
                color = mutedColor,
                fontSize = 12.sp,
            )

            // Auto-start & Modo central fraca
            ConfigToggleRow(
                label = "Iniciar automaticamente (auto-start)",
                checked = draft.autoStart,
                enabled = controlsEnabled,
                tag = "cfg_auto_start",
                onCheckedChange = { draft = draft.copy(autoStart = it) },
            )
            ConfigToggleRow(
                label = "Modo central fraca (economiza CPU/RAM)",
                checked = draft.weakDeviceMode,
                enabled = controlsEnabled,
                tag = "cfg_weak_device",
                onCheckedChange = { draft = draft.copy(weakDeviceMode = it) },
            )

            // Resolução / FPS / Densidade
            Text("Resolução, FPS e densidade", color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60).forEach { fps ->
                    ChoiceChipButton(
                        label = "$fps FPS",
                        selected = draft.displayFps == fps,
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f).testTag("cfg_fps_$fps"),
                        onClick = { draft = draft.copy(displayFps = fps) },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(80, 100, 120).forEach { scale ->
                    ChoiceChipButton(
                        label = "Escala $scale%",
                        selected = draft.displayScalePercent == scale,
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f).testTag("cfg_scale_$scale"),
                        onClick = { draft = draft.copy(displayScalePercent = scale) },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(200, 260, 320).forEach { widthMm ->
                    ChoiceChipButton(
                        label = "${widthMm} mm",
                        selected = draft.displayWidthPhysicalMm == widthMm,
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f).testTag("cfg_width_$widthMm"),
                        onClick = { draft = draft.copy(displayWidthPhysicalMm = widthMm) },
                    )
                }
            }

            // Áudio / Microfone / BT
            Text("Áudio, microfone e Bluetooth", color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            ConfigToggleRow(
                label = "Foco de áudio (audioFocus)",
                checked = draft.audioFocusEnabled,
                enabled = controlsEnabled,
                tag = "cfg_audio_focus",
                onCheckedChange = { draft = draft.copy(audioFocusEnabled = it) },
            )
            ConfigToggleRow(
                label = "Áudio principal com buffer",
                checked = draft.mainBufferedAudioEnabled,
                enabled = controlsEnabled,
                tag = "cfg_buffered_audio",
                onCheckedChange = { draft = draft.copy(mainBufferedAudioEnabled = it) },
            )
            ConfigToggleRow(
                label = "Microfone habilitado",
                checked = draft.microphoneEnabled,
                enabled = controlsEnabled,
                tag = "cfg_mic_enabled",
                onCheckedChange = { draft = draft.copy(microphoneEnabled = it) },
            )
            ConfigToggleRow(
                label = "Codec Opus no microfone",
                checked = draft.microphoneOpusEnabled,
                enabled = controlsEnabled,
                tag = "cfg_mic_opus",
                onCheckedChange = { draft = draft.copy(microphoneOpusEnabled = it) },
            )
            ConfigToggleRow(
                label = "Suspender Bluetooth do carro durante sessão",
                checked = draft.suspendCarBluetooth,
                enabled = controlsEnabled,
                tag = "cfg_suspend_bt",
                onCheckedChange = { draft = draft.copy(suspendCarBluetooth = it) },
            )

            // Cluster conforme geração BYD retornada em getCapabilities()
            Text(
                text = "Cluster ($generationLabel)",
                color = colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (allowedRoutes.isEmpty()) {
                Text(
                    text = "Nenhuma rota de cluster liberada pela geração detectada.",
                    color = mutedColor,
                    fontSize = 12.sp,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allowedRoutes.forEach { route ->
                        ChoiceChipButton(
                            label = CarPlayBridgeContract.clusterRouteLabel(route),
                            selected = draft.selectedClusterRoute == route,
                            enabled = controlsEnabled,
                            modifier = Modifier.fillMaxWidth().testTag("cfg_route_$route"),
                            onClick = { draft = draft.copy(selectedClusterRoute = route) },
                        )
                    }
                }
            }
            if (capabilities?.supportsProjectionShapeSwitch == true) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChipButton(
                        label = "Meia tela",
                        selected = draft.clusterProjectionShape == "half",
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f).testTag("cfg_shape_half"),
                        onClick = { draft = draft.copy(clusterProjectionShape = "half") },
                    )
                    ChoiceChipButton(
                        label = "Tela cheia",
                        selected = draft.clusterProjectionShape == "full",
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f).testTag("cfg_shape_full"),
                        onClick = { draft = draft.copy(clusterProjectionShape = "full") },
                    )
                }
            }

            // Controles de volante
            ConfigToggleRow(
                label = "Controles de volante para chamadas",
                checked = draft.steeringWheelCallsEnabled,
                enabled = controlsEnabled,
                tag = "cfg_wheel_calls",
                onCheckedChange = { draft = draft.copy(steeringWheelCallsEnabled = it) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { onApplyConfig(draft) },
                    enabled = controlsEnabled,
                    modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET)
                        .testTag("carplay_apply_config_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text("Aplicar configurações", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onOpenCompanionSettings,
                    enabled = controlsEnabled,
                    modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET)
                        .testTag("carplay_open_companion_settings_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.28f)),
                ) {
                    Text("Ajustes do app", color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ConfigToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH_TARGET).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.45f),
            fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = colors.primary),
        )
    }
}

@Composable
private fun ChoiceChipButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colors
    if (selected) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = MIN_TOUCH_TARGET),
            shape = DashboardShapes.ButtonShape,
            colors = ButtonDefaults.buttonColors(
                backgroundColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
        ) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = MIN_TOUCH_TARGET),
            shape = DashboardShapes.ButtonShape,
            border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
        ) {
            Text(
                text = label,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.45f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BridgeStatusLine(label: String, value: String, mutedColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = mutedColor, fontSize = 13.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = MaterialTheme.colors.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
