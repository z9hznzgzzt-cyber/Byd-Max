package com.bydmax.app.ui.shell

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.R
import com.bydmax.app.ui.theme.BydCentralPreviews
import com.bydmax.app.ui.theme.BydMotion
import com.bydmax.app.ui.theme.BydUiSpecColors
import com.bydmax.app.ui.theme.BydWallpaperBackdrop
import com.bydmax.app.ui.theme.BydWindowSizeClass
import com.bydmax.app.ui.theme.DashboardPreviewTheme
import com.bydmax.app.ui.theme.DashboardTypography
import com.bydmax.app.ui.theme.GlassCapsule
import com.bydmax.app.ui.theme.LocalBydDarkTheme
import com.bydmax.app.ui.theme.LocalBydWindowMetrics
import com.bydmax.app.ui.theme.coloredAmbientGlow
import com.bydmax.app.ui.theme.resolvePreviewDarkMode
import com.bydmax.app.ui.theme.tactilePressScale

/**
 * Novo Shell Visual v0.8.0 (`UI_SPEC.md` §7.1–7.2):
 * - Barra superior limpa (~38–40.dp, zero pílulas).
 * - Palco central limpo (sem cards descartáveis; pronto para widgets na `0.8.3`).
 * - Barra inferior em 3 cápsulas `CircleShape` flutuantes e espaçadas (`alvos >= 56.dp`).
 */
@Composable
fun HomeShellScreen(
    state: HomeShellUiState,
    onSelectHome: () -> Unit,
    onSelectCarPlay: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenClimate: () -> Unit,
    onDriverTempStep: (Int) -> Unit,
    onPassengerTempStep: (Int) -> Unit,
    onToggleAc: () -> Unit,
    onToggleDefrost: () -> Unit,
    onToggleRecirculate: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenMediaApp: () -> Unit = {},
    modifier: Modifier = Modifier,
    wallpaperBitmap: ImageBitmap? = null,
    wallpaperPainter: Painter? = null,
    gradientColors: List<Color>? = null,
    darkTheme: Boolean = LocalBydDarkTheme.current,
    carPlayContent: @Composable () -> Unit = {},
) {
    val metrics = LocalBydWindowMetrics.current
    val isCompact = metrics.sizeClass == BydWindowSizeClass.Compact && !metrics.isPortrait
    val isWide = metrics.sizeClass == BydWindowSizeClass.Wide
    val isPortrait = metrics.isPortrait

    val horizontalInset = when {
        isPortrait -> 12.dp
        isCompact -> 12.dp
        isWide -> 24.dp
        else -> 16.dp
    }
    val bottomInset = if (isCompact) 10.dp else 14.dp
    val stagePadding = PaddingValues(
        start = horizontalInset,
        end = horizontalInset,
        top = 4.dp,
        bottom = 8.dp,
    )

    BydWallpaperBackdrop(
        modifier = modifier
            .fillMaxSize()
            .testTag("home_shell_root"),
        darkTheme = darkTheme,
        deepBlurVeil = state.activeRoute == ShellRoute.CARPLAY,
        wallpaperBitmap = wallpaperBitmap,
        wallpaperPainter = wallpaperPainter,
        gradientColors = gradientColors,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            BydTopStatusBar(
                state = state,
                darkTheme = darkTheme,
                horizontalPadding = horizontalInset,
                compact = isCompact || isPortrait,
            )

            // Palco central limpo (sem cards descartáveis; pronto para widgets na 0.8.3).
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(stagePadding)
                    .testTag("home_clean_stage"),
            ) {
                AnimatedContent(
                    targetState = state.activeRoute,
                    transitionSpec = {
                        fadeIn(tween(BydMotion.SCREEN_TRANSITION_MS)) togetherWith
                            fadeOut(tween(BydMotion.SCREEN_TRANSITION_MS))
                    },
                    label = "shellRouteContent",
                ) { route ->
                    when (route) {
                        ShellRoute.HOME -> {
                            // Área segura responsiva limpa (10,1"–15,6") reservada para grade de widgets (0.8.3).
                            Spacer(modifier = Modifier.fillMaxSize())
                        }
                        ShellRoute.CARPLAY -> {
                            Box(modifier = Modifier.fillMaxSize().testTag("shell_carplay_slot")) {
                                carPlayContent()
                            }
                        }
                    }
                }
            }

            // Barra inferior flutuante em 3 cápsulas arredondadas e espaçadas (1 fila única também no retrato).
            if (isPortrait) {
                PortraitFloatingDock(
                    state = state,
                    darkTheme = darkTheme,
                    horizontalPadding = horizontalInset,
                    bottomPadding = bottomInset,
                    onSelectHome = onSelectHome,
                    onSelectCarPlay = onSelectCarPlay,
                    onOpenApps = onOpenApps,
                    onOpenClimate = onOpenClimate,
                    onTogglePlayPause = onTogglePlayPause,
                    onOpenControls = onOpenControls,
                    onOpenSettings = onOpenSettings,
                )
            } else {
                LandscapeFloatingDock(
                    state = state,
                    darkTheme = darkTheme,
                    compact = isCompact,
                    wide = isWide,
                    horizontalPadding = horizontalInset,
                    bottomPadding = bottomInset,
                    onSelectHome = onSelectHome,
                    onSelectCarPlay = onSelectCarPlay,
                    onOpenApps = onOpenApps,
                    onOpenClimate = onOpenClimate,
                    onDriverTempStep = onDriverTempStep,
                    onPassengerTempStep = onPassengerTempStep,
                    onToggleAc = onToggleAc,
                    onToggleDefrost = onToggleDefrost,
                    onToggleRecirculate = onToggleRecirculate,
                    onTogglePlayPause = onTogglePlayPause,
                    onOpenMediaApp = onOpenMediaApp,
                    onOpenControls = onOpenControls,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

/**
 * Barra superior limpa (`~38–40.dp`, zero pílulas) com degradê sutil de leitura.
 */
@Composable
internal fun BydTopStatusBar(
    state: HomeShellUiState,
    darkTheme: Boolean,
    horizontalPadding: Dp,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val gradientTop = if (darkTheme) Color.Black.copy(alpha = 0.56f) else Color.White.copy(alpha = 0.56f)
    val modeColor = when (state.driveModeLabel) {
        "EV" -> BydUiSpecColors.Positive
        "HEV" -> BydUiSpecColors.Warning
        else -> textSecondary
    }
    val batteryIconColor = when {
        state.isCharging -> BydUiSpecColors.Positive
        state.batteryPercent == null -> textSecondary
        state.batteryPercent <= 10 -> BydUiSpecColors.Negative
        state.batteryPercent <= 20 -> BydUiSpecColors.Warning
        else -> textPrimary
    }
    val energyTextColor = when {
        state.isCharging -> BydUiSpecColors.Positive
        !state.isHybrid && state.batteryPercent != null && state.batteryPercent <= 10 -> BydUiSpecColors.Negative
        !state.isHybrid && state.batteryPercent != null && state.batteryPercent <= 20 -> BydUiSpecColors.Warning
        else -> textPrimary
    }

    val topGradient = remember(darkTheme) {
        Brush.verticalGradient(listOf(gradientTop, Color.Transparent))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(topGradient)
            .padding(horizontal = horizontalPadding)
            .testTag("top_status_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Esquerda (lado do motorista): relógio, marcha, modo EV/HEV e velocidade quando em D.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
        ) {
            Text(
                text = state.clockText,
                style = DashboardTypography.StatusItem.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = textPrimary,
                maxLines = 1,
            )
            if (state.gearLabel.isNotBlank() && state.gearLabel != "—") {
                Text(
                    text = state.gearLabel,
                    style = DashboardTypography.StatusItem.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (state.gearLabel == "D") BydUiSpecColors.Info else textPrimary,
                    maxLines = 1,
                )
            }
            if (state.driveModeLabel.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(modeColor),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = state.driveModeLabel,
                        style = DashboardTypography.StatusItem.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = modeColor,
                        maxLines = 1,
                    )
                }
            }
            if (state.showSpeedInTopBar) {
                Text(
                    text = "${state.speedKmh} ${state.speedUnitLabel}",
                    style = DashboardTypography.StatusItem.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = textPrimary,
                    maxLines = 1,
                    modifier = Modifier.testTag("top_bar_speed"),
                )
            }
            if (state.valetActive) {
                Text(
                    text = "Valet",
                    style = DashboardTypography.StatusItem.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = BydUiSpecColors.Warning,
                    maxLines = 1,
                )
            }
        }

        // Direita: dispositivo conectado (CarPlay/BT), temp externa, conectividade moderna e energia (bateria EV ou autonomia combinada híbrida).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
        ) {
            state.displayConnectedDevice?.let { deviceName ->
                val pillBase = if (darkTheme) Color(0xFF60A5FA) else BydUiSpecColors.Info
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .testTag("top_bar_device")
                        .clip(CircleShape)
                        .background(pillBase.copy(alpha = if (darkTheme) 0.16f else 0.12f))
                        .border(
                            width = 1.dp,
                            color = pillBase.copy(alpha = if (darkTheme) 0.36f else 0.28f),
                            shape = CircleShape,
                        )
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (darkTheme) Color(0xFF93C5FD) else BydUiSpecColors.Info),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = deviceName,
                        style = DashboardTypography.StatusItem.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "",
                        ),
                        color = if (darkTheme) Color(0xFFDBEAFE) else Color(0xFF1D4ED8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = if (compact) 128.dp else 180.dp),
                    )
                }
            }
            Text(
                text = state.outsideTempText,
                style = DashboardTypography.StatusItem.copy(fontSize = 14.sp),
                color = textSecondary,
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.airplaneMode) {
                    ModernAirplaneIcon(tint = BydUiSpecColors.Warning)
                } else {
                    if (state.gpsEnabled) {
                        ModernGpsIcon(tint = textSecondary)
                    }
                    if (state.wifiConnected) {
                        ModernWifiIcon(tint = textPrimary, signalLevel = state.wifiSignalLevel)
                    }
                    if (state.bluetoothEnabled) {
                        ModernBluetoothIcon(tint = textPrimary)
                    }
                    if (state.cellConnected) {
                        ModernCellularIcon(tint = textPrimary, barsFilled = state.cellSignalLevel)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.testTag("top_bar_battery"),
            ) {
                if (!state.isHybrid || state.isCharging) {
                    ModernBatteryIcon(
                        percent = state.batteryPercent,
                        isCharging = state.isCharging,
                        tint = batteryIconColor,
                        boltColor = if (darkTheme) BydUiSpecColors.DarkCanvas else Color.White,
                        description = if (state.isCharging) "Bateria carregando" else "Bateria",
                    )
                }
                Text(
                    text = state.energyText,
                    style = DashboardTypography.StatusItem.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = energyTextColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LandscapeFloatingDock(
    state: HomeShellUiState,
    darkTheme: Boolean,
    compact: Boolean,
    wide: Boolean,
    horizontalPadding: Dp,
    bottomPadding: Dp,
    onSelectHome: () -> Unit,
    onSelectCarPlay: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenClimate: () -> Unit,
    onDriverTempStep: (Int) -> Unit,
    onPassengerTempStep: (Int) -> Unit,
    onToggleAc: () -> Unit,
    onToggleDefrost: () -> Unit,
    onToggleRecirculate: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenMediaApp: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val capsuleGap = when {
        compact -> 10.dp
        wide -> 16.dp
        else -> 12.dp
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding, bottom = bottomPadding)
            .testTag("bottom_dock_3_capsules"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(capsuleGap),
    ) {
        NavigationCapsule(
            activeRoute = state.activeRoute,
            carPlayLabel = "CarPlay",
            darkTheme = darkTheme,
            showLabels = !compact,
            onSelectHome = onSelectHome,
            onSelectCarPlay = onSelectCarPlay,
            onOpenApps = onOpenApps,
            modifier = Modifier.testTag("dock_capsule_nav"),
        )

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            ClimateCapsule(
                state = state,
                darkTheme = darkTheme,
                compact = compact,
                onOpenClimate = onOpenClimate,
                onDriverTempStep = onDriverTempStep,
                onPassengerTempStep = onPassengerTempStep,
                onToggleAc = onToggleAc,
                onToggleDefrost = onToggleDefrost,
                onToggleRecirculate = onToggleRecirculate,
                modifier = Modifier.testTag("dock_capsule_climate"),
            )
        }

        MediaControlsCapsule(
            mediaTitle = state.displayMediaTitle,
            mediaPlaying = state.mediaPlaying,
            darkTheme = darkTheme,
            showMediaTitle = !(compact && state.dualZone),
            showControlsLabel = !compact,
            maxTitleWidth = when {
                wide -> 196.dp
                compact -> 84.dp
                else -> 136.dp
            },
            onOpenMediaApp = onOpenMediaApp,
            onTogglePlayPause = onTogglePlayPause,
            onOpenControls = onOpenControls,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.testTag("dock_capsule_media"),
        )
    }
}

/**
 * Barra flutuante em fila única também na posição vertical (retrato):
 * Cápsula 1 (Início/CarPlay/Apps) · Cápsula 2 (Termômetro → A/C) · Cápsula 3 (Play/Pause + Controles).
 */
@Composable
private fun PortraitFloatingDock(
    state: HomeShellUiState,
    darkTheme: Boolean,
    horizontalPadding: Dp,
    bottomPadding: Dp,
    onSelectHome: () -> Unit,
    onSelectCarPlay: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenClimate: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding, bottom = bottomPadding)
            .testTag("bottom_dock_3_capsules"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        NavigationCapsule(
            activeRoute = state.activeRoute,
            carPlayLabel = "CarPlay",
            darkTheme = darkTheme,
            showLabels = false,
            onSelectHome = onSelectHome,
            onSelectCarPlay = onSelectCarPlay,
            onOpenApps = onOpenApps,
            modifier = Modifier.testTag("dock_capsule_nav"),
        )

        ClimateThermometerCapsule(
            acOn = state.acOn,
            darkTheme = darkTheme,
            onOpenClimate = onOpenClimate,
            modifier = Modifier.testTag("dock_capsule_climate"),
        )

        MediaControlsCapsule(
            mediaTitle = state.displayMediaTitle,
            mediaPlaying = state.mediaPlaying,
            darkTheme = darkTheme,
            showMediaTitle = false,
            showControlsLabel = false,
            maxTitleWidth = 0.dp,
            onOpenMediaApp = {},
            onTogglePlayPause = onTogglePlayPause,
            onOpenControls = onOpenControls,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.testTag("dock_capsule_media"),
        )
    }
}

/**
 * Cápsula compacta de climatização (apenas botão de termômetro) para a posição vertical.
 */
@Composable
private fun ClimateThermometerCapsule(
    acOn: Boolean,
    darkTheme: Boolean,
    onOpenClimate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.55f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "thermometerGlowMult",
    )
    val tint = when {
        acOn -> BydUiSpecColors.Positive
        darkTheme -> BydUiSpecColors.DarkTextPrimary
        else -> BydUiSpecColors.LightTextPrimary
    }

    GlassCapsule(
        modifier = modifier.height(64.dp),
        darkTheme = darkTheme,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .tactilePressScale(interactionSource = interactionSource)
                .coloredAmbientGlow(
                    color = BydUiSpecColors.Positive,
                    intensity = if (acOn) (if (darkTheme) 0.34f else 0.22f) else 0f,
                    cornerRadius = 28.dp,
                    spread = 6.dp,
                    enabled = acOn,
                    pressedMultiplier = glowMult,
                )
                .clip(CircleShape)
                .background(
                    if (acOn) BydUiSpecColors.Positive.copy(alpha = if (darkTheme) 0.22f else 0.16f) else Color.Transparent,
                )
                .border(
                    width = 1.dp,
                    color = if (acOn) BydUiSpecColors.Positive.copy(alpha = if (darkTheme) 0.55f else 0.40f) else Color.Transparent,
                    shape = CircleShape,
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenClimate,
                )
                .semantics { contentDescription = "Abrir climatização" }
                .testTag("dock_btn_thermometer"),
            contentAlignment = Alignment.Center,
        ) {
            ModernThermometerIcon(
                tint = tint,
                size = 24.dp,
                description = "Climatização",
            )
        }
    }
}

/**
 * Cápsula 1 (Esquerda): Início, CarPlay e Apps.
 */
@Composable
private fun NavigationCapsule(
    activeRoute: ShellRoute,
    carPlayLabel: String,
    darkTheme: Boolean,
    showLabels: Boolean,
    onSelectHome: () -> Unit,
    onSelectCarPlay: () -> Unit,
    onOpenApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCapsule(
        modifier = modifier.height(64.dp),
        darkTheme = darkTheme,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DockNavItem(
                label = "Início",
                iconRes = R.drawable.dock_home,
                selected = activeRoute == ShellRoute.HOME,
                showLabel = showLabels,
                darkTheme = darkTheme,
                onClick = onSelectHome,
                modifier = Modifier.testTag("dock_nav_home"),
            )
            DockNavItem(
                label = carPlayLabel,
                iconRes = R.drawable.rail_wifi,
                selected = activeRoute == ShellRoute.CARPLAY,
                showLabel = showLabels,
                darkTheme = darkTheme,
                onClick = onSelectCarPlay,
                modifier = Modifier.testTag("dock_nav_carplay"),
            )
            DockNavItem(
                label = "Apps",
                iconRes = R.drawable.rail_apps,
                selected = false,
                showLabel = showLabels,
                darkTheme = darkTheme,
                onClick = onOpenApps,
                modifier = Modifier.testTag("dock_nav_apps"),
            )
        }
    }
}

@Composable
private fun DockNavItem(
    label: String,
    @DrawableRes iconRes: Int,
    selected: Boolean,
    showLabel: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.55f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "navGlowMult",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            BydUiSpecColors.Info.copy(alpha = if (darkTheme) 0.24f else 0.16f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
        label = "navPillBg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> BydUiSpecColors.Info
            darkTheme -> BydUiSpecColors.DarkTextPrimary
            else -> BydUiSpecColors.LightTextPrimary
        },
        animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
        label = "navPillTint",
    )
    val borderColor = if (selected) {
        BydUiSpecColors.Info.copy(alpha = if (darkTheme) 0.45f else 0.35f)
    } else {
        Color.Transparent
    }

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 56.dp)
            .tactilePressScale(interactionSource = interactionSource)
            .coloredAmbientGlow(
                color = BydUiSpecColors.Info,
                intensity = if (selected) (if (darkTheme) 0.34f else 0.22f) else 0f,
                cornerRadius = 28.dp,
                spread = 6.dp,
                enabled = selected,
                pressedMultiplier = glowMult,
            )
            .clip(CircleShape)
            .background(bgColor)
            .border(width = 1.dp, color = borderColor, shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { contentDescription = label }
            .padding(horizontal = if (showLabel) 14.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(22.dp),
        )
        if (showLabel) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = DashboardTypography.AutomotiveButton.copy(
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * Cápsula 2 (Centro): climatização Dual Zone ou Single Zone + 3 botões circulares.
 */
@Composable
private fun ClimateCapsule(
    state: HomeShellUiState,
    darkTheme: Boolean,
    compact: Boolean,
    onOpenClimate: () -> Unit,
    onDriverTempStep: (Int) -> Unit,
    onPassengerTempStep: (Int) -> Unit,
    onToggleAc: () -> Unit,
    onToggleDefrost: () -> Unit,
    onToggleRecirculate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stepperSize = if (compact && state.dualZone) 50.dp else 56.dp
    val shortcutSize = if (compact && state.dualZone) 50.dp else 56.dp
    val tempColor = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val mutedColor = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    GlassCapsule(
        modifier = modifier.height(64.dp),
        darkTheme = darkTheme,
        contentPadding = PaddingValues(horizontal = if (compact) 6.dp else 10.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            TemperatureZoneControl(
                tempText = state.driverTempText,
                zoneLabel = if (state.dualZone) "Temperatura motorista" else "Temperatura",
                stepperSize = stepperSize,
                textColor = if (state.fanLevel == 0 && state.climateKnown) mutedColor else tempColor,
                onDecrease = { onDriverTempStep(-1) },
                onIncrease = { onDriverTempStep(+1) },
                onOpenClimate = onOpenClimate,
                minusTag = "dock_driver_minus",
                plusTag = "dock_driver_plus",
                valueTag = "dock_driver_temp",
            )

            CapsuleDivider(darkTheme)

            CircularClimateButton(
                label = "A/C",
                iconRes = R.drawable.dock_fan,
                active = state.acOn,
                activeColor = BydUiSpecColors.Positive,
                size = shortcutSize,
                darkTheme = darkTheme,
                onClick = onToggleAc,
                modifier = Modifier.testTag("dock_btn_ac"),
            )
            CircularClimateButton(
                label = "Desembaçador",
                iconRes = R.drawable.dock_defrost,
                active = state.defrostOn,
                activeColor = BydUiSpecColors.Warning,
                size = shortcutSize,
                darkTheme = darkTheme,
                onClick = onToggleDefrost,
                modifier = Modifier.testTag("dock_btn_defrost"),
            )
            CircularClimateButton(
                label = "Recirculação",
                iconRes = R.drawable.dock_air,
                active = state.recirculateOn,
                activeColor = BydUiSpecColors.Info,
                size = shortcutSize,
                darkTheme = darkTheme,
                onClick = onToggleRecirculate,
                modifier = Modifier.testTag("dock_btn_recirculate"),
            )

            if (state.dualZone) {
                CapsuleDivider(darkTheme)
                TemperatureZoneControl(
                    tempText = state.passengerTempText,
                    zoneLabel = "Temperatura passageiro",
                    stepperSize = stepperSize,
                    textColor = if (state.fanLevel == 0 && state.climateKnown) mutedColor else tempColor,
                    onDecrease = { onPassengerTempStep(-1) },
                    onIncrease = { onPassengerTempStep(+1) },
                    onOpenClimate = onOpenClimate,
                    minusTag = "dock_passenger_minus",
                    plusTag = "dock_passenger_plus",
                    valueTag = "dock_passenger_temp",
                )
            }
        }
    }
}

@Composable
private fun TemperatureZoneControl(
    tempText: String,
    zoneLabel: String,
    stepperSize: Dp,
    textColor: Color,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onOpenClimate: () -> Unit,
    minusTag: String,
    plusTag: String,
    valueTag: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TempStepperButton(
            iconRes = R.drawable.dock_minus,
            contentDescription = "Diminuir $zoneLabel",
            tint = BydUiSpecColors.Info,
            size = stepperSize,
            onClick = onDecrease,
            modifier = Modifier.testTag(minusTag),
        )
        val tempInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                .tactilePressScale(interactionSource = tempInteraction)
                .clip(CircleShape)
                .clickable(
                    interactionSource = tempInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenClimate,
                )
                .semantics { contentDescription = "$zoneLabel $tempText. Abrir climatização" }
                .testTag(valueTag)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = tempText,
                style = DashboardTypography.AutomotiveButton.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = textColor,
                maxLines = 1,
            )
        }
        TempStepperButton(
            iconRes = R.drawable.dock_plus,
            contentDescription = "Aumentar $zoneLabel",
            tint = BydUiSpecColors.Negative,
            size = stepperSize,
            onClick = onIncrease,
            modifier = Modifier.testTag(plusTag),
        )
    }
}

@Composable
private fun TempStepperButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    tint: Color,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.50f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "tempStepGlow",
    )
    Box(
        modifier = modifier
            .size(size)
            .tactilePressScale(interactionSource = interactionSource)
            .coloredAmbientGlow(
                color = tint,
                intensity = if (pressed) 0.28f else 0f,
                cornerRadius = size / 2f,
                spread = 4.dp,
                enabled = pressed,
                pressedMultiplier = glowMult,
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun CircularClimateButton(
    label: String,
    @DrawableRes iconRes: Int,
    active: Boolean,
    activeColor: Color,
    size: Dp,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.55f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "climateBtnGlow",
    )
    val bgColor by animateColorAsState(
        targetValue = if (active) {
            activeColor.copy(alpha = if (darkTheme) 0.24f else 0.18f)
        } else {
            if (darkTheme) Color.White.copy(alpha = 0.06f) else BydUiSpecColors.LightSubtle.copy(alpha = 0.65f)
        },
        animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
        label = "climateBtnBg",
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) {
            activeColor
        } else {
            if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
        },
        animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
        label = "climateBtnTint",
    )
    val borderColor = if (active) {
        activeColor.copy(alpha = if (darkTheme) 0.55f else 0.40f)
    } else {
        if (darkTheme) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.80f)
    }

    Box(
        modifier = modifier
            .size(size)
            .tactilePressScale(interactionSource = interactionSource)
            .coloredAmbientGlow(
                color = activeColor,
                intensity = if (active) (if (darkTheme) 0.34f else 0.22f) else 0f,
                cornerRadius = size / 2f,
                spread = 6.dp,
                enabled = active,
                pressedMultiplier = glowMult,
            )
            .clip(CircleShape)
            .background(bgColor)
            .border(width = 1.dp, color = borderColor, shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(21.dp),
        )
    }
}

/**
 * Cápsula 3 (Direita): nome da música atual (abre o app de música) + play/pause + divisor + Controles.
 */
@Composable
private fun MediaControlsCapsule(
    mediaTitle: String,
    mediaPlaying: Boolean,
    darkTheme: Boolean,
    showMediaTitle: Boolean,
    showControlsLabel: Boolean,
    maxTitleWidth: Dp,
    onOpenMediaApp: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    GlassCapsule(
        modifier = modifier.height(64.dp),
        darkTheme = darkTheme,
        contentPadding = PaddingValues(
            start = if (showMediaTitle) 8.dp else 4.dp,
            end = if (showControlsLabel) 6.dp else 4.dp,
            top = 4.dp,
            bottom = 4.dp,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (showMediaTitle) 6.dp else 4.dp),
        ) {
            if (showMediaTitle) {
                val mediaInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 56.dp)
                        .tactilePressScale(interactionSource = mediaInteraction)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = mediaInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = onOpenMediaApp,
                        )
                        .semantics {
                            contentDescription = "Abrir aplicativo de música: $mediaTitle"
                        }
                        .testTag("dock_media_title_button")
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.dock_music),
                        contentDescription = null,
                        tint = if (mediaPlaying) BydUiSpecColors.Positive else textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = mediaTitle,
                        style = DashboardTypography.StatusItem.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "",
                        ),
                        color = if (mediaTitle == "Sem música") textSecondary else textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = maxTitleWidth)
                            .testTag("dock_media_title"),
                    )
                }
            }

            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playGlowMult by animateFloatAsState(
                targetValue = if (playPressed) 0.55f else 1f,
                animationSpec = tween(if (playPressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
                label = "playGlowMult",
            )
            val playBgColor by animateColorAsState(
                targetValue = if (mediaPlaying) {
                    BydUiSpecColors.Positive.copy(alpha = if (darkTheme) 0.30f else 0.20f)
                } else {
                    if (darkTheme) Color.White.copy(alpha = 0.06f) else BydUiSpecColors.LightSubtle.copy(alpha = 0.65f)
                },
                animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
                label = "playBtnBg",
            )
            val playBorderColor = if (mediaPlaying) {
                BydUiSpecColors.Positive.copy(alpha = if (darkTheme) 0.72f else 0.48f)
            } else {
                if (darkTheme) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.80f)
            }
            val playIconTint by animateColorAsState(
                targetValue = if (mediaPlaying) {
                    if (darkTheme) Color(0xFF34D399) else BydUiSpecColors.Positive
                } else {
                    textPrimary
                },
                animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
                label = "playIconTint",
            )

            Box(
                modifier = Modifier
                    .size(56.dp)
                    .tactilePressScale(interactionSource = playInteraction)
                    .coloredAmbientGlow(
                        color = BydUiSpecColors.Positive,
                        intensity = if (mediaPlaying) (if (darkTheme) 0.38f else 0.24f) else 0f,
                        cornerRadius = 28.dp,
                        spread = 6.dp,
                        enabled = mediaPlaying,
                        pressedMultiplier = playGlowMult,
                    )
                    .clip(CircleShape)
                    .background(playBgColor)
                    .border(width = 1.dp, color = playBorderColor, shape = CircleShape)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onTogglePlayPause,
                    )
                    .semantics {
                        contentDescription = if (mediaPlaying) "Pausar música" else "Reproduzir música"
                    }
                    .testTag("dock_media_play_pause"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(if (mediaPlaying) R.drawable.dock_pause else R.drawable.dock_play),
                    contentDescription = null,
                    tint = playIconTint,
                    modifier = Modifier.size(22.dp),
                )
            }

            CapsuleDivider(darkTheme)

            val controlsInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 56.dp, minHeight = 56.dp)
                    .tactilePressScale(interactionSource = controlsInteraction)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = controlsInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenControls,
                    )
                    .semantics { contentDescription = "Controles" }
                    .testTag("dock_btn_controls")
                    .padding(horizontal = if (showControlsLabel) 12.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.rail_controls),
                    contentDescription = null,
                    tint = textPrimary,
                    modifier = Modifier.size(21.dp),
                )
                if (showControlsLabel) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Controles",
                        style = DashboardTypography.AutomotiveButton.copy(fontSize = 15.sp),
                        color = textPrimary,
                        maxLines = 1,
                    )
                }
            }

            CapsuleDivider(darkTheme)

            val settingsInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .tactilePressScale(interactionSource = settingsInteraction)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = settingsInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenSettings,
                    )
                    .semantics { contentDescription = "Configurações" }
                    .testTag("dock_btn_settings"),
                contentAlignment = Alignment.Center,
            ) {
                ModernSettingsIcon(
                    tint = textPrimary,
                    size = 21.dp,
                    description = "Configurações",
                )
            }
        }
    }
}

@Composable
private fun CapsuleDivider(darkTheme: Boolean) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(28.dp)
            .alpha(if (darkTheme) 0.20f else 0.55f)
            .background(if (darkTheme) Color.White else BydUiSpecColors.LightSubtle),
    )
}

@BydCentralPreviews
@Composable
private fun HomeShellDualZonePreview() {
    DashboardPreviewTheme(
        dark = resolvePreviewDarkMode(
            androidx.compose.ui.platform.LocalConfiguration.current.uiMode,
        ),
    ) {
        HomeShellScreen(
            state = sampleHomeShellState(
                dualZone = true,
                gear = "D",
                mode = "EV",
                speed = 64,
                isHybrid = false,
                isCharging = false,
                connectedDeviceName = "iPhone 15 Pro",
                connectedViaCarPlay = true,
            ),
            onSelectHome = {},
            onSelectCarPlay = {},
            onOpenApps = {},
            onOpenClimate = {},
            onDriverTempStep = {},
            onPassengerTempStep = {},
            onToggleAc = {},
            onToggleDefrost = {},
            onToggleRecirculate = {},
            onTogglePlayPause = {},
            onOpenControls = {},
        )
    }
}

@BydCentralPreviews
@Composable
private fun HomeShellSingleZonePreview() {
    DashboardPreviewTheme(
        dark = resolvePreviewDarkMode(
            androidx.compose.ui.platform.LocalConfiguration.current.uiMode,
        ),
    ) {
        HomeShellScreen(
            state = sampleHomeShellState(
                dualZone = false,
                gear = "P",
                mode = "HEV",
                speed = null,
                isHybrid = true,
                isCharging = true,
                connectedDeviceName = null,
                connectedViaCarPlay = false,
            ),
            onSelectHome = {},
            onSelectCarPlay = {},
            onOpenApps = {},
            onOpenClimate = {},
            onDriverTempStep = {},
            onPassengerTempStep = {},
            onToggleAc = {},
            onToggleDefrost = {},
            onToggleRecirculate = {},
            onTogglePlayPause = {},
            onOpenControls = {},
        )
    }
}
