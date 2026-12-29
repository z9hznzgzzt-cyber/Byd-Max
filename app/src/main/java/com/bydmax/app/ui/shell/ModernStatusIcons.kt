package com.bydmax.app.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Ícones modernos minimalistas em Canvas (sem warnings de locale em XML vetorial)
 * para a barra superior limpa do shell v0.8.0.
 */

@Composable
fun ModernWifiIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    signalLevel: Int = 3,
    description: String = "Wi-Fi",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val dotY = h * 0.80f
        val stroke = w * 0.10f
        val dimTint = tint.copy(alpha = 0.24f)
        val clamped = signalLevel.coerceIn(0, 3)

        // 3 arcos concêntricos ancorados exatamente no ponto base (proporção moderna iOS/Android 15).
        val radii = floatArrayOf(w * 0.24f, w * 0.42f, w * 0.60f)
        for (i in radii.indices) {
            val r = radii[i]
            val active = clamped >= (i + 1)
            drawArc(
                color = if (active) tint else dimTint,
                startAngle = -134f,
                sweepAngle = 88f,
                useCenter = false,
                topLeft = Offset(cx - r, dotY - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        drawCircle(
            color = if (clamped >= 1) tint else dimTint,
            radius = w * 0.088f,
            center = Offset(cx, dotY),
        )
    }
}

@Composable
fun ModernBluetoothIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    description: String = "Bluetooth",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.50f
        val path = Path().apply {
            moveTo(cx - w * 0.22f, h * 0.30f)
            lineTo(cx + w * 0.22f, h * 0.68f)
            lineTo(cx, h * 0.88f)
            lineTo(cx, h * 0.12f)
            lineTo(cx + w * 0.22f, h * 0.32f)
            lineTo(cx - w * 0.22f, h * 0.70f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = w * 0.105f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
fun ModernGpsIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 17.dp,
    description: String = "GPS",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.84f, h * 0.16f)
            lineTo(w * 0.14f, h * 0.48f)
            lineTo(w * 0.48f, h * 0.54f)
            lineTo(w * 0.54f, h * 0.88f)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
fun ModernCellularIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    barsFilled: Int = 4,
    description: String = "Sinal celular",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val barCount = 4
        val gap = w * 0.09f
        val barW = (w * 0.84f - gap * (barCount - 1)) / barCount
        val startX = (w - (barW * barCount + gap * (barCount - 1))) / 2f
        val bottomY = h * 0.86f
        val heights = floatArrayOf(0.26f, 0.44f, 0.62f, 0.80f)

        for (i in 0 until barCount) {
            val bh = h * heights[i]
            val active = i < barsFilled.coerceIn(0, barCount)
            drawRoundRect(
                color = if (active) tint else tint.copy(alpha = 0.28f),
                topLeft = Offset(startX + i * (barW + gap), bottomY - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
fun ModernAirplaneIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    description: String = "Modo avião",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        rotate(degrees = 45f, pivot = Offset(w / 2f, h / 2f)) {
            val path = Path().apply {
                // Fuselagem
                moveTo(w * 0.50f, h * 0.12f)
                lineTo(w * 0.57f, h * 0.36f)
                lineTo(w * 0.88f, h * 0.54f)
                lineTo(w * 0.88f, h * 0.64f)
                lineTo(w * 0.57f, h * 0.56f)
                lineTo(w * 0.57f, h * 0.76f)
                lineTo(w * 0.69f, h * 0.84f)
                lineTo(w * 0.69f, h * 0.90f)
                lineTo(w * 0.50f, h * 0.85f)
                lineTo(w * 0.31f, h * 0.90f)
                lineTo(w * 0.31f, h * 0.84f)
                lineTo(w * 0.43f, h * 0.76f)
                lineTo(w * 0.43f, h * 0.56f)
                lineTo(w * 0.12f, h * 0.64f)
                lineTo(w * 0.12f, h * 0.54f)
                lineTo(w * 0.43f, h * 0.36f)
                close()
            }
            drawPath(path = path, color = tint)
        }
    }
}

/**
 * Ícone moderno de bateria horizontal com preenchimento proporcional ao nível
 * e raio central quando [isCharging] == true.
 * Cor semântica: verde (`#00A86B`) apenas quando carregando.
 */
@Composable
fun ModernBatteryIcon(
    percent: Int?,
    isCharging: Boolean,
    tint: Color,
    boltColor: Color,
    modifier: Modifier = Modifier,
    width: Dp = 26.dp,
    height: Dp = 14.dp,
    description: String = "Bateria",
) {
    Canvas(
        modifier = modifier
            .size(width = width, height = height)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val stroke = h * 0.11f
        val capW = w * 0.08f
        val capGap = w * 0.05f
        val bodyW = w - capW - capGap - stroke
        val bodyLeft = stroke / 2f
        val bodyTop = stroke / 2f
        val bodyH = h - stroke
        val corner = bodyH * 0.30f

        // Contorno principal
        drawRoundRect(
            color = tint.copy(alpha = if (isCharging) 0.95f else 0.78f),
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = stroke),
        )

        // Terminal direito
        val capH = bodyH * 0.42f
        drawRoundRect(
            color = tint.copy(alpha = if (isCharging) 0.95f else 0.65f),
            topLeft = Offset(bodyLeft + bodyW + capGap, (h - capH) / 2f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(capW / 2f, capW / 2f),
        )

        // Carga interna
        val innerPad = stroke * 1.1f
        val maxFillW = (bodyW - innerPad * 2f).coerceAtLeast(0f)
        val fraction = ((percent ?: 0).coerceIn(0, 100)) / 100f
        val fillW = maxFillW * fraction
        if (fillW > 0.5f && percent != null) {
            drawRoundRect(
                color = tint,
                topLeft = Offset(bodyLeft + innerPad, bodyTop + innerPad),
                size = Size(fillW, (bodyH - innerPad * 2f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(corner * 0.55f, corner * 0.55f),
            )
        }

        // Raio central quando carregando
        if (isCharging) {
            val cx = bodyLeft + bodyW / 2f
            val cy = h / 2f
            val bolt = Path().apply {
                moveTo(cx + bodyW * 0.04f, cy - bodyH * 0.34f)
                lineTo(cx - bodyW * 0.10f, cy + bodyH * 0.04f)
                lineTo(cx + bodyW * 0.01f, cy + bodyH * 0.04f)
                lineTo(cx - bodyW * 0.04f, cy + bodyH * 0.34f)
                lineTo(cx + bodyW * 0.10f, cy - bodyH * 0.04f)
                lineTo(cx - bodyW * 0.01f, cy - bodyH * 0.04f)
                close()
            }
            drawPath(path = bolt, color = boltColor)
        }
    }
}

/**
 * Ícone moderno de termômetro para o botão compacto de climatização na barra vertical (retrato).
 */
@Composable
fun ModernThermometerIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    description: String = "Climatização",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val stroke = w * 0.085f
        val tubeW = w * 0.24f
        val tubeTop = h * 0.12f
        val bulbCenterY = h * 0.72f
        val bulbRadius = w * 0.20f

        // Haste superior arredondada
        drawRoundRect(
            color = tint,
            topLeft = Offset(cx - tubeW / 2f, tubeTop),
            size = Size(tubeW, bulbCenterY - tubeTop),
            cornerRadius = CornerRadius(tubeW / 2f, tubeW / 2f),
            style = Stroke(width = stroke),
        )
        // Bulbo inferior
        drawCircle(
            color = tint,
            radius = bulbRadius,
            center = Offset(cx, bulbCenterY),
            style = Stroke(width = stroke),
        )
        // Coluna interna de mercúrio
        drawLine(
            color = tint,
            start = Offset(cx, h * 0.36f),
            end = Offset(cx, bulbCenterY),
            strokeWidth = stroke * 0.95f,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = tint,
            radius = bulbRadius * 0.56f,
            center = Offset(cx, bulbCenterY),
        )
    }
}

/**
 * Ícone moderno de engrenagem (Configurações) para acesso em 1 toque na barra inferior.
 */
@Composable
fun ModernSettingsIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 21.dp,
    description: String = "Configurações",
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val outerR = minOf(w, h) * 0.39f
        val teethLen = minOf(w, h) * 0.11f
        val stroke = minOf(w, h) * 0.095f

        for (i in 0 until 8) {
            val angleRad = Math.toRadians(i * 45.0)
            val cos = kotlin.math.cos(angleRad).toFloat()
            val sin = kotlin.math.sin(angleRad).toFloat()
            drawLine(
                color = tint,
                start = Offset(cx + cos * (outerR - teethLen * 0.45f), cy + sin * (outerR - teethLen * 0.45f)),
                end = Offset(cx + cos * (outerR + teethLen * 0.72f), cy + sin * (outerR + teethLen * 0.72f)),
                strokeWidth = stroke * 1.15f,
                cap = StrokeCap.Round,
            )
        }
        drawCircle(
            color = tint,
            radius = outerR * 0.80f,
            center = Offset(cx, cy),
            style = Stroke(width = stroke),
        )
        drawCircle(
            color = tint,
            radius = outerR * 0.32f,
            center = Offset(cx, cy),
            style = Stroke(width = stroke * 0.9f),
        )
    }
}
