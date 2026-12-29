package com.bydmax.app.carplay

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Checkbox
import androidx.compose.material.CheckboxDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.BydCentralPreviews
import com.bydmax.app.ui.theme.BydUiSpecColors
import com.bydmax.app.ui.theme.DashboardTheme
import kotlin.math.roundToInt

private enum class CarPlaySubScreen {
    MAIN,
    SETTINGS,
}

private val MIN_TOUCH = 56.dp

/**
 * Seção independente de Apple CarPlay (`UI_SPEC.md`, v0.7.9) estruturada em 2 telas:
 * - **Tela 1 (Principal):** seletor de 3 modos (`CarPlay Nativo`, `CarPlay Alternativo`, `Outro`),
 *   status + ação rápida com dispositivo pareado e botão `"Configurações do CarPlay"` com resumo compacto.
 * - **Tela 2 (Configurações do CarPlay):** sub-tela agrupada em 5 blocos limpos (`Tela`, `Conexão`,
 *   `Áudio`, `Veículo`, `Avançado`) com banner persistente de reconexão segura e zero jargão técnico.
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
    onApplyConfig: (CompanionConfig) -> Unit,
    onReconnectSession: () -> Unit = {},
    onRestoreOriginalCarPlay: () -> Unit,
    initialOpenSettings: Boolean = false,
) {
    @Suppress("UNUSED_EXPRESSION")
    onRefresh

    val isDark = !MaterialTheme.colors.isLight
    val canvasBg = if (isDark) BydUiSpecColors.DarkCanvas else BydUiSpecColors.LightCanvas
    val cardBg = if (isDark) BydUiSpecColors.DarkElevated else BydUiSpecColors.LightElevated
    val subtleBg = if (isDark) BydUiSpecColors.DarkSubtle else BydUiSpecColors.LightSubtle
    val textPrimary = if (isDark) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (isDark) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val dividerColor = if (isDark) BydUiSpecColors.DarkDivider else BydUiSpecColors.LightDivider

    var currentSubScreen by remember {
        mutableStateOf(
            if (initialOpenSettings && state.selection.type == CarPlayProviderType.UPDATED) {
                CarPlaySubScreen.SETTINGS
            } else {
                CarPlaySubScreen.MAIN
            },
        )
    }
    var showRestoreOriginalConfirm by remember { mutableStateOf(false) }

    // Pop-ups obrigatórios de segurança
    CarPlaySafetyDialogs(
        activeDialog = state.activeDialog,
        showRestoreOriginalConfirm = showRestoreOriginalConfirm,
        cardBg = cardBg,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        onConfirmHideNativeFromSwitch = onConfirmHideNativeFromSwitch,
        onCancelHideNativeFromSwitch = onCancelHideNativeFromSwitch,
        onConfirmHideNativeExplain = onConfirmHideNativeExplain,
        onConfirmRestoreNativeOnSwitch = onConfirmRestoreNativeOnSwitch,
        onDismissDialog = onDismissDialog,
        onConfirmRestoreOriginalFromButton = {
            showRestoreOriginalConfirm = false
            onRestoreOriginalCarPlay()
        },
        onDismissRestoreOriginalFromButton = { showRestoreOriginalConfirm = false },
    )

    AnimatedContent(
        targetState = currentSubScreen,
        transitionSpec = {
            fadeIn(tween(180)) togetherWith fadeOut(tween(150))
        },
        label = "carplay_two_screen_flow",
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg),
    ) { screen ->
        when (screen) {
            CarPlaySubScreen.MAIN -> CarPlayMainView(
                state = state,
                cardBg = cardBg,
                subtleBg = subtleBg,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                dividerColor = dividerColor,
                onBack = onBack,
                onSelectProvider = onSelectProvider,
                onSelectOtherApp = onSelectOtherApp,
                onRequestHideNative = onRequestHideNative,
                onOpenCarPlay = onOpenCarPlay,
                onToggleConnection = onToggleConnection,
                onReconnectSession = onReconnectSession,
                onOpenSettingsSubScreen = { currentSubScreen = CarPlaySubScreen.SETTINGS },
            )

            CarPlaySubScreen.SETTINGS -> CarPlaySettingsSubScreen(
                state = state,
                cardBg = cardBg,
                subtleBg = subtleBg,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                dividerColor = dividerColor,
                onBack = { currentSubScreen = CarPlaySubScreen.MAIN },
                onApplyConfig = onApplyConfig,
                onReconnectSession = onReconnectSession,
                onRequestRestoreOriginal = { showRestoreOriginalConfirm = true },
            )
        }
    }
}

/**
 * Tela 1 — Apple CarPlay (Principal, limpa e sem lista longa).
 */
@Composable
private fun CarPlayMainView(
    state: CarPlayProviderUiState,
    cardBg: Color,
    subtleBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    onBack: () -> Unit,
    onSelectProvider: (CarPlayProviderType) -> Unit,
    onSelectOtherApp: (InstalledCarPlayApp) -> Unit,
    onRequestHideNative: () -> Unit,
    onOpenCarPlay: () -> Unit,
    onToggleConnection: () -> Unit,
    onReconnectSession: () -> Unit,
    onOpenSettingsSubScreen: () -> Unit,
) {
    val actionsEnabled = !state.busy
    val session = state.companionSession
    val isAlternative = state.selection.type == CarPlayProviderType.UPDATED
    val isOther = state.selection.type == CarPlayProviderType.OTHER

    val statusText = when (state.selection.type) {
        CarPlayProviderType.NATIVE -> when (state.stockCarPlayStatus) {
            StockCarPlayStatus.ACTIVE -> "Ativo"
            StockCarPlayStatus.PAUSED -> "Oculto"
            StockCarPlayStatus.MISSING -> "Desconectado"
        }
        CarPlayProviderType.UPDATED -> when {
            !state.updatedAppInstalled -> "Não instalado"
            session.isConnected -> "Conectado"
            session.isTransitioning -> "Conectando…"
            else -> "Desconectado"
        }
        CarPlayProviderType.OTHER -> state.selection.resolvedLabel()
    }
    val statusColor = when {
        session.isConnected || (state.selection.type == CarPlayProviderType.NATIVE && state.stockCarPlayStatus == StockCarPlayStatus.ACTIVE) ->
            BydUiSpecColors.Positive
        session.isTransitioning -> BydUiSpecColors.Warning
        state.selection.type == CarPlayProviderType.OTHER -> BydUiSpecColors.Info
        else -> BydUiSpecColors.Negative
    }

    val pairedDeviceLabel = session.phoneName.ifBlank {
        state.companionConfig.targetBtName.ifBlank {
            state.companionConfig.targetBtMac.ifBlank { "Nenhum iPhone selecionado" }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag("carplay_main_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho unificado (72 dp, botão Voltar >= 64×56 dp)
        CarPlayHeader(
            title = "Apple CarPlay",
            statusText = statusText,
            statusColor = statusColor,
            cardBg = cardBg,
            textPrimary = textPrimary,
            dividerColor = dividerColor,
            onBack = onBack,
            backTestTag = "carplay_back_button",
        )

        // Banner de reconexão segura se houver ajuste de vídeo pendente em sessão ativa
        if (state.pendingReconnectChanges && session.isActiveOrConnecting) {
            SafeReconnectBanner(
                fields = state.pendingReconnectFields,
                enabled = actionsEnabled,
                onReconnect = onReconnectSession,
            )
        }

        // Feedback curto de status/erro
        state.lastError?.let { err ->
            StatusNoticeCard(text = err, accent = BydUiSpecColors.Negative)
        } ?: state.lastMessage?.let { msg ->
            StatusNoticeCard(text = msg, accent = BydUiSpecColors.Positive)
        }

        // CARD 1 — Seletor de modo (3 opções: CarPlay Nativo | CarPlay Alternativo | Outro)
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_mode_card")) {
            Text(
                text = "Modo do CarPlay",
                color = textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )

            CarPlaySegmentedControl(
                options = listOf(
                    CarPlayProviderType.NATIVE to "CarPlay Nativo",
                    CarPlayProviderType.UPDATED to "CarPlay Alternativo",
                    CarPlayProviderType.OTHER to "Outro",
                ),
                selected = state.selection.type,
                enabled = actionsEnabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_provider",
                onSelect = onSelectProvider,
            )

            Text(
                text = "Para uma maior integração, é recomendado a utilização do CarPlay alternativo. O app funciona normalmente em qualquer versão do CarPlay.",
                color = textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )

            if (isOther) {
                Text(
                    text = "Escolha o aplicativo instalado para abrir o CarPlay:",
                    color = textSecondary,
                    fontSize = 15.sp,
                )
                if (state.otherApps.isEmpty()) {
                    Text(
                        text = "Nenhum outro aplicativo encontrado nesta central.",
                        color = textSecondary,
                        fontSize = 15.sp,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.otherApps.take(6).forEach { app ->
                            val selected = app.packageName == state.selection.resolvedPackage()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = MIN_TOUCH)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) BydUiSpecColors.Info.copy(alpha = 0.16f) else subtleBg)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) BydUiSpecColors.Info else dividerColor,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .clickable(enabled = actionsEnabled) { onSelectOtherApp(app) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = app.label,
                                    color = textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (selected) {
                                    Text(
                                        text = "Ativo",
                                        color = BydUiSpecColors.Info,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.showHideNativeButton) {
                OutlinedButton(
                    onClick = onRequestHideNative,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(MIN_TOUCH)
                        .testTag("carplay_hide_native_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BydUiSpecColors.Warning.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        backgroundColor = BydUiSpecColors.Warning.copy(alpha = 0.12f),
                        contentColor = BydUiSpecColors.Warning,
                    ),
                ) {
                    Text("Ocultar CarPlay Original", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // CARD 2 — Status e ação rápida
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_status_card")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Conexão rápida",
                        color = textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (isAlternative) {
                            "iPhone pareado: $pairedDeviceLabel"
                        } else if (state.selection.type == CarPlayProviderType.NATIVE) {
                            "Usa o sistema original de fábrica do veículo."
                        } else {
                            "Aplicativo selecionado: ${state.selection.resolvedLabel()}"
                        },
                        color = textSecondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val primaryLabel = when {
                    isAlternative && state.isIntegrated && session.isConnected -> "Abrir CarPlay"
                    isAlternative && state.isIntegrated && !session.isTransitioning -> "Conectar"
                    isAlternative && state.isIntegrated && session.isTransitioning -> "Conectando…"
                    else -> "Abrir CarPlay"
                }
                val primaryAction = when {
                    isAlternative && state.isIntegrated && !session.isConnected && !session.isTransitioning -> onToggleConnection
                    else -> onOpenCarPlay
                }
                Button(
                    onClick = primaryAction,
                    enabled = actionsEnabled && (!isAlternative || state.updatedAppInstalled),
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                        .testTag("carplay_primary_action_button"),
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.elevation(0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = if (session.isConnected) BydUiSpecColors.Positive else BydUiSpecColors.Info,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(primaryLabel, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }

                if (isAlternative && state.isIntegrated && session.isActiveOrConnecting) {
                    OutlinedButton(
                        onClick = onToggleConnection,
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .testTag("carplay_disconnect_button"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, BydUiSpecColors.Negative.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            backgroundColor = BydUiSpecColors.Negative.copy(alpha = 0.14f),
                            contentColor = BydUiSpecColors.Negative,
                        ),
                    ) {
                        Text("Desconectar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // CARD 3 — Entrada para sub-tela "Configurações do CarPlay" com resumo compacto
        val summary = CarPlayReconnectHelper.formatCompactSummary(
            config = state.companionConfig,
            screenInches = state.centralScreenInches,
        )
        val settingsEnabled = isAlternative && actionsEnabled
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 84.dp)
                .clip(RoundedCornerShape(24.dp))
                .clickable(enabled = settingsEnabled, onClick = onOpenSettingsSubScreen)
                .testTag("carplay_open_settings_card"),
            shape = RoundedCornerShape(24.dp),
            color = cardBg,
            border = BorderStroke(
                width = 1.dp,
                color = if (settingsEnabled) BydUiSpecColors.Info.copy(alpha = 0.45f) else dividerColor,
            ),
            elevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Configurações do CarPlay",
                        color = if (settingsEnabled) textPrimary else textSecondary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (isAlternative) {
                            summary
                        } else {
                            "Disponível no modo CarPlay Alternativo"
                        },
                        style = tabularText(15f, textSecondary, FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "Abrir ›",
                    color = if (settingsEnabled) BydUiSpecColors.Info else textSecondary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Tela 2 — Configurações do CarPlay (Sub-tela agrupada com curadoria das opções do DiPlay).
 * Exclui mapa experimental próprio no painel, aprovação duplicada de ADB local e tamanho da UI interna.
 */
@Composable
private fun CarPlaySettingsSubScreen(
    state: CarPlayProviderUiState,
    cardBg: Color,
    subtleBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    onBack: () -> Unit,
    onApplyConfig: (CompanionConfig) -> Unit,
    onReconnectSession: () -> Unit,
    onRequestRestoreOriginal: () -> Unit,
) {
    val cfg = state.companionConfig
    val enabled = !state.busy && state.isIntegrated
    val screenInches = state.centralScreenInches
    val screenProfile = CarPlayPhysicalWidthMapper.screenProfileLabel(screenInches)
    val autoMm = CarPlayPhysicalWidthMapper.widthMmForScreenInches(screenInches)
    val activeWidthMode = CarPlayPhysicalWidthMode.fromId(cfg.widthMode)
    val resolvedMm = CarPlayPhysicalWidthMapper.resolveWidthMm(activeWidthMode, cfg.displayWidthPhysicalMm, screenInches)

    var customSliderMm by remember(cfg.displayWidthPhysicalMm) {
        mutableStateOf(CarPlayPhysicalWidthMapper.snapCustomWidthMm(cfg.displayWidthPhysicalMm).toFloat())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag("carplay_settings_subscreen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CarPlayHeader(
            title = "Configurações do CarPlay",
            statusText = "$resolvedMm mm · ${cfg.displayFps} fps",
            statusColor = BydUiSpecColors.Info,
            cardBg = cardBg,
            textPrimary = textPrimary,
            dividerColor = dividerColor,
            onBack = onBack,
            backTestTag = "carplay_settings_back_button",
        )

        // Banner persistente de reconexão segura quando ajuste de tela/vídeo for alterado com sessão ativa
        if (state.pendingReconnectChanges && state.companionSession.isActiveOrConnecting) {
            SafeReconnectBanner(
                fields = state.pendingReconnectFields,
                enabled = !state.busy,
                onReconnect = onReconnectSession,
            )
        }

        // 1. TELA
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_group_display")) {
            Text("Tela", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)

            // Largura física / Tamanho de ícones (mm)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Tamanho de ícones", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = if (activeWidthMode == CarPlayPhysicalWidthMode.AUTO) {
                        "$resolvedMm mm · Tela $screenProfile"
                    } else {
                        "$resolvedMm mm"
                    },
                    style = tabularText(15f, textSecondary, FontWeight.SemiBold),
                    modifier = Modifier.testTag("carplay_width_mm_legend"),
                )
            }

            CarPlaySegmentedControl(
                options = listOf(
                    CarPlayPhysicalWidthMode.AUTO to "Automático",
                    CarPlayPhysicalWidthMode.LARGE to "Grande",
                    CarPlayPhysicalWidthMode.BALANCED to "Equilibrado",
                    CarPlayPhysicalWidthMode.COMPACT to "Compacto",
                ),
                selected = if (activeWidthMode == CarPlayPhysicalWidthMode.CUSTOM) null else activeWidthMode,
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_width_mode",
                onSelect = { mode ->
                    val targetMm = CarPlayPhysicalWidthMapper.resolveWidthMm(mode, cfg.displayWidthPhysicalMm, screenInches)
                    onApplyConfig(cfg.copy(widthMode = mode.id, displayWidthPhysicalMm = targetMm))
                },
            )

            val isCustomWidth = activeWidthMode == CarPlayPhysicalWidthMode.CUSTOM
            val sliderDisplayMm = if (isCustomWidth) {
                CarPlayPhysicalWidthMapper.snapCustomWidthMm(customSliderMm.roundToInt())
            } else {
                CarPlayPhysicalWidthMapper.snapCustomWidthMm(resolvedMm)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("200 mm", style = tabularText(14f, textSecondary, FontWeight.Medium))
                        Text(
                            text = "$sliderDisplayMm mm",
                            style = tabularText(
                                fontSize = 15f,
                                color = if (isCustomWidth) BydUiSpecColors.Info else textSecondary,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        Text("400 mm", style = tabularText(14f, textSecondary, FontWeight.Medium))
                    }
                    Slider(
                        value = sliderDisplayMm.toFloat(),
                        onValueChange = { raw ->
                            customSliderMm = CarPlayPhysicalWidthMapper.snapCustomWidthMm(raw.roundToInt()).toFloat()
                        },
                        onValueChangeFinished = {
                            val snapped = CarPlayPhysicalWidthMapper.snapCustomWidthMm(customSliderMm.roundToInt())
                            onApplyConfig(cfg.copy(widthMode = CarPlayPhysicalWidthMode.CUSTOM.id, displayWidthPhysicalMm = snapped))
                        },
                        valueRange = CarPlayPhysicalWidthMapper.SLIDER_MIN_MM.toFloat()..CarPlayPhysicalWidthMapper.SLIDER_MAX_MM.toFloat(),
                        steps = ((CarPlayPhysicalWidthMapper.SLIDER_MAX_MM - CarPlayPhysicalWidthMapper.SLIDER_MIN_MM) / CarPlayPhysicalWidthMapper.SLIDER_STEP_MM) - 1,
                        enabled = enabled && isCustomWidth,
                        colors = SliderDefaults.colors(
                            thumbColor = BydUiSpecColors.Info,
                            activeTrackColor = BydUiSpecColors.Info,
                            inactiveTrackColor = subtleBg,
                            disabledThumbColor = textSecondary.copy(alpha = 0.6f),
                            disabledActiveTrackColor = textSecondary.copy(alpha = 0.4f),
                            disabledInactiveTrackColor = subtleBg,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("carplay_width_custom_slider"),
                    )
                }

                OutlinedButton(
                    onClick = {
                        val snapped = CarPlayPhysicalWidthMapper.snapCustomWidthMm(resolvedMm)
                        customSliderMm = snapped.toFloat()
                        onApplyConfig(cfg.copy(widthMode = CarPlayPhysicalWidthMode.CUSTOM.id, displayWidthPhysicalMm = snapped))
                    },
                    enabled = enabled,
                    modifier = Modifier
                        .height(MIN_TOUCH)
                        .testTag("carplay_width_custom_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = if (isCustomWidth) 2.dp else 1.dp,
                        color = if (isCustomWidth) BydUiSpecColors.Info else dividerColor,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        backgroundColor = if (isCustomWidth) BydUiSpecColors.Info.copy(alpha = 0.16f) else Color.Transparent,
                        contentColor = if (isCustomWidth) BydUiSpecColors.Info else textPrimary,
                    ),
                ) {
                    Text(
                        text = "Personalizado",
                        color = if (isCustomWidth) BydUiSpecColors.Info else textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            DividerLine(dividerColor)

            // Resolução do vídeo (100%, 80%, 60%)
            Text("Resolução do vídeo", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            CarPlaySegmentedControl(
                options = listOf(100 to "100%", 80 to "80%", 60 to "60%"),
                selected = cfg.displayScalePercent,
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_scale",
                onSelect = { scale -> onApplyConfig(cfg.copy(displayScalePercent = scale)) },
            )

            // Taxa de quadros (30 fps padrão, 60 fps)
            Text("Taxa de quadros", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            CarPlaySegmentedControl(
                options = listOf(30 to "30 fps", 60 to "60 fps"),
                selected = if (cfg.displayFps <= 30) 30 else 60,
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_fps",
                onSelect = { fps -> onApplyConfig(cfg.copy(displayFps = fps)) },
            )

            // Tema Dia / Noite
            Text("Tema (Dia / Noite)", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            CarPlaySegmentedControl(
                options = listOf("AUTO" to "Automático", "LIGHT" to "Claro", "DARK" to "Escuro"),
                selected = cfg.themeMode.uppercase(),
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_theme",
                onSelect = { theme -> onApplyConfig(cfg.copy(themeMode = theme)) },
            )

            // Posição do Dock (Esquerda padrão BR / Direita)
            Text("Posição do Dock", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            CarPlaySegmentedControl(
                options = listOf(CarPlayDockPosition.LEFT.id to "Esquerda", CarPlayDockPosition.RIGHT.id to "Direita"),
                selected = CarPlayDockPosition.fromId(cfg.dockPosition).id,
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_dock",
                onSelect = { dock -> onApplyConfig(cfg.copy(dockPosition = dock)) },
            )

            DividerLine(dividerColor)

            // Barras do sistema / Cantos pretos
            CarPlaySwitchRow(
                title = "Ocultar barras do sistema",
                subtitle = "Usa 100% da tela central durante o CarPlay.",
                checked = cfg.hideSystemBars,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_hide_system_bars_switch",
                onCheckedChange = { onApplyConfig(cfg.copy(hideSystemBars = it)) },
            )
            Text("Cantos pretos (${cfg.blackCornersDp} dp)", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            CarPlaySegmentedControl(
                options = listOf(0 to "0 dp", 8 to "8 dp", 16 to "16 dp", 24 to "24 dp"),
                selected = cfg.blackCornersDp,
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_corners",
                onSelect = { dp -> onApplyConfig(cfg.copy(blackCornersDp = dp)) },
            )
        }

        // 2. CONEXÃO
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_group_connection")) {
            Text("Conexão", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)

            Text("Tipo de conexão", color = textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            CarPlaySegmentedControl(
                options = listOf(
                    "CAR_HOTSPOT" to "Hotspot",
                    "WIFI_DIRECT" to "Wi-Fi Direct",
                    "SAME_LAN" to "Mesma rede",
                    "USB" to "USB",
                ),
                selected = if (cfg.transportMode == "AUTO") "CAR_HOTSPOT" else cfg.transportMode,
                enabled = enabled,
                containerColor = subtleBg,
                activeColor = BydUiSpecColors.Info,
                inactiveTextColor = textPrimary,
                testTagPrefix = "carplay_transport",
                onSelect = { transport -> onApplyConfig(cfg.copy(transportMode = transport)) },
            )

            CarPlaySwitchRow(
                title = "Conectar ao ligar o veículo",
                subtitle = "Busca o iPhone pareado automaticamente ao iniciar o carro (a opção ao abrir fica no CarPlay4BydMax).",
                checked = cfg.autoStart,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_auto_start_switch",
                onCheckedChange = { onApplyConfig(cfg.copy(autoStart = it)) },
            )
        }

        // 3. ÁUDIO
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_group_audio")) {
            Text("Áudio", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            CarPlaySwitchRow(
                title = "Buffer de música (AAC-LC)",
                subtitle = "Desligado por padrão para menor latência.",
                checked = cfg.mainBufferedAudioEnabled,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_buffered_audio_switch",
                onCheckedChange = { onApplyConfig(cfg.copy(mainBufferedAudioEnabled = it)) },
            )
        }

        // 4. VEÍCULO
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_group_vehicle")) {
            Text("Veículo", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            CarPlaySwitchRow(
                title = "Teclas do volante e Siri",
                subtitle = "Integra chamadas e comando de voz pelos botões do volante.",
                checked = cfg.steeringWheelCallsEnabled && cfg.steeringWheelSiriEnabled,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_steering_siri_switch",
                onCheckedChange = { on ->
                    onApplyConfig(cfg.copy(steeringWheelCallsEnabled = on, steeringWheelSiriEnabled = on))
                },
            )
            CarPlaySwitchRow(
                title = "Botão \"Carro\" volta ao BYD Max",
                subtitle = "Ao tocar no ícone do carro no CarPlay, retorna direto ao BYD Max.",
                checked = cfg.carButtonReturnsToBydMax,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_car_button_switch",
                onCheckedChange = { onApplyConfig(cfg.copy(carButtonReturnsToBydMax = it)) },
            )
        }

        // 5. AVANÇADO
        CarPlayCard(cardBg = cardBg, dividerColor = dividerColor, modifier = Modifier.testTag("carplay_group_advanced")) {
            Text("Avançado", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            CarPlaySwitchRow(
                title = "Vídeo eficiente (HEVC)",
                subtitle = "Desligado por padrão (usa H.264 para máxima compatibilidade).",
                checked = cfg.hevcEnabled,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_hevc_switch",
                onCheckedChange = { onApplyConfig(cfg.copy(hevcEnabled = it)) },
            )
            CarPlaySwitchRow(
                title = "Decodificação de baixa latência / Saída direta",
                subtitle = "Experimental — desligado por padrão.",
                checked = cfg.lowLatencyDecoderEnabled,
                enabled = enabled,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                testTag = "carplay_low_latency_switch",
                onCheckedChange = { onApplyConfig(cfg.copy(lowLatencyDecoderEnabled = it)) },
            )

            DividerLine(dividerColor)

            OutlinedButton(
                onClick = onRequestRestoreOriginal,
                enabled = state.isRestoreOriginalEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MIN_TOUCH)
                    .testTag("carplay_restore_original_button"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (state.isRestoreOriginalEnabled) BydUiSpecColors.Negative.copy(alpha = 0.6f) else dividerColor,
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    backgroundColor = if (state.isRestoreOriginalEnabled) {
                        BydUiSpecColors.Negative.copy(alpha = 0.14f)
                    } else {
                        subtleBg
                    },
                    contentColor = if (state.isRestoreOriginalEnabled) BydUiSpecColors.Negative else textSecondary,
                ),
            ) {
                Text("Restaurar CarPlay original", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SafeReconnectBanner(
    fields: List<String>,
    enabled: Boolean,
    onReconnect: () -> Unit,
) {
    val detail = if (fields.isNotEmpty()) {
        "Ajustes pendentes: ${fields.joinToString(", ")}. O ajuste será aplicado após finalizar a sessão atual."
    } else {
        "Ajustes pendentes. O ajuste será aplicado após finalizar a sessão atual."
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("carplay_safe_reconnect_banner"),
        shape = RoundedCornerShape(20.dp),
        color = BydUiSpecColors.Warning.copy(alpha = 0.14f),
        border = BorderStroke(1.5.dp, BydUiSpecColors.Warning),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Reconexão necessária para aplicar ajustes de tela",
                color = BydUiSpecColors.Warning,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = detail,
                color = MaterialTheme.colors.onSurface,
                fontSize = 15.sp,
            )
            Button(
                onClick = onReconnect,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MIN_TOUCH)
                    .testTag("carplay_reconnect_now_button"),
                shape = RoundedCornerShape(14.dp),
                elevation = ButtonDefaults.elevation(0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = BydUiSpecColors.Warning,
                    contentColor = Color.Black,
                ),
            ) {
                Text("Fechar conexão e reconectar", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CarPlayHeader(
    title: String,
    statusText: String,
    statusColor: Color,
    cardBg: Color,
    textPrimary: Color,
    dividerColor: Color,
    onBack: () -> Unit,
    backTestTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier
                .height(MIN_TOUCH)
                .widthIn(min = 104.dp)
                .testTag(backTestTag),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, dividerColor),
            colors = ButtonDefaults.outlinedButtonColors(
                backgroundColor = cardBg,
                contentColor = textPrimary,
            ),
        ) {
            Text("‹ Voltar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }

        Text(
            text = title,
            color = textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(statusColor.copy(alpha = 0.14f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = statusText,
                style = tabularText(15f, statusColor, FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CarPlayCard(
    cardBg: Color,
    dividerColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cardBg,
        border = BorderStroke(1.dp, dividerColor),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun <T> CarPlaySegmentedControl(
    options: List<Pair<T, String>>,
    selected: T?,
    enabled: Boolean,
    containerColor: Color,
    activeColor: Color,
    inactiveTextColor: Color,
    testTagPrefix: String,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(MIN_TOUCH)
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (option, label) ->
            val isSelected = option == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) activeColor else Color.Transparent,
                animationSpec = tween(180),
                label = "cp_seg_bg_$label",
            )
            val fg by animateColorAsState(
                targetValue = if (isSelected) Color.White else inactiveTextColor,
                animationSpec = tween(180),
                label = "cp_seg_fg_$label",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .clickable(enabled = enabled) { onSelect(option) }
                    .testTag("${testTagPrefix}_${option.toString().lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = fg.copy(alpha = if (enabled) 1f else 0.45f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CarPlaySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    textPrimary: Color,
    textSecondary: Color,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MIN_TOUCH)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = if (enabled) textPrimary else textSecondary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                color = textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = BydUiSpecColors.Positive,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun StatusNoticeCard(
    text: String,
    accent: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DividerLine(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color),
    )
}

@Composable
private fun CarPlaySafetyDialogs(
    activeDialog: CarPlayDialog?,
    showRestoreOriginalConfirm: Boolean,
    cardBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    onConfirmHideNativeFromSwitch: () -> Unit,
    onCancelHideNativeFromSwitch: () -> Unit,
    onConfirmHideNativeExplain: () -> Unit,
    onConfirmRestoreNativeOnSwitch: () -> Unit,
    onDismissDialog: () -> Unit,
    onConfirmRestoreOriginalFromButton: () -> Unit,
    onDismissRestoreOriginalFromButton: () -> Unit,
) {
    if (showRestoreOriginalConfirm) {
        AlertDialog(
            onDismissRequest = onDismissRestoreOriginalFromButton,
            backgroundColor = cardBg,
            title = { Text("Restaurar CarPlay original?", color = textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "O CarPlay alternativo será encerrado, o CarPlay original de fábrica será restaurado e o Bluetooth fará um ciclo rápido de 3 segundos sem apagar seus pareamentos.",
                    color = textSecondary,
                    fontSize = 15.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmRestoreOriginalFromButton,
                    modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_restore_confirm_button"),
                ) {
                    Text("Restaurar", color = BydUiSpecColors.Negative, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissRestoreOriginalFromButton,
                    modifier = Modifier.heightIn(min = MIN_TOUCH),
                ) {
                    Text("Cancelar", color = textPrimary, fontSize = 16.sp)
                }
            },
        )
    }

    when (val dialog = activeDialog) {
        is CarPlayDialog.ConfirmHideNativeOnSwitch -> {
            AlertDialog(
                onDismissRequest = onCancelHideNativeFromSwitch,
                backgroundColor = cardBg,
                title = { Text("Ocultar CarPlay Nativo?", color = textPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        text = if (dialog.isFirstConnect) {
                            "O CarPlay original ainda está ativo. Deseja ocultá-lo agora para evitar conflitos de áudio, Bluetooth ou conexão? Se cancelar, você poderá ocultá-lo depois."
                        } else {
                            "Ao trocar para ${dialog.targetType.label}, deseja ocultar o CarPlay original para evitar conflitos? Você pode restaurar o original a qualquer momento."
                        },
                        color = textSecondary,
                        fontSize = 15.sp,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmHideNativeFromSwitch,
                        modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_dialog_hide_native_confirm"),
                    ) {
                        Text("Ocultar Nativo", color = BydUiSpecColors.Warning, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onCancelHideNativeFromSwitch,
                        modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_dialog_hide_native_cancel"),
                    ) {
                        Text("Cancelar", color = textPrimary, fontSize = 16.sp)
                    }
                },
            )
        }

        CarPlayDialog.ConfirmHideNativeExplain -> {
            var acknowledged by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = onDismissDialog,
                backgroundColor = cardBg,
                title = { Text("Ocultar CarPlay Original", color = textPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Esta ação pausa o CarPlay original de forma reversível para evitar conflitos de áudio e Bluetooth. Você pode restaurar o CarPlay original quando quiser.",
                            color = textSecondary,
                            fontSize = 15.sp,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH),
                        ) {
                            Checkbox(
                                checked = acknowledged,
                                onCheckedChange = { acknowledged = it },
                                colors = CheckboxDefaults.colors(checkedColor = BydUiSpecColors.Info),
                                modifier = Modifier.testTag("carplay_hide_explain_checkbox"),
                            )
                            Text("Li e entendi os efeitos", color = textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmHideNativeExplain,
                        enabled = acknowledged,
                        modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_hide_explain_confirm"),
                    ) {
                        Text(
                            text = "Ocultar agora",
                            color = if (acknowledged) BydUiSpecColors.Warning else textSecondary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissDialog,
                        modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_hide_explain_cancel"),
                    ) {
                        Text("Cancelar", color = textPrimary, fontSize = 16.sp)
                    }
                },
            )
        }

        CarPlayDialog.ConfirmRestoreNativeOnSwitch -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                backgroundColor = cardBg,
                title = { Text("Restaurar CarPlay Original?", color = textPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        text = "Deseja voltar para o CarPlay original de fábrica? O CarPlay alternativo será encerrado e o Bluetooth será reiniciado por 3 segundos sem apagar pareamentos.",
                        color = textSecondary,
                        fontSize = 15.sp,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmRestoreNativeOnSwitch,
                        modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_dialog_restore_confirm"),
                    ) {
                        Text("Restaurar Original", color = BydUiSpecColors.Positive, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissDialog,
                        modifier = Modifier.heightIn(min = MIN_TOUCH).testTag("carplay_dialog_restore_cancel"),
                    ) {
                        Text("Cancelar", color = textPrimary, fontSize = 16.sp)
                    }
                },
            )
        }

        null -> Unit
    }
}

private fun tabularText(
    fontSize: Float,
    color: Color,
    fontWeight: FontWeight,
): TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = fontSize.sp,
    color = color,
    fontWeight = fontWeight,
    fontFeatureSettings = "tnum",
)

@BydCentralPreviews
@Composable
private fun CarPlayMainScreenPreview() {
    DashboardTheme {
        CarPlayBridgeScreen(
            state = sampleCarPlayPreviewState(),
            onBack = {},
            onRefresh = {},
            onSelectProvider = {},
            onSelectOtherApp = {},
            onRequestHideNative = {},
            onConfirmHideNativeFromSwitch = {},
            onCancelHideNativeFromSwitch = {},
            onConfirmHideNativeExplain = {},
            onConfirmRestoreNativeOnSwitch = {},
            onDismissDialog = {},
            onOpenCarPlay = {},
            onToggleConnection = {},
            onApplyConfig = {},
            onReconnectSession = {},
            onRestoreOriginalCarPlay = {},
        )
    }
}

@BydCentralPreviews
@Composable
private fun CarPlaySettingsSubScreenPreview() {
    DashboardTheme {
        val isDark = !MaterialTheme.colors.isLight
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isDark) BydUiSpecColors.DarkCanvas else BydUiSpecColors.LightCanvas),
        ) {
            CarPlaySettingsSubScreen(
                state = sampleCarPlayPreviewState(),
                cardBg = if (isDark) BydUiSpecColors.DarkElevated else BydUiSpecColors.LightElevated,
                subtleBg = if (isDark) BydUiSpecColors.DarkSubtle else BydUiSpecColors.LightSubtle,
                textPrimary = if (isDark) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary,
                textSecondary = if (isDark) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary,
                dividerColor = if (isDark) BydUiSpecColors.DarkDivider else BydUiSpecColors.LightDivider,
                onBack = {},
                onApplyConfig = {},
                onReconnectSession = {},
                onRequestRestoreOriginal = {},
            )
        }
    }
}

@BydCentralPreviews
@Composable
private fun CarPlayOtherModePreview() {
    DashboardTheme {
        CarPlayBridgeScreen(
            state = CarPlayProviderUiState(
                selection = CarPlayProviderSelection(
                    type = CarPlayProviderType.OTHER,
                    otherPackage = CarPlayProviders.DIPLAY_PACKAGE,
                    otherLabel = "DiPlay",
                ),
                stockCarPlayStatus = StockCarPlayStatus.ACTIVE,
                hasSwitchedFromNative = true,
                hideNativeOfferDismissed = true,
                otherApps = listOf(
                    InstalledCarPlayApp(
                        packageName = CarPlayProviders.DIPLAY_PACKAGE,
                        label = "DiPlay",
                        versionName = "0.2.23",
                        isDiPlay = true,
                    ),
                    InstalledCarPlayApp(
                        packageName = "com.example.autokit",
                        label = "AutoKit",
                        versionName = "2026.1",
                    ),
                    InstalledCarPlayApp(
                        packageName = "com.example.headunit",
                        label = "Headunit Reloaded",
                        versionName = "7.2",
                    ),
                ),
            ),
            onBack = {},
            onRefresh = {},
            onSelectProvider = {},
            onSelectOtherApp = {},
            onRequestHideNative = {},
            onConfirmHideNativeFromSwitch = {},
            onCancelHideNativeFromSwitch = {},
            onConfirmHideNativeExplain = {},
            onConfirmRestoreNativeOnSwitch = {},
            onDismissDialog = {},
            onOpenCarPlay = {},
            onToggleConnection = {},
            onApplyConfig = {},
            onReconnectSession = {},
            onRestoreOriginalCarPlay = {},
        )
    }
}

private fun sampleCarPlayPreviewState(): CarPlayProviderUiState = CarPlayProviderUiState(
    selection = CarPlayProviderSelection(type = CarPlayProviderType.UPDATED),
    updatedAppInstalled = true,
    companionConnection = CompanionConnectionState.CONNECTED,
    companionSession = CompanionSessionState(
        state = "CONNECTED",
        phoneName = "iPhone 15 Pro",
        pendingReconnectChanges = true,
        pendingReconnectFields = listOf("Largura física"),
    ),
    pendingReconnectChanges = true,
    pendingReconnectFields = listOf("Largura física"),
    companionConfig = CompanionConfig(
        transportMode = "CAR_HOTSPOT",
        widthMode = CarPlayPhysicalWidthMode.AUTO.id,
        displayWidthPhysicalMm = 320,
        displayFps = 30,
    ),
    hasSwitchedFromNative = true,
)
