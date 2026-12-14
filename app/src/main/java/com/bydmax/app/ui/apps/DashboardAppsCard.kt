package com.bydmax.app.ui.apps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.zIndex
import com.bydmax.app.R

@Composable
fun DashboardAppsCard(
    uiState: DashboardAppsUiState,
    onAppClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    done: () -> Unit = {},
    onEdit: () -> Unit = {},
    showTip: Boolean = true,
    dismissTip: () -> Unit = {},
    move: (String, String) -> Unit = { _, _ -> },
    retry: () -> Unit = {},
) {
    val colors = MaterialTheme.colors
    val textStyle = TextStyle(shadow = Shadow(colors.surface,Offset(0f,1f),8f))
    val bounds = remember(uiState.items) { mutableMapOf<String,Rect>() }
    var dragging by remember(uiState.items,editing) { mutableStateOf<String?>(null) }
    var shift by remember(uiState.items,editing) { mutableStateOf(Offset.Zero) }
    Column(modifier.fillMaxWidth().testTag("page_apps_compose")) {
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            Text(
                uiState.title,
                color = colors.onSurface,
                fontSize = 26.sp,
                style = textStyle,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
            )
            EditIcon(editing, done = true, Modifier.align(Alignment.CenterEnd), done)
        }
        val status = uiState.error || uiState.loading || uiState.items.isEmpty()
        if (!editing && (status || showTip)) {
            Row(Modifier.background(colors.surface,RoundedCornerShape(16.dp)).padding(horizontal=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(uiState.hint, color=colors.onSurface, modifier=Modifier.weight(1f)
                    .clickable(enabled=status,onClick=retry).padding(vertical=10.dp))
                if (!status) androidx.compose.material.TextButton(onClick=dismissTip) { Text("Entendi") }
            }
        }
        val original = androidx.compose.ui.platform.LocalViewConfiguration.current
        val config = androidx.compose.runtime.remember(original) {
            object : androidx.compose.ui.platform.ViewConfiguration by original {
                override val longPressTimeoutMillis = 700L
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides config) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val count = (maxWidth / 112.dp).toInt().coerceIn(1,10)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.items.chunked(count).forEachIndexed { rowIndex, row ->
                        Row(Modifier.fillMaxWidth().zIndex(if (row.any { it.id == dragging }) 1f else 0f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEachIndexed { col, item ->
                                val index = (rowIndex * count) + col
                                val interaction = remember(item.id) { MutableInteractionSource() }
                                val pressed by interaction.collectIsPressedAsState()
                                val scale by animateFloatAsState(if (pressed) .92f else 1f,tween(100))
                                val drag = if (!editing) Modifier else Modifier.pointerInput(item.id,bounds) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { dragging = item.id; shift = Offset.Zero },
                                        onDragCancel = { dragging = null },
                                        onDragEnd = {
                                            val center = bounds[item.id]?.center
                                            if (center != null) bounds.entries.firstOrNull { center + shift in it.value }
                                                ?.let { move(item.id,it.key) }
                                            dragging = null
                                        },
                                    ) { change, delta ->
                                        change.consume()
                                        shift += delta
                                    }
                                }
                                Column(Modifier.weight(1f).testTag(item.id)
                                    .onGloballyPositioned { bounds[item.id] = it.boundsInRoot() }
                                    .zIndex(if (dragging == item.id) 1f else 0f)
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        if (dragging == item.id) {
                                            translationX = shift.x
                                            translationY = shift.y
                                        }
                                    }.then(drag).clip(RoundedCornerShape(16.dp))
                                    .combinedClickable(role = Role.Button,
                                        interactionSource = interaction, indication = LocalIndication.current,
                                        onClick = { onAppClick(index) },
                                        onLongClickLabel = if (editing) null else "Editar apps",
                                        onLongClick = if (editing) null else onEdit)
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box {
                                        if (item.icon != null) {
                                            Image(item.icon.asImageBitmap(),null,Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)))
                                        } else {
                                            Image(
                                                painterResource(R.drawable.rail_apps),
                                                null,
                                                Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)),
                                                colorFilter = ColorFilter.tint(colors.primary),
                                            )
                                        }
                                        EditIcon(editing, done = false, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp)) {}
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text((if (item.pinned) "★ " else "") + item.label,
                                        style = textStyle, fontSize = 14.sp, textAlign = TextAlign.Center,
                                        color = if (item.pinned) colors.primary else colors.onSurface,
                                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            repeat(count - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditIcon(visible: Boolean, done: Boolean, modifier: Modifier, click: () -> Unit) {
    AnimatedVisibility(visible, modifier,
        enter = scaleIn(tween(180)) + fadeIn(tween(180)),
        exit = scaleOut(tween(180)) + fadeOut(tween(180))) {
        Image(painterResource(if (done) R.drawable.edit_done else R.drawable.edit_close),
            if (done) "Concluir edição" else null,
            (if (done) Modifier.size(48.dp).clickable(onClick=click).padding(3.dp) else Modifier.size(28.dp))
                .background(if (done) Color(0xff16834b) else Color(0xffc43243),
                    androidx.compose.foundation.shape.CircleShape)
                .padding(if (done) 9.dp else 5.dp))
    }
}
