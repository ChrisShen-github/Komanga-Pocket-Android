package com.chrisshen.komangapocket.android

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

@Composable
internal fun PocketActionMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PocketMenu(expanded, onDismissRequest, title = "操作", content = content)
}

@Composable
internal fun PocketActionMenuItem(
    label: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    PocketMenuRow(
        label = label,
        labelColor = if (destructive) colors.error else colors.onSurface,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
internal fun <T> PocketOptionMenu(
    title: String,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    choice: T,
    options: List<T>,
    text: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    PocketMenu(expanded, onDismissRequest, title = title, anchoredToValue = true) {
        for (option in options) {
            val selected = choice == option
            PocketMenuRow(
                label = text(option),
                labelColor = colors.onSurface,
                modifier = Modifier.selectable(selected = selected, enabled = expanded,
                    role = Role.RadioButton, onClick = { onSelect(option) }),
                leading = {
                    Box(Modifier.size(PocketMetrics.gutter), contentAlignment = Alignment.Center) {
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onSurface)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun PocketMenuRow(
    label: String,
    labelColor: Color,
    modifier: Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).then(modifier)
            .heightIn(min = PocketMetrics.touch)
            .padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs),
        horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Text(label, Modifier.weight(1f), color = labelColor, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PocketMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    anchoredToValue: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded
    if (!expanded && !visibility.currentState && visibility.isIdle) return

    val motion = rememberTransition(visibility, label = "Pocket menu")
    val menuOpacity by motion.animateFloat(
        transitionSpec = { if (targetState) PocketMotion.reveal() else PocketMotion.selection() },
        label = "Menu opacity",
    ) { if (it) 1f else 0f }
    val menuScale by motion.animateFloat(
        transitionSpec = { if (targetState) PocketMotion.reveal() else PocketMotion.selection() },
        label = "Menu scale",
    ) { if (it) 1f else 0.96f }
    val layoutDirection = LocalLayoutDirection.current
    val position = with(LocalDensity.current) {
        PocketMenuPosition(
            anchorEndInset = if (anchoredToValue) PocketMetrics.md.roundToPx() else 0,
            shadowPadding = PocketMetrics.xs.roundToPx(),
            overlapAnchor = anchoredToValue,
        )
    }
    val colors = MaterialTheme.colorScheme

    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = expanded, excludeFromSystemGesture = false),
    ) {
        Surface(
            modifier = Modifier.graphicsLayer {
                alpha = menuOpacity
                scaleX = menuScale
                scaleY = menuScale
                transformOrigin = TransformOrigin(if (layoutDirection == LayoutDirection.Ltr) 1f else 0f, 0.5f)
            }.padding(PocketMetrics.xs),
            shape = if (anchoredToValue) RoundedCornerShape(PocketMetrics.xl) else MaterialTheme.shapes.large,
            color = colors.surface,
            border = if (anchoredToValue) BorderStroke(PocketMetrics.hairline, colors.settingsPaper) else null,
            shadowElevation = PocketMetrics.xs,
        ) {
            Column(
                Modifier.then(if (anchoredToValue) Modifier.selectableGroup() else Modifier)
                    .widthIn(min = if (anchoredToValue) 248.dp else 168.dp, max = 296.dp)
                    .width(IntrinsicSize.Max)
                    .semantics {
                        if (expanded) paneTitle = title else hideFromAccessibility()
                    }
                    .verticalScroll(rememberScrollState()).padding(PocketMetrics.xxs),
                content = content,
            )
        }
    }
}

private data class PocketMenuPosition(
    val anchorEndInset: Int,
    val shadowPadding: Int,
    val overlapAnchor: Boolean,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rightLimit = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val bottomLimit = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val alignedEnd = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.right - anchorEndInset + shadowPadding - popupContentSize.width
        } else {
            anchorBounds.left + anchorEndInset - shadowPadding
        }
        val preferredTop = if (overlapAnchor) anchorBounds.top else anchorBounds.bottom
        val above = anchorBounds.top - popupContentSize.height
        val top = when {
            preferredTop in 0..bottomLimit -> preferredTop
            above in 0..bottomLimit -> above
            else -> preferredTop.coerceIn(0, bottomLimit)
        }
        return IntOffset(alignedEnd.coerceIn(0, rightLimit), top)
    }
}
