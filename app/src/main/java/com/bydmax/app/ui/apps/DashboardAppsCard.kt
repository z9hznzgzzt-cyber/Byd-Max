package com.bydmax.app.ui.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bydmax.app.ui.components.DashButton
import com.bydmax.app.ui.components.DashCard
import com.bydmax.app.ui.components.DashTitle
import com.bydmax.app.ui.theme.DashboardTheme

private val AppButtonMinHeight = 78.dp
private val AppButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
private val RowTopSpacing = 10.dp
private val ColumnSpacing = 9.dp

@Composable
fun DashboardAppsCard(
    uiState: DashboardAppsUiState,
    onAppClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    DashCard(
        modifier = modifier.testTag("page_apps_compose")
    ) {
        DashTitle(text = uiState.title)

        val rows = uiState.items.chunked(2)
        rows.forEachIndexed { rowIndex, rowItems ->
            Spacer(modifier = Modifier.height(RowTopSpacing))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ColumnSpacing)
            ) {
                rowItems.forEachIndexed { columnIndex, item ->
                    val itemIndex = rowIndex * 2 + columnIndex
                    DashButton(
                        text = item.label,
                        onClick = { onAppClick(itemIndex) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(item.id),
                        minHeight = AppButtonMinHeight,
                        contentPadding = AppButtonPadding,
                        contentAlignment = Alignment.CenterStart,
                        textAlign = TextAlign.Start
                    )
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Preview(
    name = "Dashboard Apps - Phone",
    showBackground = true,
    backgroundColor = 0xFF0C141B,
    widthDp = 360
)
@Composable
fun DashboardAppsCardPhonePreview() {
    DashboardTheme {
        DashboardAppsCard(
            uiState = DashboardAppsUiState.default(),
            onAppClick = {}
        )
    }
}

@Preview(
    name = "Dashboard Apps - Wide w720dp",
    showBackground = true,
    backgroundColor = 0xFF0C141B,
    widthDp = 736
)
@Composable
fun DashboardAppsCardWidePreview() {
    DashboardTheme {
        DashboardAppsCard(
            uiState = DashboardAppsUiState.default(),
            onAppClick = {}
        )
    }
}
