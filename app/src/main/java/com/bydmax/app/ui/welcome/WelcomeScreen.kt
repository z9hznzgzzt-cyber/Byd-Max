package com.bydmax.app.ui.welcome

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.BydCentralPreviews
import com.bydmax.app.ui.theme.BydMotion
import com.bydmax.app.ui.theme.BydUiSpecColors
import com.bydmax.app.ui.theme.BydWallpaperBackdrop
import com.bydmax.app.ui.theme.BydWindowSizeClass
import com.bydmax.app.ui.theme.DashboardPreviewTheme
import com.bydmax.app.ui.theme.DashboardTypography
import com.bydmax.app.ui.theme.GlassCard
import com.bydmax.app.ui.theme.LocalBydWindowMetrics
import com.bydmax.app.ui.theme.coloredAmbientGlow
import com.bydmax.app.ui.theme.tactilePressScale

/**
 * Tela cheia "Bem-vindo ao BYD Max" (`UI_SPEC.md` §7.8), substituindo o antigo pop-up.
 * Exibida automaticamente uma vez após atualizar `versionCode` e reabrível em `Configurações → Sobre`.
 */
@Composable
fun WelcomeScreen(
    entry: ReleaseNotesEntry = ReleaseNotesCatalog.current,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    wallpaperBitmap: ImageBitmap? = null,
    wallpaperPainter: Painter? = null,
    gradientColors: List<Color>? = null,
    darkTheme: Boolean = !MaterialTheme.colors.isLight,
) {
    val metrics = LocalBydWindowMetrics.current
    val isPortrait = metrics.isPortrait
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    val outerHorizontalPadding = when {
        isPortrait -> 24.dp
        metrics.sizeClass == BydWindowSizeClass.Compact -> 24.dp
        metrics.sizeClass == BydWindowSizeClass.Wide -> 48.dp
        else -> 32.dp
    }
    val outerVerticalPadding = if (metrics.sizeClass == BydWindowSizeClass.Compact && !isPortrait) 20.dp else 28.dp
    val maxContentWidth = when (metrics.sizeClass) {
        BydWindowSizeClass.Compact -> 980.dp
        BydWindowSizeClass.Regular -> 1180.dp
        BydWindowSizeClass.Wide -> 1360.dp
    }

    BydWallpaperBackdrop(
        modifier = modifier.fillMaxSize().testTag("welcome_screen"),
        darkTheme = darkTheme,
        deepBlurVeil = true,
        wallpaperBitmap = wallpaperBitmap,
        wallpaperPainter = wallpaperPainter,
        gradientColors = gradientColors,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = outerHorizontalPadding, vertical = outerVerticalPadding)
                .widthIn(max = maxContentWidth)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = entry.headline,
                    style = DashboardTypography.ScreenTitle.copy(
                        fontSize = if (metrics.sizeClass == BydWindowSizeClass.Compact && !isPortrait) 28.sp else 32.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = textPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Versão ${entry.versionName}",
                    style = DashboardTypography.BodyPrimary.copy(fontFeatureSettings = "tnum"),
                    color = textSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(if (metrics.sizeClass == BydWindowSizeClass.Compact && !isPortrait) 16.dp else 24.dp))

            val scrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (isPortrait) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        ReleaseNotesCard(
                            title = "Novidades",
                            accentColor = BydUiSpecColors.Info,
                            items = entry.newsItems,
                            darkTheme = darkTheme,
                            compact = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ReleaseNotesCard(
                            title = "O que testar",
                            accentColor = BydUiSpecColors.Positive,
                            items = entry.testItems,
                            darkTheme = darkTheme,
                            compact = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    val compact = metrics.sizeClass == BydWindowSizeClass.Compact
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        ReleaseNotesCard(
                            title = "Novidades",
                            accentColor = BydUiSpecColors.Info,
                            items = entry.newsItems,
                            darkTheme = darkTheme,
                            compact = compact,
                            modifier = Modifier.weight(1f),
                        )
                        ReleaseNotesCard(
                            title = "O que testar",
                            accentColor = BydUiSpecColors.Positive,
                            items = entry.testItems,
                            darkTheme = darkTheme,
                            compact = compact,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            WelcomeContinueButton(
                text = "Continuar",
                onClick = onContinue,
                darkTheme = darkTheme,
                modifier = Modifier.testTag("welcome_continue_button"),
            )
        }
    }
}

@Composable
private fun ReleaseNotesCard(
    title: String,
    accentColor: Color,
    items: List<String>,
    darkTheme: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    GlassCard(
        modifier = modifier,
        contentPadding = PaddingValues(if (compact) 16.dp else 20.dp),
        darkTheme = darkTheme,
        glowColor = accentColor,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .coloredAmbientGlow(color = accentColor, intensity = 0.45f, cornerRadius = 5.dp, spread = 5.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = DashboardTypography.SectionTitle,
                color = textPrimary,
            )
        }

        Spacer(modifier = Modifier.height(if (compact) 12.dp else 16.dp))

        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp)) {
            items.forEach { item ->
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = item,
                        style = if (compact) {
                            DashboardTypography.BodySecondary.copy(
                                fontSize = 15.sp,
                                lineHeight = 21.sp,
                                fontFeatureSettings = "",
                            )
                        } else {
                            DashboardTypography.BodyPrimary.copy(
                                fontSize = 16.sp,
                                lineHeight = 23.sp,
                            )
                        },
                        color = textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeContinueButton(
    text: String,
    onClick: () -> Unit,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.52f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "welcomeBtnGlow",
    )
    // Mesmo sombreamento sutil dos cards vítreos ("Novidades" e "O que testar").
    val shadowSpot = if (darkTheme) Color.Black.copy(alpha = 0.70f) else Color(0xFF0F172A).copy(alpha = 0.14f)
    val buttonBorder = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (darkTheme) 0.22f else 0.35f),
            Color.Transparent,
            Color.Black.copy(alpha = 0.12f),
        ),
    )

    Box(
        modifier = modifier
            .height(64.dp)
            .widthIn(min = 240.dp)
            .tactilePressScale(interactionSource = interactionSource)
            .coloredAmbientGlow(
                color = BydUiSpecColors.Positive,
                intensity = if (darkTheme) 0.42f else 0.30f,
                cornerRadius = 32.dp,
                spread = 16.dp,
                pressedMultiplier = glowMult,
            )
            // Pequena sombra externa ultra suave logo abaixo do botão (mesmo tamanho, bordas difusas).
            .drawBehind {
                val baseOffsetY = (if (pressed) 2.dp else 4.dp).toPx()
                val baseAlpha = (if (darkTheme) 0.15f else 0.055f) * glowMult
                for (layer in 0..2) {
                    val spread = (layer * 2.5f).dp.toPx()
                    val layerY = baseOffsetY + (layer * 0.8f).dp.toPx()
                    val layerAlpha = baseAlpha * (1f - layer * 0.28f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to (if (darkTheme) Color.Black else Color(0xFF0F172A)).copy(alpha = layerAlpha),
                            1f to Color.Transparent,
                            startY = size.height - 8.dp.toPx(),
                            endY = size.height + layerY + spread + 4.dp.toPx(),
                        ),
                        topLeft = Offset(10.dp.toPx() - spread * 0.35f, layerY),
                        size = Size(
                            width = size.width - 20.dp.toPx() + spread * 0.7f,
                            height = size.height + spread * 0.65f,
                        ),
                        cornerRadius = CornerRadius(size.height / 2f + spread * 0.35f),
                    )
                }
            }
            .shadow(
                elevation = if (pressed) 4.dp else 10.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = shadowSpot,
                spotColor = shadowSpot,
            )
            .clip(CircleShape)
            .background(BydUiSpecColors.Positive)
            .border(width = 1.dp, brush = buttonBorder, shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = DashboardTypography.AutomotiveButton.copy(fontSize = 18.sp),
            color = Color.White,
        )
    }
}

@BydCentralPreviews
@Composable
private fun WelcomeScreenPreview() {
    DashboardPreviewTheme(
        dark = com.bydmax.app.ui.theme.resolvePreviewDarkMode(
            androidx.compose.ui.platform.LocalConfiguration.current.uiMode,
        ),
    ) {
        WelcomeScreen(
            entry = ReleaseNotesCatalog.current,
            onContinue = {},
        )
    }
}
