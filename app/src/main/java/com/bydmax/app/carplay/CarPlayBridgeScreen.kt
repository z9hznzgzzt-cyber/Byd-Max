package com.bydmax.app.carplay

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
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

/**
 * Painel opcional em Jetpack Compose para a ponte Apple CarPlay via app externo DiPlay (`com.shihab.diplay`).
 * Reusa `DashboardTheme` / `DashboardShapes` e mantém 100% de transparência sobre o caráter opcional.
 */
@Composable
fun CarPlayBridgeScreen(
    state: CarPlayBridgeState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPauseStockCarPlay: () -> Unit,
    onRestoreStockCarPlay: () -> Unit,
    onGrantWriteSettings: () -> Unit,
    onOpenDiPlay: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val actionsEnabled = !state.busy
    var advancedExpanded by remember { mutableStateOf(false) }
    var showPauseConfirmDialog by remember { mutableStateOf(false) }

    if (showPauseConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPauseConfirmDialog = false },
            backgroundColor = colors.surface,
            title = {
                Text(
                    text = "Pausar CarPlay nativo?",
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "Na DiLink 3.0 o DiPlay funciona com com.byd.carplay.ui Ativo. " +
                        "Pausar o CarPlay nativo pode deixar o Bluetooth/CarPlay original inconsistente " +
                        "porque o serviço carplayserv (root) continua rodando até reiniciar a multimídia.\n\n" +
                        "Se confirmar, o BYD Max salvará um snapshot lógico local, executará " +
                        "am force-stop com.byd.carplay.ui antes de pausar apenas para o usuário 0 " +
                        "(sem tocar em /system). Você pode reverter pelo botão \"Restaurar CarPlay original\".",
                    color = colors.onSurface.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPauseConfirmDialog = false
                        onPauseStockCarPlay()
                    },
                    modifier = Modifier.testTag("carplay_pause_confirm_button"),
                ) {
                    Text("Pausar mesmo assim", color = colors.secondary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPauseConfirmDialog = false },
                    modifier = Modifier.testTag("carplay_pause_cancel_button"),
                ) {
                    Text("Cancelar", color = colors.onSurface)
                }
            },
        )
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
                    text = "Apple CarPlay (DiPlay)",
                    color = colors.onBackground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Ponte local opcional · sem dongle USB · 100% offline",
                    color = mutedColor,
                    fontSize = 13.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = actionsEnabled,
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                ) {
                    Text("Atualizar", color = colors.onSurface)
                }
                OutlinedButton(
                    onClick = onBack,
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                ) {
                    Text("Voltar", color = colors.onSurface)
                }
            }
        }

        // Aviso curto e honesto
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_optional_notice"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
            elevation = 0.dp,
        ) {
            Text(
                text = "Opcional: o BYD Max funciona normalmente sem CarPlay. O DiPlay é um app externo separado. " +
                    "Na DiLink 3.0, mantenha o CarPlay nativo Ativo.",
                color = colors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(16.dp),
            )
        }

        // Card de status
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_status_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Estado da Ponte",
                        color = colors.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(DashboardShapes.ButtonShape)
                            .background(
                                if (state.appleCarPlayModeActive) colors.primary.copy(alpha = 0.20f)
                                else colors.onSurface.copy(alpha = 0.10f),
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (state.appleCarPlayModeActive) "CLUSTER CEDIDO" else "PRONTA",
                            color = if (state.appleCarPlayModeActive) colors.primary else mutedColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                BridgeStatusLine(
                    label = "ADB local (0.7.5)",
                    value = "${state.adbStatusLabel} · 127.0.0.1:${state.adbPort}",
                    mutedColor = mutedColor,
                )
                BridgeStatusLine(
                    label = "CarPlay nativo (com.byd.carplay.ui)",
                    value = state.stockCarPlayStatus.label,
                    mutedColor = mutedColor,
                )
                BridgeStatusLine(
                    label = "DiPlay (com.shihab.diplay)",
                    value = state.diPlay.displayLabel(),
                    mutedColor = mutedColor,
                )
                BridgeStatusLine(
                    label = "Inibição Bluetooth",
                    value = when (state.bluetoothInhibitStatus) {
                        is BluetoothInhibitStatus.UnsupportedApi29 -> "API 29 (não aplicável)"
                        is BluetoothInhibitStatus.Available -> "API 31+ (suportado)"
                        is BluetoothInhibitStatus.Inhibited -> "Inibido"
                        is BluetoothInhibitStatus.Released -> "Liberado"
                        is BluetoothInhibitStatus.Unavailable -> "Indisponível"
                    },
                    mutedColor = mutedColor,
                )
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
            }
        }

        // Ações principais
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_actions_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Ações Locais",
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "As ações ADB operam apenas no usuário 0 e nunca alteram /system.",
                    color = mutedColor,
                    fontSize = 12.sp,
                )

                Button(
                    onClick = onOpenDiPlay,
                    enabled = actionsEnabled && state.diPlay.installed,
                    modifier = Modifier.fillMaxWidth().height(54.dp).testTag("carplay_open_diplay_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = if (state.diPlay.installed) "Abrir DiPlay" else "DiPlay não instalado",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Button(
                    onClick = onGrantWriteSettings,
                    enabled = actionsEnabled && state.adbConnected && state.diPlay.installed,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("carplay_grant_write_settings_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primaryVariant,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = "Conceder WRITE_SETTINGS ao DiPlay",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Dica de Hotspot para evitar FIRST_TCP_TIMEOUT
                Text(
                    text = "Dica de Hotspot: se o DiPlay exibir erro de tempo esgotado (FIRST_TCP_TIMEOUT), " +
                        "confira o modo Hotspot no DiPlay — SSID, senha e segurança WPA2-PSK (API 29) precisam " +
                        "bater com o hotspot da multimídia.",
                    color = mutedColor,
                    fontSize = 12.sp,
                    modifier = Modifier.testTag("carplay_hotspot_tip"),
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Botão ativo e sempre visível para recuperação segura do CarPlay original
                OutlinedButton(
                    onClick = onRestoreStockCarPlay,
                    enabled = actionsEnabled && state.adbConnected,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("carplay_restore_stock_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.85f)),
                ) {
                    Text(
                        text = "Restaurar CarPlay original",
                        color = colors.primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "Encerra o DiPlay, restaura e reinicia com.byd.carplay.ui e reinicia o Bluetooth " +
                        "(sem apagar pareamentos). Se ainda não conectar, reinicie a multimídia para reiniciar o serviço carplayserv.",
                    color = mutedColor,
                    fontSize = 11.sp,
                )
            }
        }

        // Seção Avançado (recolhida por padrão)
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("carplay_advanced_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Avançado",
                        color = colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(
                        onClick = { advancedExpanded = !advancedExpanded },
                        modifier = Modifier.testTag("carplay_advanced_toggle"),
                    ) {
                        Text(
                            text = if (advancedExpanded) "Ocultar" else "Mostrar",
                            color = colors.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                AnimatedVisibility(visible = advancedExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Não recomendado na DiLink 3.0: o DiPlay funciona com o CarPlay nativo Ativo. " +
                                "Pausar com.byd.carplay.ui sem reiniciar a multimídia pode afetar o Bluetooth/CarPlay original, " +
                                "pois o serviço carplayserv (root) permanece ativo.",
                            color = colors.secondary,
                            fontSize = 12.sp,
                        )
                        OutlinedButton(
                            onClick = { showPauseConfirmDialog = true },
                            enabled = actionsEnabled && state.adbConnected,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("carplay_pause_stock_button"),
                            shape = DashboardShapes.ButtonShape,
                            border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.70f)),
                        ) {
                            Text(
                                text = "Pausar CarPlay Nativo",
                                color = colors.secondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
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
