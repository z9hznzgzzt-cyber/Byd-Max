package com.bydmax.app.ui.apps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.components.DashCard
import com.bydmax.app.ui.components.DashTitle

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DashboardAppsCard(
    uiState: DashboardAppsUiState,
    onAppClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onPin: (Int) -> Unit = {},
    retry: () -> Unit = {}
) {
    DashCard(modifier.testTag("page_apps_compose")) {
        DashTitle(uiState.title)
        Text(uiState.hint, color = MaterialTheme.colors.onSurface,
            modifier = Modifier.clickable(enabled = uiState.error || uiState.items.isEmpty(), onClick = retry)
                .padding(vertical = 6.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = (maxWidth / 112.dp).toInt().coerceIn(1,10)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.items.chunked(count).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { col, item ->
                            val index = rowIndex * count + col
                            val colors = MaterialTheme.colors
                            val shape = RoundedCornerShape(16.dp)
                            Column(Modifier.weight(1f).testTag(item.id).clip(shape)
                                .background(colors.primaryVariant)
                                .then(if (item.pinned) Modifier.border(1.dp,colors.primary,shape) else Modifier)
                                .combinedClickable(role = Role.Button,
                                    onClick = { onAppClick(index) },
                                    onLongClickLabel = if (item.pinned) "Desafixar" else "Fixar",
                                    onLongClick = { onPin(index) })
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                if (item.icon != null) {
                                    Image(item.icon.asImageBitmap(),null,Modifier.size(44.dp))
                                } else {
                                    Image(androidx.compose.ui.res.painterResource(com.bydmax.app.R.drawable.rail_apps),
                                        null,Modifier.size(44.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(colors.primary))
                                }
                                Spacer(Modifier.height(6.dp))
                                Text((if (item.pinned) "★ " else "") + item.label,
                                    fontSize = 14.sp, textAlign = TextAlign.Center,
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
