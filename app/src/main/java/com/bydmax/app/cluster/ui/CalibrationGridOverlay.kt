package com.bydmax.app.cluster.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.CalibrationGridMode
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.SafeAreaInsetsDp
import com.bydmax.app.cluster.SecondaryDisplayInfo

/**
 * Grade de Calibração ao vivo sobre `640×360 dp` (`displayId = 2`), renderizada por cima
 * da skin ativa sem reiniciar o daemon:
 * - Malha exata em `dp`: secundária a cada `20 dp`, principal numerada a cada `40 dp`.
 * - Quadrantes `A1..H4` (8 colunas × 4 linhas de `80×90 dp`).
 * - Moldura externa vermelha de `2 dp` + diagonais nos 4 cantos.
 * - Retângulo tracejado verde em tempo real refletindo `safeAreaInsetsDp`.
 * - Mira central amarela em `(320, 180)` + carimbo técnico na base.
 */
@Composable
fun CalibrationGridOverlay(
    mode: CalibrationGridMode,
    safeAreaInsetsDp: SafeAreaInsetsDp,
    displayMode: ClusterDisplayMode,
    skinId: ClusterSkinId,
    displayInfo: SecondaryDisplayInfo,
    modifier: Modifier = Modifier,
) {
    if (mode == CalibrationGridMode.OFF) return

    val scrimAlpha = when (mode) {
        CalibrationGridMode.OVERLAY_TRANSPARENT -> 0.32f
        CalibrationGridMode.SOLID_BLACK -> 0.96f
        CalibrationGridMode.OFF -> 0f
    }

    val axisPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(215, 110, 231, 255)
            textSize = 18f
            typeface = Typeface.MONOSPACE
        }
    }
    val quadPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(175, 226, 232, 240)
            textSize = 26f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    val safeLabelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(245, 74, 222, 128)
            textSize = 20f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pxPerDpX = w / 640f
            val pxPerDpY = h / 360f

            axisPaint.textSize = (7.5f * pxPerDpY).coerceAtLeast(10f)
            quadPaint.textSize = (10.5f * pxPerDpY).coerceAtLeast(12f)
            safeLabelPaint.textSize = (8.5f * pxPerDpY).coerceAtLeast(11f)

            val minorColor = Color(0xFF38BDF8).copy(alpha = 0.18f)
            val majorColor = Color(0xFF38BDF8).copy(alpha = 0.42f)

            // Linhas verticais (a cada 20 dp; principais numeradas a cada 40 dp)
            for (xDp in 20 until 640 step 20) {
                val x = xDp * pxPerDpX
                val major = xDp % 40 == 0
                drawLine(
                    color = if (major) majorColor else minorColor,
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = if (major) 1.dp.toPx() else 0.6.dp.toPx(),
                )
                if (major) {
                    drawContext.canvas.nativeCanvas.drawText(
                        xDp.toString(),
                        x + 2f * pxPerDpX,
                        10f * pxPerDpY,
                        axisPaint,
                    )
                }
            }

            // Linhas horizontais (a cada 20 dp; principais numeradas a cada 40 dp)
            for (yDp in 20 until 360 step 20) {
                val y = yDp * pxPerDpY
                val major = yDp % 40 == 0
                drawLine(
                    color = if (major) majorColor else minorColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = if (major) 1.dp.toPx() else 0.6.dp.toPx(),
                )
                if (major) {
                    drawContext.canvas.nativeCanvas.drawText(
                        yDp.toString(),
                        4f * pxPerDpX,
                        y - 2f * pxPerDpY,
                        axisPaint,
                    )
                }
            }

            // Quadrantes A1..H4 (8 colunas × 4 linhas de 80×90 dp)
            val cols = arrayOf("A", "B", "C", "D", "E", "F", "G", "H")
            for (row in 0 until 4) {
                for (col in 0 until 8) {
                    val cx = (col * 80f + 40f) * pxPerDpX
                    val cy = (row * 90f + 48f) * pxPerDpY
                    drawContext.canvas.nativeCanvas.drawText(
                        "${cols[col]}${row + 1}",
                        cx,
                        cy,
                        quadPaint,
                    )
                }
            }

            // Moldura externa vermelha de 2 dp na borda física (0..640, 0..360)
            val borderPx = 2.dp.toPx()
            val redBorder = Color(0xFFEF4444)
            drawRect(
                color = redBorder,
                topLeft = Offset(borderPx / 2f, borderPx / 2f),
                size = Size(w - borderPx, h - borderPx),
                style = Stroke(width = borderPx),
            )

            // Diagonais nos 4 cantos para detectar overscan/recorte
            val diag = 22f * pxPerDpX
            drawLine(redBorder, Offset(0f, 0f), Offset(diag, diag), borderPx)
            drawLine(redBorder, Offset(w, 0f), Offset(w - diag, diag), borderPx)
            drawLine(redBorder, Offset(0f, h), Offset(diag, h - diag), borderPx)
            drawLine(redBorder, Offset(w, h), Offset(w - diag, h - diag), borderPx)

            // Retângulo tracejado verde em tempo real refletindo safeAreaInsetsDp
            val safe = safeAreaInsetsDp.clamped()
            val safeLeft = safe.left * pxPerDpX
            val safeTop = safe.top * pxPerDpY
            val safeW = (640 - safe.left - safe.right).coerceAtLeast(40) * pxPerDpX
            val safeH = (360 - safe.top - safe.bottom).coerceAtLeast(40) * pxPerDpY
            val safeGreen = Color(0xFF4ADE80)
            drawRect(
                color = safeGreen,
                topLeft = Offset(safeLeft, safeTop),
                size = Size(safeW, safeH),
                style = Stroke(
                    width = 1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f),
                ),
            )
            drawContext.canvas.nativeCanvas.drawText(
                "SAFE AREA (${safe.compactLabel()})",
                safeLeft + 6f * pxPerDpX,
                safeTop + 14f * pxPerDpY,
                safeLabelPaint,
            )

            // Mira central amarela em (320, 180)
            val cx = 320f * pxPerDpX
            val cy = 180f * pxPerDpY
            val yellow = Color(0xFFFACC15)
            val cross = 16f * pxPerDpX
            drawCircle(
                color = yellow,
                radius = 7f * pxPerDpX,
                center = Offset(cx, cy),
                style = Stroke(width = 1.4.dp.toPx()),
            )
            drawLine(yellow, Offset(cx - cross, cy), Offset(cx + cross, cy), 1.4.dp.toPx())
            drawLine(yellow, Offset(cx, cy - cross), Offset(cx, cy + cross), 1.4.dp.toPx())
        }

        // Carimbo técnico na base
        val idLabel = displayInfo.displayId ?: 2
        val resLabel = if (displayInfo.width != null && displayInfo.height != null) {
            "${displayInfo.width}×${displayInfo.height}"
        } else {
            "1280×720"
        }
        val dpiLabel = displayInfo.dpi ?: 320
        val stamp = "displayId=$idLabel · $resLabel @${dpiLabel}dpi (640×360dp) · ${displayMode.label} · ${skinId.label}"

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xE60B1220))
                .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = stamp,
                style = tabularStyle(9.5.sp, Color(0xFFE2E8F0), FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}
