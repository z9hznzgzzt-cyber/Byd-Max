package com.bydmax.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Constantes de animação do `UI_SPEC.md` §6 (curtas, sem bounce, sempre interrompíveis). */
object BydMotion {
    const val PRESS_DOWN_MS = 110
    const val PRESS_RETURN_MS = 160
    const val STATE_TRANSITION_MS = 180
    const val SCREEN_TRANSITION_MS = 210
    const val PRESSED_SCALE = 0.96f
}

/**
 * Micro-animação tátil de "afundar" ao pressionar (`1.0f -> 0.96f` em `110 ms`,
 * retorno interrompível em `160 ms`), reduzindo levemente escala e elevação/sombra na fase de draw.
 */
fun Modifier.tactilePressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = BydMotion.PRESSED_SCALE,
    baseElevation: Dp = 0.dp,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val targetFraction = if (pressed && enabled) 1f else 0f
    val pressFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(
            durationMillis = if (targetFraction > 0f) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS,
            easing = FastOutSlowInEasing,
        ),
        label = "tactilePressFraction",
    )
    graphicsLayer {
        val scale = 1f - (1f - pressedScale) * pressFraction
        scaleX = scale
        scaleY = scale
        if (baseElevation > 0.dp) {
            shadowElevation = (baseElevation * (1f - 0.45f * pressFraction)).toPx()
        }
    }
}

/**
 * Reflexo colorido difuso leve (60 fps em DiLink 3.0) via `drawBehind` + `Brush.radialGradient`,
 * sem `RenderEffect` ou blur dinâmico por botão.
 */
fun Modifier.coloredAmbientGlow(
    color: Color,
    intensity: Float = 0.34f,
    cornerRadius: Dp = 28.dp,
    spread: Dp = 12.dp,
    enabled: Boolean = true,
    pressedMultiplier: Float = 1f,
): Modifier = this.drawBehind {
    if (!enabled || color.alpha <= 0f || intensity <= 0f) return@drawBehind
    val effectiveAlpha = (intensity * pressedMultiplier).coerceIn(0f, 0.45f)
    val spreadPx = spread.toPx()
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = (maxOf(size.width, size.height) / 2f) + spreadPx
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = effectiveAlpha),
            0.55f to color.copy(alpha = effectiveAlpha * 0.28f),
            1f to Color.Transparent,
            center = Offset(cx, cy),
            radius = radius,
        ),
        radius = radius,
        center = Offset(cx, cy),
    )
}

/**
 * Card vítreo com profundidade por camadas tonais (`UI_SPEC.md` §2.4):
 * - **Dia:** branco translúcido com sombra suave e borda especular `1.dp` no topo.
 * - **Noite OLED:** grafite translúcido (`#12161C`) sobre `#000000` com elevação tonal sutil.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = DashboardShapes.UiSpecCardShape,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    glowColor: Color? = null,
    darkTheme: Boolean = !MaterialTheme.colors.isLight,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glassLevel = LocalBydGlassLevel.current
    val cardAlpha = if (darkTheme) glassLevel.cardAlphaNight else glassLevel.cardAlphaDay
    val surfaceColor = if (darkTheme) {
        BydUiSpecColors.DarkElevated.copy(alpha = cardAlpha)
    } else {
        BydUiSpecColors.LightElevated.copy(alpha = cardAlpha)
    }
    val topSpecColor = if (darkTheme) {
        Color.White.copy(alpha = (0.16f + glassLevel.specBorderBoost).coerceAtMost(0.45f))
    } else {
        Color.White.copy(alpha = (0.96f + glassLevel.specBorderBoost).coerceAtMost(1f))
    }
    val midSpecColor = if (darkTheme) {
        Color.White.copy(alpha = (0.06f + glassLevel.specBorderBoost * 0.45f).coerceAtMost(0.24f))
    } else {
        Color.White.copy(alpha = (0.42f + glassLevel.specBorderBoost * 0.9f).coerceAtMost(0.85f))
    }
    val bottomSpecColor = if (darkTheme) {
        Color.White.copy(alpha = (0.03f + glassLevel.specBorderBoost * 0.35f).coerceAtMost(0.16f))
    } else {
        Color(0xFFCBD5E1).copy(alpha = 0.36f)
    }
    val elevation = if (darkTheme) 8.dp else 10.dp
    val shadowSpot = if (darkTheme) Color.Black.copy(alpha = 0.70f) else Color(0xFF0F172A).copy(alpha = 0.14f)
    val borderBrush = remember(darkTheme, glassLevel) {
        Brush.verticalGradient(
            0f to topSpecColor,
            0.35f to midSpecColor,
            1f to bottomSpecColor,
        )
    }

    val glowModifier = if (glowColor != null) {
        Modifier.coloredAmbientGlow(color = glowColor, intensity = if (darkTheme) 0.22f else 0.16f, cornerRadius = 24.dp, spread = 14.dp)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(glowModifier)
            .shadow(
                elevation = elevation,
                shape = shape,
                clip = false,
                ambientColor = shadowSpot,
                spotColor = shadowSpot,
            )
            .clip(shape)
            .background(surfaceColor)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Mini-tile interno com diferença tonal leve em relação ao [GlassCard] (`UI_SPEC.md` §2.4).
 * Quando [onClick] é informado, aplica `tactilePressScale` e alvo mínimo seguro (`56.dp`).
 */
@Composable
fun InnerSurfaceTile(
    modifier: Modifier = Modifier,
    shape: Shape = DashboardShapes.TileShape,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    darkTheme: Boolean = !MaterialTheme.colors.isLight,
    accentGlow: Color? = null,
    onClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.CenterStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val glassLevel = LocalBydGlassLevel.current
    val fill = if (darkTheme) {
        BydUiSpecColors.DarkSubtle.copy(alpha = glassLevel.tileAlphaNight)
    } else {
        BydUiSpecColors.LightCanvas.copy(alpha = glassLevel.tileAlphaDay)
    }
    val borderBrush = remember(darkTheme, glassLevel) {
        Brush.verticalGradient(
            listOf(
                if (darkTheme) Color.White.copy(alpha = (0.10f + glassLevel.specBorderBoost * 0.6f).coerceAtMost(0.28f))
                else Color.White.copy(alpha = 0.92f),
                if (darkTheme) Color.White.copy(alpha = (0.02f + glassLevel.specBorderBoost * 0.3f).coerceAtMost(0.12f))
                else BydUiSpecColors.LightDivider.copy(alpha = 0.70f),
            ),
        )
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.58f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "tileGlowMult",
    )

    val interactiveModifier = if (onClick != null) {
        Modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 56.dp)
            .tactilePressScale(interactionSource = interactionSource)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
    } else {
        Modifier.clip(shape)
    }

    Box(
        modifier = modifier
            .then(
                if (accentGlow != null) {
                    Modifier.coloredAmbientGlow(
                        color = accentGlow,
                        intensity = if (darkTheme) 0.24f else 0.16f,
                        cornerRadius = 16.dp,
                        spread = 8.dp,
                        pressedMultiplier = glowMult,
                    )
                } else {
                    Modifier
                },
            )
            .then(interactiveModifier)
            .background(fill)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .padding(contentPadding),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/**
 * Cápsula flutuante `CircleShape` para a barra de tarefas inferior modular em 3 cápsulas.
 */
@Composable
fun GlassCapsule(
    modifier: Modifier = Modifier,
    darkTheme: Boolean = !MaterialTheme.colors.isLight,
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val glassLevel = LocalBydGlassLevel.current
    val bg = if (darkTheme) {
        Color(0xFF1A1F28).copy(alpha = glassLevel.capsuleAlphaNight)
    } else {
        Color.White.copy(alpha = glassLevel.capsuleAlphaDay)
    }
    val borderBrush = remember(darkTheme, glassLevel) {
        Brush.verticalGradient(
            listOf(
                if (darkTheme) Color.White.copy(alpha = (0.22f + glassLevel.specBorderBoost * 0.8f).coerceAtMost(0.45f))
                else Color.White.copy(alpha = 0.98f),
                if (darkTheme) Color.White.copy(alpha = (0.08f + glassLevel.specBorderBoost * 0.4f).coerceAtMost(0.22f))
                else Color(0xFF94A3B8).copy(alpha = 0.32f),
            ),
        )
    }
    val shadowColor = if (darkTheme) Color.Black.copy(alpha = 0.72f) else Color(0xFF0F172A).copy(alpha = 0.16f)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (darkTheme) 10.dp else 12.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            )
            .clip(CircleShape)
            .background(bg)
            .border(width = 1.dp, brush = borderBrush, shape = CircleShape)
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Camada de plano de fundo unificada (`UI_SPEC.md` §2.2):
 * renderiza Estúdio Limpo, gradiente opcional (Oceano/Crepúsculo) ou bitmap pré-borrado em cache
 * + véu translúcido guiado pelo tema — zero blur dinâmico por frame (60 fps).
 */
@Composable
fun BydWallpaperBackdrop(
    modifier: Modifier = Modifier,
    darkTheme: Boolean = !MaterialTheme.colors.isLight,
    deepBlurVeil: Boolean = false,
    wallpaperBitmap: ImageBitmap? = null,
    wallpaperPainter: Painter? = null,
    gradientColors: List<Color>? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val glassLevel = LocalBydGlassLevel.current
    val baseColor = if (darkTheme) BydUiSpecColors.DarkCanvas else BydUiSpecColors.LightCanvas
    val veilAlpha = when {
        darkTheme && deepBlurVeil -> glassLevel.deepVeilAlphaNight
        darkTheme -> glassLevel.homeVeilAlphaNight
        deepBlurVeil -> glassLevel.deepVeilAlphaDay
        else -> glassLevel.homeVeilAlphaDay
    }
    val veilColor = (if (darkTheme) Color.Black else BydUiSpecColors.LightCanvas).copy(alpha = veilAlpha)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor),
    ) {
        when {
            wallpaperBitmap != null -> {
                Image(
                    bitmap = wallpaperBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(modifier = Modifier.fillMaxSize().background(veilColor))
            }
            wallpaperPainter != null -> {
                Image(
                    painter = wallpaperPainter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(modifier = Modifier.fillMaxSize().background(veilColor))
            }
            gradientColors != null && gradientColors.size >= 2 -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(colors = gradientColors)),
                )
                if (deepBlurVeil) {
                    Box(modifier = Modifier.fillMaxSize().background(veilColor.copy(alpha = 0.25f)))
                }
            }
            else -> {
                // Estúdio / Puro sólido sem textura pesada (60 fps).
            }
        }
        content()
    }
}
