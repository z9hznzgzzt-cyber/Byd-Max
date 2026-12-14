package com.bydmax.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.material.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material.MaterialTheme
import com.bydmax.app.ui.theme.DashboardShapes
import com.bydmax.app.ui.theme.DashboardTypography

@Composable
fun DashCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(DashboardShapes.CardShape)
            .background(MaterialTheme.colors.surface.copy(alpha = .91f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colors.onSurface.copy(alpha = .20f),
                shape = DashboardShapes.CardShape,
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
        content = content,
    )
}

@Composable
fun DashTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colors.onSurface,
        style = DashboardTypography.CardTitle,
    )
}

@Composable
fun DashButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
    contentAlignment: Alignment = Alignment.Center,
    textAlign: TextAlign = TextAlign.Center,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(DashboardShapes.ButtonShape)
            .background(MaterialTheme.colors.primaryVariant)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = MaterialTheme.colors.primary),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(contentPadding),
        contentAlignment = contentAlignment,
    ) {
        Text(
            text = text,
            color = MaterialTheme.colors.onSurface,
            style = DashboardTypography.ButtonLabel,
            textAlign = textAlign,
        )
    }
}
