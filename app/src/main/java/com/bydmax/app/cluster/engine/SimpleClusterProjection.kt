package com.bydmax.app.cluster.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.SecondaryDisplayInfo
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Tema único, simples e leve para validar projeção fullscreen/meia-tela no cluster físico.
 */
@Composable
fun SimpleClusterProjection(
    telemetry: ClusterTelemetryState,
    mode: ClusterMode,
    displayInfo: SecondaryDisplayInfo,
) {
    var clock by remember { mutableStateOf(formatClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = formatClock()
            delay(15_000L)
        }
    }

    val speedText = telemetry.speedKmh?.roundToInt()?.toString() ?: "--"
    val socText = telemetry.socPercent?.roundToInt()?.let { "$it%" } ?: "--"
    val rangeText = telemetry.electricRangeKm?.let { "$it km" } ?: "--"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 28.dp, vertical = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "BYD MAX · ${mode.label.uppercase(Locale.ROOT)}",
                color = Color(0xFF4FC3F7),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = clock,
                color = Color(0xFFB0BEC5),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = speedText,
                color = Color.White,
                fontSize = 96.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "km/h · ${telemetry.gearLabel}",
                color = Color(0xFF90A4AE),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "SOC $socText · EV $rangeText",
                color = Color(0xFF81C784),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            val idStr = displayInfo.displayId?.toString() ?: "?"
            val resStr = if (displayInfo.width != null && displayInfo.height != null) {
                "${displayInfo.width}×${displayInfo.height}"
            } else {
                "n/d"
            }
            Text(
                text = "display=$idStr · $resStr",
                color = Color(0xFF78909C),
                fontSize = 12.sp,
            )
        }
    }
}

private fun formatClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
