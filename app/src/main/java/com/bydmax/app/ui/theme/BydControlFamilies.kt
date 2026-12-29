package com.bydmax.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Cores oficiais das 4 famílias de botões (`UI_SPEC.md` §7.4). */
object BydButtonColors {
    val LaunchBlue = Color(0xFF2563EB)
    val ConfirmGreen = BydUiSpecColors.Positive // #00A86B
    val DestructiveRed = BydUiSpecColors.Negative // #E53935
}

/** Linha divisória sutil (`hairline`, `1 dp`) para separar controles sem caixas cinzas aninhadas. */
@Composable
fun BydHairlineDivider(
    modifier: Modifier = Modifier,
    darkTheme: Boolean = LocalBydDarkTheme.current,
) {
    Divider(
        modifier = modifier,
        color = if (darkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f),
        thickness = 1.dp,
    )
}

/**
 * **Família 1 — Executar / Lançar agora (Ação Principal):**
 * Pílula cheia (`RoundedCornerShape(50)`), altura `44–56 dp` (`44 dp` no cabeçalho do card;
 * `52–60 dp` em destaque), preenchimento semântico (`#2563EB` ou `#00A86B`), ícone à esquerda,
 * texto branco SemiBold e glow suave. Máx. 1 por bloco; proibido usar para submenus.
 */
@Composable
fun BydPrimaryActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = BydButtonColors.LaunchBlue,
    height: Dp = 44.dp,
    enabled: Boolean = true,
    darkTheme: Boolean = LocalBydDarkTheme.current,
    leadingIcon: (@Composable (tint: Color) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.52f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "f1Glow",
    )
    val shadowSpot = if (darkTheme) Color.Black.copy(alpha = 0.60f) else accentColor.copy(alpha = 0.28f)
    val horizontalPad = if (height <= 46.dp) 18.dp else 24.dp
    val fontSize = if (height <= 46.dp) 15.sp else 16.sp

    Row(
        modifier = modifier
            .height(height)
            .tactilePressScale(interaction, enabled = enabled)
            .coloredAmbientGlow(
                color = accentColor,
                intensity = if (enabled) (if (darkTheme) 0.34f else 0.22f) else 0f,
                cornerRadius = height / 2f,
                spread = if (height <= 46.dp) 8.dp else 10.dp,
                enabled = enabled,
                pressedMultiplier = glowMult,
            )
            .shadow(
                elevation = if (pressed) 2.dp else 6.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = shadowSpot,
                spotColor = shadowSpot,
            )
            .clip(CircleShape)
            .background(if (enabled) accentColor else accentColor.copy(alpha = 0.40f))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (darkTheme) 0.20f else 0.30f),
                shape = CircleShape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon(Color.White)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = DashboardTypography.AutomotiveButton.copy(fontSize = fontSize),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * **Família 2 — Ir para outra tela / Submenu (Navegação):**
 * Linha limpa em largura total dentro do card (`>= 56 dp`), ícone em container `36 dp`
 * (`RoundedCornerShape(10 dp)`), título + subtítulo de 1 linha à esquerda e seta `›` à direita.
 */
@Composable
fun BydNavigationRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = LocalBydDarkTheme.current,
    iconTint: Color = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary,
    iconContainerColor: Color = if (darkTheme) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f),
    iconContainerGradient: List<Color>? = null,
    leadingIcon: @Composable (tint: Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .tactilePressScale(interaction, pressedScale = 0.985f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .then(
                    if (iconContainerGradient != null && iconContainerGradient.size >= 2) {
                        Modifier.background(Brush.linearGradient(iconContainerGradient))
                    } else {
                        Modifier.background(iconContainerColor)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            leadingIcon(if (iconContainerGradient != null) Color.White else iconTint)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
                color = textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BydChevronRightGlyph(tint = textSecondary.copy(alpha = 0.78f))
    }
}

/**
 * **Família 3 — Ação auxiliar local (No próprio card):**
 * Botão retangular compacto (`RoundedCornerShape(13 dp)`, `44–48 dp`), fundo `surfaceSubtle`,
 * borda `1 dp` e ícone à esquerda (ex.: *Escolher foto*, *Consultar 1001/4*).
 */
@Composable
fun BydLocalActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    enabled: Boolean = true,
    darkTheme: Boolean = LocalBydDarkTheme.current,
    leadingIcon: (@Composable (tint: Color) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val bg = if (darkTheme) {
        BydUiSpecColors.DarkSubtle.copy(alpha = 0.90f)
    } else {
        BydUiSpecColors.LightSubtle.copy(alpha = 0.62f)
    }
    val border = if (darkTheme) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val effectiveTint = if (enabled) textPrimary else textPrimary.copy(alpha = 0.45f)

    Row(
        modifier = modifier
            .height(height)
            .tactilePressScale(interaction, enabled = enabled)
            .clip(RoundedCornerShape(13.dp))
            .background(if (enabled) bg else bg.copy(alpha = 0.45f))
            .border(1.dp, border, RoundedCornerShape(13.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon(effectiveTint)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = DashboardTypography.AutomotiveButton.copy(fontSize = 15.sp),
            color = effectiveTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * **Família 4 — Parar / Restaurar / Destrutivo:**
 * Vermelho suave (`#E53935` @ `14–18%`), borda vermelha sutil e ícone/texto `#E53935`.
 * Vermelho sólido (`solid = true`) apenas no botão final de confirmação dentro do modal.
 */
@Composable
fun BydDestructiveActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    enabled: Boolean = true,
    solid: Boolean = false,
    darkTheme: Boolean = LocalBydDarkTheme.current,
    leadingIcon: (@Composable (tint: Color) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val bg = when {
        solid -> BydButtonColors.DestructiveRed
        darkTheme -> BydButtonColors.DestructiveRed.copy(alpha = 0.17f)
        else -> BydButtonColors.DestructiveRed.copy(alpha = 0.14f)
    }
    val border = if (solid) {
        Color.White.copy(alpha = 0.18f)
    } else {
        BydButtonColors.DestructiveRed.copy(alpha = if (darkTheme) 0.42f else 0.30f)
    }
    val contentTint = if (solid) {
        Color.White
    } else if (enabled) {
        BydButtonColors.DestructiveRed
    } else {
        BydButtonColors.DestructiveRed.copy(alpha = 0.45f)
    }

    Row(
        modifier = modifier
            .height(height)
            .tactilePressScale(interaction, enabled = enabled)
            .clip(RoundedCornerShape(13.dp))
            .background(if (enabled) bg else bg.copy(alpha = 0.45f))
            .border(1.dp, border, RoundedCornerShape(13.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon(contentTint)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = DashboardTypography.AutomotiveButton.copy(fontSize = 15.sp),
            color = contentTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * **Cartão Selecionável (2–4 modos ricos):**
 * Anel azul `2 dp` (`#2B82F6`), glow suave e ícone de check circular no canto superior direito.
 */
@Composable
fun BydSelectableCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = LocalBydDarkTheme.current,
    compact: Boolean = false,
    showCheckBadge: Boolean = true,
    accentColor: Color = BydUiSpecColors.Info,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glowMult by animateFloatAsState(
        targetValue = if (pressed) 0.52f else 1f,
        animationSpec = tween(if (pressed) BydMotion.PRESS_DOWN_MS else BydMotion.PRESS_RETURN_MS),
        label = "selectableCardGlow",
    )
    val surfaceBg = if (darkTheme) {
        Color(0xFF1A1F28).copy(alpha = 0.72f)
    } else {
        Color(0xFFF6F8FB).copy(alpha = 0.85f)
    }
    val borderColor = if (selected) {
        accentColor
    } else if (darkTheme) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }
    val cardShape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .tactilePressScale(interaction)
            .coloredAmbientGlow(
                color = accentColor,
                intensity = if (selected) (if (darkTheme) 0.30f else 0.20f) else 0f,
                cornerRadius = 18.dp,
                spread = 10.dp,
                enabled = selected,
                pressedMultiplier = glowMult,
            )
            .clip(cardShape)
            .background(surfaceBg)
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = cardShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 10.dp else 12.dp),
            content = content,
        )
        if (selected && showCheckBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (compact) 8.dp else 10.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center,
            ) {
                BydCheckGlyph(tint = Color.White)
            }
        }
    }
}

/**
 * **Seletor Segmentado compacto (`~248 dp`):**
 * Trilha suave sem borda dura + cápsula ativa elevada (branca no Dia / grafite elevado na Noite).
 */
@Composable
fun <T> BydCompactSegmentedControl(
    items: List<T>,
    selected: T,
    labelOf: (T) -> String,
    tagOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = LocalBydDarkTheme.current,
) {
    val trackBg = if (darkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    val pillActiveBg = if (darkTheme) Color(0xFF2D3542) else Color.White
    val textActive = if (darkTheme) Color.White else BydUiSpecColors.LightTextPrimary
    val textInactive = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary

    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(CircleShape)
            .background(trackBg)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val isSelected = item == selected
            val interaction = remember { MutableInteractionSource() }
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) pillActiveBg else Color.Transparent,
                animationSpec = tween(BydMotion.STATE_TRANSITION_MS),
                label = "compactSegBg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .height(42.dp)
                    .tactilePressScale(interaction)
                    .then(
                        if (isSelected) {
                            Modifier.shadow(
                                elevation = if (darkTheme) 4.dp else 6.dp,
                                shape = CircleShape,
                                clip = false,
                                ambientColor = if (darkTheme) Color.Black.copy(alpha = 0.55f) else Color(0xFF0F172A).copy(alpha = 0.14f),
                                spotColor = if (darkTheme) Color.Black.copy(alpha = 0.55f) else Color(0xFF0F172A).copy(alpha = 0.14f),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clip(CircleShape)
                    .background(bgColor)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onSelect(item) },
                    )
                    .padding(horizontal = 8.dp)
                    .testTag(tagOf(item)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labelOf(item),
                    style = DashboardTypography.AutomotiveButton.copy(
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (isSelected) textActive else textInactive,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * **Switch `#00A86B` direto no card** (sem caixas cinzas aninhadas).
 */
@Composable
fun BydSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = LocalBydDarkTheme.current,
) {
    val textPrimary = if (darkTheme) BydUiSpecColors.DarkTextPrimary else BydUiSpecColors.LightTextPrimary
    val textSecondary = if (darkTheme) BydUiSpecColors.DarkTextSecondary else BydUiSpecColors.LightTextSecondary
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) },
            )
            .padding(vertical = 6.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                text = title,
                style = DashboardTypography.BodyPrimary.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = DashboardTypography.BodySecondary.copy(fontSize = 14.sp, fontFeatureSettings = ""),
                color = textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = BydButtonColors.ConfirmGreen,
                checkedTrackAlpha = 1f,
                uncheckedThumbColor = if (darkTheme) Color(0xFF9CA3AF) else Color.White,
                uncheckedTrackColor = if (darkTheme) Color(0xFF374151) else Color(0xFFCBD5E1),
                uncheckedTrackAlpha = 1f,
            ),
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
fun BydCheckGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(11.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.78f)
            lineTo(w * 0.84f, h * 0.24f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun BydChevronRightGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.36f, h * 0.22f)
            lineTo(w * 0.66f, h * 0.50f)
            lineTo(w * 0.36f, h * 0.78f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
