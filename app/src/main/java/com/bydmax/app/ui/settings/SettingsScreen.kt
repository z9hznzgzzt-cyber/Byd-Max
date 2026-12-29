package com.bydmax.app.ui.settings

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.carplay.CarPlayDockPosition
import com.bydmax.app.carplay.CarPlayPhysicalWidthMapper
import com.bydmax.app.carplay.CarPlayProviderType
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.cluster.ThemeMiniaturePreview
import com.bydmax.app.cluster.VISIBLE_CLUSTER_SKINS
import com.bydmax.app.cluster.engine.ClusterMode
import com.bydmax.app.cluster.engine.ClusterRccInstaller
import com.bydmax.app.ui.theme.BydButtonColors
import com.bydmax.app.ui.theme.BydCentralPreviews
import com.bydmax.app.ui.theme.BydCheckGlyph
import com.bydmax.app.ui.theme.BydCompactSegmentedControl
import com.bydmax.app.ui.theme.BydDestructiveActionButton
import com.bydmax.app.ui.theme.BydGlassLevel
import com.bydmax.app.ui.theme.BydHairlineDivider
import com.bydmax.app.ui.theme.BydLocalActionButton
import com.bydmax.app.ui.theme.BydMotion
import com.bydmax.app.ui.theme.BydNavigationRow
import com.bydmax.app.ui.theme.BydPrimaryActionPill
import com.bydmax.app.ui.theme.BydSelectableCard
import com.bydmax.app.ui.theme.BydSwitchRow
import com.bydmax.app.ui.theme.BydThemeMode
import com.bydmax.app.ui.theme.BydUiSpecColors
import com.bydmax.app.ui.theme.BydWallpaperBackdrop
import com.bydmax.app.ui.theme.BydWindowSizeClass
import com.bydmax.app.ui.theme.DashboardPreviewTheme
import com.bydmax.app.ui.theme.DashboardTypography
import com.bydmax.app.ui.theme.GlassCard
import com.bydmax.app.ui.theme.LocalBydDarkTheme
import com.bydmax.app.ui.theme.LocalBydGlassLevel
import com.bydmax.app.ui.theme.LocalBydWindowMetrics
import com.bydmax.app.ui.theme.coloredAmbientGlow
import com.bydmax.app.ui.theme.resolvePreviewDarkMode
import com.bydmax.app.ui.theme.tactilePressScale
import com.bydmax.app.ui.wallpaper.BydWallpaperPreset
import com.bydmax.app.ui.wallpaper.presetWallpaperColors
import kotlin.math.roundToInt

/** Paleta de *squircles* coloridos da barra lateral (`36 dp`, raio `10 dp`). */
private data class CategoryBadgeStyle(
    val gradientStart: Color,
    val gradientEnd: Color,
    val accent: Color,
)

private fun categoryBadgeStyle(category: SettingsCategory): CategoryBadgeStyle = when (category) {
    SettingsCategory.APPEARANCE -> CategoryBadgeStyle(Color(0xFF6366F1), Color(0xFF8B5CF6), Color(0xFF6366F1))
    SettingsCategory.DISPLAY -> CategoryBadgeStyle(Color(0xFF0EA5E9), Color(0xFF2563EB), Color(0xFF0EA5E9))
    SettingsCategory.CLUSTER -> CategoryBadgeStyle(Color(0xFF00A86B), Color(0xFF10B981), Color(0xFF00A86B))
    SettingsCategory.CARPLAY -> CategoryBadgeStyle(Color(0xFF2563EB), Color(0xFF1D4ED8), Color(0xFF2563EB))
    SettingsCategory.ABOUT -> CategoryBadgeStyle(Color(0xFF64748B), Color(0xFF475569), Color(0xFF64748B))
    SettingsCategory.ADVANCED -> CategoryBadgeStyle(Color(0xFFD97706), Color(0xFFB45309), Color(0xFFD97706))
}

/**
 * Nova tela de **Configurações** 100% em Jetpack Compose (v0.8.1 — Master-Detail em 2 colunas).
 *
 * - Barra lateral com *squircles* coloridos (`36 dp`, raio `10 dp`) e `Avançado` separado no rodapé.
 * - `Tema e Superfície`: 3 mini-prévias visuais + hairline + `Acabamento dos cartões` compacto (`Padrão | Vidro`).
 * - `Papel de parede global`: botão `Escolher foto` no cabeçalho, grade `full-bleed` (4 artes WebP reais + `Puro`),
 *   e `Desfoque nas telas internas` direto sobre o card separado por hairline (zero caixas cinza aninhadas).
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onSelectCategory: (SettingsCategory) -> Unit,
    onSelectThemeMode: (BydThemeMode) -> Unit,
    onSelectGlassLevel: (BydGlassLevel) -> Unit = {},
    onSelectWallpaperPreset: (BydWallpaperPreset) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onToggleBlurInnerScreens: (Boolean) -> Unit,
    onToggleFullscreen: (Boolean) -> Unit = {},
    onToggleAutoRotate: (Boolean) -> Unit = {},
    onSelectClockFormat: (Boolean) -> Unit = {},
    onToggleClusterAutoStart: (Boolean) -> Unit = {},
    onSelectClusterMode: (ClusterMode) -> Unit = {},
    onSelectClusterSkin: (ClusterSkinId) -> Unit = {},
    onSelectClusterThemeMode: (ClusterThemeMode) -> Unit = {},
    onStartCluster: () -> Unit = {},
    onStopCluster: () -> Unit = {},
    onOpenClusterFullScreen: () -> Unit = {},
    onSelectCarPlayProvider: (CarPlayProviderType) -> Unit = {},
    onSelectCarPlayWidthPreset: (CarPlayWidthPreset) -> Unit = {},
    onChangeCarPlayCustomWidth: (Int) -> Unit = {},
    onSelectCarPlayDockPosition: (CarPlayDockPosition) -> Unit = {},
    onOpenCarPlay: () -> Unit = {},
    onOpenCarPlayFullSettings: () -> Unit = {},
    onOpenReleaseNotes: () -> Unit = {},
    onToggleHomeLauncher: (Boolean) -> Unit = {},
    onChooseSystemHome: () -> Unit = {},
    onOpenAdbManager: () -> Unit = {},
    onQueryClusterRcc: () -> Unit = {},
    onInstallClusterRcc: (String) -> Unit = {},
    onRollbackClusterRcc: (Boolean) -> Unit = {},
    onRestoreOriginalCarPlay: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenEngineering: () -> Unit = {},
    modifier: Modifier = Modifier,
    wallpaperBitmap: ImageBitmap? = null,
    wallpaperPainter: Painter? = null,
    gradientColors: List<Color>? = presetWallpaperColors(state.wallpaper.preset, LocalBydDarkTheme.current),
    darkTheme: Boolean = LocalBydDarkTheme.current,
) {
    val metrics = LocalBydWindowMetrics.current
    val isCompact = metrics.sizeClass == BydWindowSizeClass.Compact
    val isWide = metrics.sizeClass == BydWindowSizeClass.Wide
    val outerPadding = when {
        isCompact -> 12.dp
        isWide -> 24.dp
        else -> 18.dp
    }
    val masterWidth = when {
        isCompact -> 252.dp
        isWide -> 316.dp
        else -> 284.dp
    }
    val visibleCategories = state.visibleCategories
    val mainCategories = remember(visibleCategories) { visibleCategories.filter { !it.isFooter } }
    val footerCategories = remember(visibleCategories) { visibleCategories.filter { it.isFooter } }
    val activeCategory = state.effectiveCategory

    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    var showRccInstallDialog by remember { mutableStateOf(false) }
    var showRccRollbackDialog by remember { mutableStateOf(false) }
    var showCarPlayRestoreDialog by remember { mutableStateOf(false) }

    val selectedRccFile = remember(state.clusterRccCandidates) {
        state.clusterRccCandidates.firstOrNull { it.contains("BYDMax07", ignoreCase = true) }
            ?: state.clusterRccCandidates.firstOrNull { it.contains("BYDMax", ignoreCase = true) }
            ?: state.clusterRccCandidates.firstOrNull()
            ?: ClusterRccInstaller.DEFAULT_BYDMAX_RCC_NAME
    }

    if (showRccInstallDialog) {
        AlertDialog(
            onDismissRequest = { showRccInstallDialog = false },
            backgroundColor = if (darkTheme) BydUiSpecColors.DarkElevated else BydUiSpecColors.LightElevated,
            title = { Text("Instalar $selectedRccFile?", color = textPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "Mantenha o carro em Marcha P. Será feito backup SHA-256 de /sdcard/.cluster/translate, " +
                        "cópia de /sdcard/BYDMax/cluster_rcc/$selectedRccFile e envio controlado via cmdId=5.",
                    color = textSecondary,
                    style = DashboardTypography.BodySecondary.copy(fontFeatureSettings = ""),
                )
            },
            confirmButton = {
                BydPrimaryActionPill(
                    text = "Confirmar (Marcha P)",
                    accentColor = BydButtonColors.ConfirmGreen,
                    height = 44.dp,
                    darkTheme = darkTheme,
                    onClick = {
                        showRccInstallDialog = false
                        onInstallClusterRcc(selectedRccFile)
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { showRccInstallDialog = false }) {
                    Text("Cancelar", color = textSecondary)
                }
            },
        )
    }

    if (showRccRollbackDialog) {
        AlertDialog(
            onDismissRequest = { showRccRollbackDialog = false },
            backgroundColor = if (darkTheme) BydUiSpecColors.DarkElevated else BydUiSpecColors.LightElevated,
            title = { Text("Restaurar OEM do Cluster?", color = textPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "O gatilho bydmax_mode.png será gravado em 1×1 (OFF) imediatamente. " +
                        "Em Marcha P, também é possível reinstalar OEMRestore01.rcc.",
                    color = textSecondary,
                    style = DashboardTypography.BodySecondary.copy(fontFeatureSettings = ""),
                )
            },
            confirmButton = {
                BydDestructiveActionButton(
                    text = "OFF + OEMRestore",
                    solid = true,
                    height = 44.dp,
                    darkTheme = darkTheme,
                    onClick = {
                        showRccRollbackDialog = false
                        onRollbackClusterRcc(true)
                    },
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRccRollbackDialog = false
                        onRollbackClusterRcc(false)
                    },
                ) {
                    Text("Apenas OFF", color = textSecondary)
                }
            },
        )
    }

    if (showCarPlayRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showCarPlayRestoreDialog = false },
            backgroundColor = if (darkTheme) BydUiSpecColors.DarkElevated else BydUiSpecColors.LightElevated,
            title = { Text("Restaurar CarPlay original?", color = textPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "O serviço carplayserv e o app nativo serão reativados com ciclo seguro de Bluetooth de 3 s, " +
                        "mantendo todos os pareamentos salvos.",
                    color = textSecondary,
                    style = DashboardTypography.BodySecondary.copy(fontFeatureSettings = ""),
                )
            },
            confirmButton = {
                BydDestructiveActionButton(
                    text = "Restaurar",
                    solid = true,
                    height = 44.dp,
                    darkTheme = darkTheme,
                    onClick = {
                        showCarPlayRestoreDialog = false
                        onRestoreOriginalCarPlay()
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { showCarPlayRestoreDialog = false }) {
                    Text("Cancelar", color = textSecondary)
                }
            },
        )
    }

    BydWallpaperBackdrop(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen_root"),
        darkTheme = darkTheme,
        deepBlurVeil = state.wallpaper.blurInnerScreens,
        wallpaperBitmap = wallpaperBitmap,
        wallpaperPainter = wallpaperPainter,
        gradientColors = gradientColors,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = outerPadding, vertical = outerPadding),
        ) {
            SettingsHeader(
                darkTheme = darkTheme,
                onBack = onBack,
            )

            Spacer(modifier = Modifier.height(if (isCompact) 10.dp else 14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Painel esquerdo (Master): squircles coloridos + Avançado separado por hairline no rodapé.
                GlassCard(
                    modifier = Modifier
                        .width(masterWidth)
                        .fillMaxHeight()
                        .testTag("settings_master_panel"),
                    contentPadding = PaddingValues(12.dp),
                    darkTheme = darkTheme,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        mainCategories.forEach { category ->
                            SettingsCategoryItem(
                                category = category,
                                selected = activeCategory == category,
                                darkTheme = darkTheme,
                                onClick = { onSelectCategory(category) },
                            )
                        }
                    }

                    if (footerCategories.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        BydHairlineDivider(darkTheme = darkTheme, modifier = Modifier.padding(horizontal = 6.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        footerCategories.forEach { category ->
                            SettingsCategoryItem(
                                category = category,
                                selected = activeCategory == category,
                                darkTheme = darkTheme,
                                onClick = { onSelectCategory(category) },
                            )
                        }
                    }
                }

                // Painel direito (Detail): cards limpos com rolagem independente.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("settings_detail_panel"),
                ) {
                    AnimatedContent(
                        targetState = activeCategory,
                        transitionSpec = {
                            fadeIn(tween(BydMotion.SCREEN_TRANSITION_MS)) togetherWith
                                fadeOut(tween(BydMotion.SCREEN_TRANSITION_MS))
                        },
                        label = "settingsDetailTransition",
                    ) { category ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isCompact) 12.dp else 16.dp),
                        ) {
                            when (category) {
                                SettingsCategory.APPEARANCE -> AppearanceDetailCards(
                                    state = state,
                                    darkTheme = darkTheme,
                                    compact = isCompact,
                                    onSelectThemeMode = onSelectThemeMode,
                                    onSelectGlassLevel = onSelectGlassLevel,
                                    onSelectPreset = onSelectWallpaperPreset,
                                    onPickCustomPhoto = onPickCustomWallpaper,
                                    onToggleBlurInner = onToggleBlurInnerScreens,
                                )
                                SettingsCategory.DISPLAY -> DisplayDetailCards(
                                    state = state,
                                    darkTheme = darkTheme,
                                    onToggleFullscreen = onToggleFullscreen,
                                    onToggleAutoRotate = onToggleAutoRotate,
                                    onSelectClock24h = onSelectClockFormat,
                                )
                                SettingsCategory.CLUSTER -> ClusterDetailCards(
                                    state = state,
                                    darkTheme = darkTheme,
                                    onToggleAutoStart = onToggleClusterAutoStart,
                                    onSelectMode = onSelectClusterMode,
                                    onSelectSkin = onSelectClusterSkin,
                                    onSelectThemeMode = onSelectClusterThemeMode,
                                    onStart = onStartCluster,
                                    onStop = onStopCluster,
                                    onOpenFullSettings = onOpenClusterFullScreen,
                                )
                                SettingsCategory.CARPLAY -> CarPlayDetailCards(
                                    state = state,
                                    darkTheme = darkTheme,
                                    onSelectProvider = onSelectCarPlayProvider,
                                    onSelectWidthPreset = onSelectCarPlayWidthPreset,
                                    onChangeCustomWidth = onChangeCarPlayCustomWidth,
                                    onSelectDockPosition = onSelectCarPlayDockPosition,
                                    onOpenCarPlay = onOpenCarPlay,
                                    onOpenFullSettings = onOpenCarPlayFullSettings,
                                )
                                SettingsCategory.ABOUT -> AboutDetailCards(
                                    state = state,
                                    darkTheme = darkTheme,
                                    onOpenReleaseNotes = onOpenReleaseNotes,
                                    onToggleHomeLauncher = onToggleHomeLauncher,
                                    onChooseSystemHome = onChooseSystemHome,
                                )
                                SettingsCategory.ADVANCED -> AdvancedDetailCards(
                                    state = state,
                                    darkTheme = darkTheme,
                                    selectedRccFile = selectedRccFile,
                                    onOpenAdbManager = onOpenAdbManager,
                                    onQueryRcc = onQueryClusterRcc,
                                    onRequestInstallRcc = { showRccInstallDialog = true },
                                    onRequestRollbackRcc = { showRccRollbackDialog = true },
                                    onRequestRestoreCarPlay = { showCarPlayRestoreDialog = true },
                                    onOpenDiagnostics = onOpenDiagnostics,
                                    onOpenEngineering = onOpenEngineering,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHeader(
    darkTheme: Boolean,
    onBack: () -> Unit,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val glassLevel = LocalBydGlassLevel.current
    val surfaceFill = if (darkTheme) {
        BydUiSpecColors.DarkElevated.copy(alpha = glassLevel.cardAlphaNight)
    } else {
        BydUiSpecColors.LightElevated.copy(alpha = glassLevel.cardAlphaDay)
    }
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val backInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = 104.dp, minHeight = 56.dp)
                .tactilePressScale(backInteraction)
                .shadow(
                    elevation = if (darkTheme) 6.dp else 8.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = if (darkTheme) Color.Black.copy(alpha = 0.55f) else Color(0xFF0F172A).copy(alpha = 0.12f),
                    spotColor = if (darkTheme) Color.Black.copy(alpha = 0.55f) else Color(0xFF0F172A).copy(alpha = 0.12f),
                )
                .clip(CircleShape)
                .background(surfaceFill)
                .border(1.dp, borderColor, CircleShape)
                .clickable(
                    interactionSource = backInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onBack,
                )
                .padding(horizontal = 18.dp)
                .testTag("settings_back_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BackArrowIcon(tint = textPrimary)
            Text(
                text = "Voltar",
                style = DashboardTypography.AutomotiveButton.copy(fontSize = 16.sp),
                color = textPrimary,
                maxLines = 1,
            )
        }

        Spacer(modifier = Modifier.width(20.dp))

        Text(
            text = "Configurações",
            style = DashboardTypography.ScreenTitle,
            color = textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun SettingsCategoryItem(
    category: SettingsCategory,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
) {
    val badge = remember(category) { categoryBadgeStyle(category) }
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            badge.accent.copy(alpha = if (darkTheme) 0.18f else 0.12f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
        label = "catBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            badge.accent.copy(alpha = 0.22f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
        label = "catBorder",
    )
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .tactilePressScale(interactionSource)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("settings_cat_${category.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Squircle colorido (36 dp, raio 10 dp) com gradiente sutil e ícone branco.
        Box(
            modifier = Modifier
                .size(36.dp)
                .shadow(
                    elevation = if (selected) 6.dp else 2.dp,
                    shape = RoundedCornerShape(10.dp),
                    clip = false,
                    ambientColor = badge.accent.copy(alpha = if (selected) 0.45f else 0.20f),
                    spotColor = badge.accent.copy(alpha = if (selected) 0.45f else 0.20f),
                )
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(badge.gradientStart, badge.gradientEnd),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            SettingsCategoryIcon(
                category = category,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title,
                style = DashboardTypography.AutomotiveButton.copy(
                    fontSize = 16.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = category.subtitle,
                style = DashboardTypography.BodySecondary.copy(
                    fontSize = 14.sp,
                    fontFeatureSettings = "",
                ),
                color = textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AppearanceDetailCards(
    state: SettingsUiState,
    darkTheme: Boolean,
    compact: Boolean,
    onSelectThemeMode: (BydThemeMode) -> Unit,
    onSelectGlassLevel: (BydGlassLevel) -> Unit,
    onSelectPreset: (BydWallpaperPreset) -> Unit,
    onPickCustomPhoto: () -> Unit,
    onToggleBlurInner: (Boolean) -> Unit,
) {
    // Card 1 — Tema e Superfície (3 cards visuais + hairline + Acabamento compacto à direita)
    SettingsSectionCard(
        title = "Tema e Superfície",
        subtitle = "Escolha como o app reage à luz do dia e à noite",
        darkTheme = darkTheme,
        compact = compact,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
        ) {
            ThemeVisualPreviewCard(
                mode = BydThemeMode.AUTO,
                caption = "Acompanha faróis",
                selected = state.themeMode == BydThemeMode.AUTO,
                darkTheme = darkTheme,
                compact = compact,
                onClick = { onSelectThemeMode(BydThemeMode.AUTO) },
                modifier = Modifier.weight(1f).testTag("theme_option_${BydThemeMode.AUTO.id}"),
            )
            ThemeVisualPreviewCard(
                mode = BydThemeMode.DAY,
                caption = "Claro e nítido",
                selected = state.themeMode == BydThemeMode.DAY,
                darkTheme = darkTheme,
                compact = compact,
                onClick = { onSelectThemeMode(BydThemeMode.DAY) },
                modifier = Modifier.weight(1f).testTag("theme_option_${BydThemeMode.DAY.id}"),
            )
            ThemeVisualPreviewCard(
                mode = BydThemeMode.NIGHT_OLED,
                caption = "Preto Puro",
                selected = state.themeMode == BydThemeMode.NIGHT_OLED,
                darkTheme = darkTheme,
                compact = compact,
                onClick = { onSelectThemeMode(BydThemeMode.NIGHT_OLED) },
                modifier = Modifier.weight(1f).testTag("theme_option_${BydThemeMode.NIGHT_OLED.id}"),
            )
        }

        Spacer(modifier = Modifier.height(if (compact) 12.dp else 18.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(if (compact) 10.dp else 14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    text = "Acabamento dos cartões",
                    style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary,
                    maxLines = 1,
                )
                Text(
                    text = state.glassLevel.subtitle,
                    style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
                    color = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BydCompactSegmentedControl(
                items = BydGlassLevel.entries,
                selected = state.glassLevel,
                labelOf = { it.label },
                tagOf = { "glass_level_${it.id}" },
                darkTheme = darkTheme,
                onSelect = onSelectGlassLevel,
                modifier = Modifier.width(if (compact) 216.dp else 248.dp),
            )
        }
    }

    // Card 2 — Papel de parede global (Escolher foto F3 no header + 5 thumbs full-bleed + switch em hairline)
    SettingsSectionCard(
        title = "Papel de parede global",
        subtitle = if (state.wallpaper.isCustomActive) {
            "Foto da galeria ativa com desfoque salvo em cache"
        } else {
            "Arte em alta definição em todas as telas do app"
        },
        darkTheme = darkTheme,
        compact = compact,
        headerAction = {
            BydLocalActionButton(
                text = if (state.wallpaper.busy) "Aplicando…" else "Escolher foto",
                enabled = !state.wallpaper.busy,
                height = 44.dp,
                darkTheme = darkTheme,
                onClick = onPickCustomPhoto,
                leadingIcon = { tint -> GalleryGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("wallpaper_pick_photo_button"),
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        ) {
            BydWallpaperPreset.entries.forEach { preset ->
                val isSelected = !state.wallpaper.isCustomActive && state.wallpaper.preset == preset
                WallpaperFullBleedTile(
                    preset = preset,
                    selected = isSelected,
                    darkTheme = darkTheme,
                    compact = compact,
                    onClick = { onSelectPreset(preset) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (!state.wallpaper.lastError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = state.wallpaper.lastError,
                style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
                color = BydUiSpecColors.Warning,
                maxLines = 2,
                modifier = Modifier.testTag("wallpaper_error_banner"),
            )
        }

        Spacer(modifier = Modifier.height(if (compact) 12.dp else 16.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(if (compact) 4.dp else 6.dp))

        BydSwitchRow(
            title = "Desfoque nas telas internas",
            subtitle = "Suaviza o fundo atrás de menus e cartões",
            checked = state.wallpaper.blurInnerScreens,
            darkTheme = darkTheme,
            onCheckedChange = onToggleBlurInner,
            tag = "wallpaper_blur_inner_switch",
        )
    }
}

/**
 * Mini-card visual de tema (`Automático`, `Dia`, `Noite`) usando `BydSelectableCard`.
 */
@Composable
private fun ThemeVisualPreviewCard(
    mode: BydThemeMode,
    caption: String,
    selected: Boolean,
    darkTheme: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = BydUiSpecColors.Info
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    BydSelectableCard(
        selected = selected,
        onClick = onClick,
        darkTheme = darkTheme,
        compact = compact,
        showCheckBadge = false,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 54.dp else 68.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = 1.dp,
                    color = if (darkTheme) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(12.dp),
                ),
        ) {
            MiniThemeLayoutCanvas(mode = mode, modifier = Modifier.fillMaxSize())
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    BydCheckGlyph(tint = Color.White)
                }
            }
        }
        Spacer(modifier = Modifier.height(if (compact) 6.dp else 8.dp))
        Text(
            text = mode.label,
            style = DashboardTypography.AutomotiveButton.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) accent else textPrimary,
            maxLines = 1,
        )
        Text(
            text = caption,
            style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
            color = textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MiniThemeLayoutCanvas(mode: BydThemeMode, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        fun drawHalfUi(isDarkHalf: Boolean, leftX: Float, width: Float) {
            val bg = if (isDarkHalf) Color(0xFF0A0E14) else Color(0xFFF2F4F7)
            val card = if (isDarkHalf) Color(0xFF1C222D) else Color.White
            val line = if (isDarkHalf) Color(0xFF333D4D) else Color(0xFFD5DCE6)
            drawRect(color = bg, topLeft = Offset(leftX, 0f), size = Size(width, h))
            // Mini sidebar
            drawRoundRect(
                color = card,
                topLeft = Offset(w * 0.08f, h * 0.18f),
                size = Size(w * 0.22f, h * 0.64f),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            // Mini top card
            drawRoundRect(
                color = card,
                topLeft = Offset(w * 0.35f, h * 0.18f),
                size = Size(w * 0.57f, h * 0.28f),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            // Accent pill inside top card
            drawRoundRect(
                color = BydUiSpecColors.Info,
                topLeft = Offset(w * 0.40f, h * 0.26f),
                size = Size(w * 0.24f, h * 0.12f),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            // Mini bottom card + bar
            drawRoundRect(
                color = card,
                topLeft = Offset(w * 0.35f, h * 0.54f),
                size = Size(w * 0.57f, h * 0.28f),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            drawRoundRect(
                color = line,
                topLeft = Offset(w * 0.40f, h * 0.64f),
                size = Size(w * 0.46f, h * 0.08f),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }

        when (mode) {
            BydThemeMode.DAY -> drawHalfUi(isDarkHalf = false, leftX = 0f, width = w)
            BydThemeMode.NIGHT_OLED -> drawHalfUi(isDarkHalf = true, leftX = 0f, width = w)
            BydThemeMode.AUTO -> {
                clipRect(right = w / 2f) {
                    drawHalfUi(isDarkHalf = false, leftX = 0f, width = w)
                }
                clipRect(left = w / 2f) {
                    drawHalfUi(isDarkHalf = true, leftX = 0f, width = w)
                }
                drawLine(
                    color = Color.White.copy(alpha = 0.55f),
                    start = Offset(w / 2f, 0f),
                    end = Offset(w / 2f, h),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
    }
}

/**
 * Miniatura **full-bleed** de papel de parede (`RoundedCornerShape(18.dp)`):
 * - 4 artes reais (`wp_aurora.webp`, `wp_costa.webp`, `wp_estudio.webp`, `wp_praia.webp`)
 * - 1 sólido (`Puro`)
 * - Rótulo na base sobre degradê sutil, anel `2.5 dp` + glow + check circular no ativo.
 */
@Composable
private fun WallpaperFullBleedTile(
    preset: BydWallpaperPreset,
    selected: Boolean,
    darkTheme: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringColor = BydUiSpecColors.Info
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.52f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "wpTileGlow",
    )
    val tileShape = RoundedCornerShape(18.dp)
    val height = if (compact) 76.dp else 98.dp
    val borderWidth = if (selected) 2.5.dp else 1.dp
    val borderColor = if (selected) {
        ringColor
    } else if (darkTheme) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }
    val isPureLight = preset == BydWallpaperPreset.PURO && !darkTheme

    Box(
        modifier = modifier
            .height(height)
            .tactilePressScale(interaction)
            .coloredAmbientGlow(
                color = ringColor,
                intensity = if (selected) (if (darkTheme) 0.34f else 0.22f) else 0f,
                cornerRadius = 18.dp,
                spread = 10.dp,
                enabled = selected,
                pressedMultiplier = glowMult,
            )
            .clip(tileShape)
            .background(
                if (preset == BydWallpaperPreset.PURO) {
                    if (darkTheme) BydUiSpecColors.DarkCanvas else BydUiSpecColors.LightCanvas
                } else {
                    Color(0xFF1A1F28)
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .testTag("wallpaper_preset_${preset.id}"),
    ) {
        val drawableRes = preset.drawableRes
        if (drawableRes != null) {
            Image(
                painter = painterResource(drawableRes),
                contentDescription = preset.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Degradê inferior sutil para garantir leitura do rótulo sobre qualquer foto.
        if (!isPureLight) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height * 0.52f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
            )
        }

        Text(
            text = preset.label,
            style = DashboardTypography.AutomotiveButton.copy(
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (isPureLight) BydUiSpecColors.LightTextPrimary else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )

        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(ringColor),
                contentAlignment = Alignment.Center,
            ) {
                BydCheckGlyph(tint = Color.White)
            }
        }

        // Anel externo nítido sobre a borda da arte full-bleed.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(width = borderWidth, color = borderColor, shape = tileShape),
        )
    }
}

@Composable
private fun DisplayDetailCards(
    state: SettingsUiState,
    darkTheme: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    onToggleAutoRotate: (Boolean) -> Unit,
    onSelectClock24h: (Boolean) -> Unit,
) {
    SettingsSectionCard(
        title = "Exibição",
        subtitle = "Ajustes da tela principal do aplicativo",
        darkTheme = darkTheme,
    ) {
        BydSwitchRow(
            title = "Tela cheia",
            subtitle = "Oculta barras do sistema para ampliar a visão",
            checked = state.fullscreenEnabled,
            darkTheme = darkTheme,
            onCheckedChange = onToggleFullscreen,
            tag = "display_fullscreen_switch",
        )
        if (shouldShowRotationOption(state.supportsRotation)) {
            Spacer(modifier = Modifier.height(6.dp))
            BydHairlineDivider(darkTheme = darkTheme)
            Spacer(modifier = Modifier.height(6.dp))
            BydSwitchRow(
                title = "Permitir rotação",
                subtitle = "Acompanha a posição da tela giratória",
                checked = state.autoRotateEnabled,
                darkTheme = darkTheme,
                onCheckedChange = onToggleAutoRotate,
                tag = "display_rotation_switch",
                modifier = Modifier.testTag("display_rotation_card"),
            )
        }
    }

    SettingsSectionCard(
        title = "Relógio",
        subtitle = "Formato exibido na barra superior",
        darkTheme = darkTheme,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Formato de hora",
                style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                color = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary,
            )
            BydCompactSegmentedControl(
                items = listOf(true, false),
                selected = state.clock24h,
                labelOf = { if (it) "24 horas" else "12 horas" },
                tagOf = { if (it) "clock_24h" else "clock_12h" },
                darkTheme = darkTheme,
                onSelect = onSelectClock24h,
                modifier = Modifier.width(248.dp),
            )
        }
    }
}

@Composable
private fun ClusterDetailCards(
    state: SettingsUiState,
    darkTheme: Boolean,
    onToggleAutoStart: (Boolean) -> Unit,
    onSelectMode: (ClusterMode) -> Unit,
    onSelectSkin: (ClusterSkinId) -> Unit,
    onSelectThemeMode: (ClusterThemeMode) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenFullSettings: () -> Unit,
) {
    val previewIsDark = when (state.clusterThemeMode) {
        ClusterThemeMode.DARK -> true
        ClusterThemeMode.LIGHT -> false
        ClusterThemeMode.AUTO -> darkTheme
    }
    val statusBadgeText = if (state.clusterActive) "Painel ativo" else state.clusterStatusLabel
    val activeSummaryBadge = "${state.clusterSkin.shortLabel} · ${state.clusterThemeMode.label}"

    SettingsSectionCard(
        title = "Painel secundário",
        subtitle = "Controle o cluster de 8,8\" exibido atrás do volante",
        darkTheme = darkTheme,
        compact = true,
        headerAction = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusPillBadge(
                    label = statusBadgeText,
                    active = state.clusterActive,
                    darkTheme = darkTheme,
                )
                if (state.clusterActive) {
                    BydDestructiveActionButton(
                        text = "Parar painel",
                        height = 44.dp,
                        darkTheme = darkTheme,
                        onClick = onStop,
                        leadingIcon = { tint -> StopGlyph(tint = tint, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("cluster_stop_button"),
                    )
                } else {
                    BydPrimaryActionPill(
                        text = "Iniciar painel",
                        accentColor = BydButtonColors.ConfirmGreen,
                        height = 44.dp,
                        darkTheme = darkTheme,
                        onClick = onStart,
                        leadingIcon = { tint -> PlayGlyph(tint = tint, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("cluster_start_button"),
                    )
                }
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Modo de exibição",
                style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                color = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary,
            )
            BydCompactSegmentedControl(
                items = listOf(ClusterMode.FULL_SCREEN, ClusterMode.SPLIT_SCREEN),
                selected = if (state.clusterMode == ClusterMode.SPLIT_SCREEN) {
                    ClusterMode.SPLIT_SCREEN
                } else {
                    ClusterMode.FULL_SCREEN
                },
                labelOf = { it.label },
                tagOf = { "cluster_mode_${it.name}" },
                darkTheme = darkTheme,
                onSelect = onSelectMode,
                modifier = Modifier.width(248.dp),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(4.dp))

        BydSwitchRow(
            title = "Iniciar ao ligar",
            subtitle = "Abre o mostrador escolhido automaticamente",
            checked = state.clusterAutoStart,
            darkTheme = darkTheme,
            onCheckedChange = onToggleAutoStart,
            tag = "cluster_autostart_switch",
        )
    }

    SettingsSectionCard(
        title = "Mostrador e tema",
        subtitle = "Escolha o visual exibido atrás do volante",
        darkTheme = darkTheme,
        compact = true,
        headerAction = {
            TabularValueBadge(text = activeSummaryBadge, darkTheme = darkTheme)
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VISIBLE_CLUSTER_SKINS.forEach { skin ->
                ClusterSkinPreviewCard(
                    skin = skin,
                    selected = state.clusterSkin == skin,
                    previewIsDark = previewIsDark,
                    darkTheme = darkTheme,
                    onClick = { onSelectSkin(skin) },
                    modifier = Modifier.weight(1f).testTag("cluster_skin_${skin.id}"),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Tema do painel",
                style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                color = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary,
            )
            BydCompactSegmentedControl(
                items = listOf(ClusterThemeMode.AUTO, ClusterThemeMode.LIGHT, ClusterThemeMode.DARK),
                selected = state.clusterThemeMode,
                labelOf = { it.label },
                tagOf = { "cluster_theme_${it.id}" },
                darkTheme = darkTheme,
                onSelect = onSelectThemeMode,
                modifier = Modifier.width(336.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(4.dp))

        BydNavigationRow(
            title = "Ajustes completos do painel",
            subtitle = "Calibração, layouts e áreas seguras do painel",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFF00A86B), Color(0xFF10B981)),
            onClick = onOpenFullSettings,
            leadingIcon = { tint -> SlidersGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
        )
    }
}

@Composable
private fun ClusterSkinPreviewCard(
    skin: ClusterSkinId,
    selected: Boolean,
    previewIsDark: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = BydUiSpecColors.Info
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val caption = when (skin) {
        ClusterSkinId.MINIMAL -> "Velocidade limpa"
        ClusterSkinId.DUAL -> "Veloc. + consumo"
        ClusterSkinId.CARPLAY_FULL -> "Mapa tela cheia"
        ClusterSkinId.CARPLAY_HYBRID -> "Mapa + velocímetro"
        ClusterSkinId.CLASSIC_ARC -> "Arco clássico"
    }

    BydSelectableCard(
        selected = selected,
        onClick = onClick,
        darkTheme = darkTheme,
        compact = true,
        showCheckBadge = false,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (previewIsDark) Color(0xFF000000) else Color(0xFFFFFFFF))
                .border(
                    width = 1.dp,
                    color = if (darkTheme) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            ThemeMiniaturePreview(skin = skin, isDark = previewIsDark)
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    BydCheckGlyph(tint = Color.White)
                }
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = skin.shortLabel,
            style = DashboardTypography.AutomotiveButton.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) accent else textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = caption,
            style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
            color = textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarPlayDetailCards(
    state: SettingsUiState,
    darkTheme: Boolean,
    onSelectProvider: (CarPlayProviderType) -> Unit,
    onSelectWidthPreset: (CarPlayWidthPreset) -> Unit,
    onChangeCustomWidth: (Int) -> Unit,
    onSelectDockPosition: (CarPlayDockPosition) -> Unit,
    onOpenCarPlay: () -> Unit,
    onOpenFullSettings: () -> Unit,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val isConnected = state.carPlayStatusLabel.equals("Conectado", ignoreCase = true)
    val activePreset = state.activeCarPlayWidthPreset
    val widthBadgeLabel = when (activePreset) {
        CarPlayWidthPreset.INCH_10_1 -> "10,1\" · ${state.resolvedCarPlayWidthMm} mm"
        CarPlayWidthPreset.INCH_12_8 -> "12,8\" · ${state.resolvedCarPlayWidthMm} mm"
        CarPlayWidthPreset.INCH_15_6 -> "15,6\" · ${state.resolvedCarPlayWidthMm} mm"
        CarPlayWidthPreset.CUSTOM -> "Personalizada · ${state.resolvedCarPlayWidthMm} mm"
    }

    // Card 1 — Conexão (status + pílula F1 no header, 3 cartões selecionáveis, footer F2)
    SettingsSectionCard(
        title = "Conexão",
        subtitle = "Escolha como o CarPlay é aberto no veículo",
        darkTheme = darkTheme,
        compact = true,
        headerAction = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusPillBadge(
                    label = state.carPlayStatusLabel,
                    active = isConnected,
                    darkTheme = darkTheme,
                )
                BydPrimaryActionPill(
                    text = "Abrir CarPlay",
                    accentColor = if (isConnected) BydButtonColors.ConfirmGreen else BydButtonColors.LaunchBlue,
                    height = 44.dp,
                    darkTheme = darkTheme,
                    onClick = onOpenCarPlay,
                    leadingIcon = { tint -> PlayGlyph(tint = tint, modifier = Modifier.size(16.dp)) },
                )
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CarPlayProviderCard(
                title = "Nativo",
                caption = "Sistema do veículo",
                provider = CarPlayProviderType.NATIVE,
                selected = state.carPlayProvider == CarPlayProviderType.NATIVE,
                darkTheme = darkTheme,
                onClick = { onSelectProvider(CarPlayProviderType.NATIVE) },
                modifier = Modifier.weight(1f).testTag("carplay_provider_${CarPlayProviderType.NATIVE.name}"),
            )
            CarPlayProviderCard(
                title = "Alternativo",
                caption = "CarPlay4BydMax",
                provider = CarPlayProviderType.UPDATED,
                selected = state.carPlayProvider == CarPlayProviderType.UPDATED,
                darkTheme = darkTheme,
                onClick = { onSelectProvider(CarPlayProviderType.UPDATED) },
                modifier = Modifier.weight(1f).testTag("carplay_provider_${CarPlayProviderType.UPDATED.name}"),
            )
            CarPlayProviderCard(
                title = "Outro",
                caption = "App personalizado",
                provider = CarPlayProviderType.OTHER,
                selected = state.carPlayProvider == CarPlayProviderType.OTHER,
                darkTheme = darkTheme,
                onClick = { onSelectProvider(CarPlayProviderType.OTHER) },
                modifier = Modifier.weight(1f).testTag("carplay_provider_${CarPlayProviderType.OTHER.name}"),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(4.dp))

        BydNavigationRow(
            title = "Mais ajustes do CarPlay",
            subtitle = "Áudio, reconexão automática e restauração",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFF2563EB), Color(0xFF1D4ED8)),
            onClick = onOpenFullSettings,
            leadingIcon = { tint -> SlidersGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
        )
    }

    // Card 2 — Tela e posição (badge tabular no header, 4 miniaturas proporcionais, dock preview + segmentado compacto)
    SettingsSectionCard(
        title = "Tela e posição",
        subtitle = "Ajuste a proporção da projeção e o lado dos atalhos",
        darkTheme = darkTheme,
        compact = true,
        headerAction = {
            TabularValueBadge(text = widthBadgeLabel, darkTheme = darkTheme)
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CarPlayWidthPreset.entries.forEach { preset ->
                val isSelected = activePreset == preset
                val title = when (preset) {
                    CarPlayWidthPreset.INCH_10_1 -> "10,1\""
                    CarPlayWidthPreset.INCH_12_8 -> "12,8\""
                    CarPlayWidthPreset.INCH_15_6 -> "15,6\""
                    CarPlayWidthPreset.CUSTOM -> "Personalizada"
                }
                val caption = when (preset) {
                    CarPlayWidthPreset.INCH_10_1 -> "250 mm"
                    CarPlayWidthPreset.INCH_12_8 -> "320 mm"
                    CarPlayWidthPreset.INCH_15_6 -> "360 mm"
                    CarPlayWidthPreset.CUSTOM -> "Ajuste livre"
                }
                CarPlayWidthPresetCard(
                    title = title,
                    caption = caption,
                    preset = preset,
                    dockPosition = state.carPlayDockPosition,
                    selected = isSelected,
                    darkTheme = darkTheme,
                    onClick = { onSelectWidthPreset(preset) },
                    modifier = Modifier.weight(1f).testTag("carplay_width_${preset.name}"),
                )
            }
        }

        if (activePreset == CarPlayWidthPreset.CUSTOM) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Largura personalizada",
                    style = DashboardTypography.BodyPrimary.copy(fontSize = 15.sp),
                    color = textSecondary,
                )
                Text(
                    text = "${state.carPlayCustomWidthMm} mm",
                    style = DashboardTypography.AutomotiveButton.copy(
                        fontSize = 16.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = textPrimary,
                )
            }
            Slider(
                value = state.carPlayCustomWidthMm.toFloat(),
                onValueChange = { raw ->
                    onChangeCustomWidth(CarPlayPhysicalWidthMapper.snapCustomWidthMm(raw.roundToInt()))
                },
                valueRange = CarPlayPhysicalWidthMapper.SLIDER_MIN_MM.toFloat()..
                    CarPlayPhysicalWidthMapper.SLIDER_MAX_MM.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = BydUiSpecColors.Info,
                    activeTrackColor = BydUiSpecColors.Info,
                    inactiveTrackColor = if (darkTheme) BydUiSpecColors.DarkSubtle else BydUiSpecColors.LightSubtle,
                ),
                modifier = Modifier.testTag("carplay_custom_width_slider"),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CarPlayDockSidePreview(
                    dockPosition = state.carPlayDockPosition,
                    darkTheme = darkTheme,
                )
                Column {
                    Text(
                        text = "Posição da barra do CarPlay",
                        style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (state.carPlayDockPosition == CarPlayDockPosition.LEFT) {
                            "Atalhos fixos no lado esquerdo"
                        } else {
                            "Atalhos fixos no lado direito"
                        },
                        style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
                        color = textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            BydCompactSegmentedControl(
                items = CarPlayDockPosition.entries,
                selected = state.carPlayDockPosition,
                labelOf = { it.label },
                tagOf = { "carplay_dock_${it.id}" },
                darkTheme = darkTheme,
                onSelect = onSelectDockPosition,
                modifier = Modifier.width(248.dp),
            )
        }
    }
}

@Composable
private fun CarPlayProviderCard(
    title: String,
    caption: String,
    provider: CarPlayProviderType,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = BydUiSpecColors.Info
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val iconGradient = when (provider) {
        CarPlayProviderType.NATIVE -> listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))
        CarPlayProviderType.UPDATED -> listOf(Color(0xFF2563EB), Color(0xFF4F46E5))
        CarPlayProviderType.OTHER -> listOf(Color(0xFF64748B), Color(0xFF475569))
    }

    BydSelectableCard(
        selected = selected,
        onClick = onClick,
        darkTheme = darkTheme,
        compact = true,
        showCheckBadge = true,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(iconGradient)),
            contentAlignment = Alignment.Center,
        ) {
            when (provider) {
                CarPlayProviderType.NATIVE -> SettingsCategoryIcon(
                    category = SettingsCategory.CARPLAY,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                CarPlayProviderType.UPDATED -> LayersGlyph(
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                CarPlayProviderType.OTHER -> GridDotsGlyph(
                    tint = Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            style = DashboardTypography.AutomotiveButton.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) accent else textPrimary,
            maxLines = 1,
        )
        Text(
            text = caption,
            style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
            color = textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarPlayWidthPresetCard(
    title: String,
    caption: String,
    preset: CarPlayWidthPreset,
    dockPosition: CarPlayDockPosition,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = BydUiSpecColors.Info
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val screenWidth = when (preset) {
        CarPlayWidthPreset.INCH_10_1 -> 54.dp
        CarPlayWidthPreset.INCH_12_8 -> 66.dp
        CarPlayWidthPreset.INCH_15_6 -> 78.dp
        CarPlayWidthPreset.CUSTOM -> 66.dp
    }
    val columns = when (preset) {
        CarPlayWidthPreset.INCH_10_1 -> 3
        CarPlayWidthPreset.INCH_12_8 -> 4
        CarPlayWidthPreset.INCH_15_6 -> 5
        CarPlayWidthPreset.CUSTOM -> 4
    }

    BydSelectableCard(
        selected = selected,
        onClick = onClick,
        darkTheme = darkTheme,
        compact = true,
        showCheckBadge = true,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            CarPlayMiniScreenCanvas(
                width = screenWidth,
                columns = columns,
                dockOnRight = dockPosition == CarPlayDockPosition.RIGHT,
                dashedBorder = preset == CarPlayWidthPreset.CUSTOM,
                selected = selected,
                darkTheme = darkTheme,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            style = DashboardTypography.AutomotiveButton.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = if (selected) accent else textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = caption,
            style = DashboardTypography.BodySecondary.copy(
                fontSize = 14.sp,
                fontFeatureSettings = "tnum",
            ),
            color = textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarPlayMiniScreenCanvas(
    width: androidx.compose.ui.unit.Dp,
    columns: Int,
    dockOnRight: Boolean,
    dashedBorder: Boolean,
    selected: Boolean,
    darkTheme: Boolean,
) {
    val bgColor = if (darkTheme) Color(0xFF0D131D) else Color(0xFFE6ECF5)
    val borderColor = when {
        selected -> BydUiSpecColors.Info
        darkTheme -> Color.White.copy(alpha = 0.24f)
        else -> Color(0xFF94A3B8)
    }
    val dockColor = if (selected) BydUiSpecColors.Info.copy(alpha = 0.85f) else {
        if (darkTheme) Color(0xFF334155) else Color(0xFF94A3B8)
    }
    val iconColor = if (darkTheme) Color.White.copy(alpha = 0.42f) else Color(0xFF475569).copy(alpha = 0.48f)

    Canvas(modifier = Modifier.width(width).height(36.dp)) {
        val w = size.width
        val h = size.height
        val radius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
        drawRoundRect(color = bgColor, size = size, cornerRadius = radius)
        drawRoundRect(
            color = borderColor,
            size = size,
            cornerRadius = radius,
            style = Stroke(
                width = (if (selected) 1.6.dp else 1.2.dp).toPx(),
                pathEffect = if (dashedBorder) {
                    PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()), 0f)
                } else {
                    null
                },
            ),
        )

        val pad = 4.dp.toPx()
        val dockW = 7.dp.toPx()
        val dockX = if (dockOnRight) w - pad - dockW else pad
        drawRoundRect(
            color = dockColor,
            topLeft = Offset(dockX, pad),
            size = Size(dockW, h - pad * 2f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
        )
        // 3 mini dots inside CarPlay sidebar
        val dotR = 1.1.dp.toPx()
        for (i in 0..2) {
            val cy = pad + (h - pad * 2f) * ((i + 1) / 4f)
            drawCircle(color = Color.White.copy(alpha = 0.85f), radius = dotR, center = Offset(dockX + dockW / 2f, cy))
        }

        // Grade de ícones (columns × 2)
        val gridLeft = if (dockOnRight) pad + 2.dp.toPx() else pad + dockW + 5.dp.toPx()
        val gridRight = if (dockOnRight) dockX - 5.dp.toPx() else w - pad - 2.dp.toPx()
        val gridW = (gridRight - gridLeft).coerceAtLeast(8f)
        val gridTop = 6.dp.toPx()
        val gridH = h - gridTop * 2f
        val gapX = 3.5.dp.toPx()
        val gapY = 4.dp.toPx()
        val cellW = ((gridW - gapX * (columns - 1)) / columns).coerceAtLeast(3f)
        val cellH = ((gridH - gapY) / 2f).coerceAtLeast(3f)
        val cellSize = minOf(cellW, cellH)
        val totalCellsW = cellSize * columns + gapX * (columns - 1)
        val startX = gridLeft + (gridW - totalCellsW) / 2f
        val startY = (h - (cellSize * 2f + gapY)) / 2f

        for (r in 0..1) {
            for (c in 0 until columns) {
                val x = startX + c * (cellSize + gapX)
                val y = startY + r * (cellSize + gapY)
                drawRoundRect(
                    color = if (r == 0 && c == 0 && selected) BydUiSpecColors.Info.copy(alpha = 0.82f) else iconColor,
                    topLeft = Offset(x, y),
                    size = Size(cellSize, cellSize),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun CarPlayDockSidePreview(
    dockPosition: CarPlayDockPosition,
    darkTheme: Boolean,
) {
    val dockOnRight = dockPosition == CarPlayDockPosition.RIGHT
    val bgColor = if (darkTheme) Color(0xFF0D131D) else Color(0xFFE6ECF5)
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f)
    val dockColor = BydUiSpecColors.Info
    val contentBar = if (darkTheme) Color.White.copy(alpha = 0.22f) else Color(0xFF64748B).copy(alpha = 0.28f)

    Canvas(modifier = Modifier.width(48.dp).height(32.dp)) {
        val w = size.width
        val h = size.height
        val r = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        drawRoundRect(color = bgColor, size = size, cornerRadius = r)
        drawRoundRect(color = borderColor, size = size, cornerRadius = r, style = Stroke(width = 1.dp.toPx()))
        val pad = 3.5.dp.toPx()
        val dockW = 7.dp.toPx()
        val dockX = if (dockOnRight) w - pad - dockW else pad
        drawRoundRect(
            color = dockColor,
            topLeft = Offset(dockX, pad),
            size = Size(dockW, h - pad * 2f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
        )
        val bodyX = if (dockOnRight) pad + 1.dp.toPx() else pad + dockW + 4.dp.toPx()
        val bodyW = w - pad * 2f - dockW - 5.dp.toPx()
        drawRoundRect(
            color = contentBar,
            topLeft = Offset(bodyX, pad + 2.dp.toPx()),
            size = Size(bodyW, h - pad * 2f - 4.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        )
    }
}

@Composable
private fun StatusPillBadge(
    label: String,
    active: Boolean,
    darkTheme: Boolean,
) {
    val dotColor = if (active) BydButtonColors.ConfirmGreen else BydUiSpecColors.Info
    val bgColor = if (darkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val textColor = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary

    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = DashboardTypography.BodySecondary.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "",
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun TabularValueBadge(
    text: String,
    darkTheme: Boolean,
) {
    val bgColor = if (darkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val textColor = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary

    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = DashboardTypography.AutomotiveButton.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun AboutDetailCards(
    state: SettingsUiState,
    darkTheme: Boolean,
    onOpenReleaseNotes: () -> Unit,
    onToggleHomeLauncher: (Boolean) -> Unit,
    onChooseSystemHome: () -> Unit,
) {
    SettingsSectionCard(
        title = "BYD Max",
        subtitle = "Versão ${state.appVersionName} · Compilação ${state.appVersionCode}",
        darkTheme = darkTheme,
    ) {
        Text(
            text = "Funcionamento principal 100% offline na central do veículo.",
            style = DashboardTypography.BodyPrimary.copy(fontSize = 15.sp),
            color = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary,
        )
        Spacer(modifier = Modifier.height(14.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(4.dp))
        BydNavigationRow(
            title = "Ver novidades",
            subtitle = "Resumo e o que testar na versão ${state.appVersionName}",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFF00A86B), Color(0xFF10B981)),
            onClick = onOpenReleaseNotes,
            leadingIcon = { tint -> SparklesGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.testTag("about_release_notes_button"),
        )
    }

    SettingsSectionCard(
        title = "Tela inicial",
        subtitle = "Define se o BYD Max pode abrir como início do sistema",
        darkTheme = darkTheme,
    ) {
        BydSwitchRow(
            title = "Usar como tela inicial",
            subtitle = "Disponibiliza o BYD Max como launcher",
            checked = state.isHomeLauncherEnabled,
            darkTheme = darkTheme,
            onCheckedChange = onToggleHomeLauncher,
            tag = "about_home_launcher_switch",
        )
        Spacer(modifier = Modifier.height(8.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(4.dp))
        BydNavigationRow(
            title = "Escolher launcher",
            subtitle = "Alternar entre BYD Max e tela original do sistema",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFF64748B), Color(0xFF475569)),
            onClick = onChooseSystemHome,
            leadingIcon = { tint -> HomeGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
        )
    }
}

@Composable
private fun AdvancedDetailCards(
    state: SettingsUiState,
    darkTheme: Boolean,
    selectedRccFile: String,
    onOpenAdbManager: () -> Unit,
    onQueryRcc: () -> Unit,
    onRequestInstallRcc: () -> Unit,
    onRequestRollbackRcc: () -> Unit,
    onRequestRestoreCarPlay: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenEngineering: () -> Unit,
) {
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    SettingsSectionCard(
        title = "Serviço local / ADB",
        subtitle = "127.0.0.1:${state.adbPort} · ${state.adbStatusLabel}",
        darkTheme = darkTheme,
    ) {
        BydNavigationRow(
            title = "Gerenciar ADB local",
            subtitle = "Status da conexão e comandos de depuração local",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFFD97706), Color(0xFFB45309)),
            onClick = onOpenAdbManager,
            leadingIcon = { tint -> TerminalGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
        )
    }

    SettingsSectionCard(
        title = "Cluster .rcc (Marcha P)",
        subtitle = state.clusterRccStatusText,
        darkTheme = darkTheme,
    ) {
        Text(
            text = "Pasta: /sdcard/BYDMax/cluster_rcc/ · gatilho bydmax_mode.png: " +
                if (state.clusterOverlayTriggerActive) "2×1 ON" else "1×1 OFF",
            style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = "tnum"),
            color = textSecondary,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BydLocalActionButton(
                text = "Consultar 1001/4",
                height = 46.dp,
                enabled = !state.clusterRccBusy,
                darkTheme = darkTheme,
                onClick = onQueryRcc,
                leadingIcon = { tint -> SearchGlyph(tint = tint, modifier = Modifier.size(17.dp)) },
                modifier = Modifier.weight(1f),
            )
            BydLocalActionButton(
                text = "Instalar .rcc",
                height = 46.dp,
                enabled = !state.clusterRccBusy,
                darkTheme = darkTheme,
                onClick = onRequestInstallRcc,
                leadingIcon = { tint -> DownloadGlyph(tint = tint, modifier = Modifier.size(17.dp)) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        BydDestructiveActionButton(
            text = "Restaurar OEM",
            height = 46.dp,
            enabled = !state.clusterRccBusy,
            darkTheme = darkTheme,
            onClick = onRequestRollbackRcc,
            leadingIcon = { tint -> RestoreGlyph(tint = tint, modifier = Modifier.size(17.dp)) },
            modifier = Modifier.fillMaxWidth().testTag("advanced_rcc_restore_oem"),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Pacote selecionado: $selectedRccFile (cmdId=5 controlado).",
            style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
            color = textSecondary,
        )
    }

    SettingsSectionCard(
        title = "CarPlay original (carplayserv)",
        subtitle = "Protege com.byd.carplay.ui com ciclo BT de 3 s",
        darkTheme = darkTheme,
    ) {
        BydDestructiveActionButton(
            text = "Restaurar CarPlay original",
            height = 46.dp,
            enabled = !state.carPlayBusy,
            darkTheme = darkTheme,
            onClick = onRequestRestoreCarPlay,
            leadingIcon = { tint -> RestoreGlyph(tint = tint, modifier = Modifier.size(17.dp)) },
            modifier = Modifier.fillMaxWidth().testTag("advanced_carplay_restore_original"),
        )
    }

    SettingsSectionCard(
        title = "Diagnósticos e logs",
        subtitle = "Coleta técnica e auditoria de sinais da central",
        darkTheme = darkTheme,
    ) {
        BydNavigationRow(
            title = "Diagnóstico DiLink",
            subtitle = "Sinais do veículo, telas detectadas e permissões locais",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFF0EA5E9), Color(0xFF2563EB)),
            onClick = onOpenDiagnostics,
            leadingIcon = { tint -> ActivityGlyph(tint = tint, modifier = Modifier.size(18.dp)) },
        )
        Spacer(modifier = Modifier.height(4.dp))
        BydHairlineDivider(darkTheme = darkTheme)
        Spacer(modifier = Modifier.height(4.dp))
        BydNavigationRow(
            title = "Engenharia",
            subtitle = "Logs técnicos e ferramentas internas de verificação",
            darkTheme = darkTheme,
            iconContainerGradient = listOf(Color(0xFFD97706), Color(0xFFB45309)),
            onClick = onOpenEngineering,
            leadingIcon = { tint -> SettingsCategoryIcon(SettingsCategory.ADVANCED, tint = tint, modifier = Modifier.size(18.dp)) },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(if (compact) 16.dp else 20.dp),
        darkTheme = darkTheme,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = if (headerAction != null) 12.dp else 0.dp)) {
                Text(
                    text = title,
                    style = DashboardTypography.SectionTitle,
                    color = textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(if (compact) 2.dp else 3.dp))
                Text(
                    text = subtitle,
                    style = DashboardTypography.BodySecondary.copy(
                        fontSize = 14.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            headerAction?.invoke()
        }
        Spacer(modifier = Modifier.height(if (compact) 12.dp else 16.dp))
        content()
    }
}

@Composable
private fun PlayGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.14f)
            lineTo(w * 0.86f, h * 0.50f)
            lineTo(w * 0.24f, h * 0.86f)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
private fun StopGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
            size = Size(size.width * 0.64f, size.height * 0.64f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
        )
    }
}

@Composable
private fun SlidersGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val ys = listOf(0.25f, 0.50f, 0.75f)
        val knobs = listOf(0.65f, 0.35f, 0.72f)
        ys.forEachIndexed { i, yf ->
            val y = h * yf
            val kx = w * knobs[i]
            drawLine(color = tint, start = Offset(w * 0.12f, y), end = Offset(w * 0.88f, y), strokeWidth = stroke, cap = StrokeCap.Round)
            drawCircle(color = tint, radius = stroke * 1.15f, center = Offset(kx, y))
        }
    }
}

@Composable
private fun RestoreGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.9.dp.toPx()
        drawArc(
            color = tint,
            startAngle = -35f,
            sweepAngle = 275f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(w * 0.68f, h * 0.68f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        val arrow = Path().apply {
            moveTo(w * 0.12f, h * 0.24f)
            lineTo(w * 0.16f, h * 0.48f)
            lineTo(w * 0.40f, h * 0.42f)
        }
        drawPath(arrow, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun SearchGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.9.dp.toPx()
        drawCircle(color = tint, radius = w * 0.28f, center = Offset(w * 0.42f, h * 0.42f), style = Stroke(width = stroke))
        drawLine(color = tint, start = Offset(w * 0.63f, h * 0.63f), end = Offset(w * 0.86f, h * 0.86f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun DownloadGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.9.dp.toPx()
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.14f), end = Offset(w * 0.50f, h * 0.66f), strokeWidth = stroke, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.30f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.70f, h * 0.48f)
        }
        drawPath(head, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color = tint, start = Offset(w * 0.18f, h * 0.84f), end = Offset(w * 0.82f, h * 0.84f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun SparklesGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val star = Path().apply {
            moveTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.60f, h * 0.40f)
            lineTo(w * 0.88f, h * 0.50f)
            lineTo(w * 0.60f, h * 0.60f)
            lineTo(w * 0.50f, h * 0.88f)
            lineTo(w * 0.40f, h * 0.60f)
            lineTo(w * 0.12f, h * 0.50f)
            lineTo(w * 0.40f, h * 0.40f)
            close()
        }
        drawPath(star, color = tint, style = Stroke(width = 1.7.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
private fun HomeGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val roof = Path().apply {
            moveTo(w * 0.14f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.86f, h * 0.48f)
        }
        drawPath(roof, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val body = Path().apply {
            moveTo(w * 0.24f, h * 0.44f)
            lineTo(w * 0.24f, h * 0.84f)
            lineTo(w * 0.76f, h * 0.84f)
            lineTo(w * 0.76f, h * 0.44f)
        }
        drawPath(body, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun TerminalGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.9.dp.toPx()
        val chevron = Path().apply {
            moveTo(w * 0.18f, h * 0.26f)
            lineTo(w * 0.46f, h * 0.50f)
            lineTo(w * 0.18f, h * 0.74f)
        }
        drawPath(chevron, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color = tint, start = Offset(w * 0.52f, h * 0.74f), end = Offset(w * 0.84f, h * 0.74f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun ActivityGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pulse = Path().apply {
            moveTo(w * 0.10f, h * 0.52f)
            lineTo(w * 0.30f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.22f)
            lineTo(w * 0.58f, h * 0.78f)
            lineTo(w * 0.70f, h * 0.52f)
            lineTo(w * 0.90f, h * 0.52f)
        }
        drawPath(pulse, color = tint, style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun LayersGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.7.dp.toPx()
        val top = Path().apply {
            moveTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.86f, h * 0.34f)
            lineTo(w * 0.50f, h * 0.52f)
            lineTo(w * 0.14f, h * 0.34f)
            close()
        }
        drawPath(top, color = tint, style = Stroke(width = stroke, join = StrokeJoin.Round))
        val mid = Path().apply {
            moveTo(w * 0.16f, h * 0.54f)
            lineTo(w * 0.50f, h * 0.70f)
            lineTo(w * 0.84f, h * 0.54f)
        }
        drawPath(mid, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val bot = Path().apply {
            moveTo(w * 0.16f, h * 0.72f)
            lineTo(w * 0.50f, h * 0.86f)
            lineTo(w * 0.84f, h * 0.72f)
        }
        drawPath(bot, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun GridDotsGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = w * 0.28f
        val coords = listOf(0.16f, 0.56f)
        coords.forEach { x ->
            coords.forEach { y ->
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * x, h * y),
                    size = Size(s, s),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun BackArrowIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.62f, h * 0.20f)
            lineTo(w * 0.28f, h * 0.50f)
            lineTo(w * 0.62f, h * 0.80f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.32f, h * 0.50f),
            end = Offset(w * 0.84f, h * 0.50f),
            strokeWidth = 2.4.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun GalleryGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.75.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.16f),
            size = Size(w * 0.80f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = stroke),
        )
        drawCircle(
            color = tint,
            radius = w * 0.08f,
            center = Offset(w * 0.33f, h * 0.38f),
        )
        val mountain = Path().apply {
            moveTo(w * 0.14f, h * 0.74f)
            lineTo(w * 0.42f, h * 0.52f)
            lineTo(w * 0.60f, h * 0.66f)
            lineTo(w * 0.74f, h * 0.48f)
            lineTo(w * 0.88f, h * 0.68f)
        }
        drawPath(
            path = mountain,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun SettingsCategoryIcon(
    category: SettingsCategory,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val lineStyle = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (category) {
            SettingsCategory.APPEARANCE -> {
                val handle = Path().apply {
                    moveTo(w * 0.82f, h * 0.18f)
                    lineTo(w * 0.48f, h * 0.52f)
                }
                drawPath(handle, color = tint, style = Stroke(width = stroke * 1.25f, cap = StrokeCap.Round))
                drawLine(
                    color = tint,
                    start = Offset(w * 0.41f, h * 0.46f),
                    end = Offset(w * 0.54f, h * 0.59f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                val bristles = Path().apply {
                    moveTo(w * 0.42f, h * 0.53f)
                    cubicTo(w * 0.28f, h * 0.55f, w * 0.24f, h * 0.68f, w * 0.16f, h * 0.82f)
                    cubicTo(w * 0.30f, h * 0.82f, w * 0.45f, h * 0.74f, w * 0.48f, h * 0.59f)
                    close()
                }
                drawPath(bristles, color = tint, style = lineStyle)
            }
            SettingsCategory.DISPLAY -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.50f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = lineStyle,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.68f),
                    end = Offset(w * 0.50f, h * 0.83f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.31f, h * 0.83f),
                    end = Offset(w * 0.69f, h * 0.83f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            SettingsCategory.CLUSTER -> {
                val arcSize = minOf(w, h) * 0.76f
                val left = (w - arcSize) / 2f
                val top = h * 0.20f
                drawArc(
                    color = tint,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = Offset(left, top),
                    size = Size(arcSize, arcSize),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                val cx = w * 0.50f
                val cy = top + arcSize * 0.52f
                drawLine(
                    color = tint,
                    start = Offset(cx, cy),
                    end = Offset(cx + arcSize * 0.26f, cy - arcSize * 0.22f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawCircle(color = tint, radius = stroke * 0.95f, center = Offset(cx, cy))
            }
            SettingsCategory.CARPLAY -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.26f, h * 0.11f),
                    size = Size(w * 0.48f, h * 0.78f),
                    cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                    style = lineStyle,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.43f, h * 0.22f),
                    end = Offset(w * 0.57f, h * 0.22f),
                    strokeWidth = stroke * 0.85f,
                    cap = StrokeCap.Round,
                )
                drawCircle(color = tint, radius = stroke * 0.7f, center = Offset(w * 0.50f, h * 0.77f))
            }
            SettingsCategory.ABOUT -> {
                drawCircle(
                    color = tint,
                    radius = minOf(w, h) * 0.39f,
                    center = Offset(w * 0.50f, h * 0.50f),
                    style = lineStyle,
                )
                drawCircle(
                    color = tint,
                    radius = stroke * 0.72f,
                    center = Offset(w * 0.50f, h * 0.31f),
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.46f),
                    end = Offset(w * 0.50f, h * 0.70f),
                    strokeWidth = stroke * 1.05f,
                    cap = StrokeCap.Round,
                )
            }
            SettingsCategory.ADVANCED -> {
                val wrench = Path().apply {
                    moveTo(w * 0.62f, h * 0.17f)
                    cubicTo(w * 0.52f, h * 0.19f, w * 0.48f, h * 0.30f, w * 0.53f, h * 0.39f)
                    lineTo(w * 0.19f, h * 0.73f)
                    cubicTo(w * 0.14f, h * 0.78f, w * 0.22f, h * 0.86f, w * 0.27f, h * 0.81f)
                    lineTo(w * 0.61f, h * 0.47f)
                    cubicTo(w * 0.70f, h * 0.52f, w * 0.81f, h * 0.48f, w * 0.83f, h * 0.38f)
                    lineTo(w * 0.73f, h * 0.35f)
                    lineTo(w * 0.65f, h * 0.27f)
                    close()
                }
                drawPath(wrench, color = tint, style = lineStyle)
            }
        }
    }
}

@BydCentralPreviews
@Composable
private fun SettingsScreenPreview() {
    val isDark = resolvePreviewDarkMode(LocalConfiguration.current.uiMode)
    val preset = if (isDark) BydWallpaperPreset.AURORA else BydWallpaperPreset.COSTA
    DashboardPreviewTheme(dark = isDark, glassLevel = BydGlassLevel.STANDARD) {
        SettingsScreen(
            state = sampleSettingsState(
                category = SettingsCategory.APPEARANCE,
                themeMode = if (isDark) BydThemeMode.NIGHT_OLED else BydThemeMode.DAY,
                glassLevel = BydGlassLevel.STANDARD,
                preset = preset,
            ),
            wallpaperPainter = preset.drawableRes?.let { painterResource(it) },
            onBack = {},
            onSelectCategory = {},
            onSelectThemeMode = {},
            onSelectGlassLevel = {},
            onSelectWallpaperPreset = {},
            onPickCustomWallpaper = {},
            onToggleBlurInnerScreens = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(
    name = "Comparar 12.8 Dark",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@androidx.compose.ui.tooling.preview.Preview(
    name = "Comparar 12.8 Light",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Composable
private fun SettingsGlassComparePreview(
    @androidx.compose.ui.tooling.preview.PreviewParameter(GlassLevelPreviewProvider::class)
    glassLevel: BydGlassLevel,
) {
    val isDark = resolvePreviewDarkMode(LocalConfiguration.current.uiMode)
    val preset = BydWallpaperPreset.COSTA
    DashboardPreviewTheme(dark = isDark, glassLevel = glassLevel) {
        SettingsScreen(
            state = sampleSettingsState(
                category = SettingsCategory.APPEARANCE,
                themeMode = if (isDark) BydThemeMode.NIGHT_OLED else BydThemeMode.DAY,
                glassLevel = glassLevel,
                preset = preset,
            ),
            wallpaperPainter = preset.drawableRes?.let { painterResource(it) },
            onBack = {},
            onSelectCategory = {},
            onSelectThemeMode = {},
            onSelectGlassLevel = {},
            onSelectWallpaperPreset = {},
            onPickCustomWallpaper = {},
            onToggleBlurInnerScreens = {},
        )
    }
}

private class GlassLevelPreviewProvider :
    androidx.compose.ui.tooling.preview.PreviewParameterProvider<BydGlassLevel> {
    override val values: Sequence<BydGlassLevel> =
        sequenceOf(BydGlassLevel.STANDARD, BydGlassLevel.GLASS)

    override fun getDisplayName(index: Int): String =
        if (index == 0) "Padrao" else "Vidro"
}

private class OtherTabsPreviewProvider :
    androidx.compose.ui.tooling.preview.PreviewParameterProvider<SettingsCategory> {
    override val values: Sequence<SettingsCategory> = sequenceOf(
        SettingsCategory.DISPLAY,
        SettingsCategory.CLUSTER,
        SettingsCategory.CARPLAY,
        SettingsCategory.ABOUT,
    )

    override fun getDisplayName(index: Int): String = when (index) {
        0 -> "Tela"
        1 -> "Cluster"
        2 -> "CarPlay"
        else -> "Sobre"
    }
}

@androidx.compose.ui.tooling.preview.Preview(
    name = "Outras Abas 12.8 Dark",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@androidx.compose.ui.tooling.preview.Preview(
    name = "Outras Abas 12.8 Light",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Composable
private fun SettingsOtherTabsPreview(
    @androidx.compose.ui.tooling.preview.PreviewParameter(OtherTabsPreviewProvider::class)
    category: SettingsCategory,
) {
    val isDark = resolvePreviewDarkMode(LocalConfiguration.current.uiMode)
    val preset = BydWallpaperPreset.COSTA
    DashboardPreviewTheme(dark = isDark, glassLevel = BydGlassLevel.GLASS) {
        SettingsScreen(
            state = sampleSettingsState(
                category = category,
                themeMode = if (isDark) BydThemeMode.NIGHT_OLED else BydThemeMode.DAY,
                glassLevel = BydGlassLevel.GLASS,
                preset = preset,
            ),
            wallpaperPainter = preset.drawableRes?.let { painterResource(it) },
            onBack = {},
            onSelectCategory = {},
            onSelectThemeMode = {},
            onSelectGlassLevel = {},
            onSelectWallpaperPreset = {},
            onPickCustomWallpaper = {},
            onToggleBlurInnerScreens = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(
    name = "Settings 12.8 Avançado Dark",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@androidx.compose.ui.tooling.preview.Preview(
    name = "Settings 12.8 Avançado Light",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Composable
private fun SettingsAdvancedPreview() {
    val isDark = resolvePreviewDarkMode(LocalConfiguration.current.uiMode)
    val preset = BydWallpaperPreset.ESTUDIO
    DashboardPreviewTheme(dark = isDark, glassLevel = BydGlassLevel.STANDARD) {
        SettingsScreen(
            state = sampleSettingsState(
                category = SettingsCategory.ADVANCED,
                themeMode = if (isDark) BydThemeMode.NIGHT_OLED else BydThemeMode.DAY,
                preset = preset,
            ),
            wallpaperPainter = preset.drawableRes?.let { painterResource(it) },
            onBack = {},
            onSelectCategory = {},
            onSelectThemeMode = {},
            onSelectGlassLevel = {},
            onSelectWallpaperPreset = {},
            onPickCustomWallpaper = {},
            onToggleBlurInnerScreens = {},
        )
    }
}
