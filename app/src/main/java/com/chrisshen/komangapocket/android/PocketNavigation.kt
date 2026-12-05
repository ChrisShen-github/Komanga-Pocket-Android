package com.chrisshen.komangapocket.android

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal enum class PocketTab(val label: String, @get:DrawableRes val icon: Int) {
    Home("首页", R.drawable.ic_pocket_tab_home),
    Library("漫画库", R.drawable.ic_pocket_tab_library),
    Me("我的", R.drawable.ic_pocket_tab_me),
}

@Composable
internal fun PocketFloatingNavigation(selected: PocketTab, onSelect: (PocketTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tabs = PocketTab.entries
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val selection by animateFloatAsState(selected.ordinal.toFloat(), PocketMotion.layout(), label = "Tab capsule")
    Box(
        modifier = Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = PocketMetrics.md, end = PocketMetrics.md, bottom = PocketMetrics.xs),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = PocketMetrics.floatingNavWidth).fillMaxWidth(),
            shape = CircleShape,
            color = colors.surface.copy(alpha = 0.94f),
            border = BorderStroke(PocketMetrics.hairline, colors.onSurface.copy(alpha = 0.08f)),
            tonalElevation = 0.dp,
            shadowElevation = PocketMetrics.floatingNavShadow,
        ) {
            Row(Modifier.selectableGroup().padding(PocketMetrics.xxs).drawBehind {
                val width = size.width / tabs.size
                val position = if (isRtl) tabs.lastIndex - selection else selection
                drawRoundRect(
                    color = colors.onSurface.copy(alpha = 0.08f),
                    topLeft = Offset(width * position, 0f),
                    size = Size(width, size.height),
                    cornerRadius = CornerRadius(minOf(width, size.height) / 2f),
                )
            }) {
                tabs.forEach { tab ->
                    val isSelected = selected == tab
                    val ink by animateColorAsState(
                        if (isSelected) colors.primary else colors.onSurface,
                        PocketMotion.selection(), label = "Tab ink",
                    )
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier.weight(1f).heightIn(min = PocketMetrics.floatingNavTabHeight)
                            .pocketPress(interaction).clip(CircleShape)
                            .selectable(selected = isSelected, role = Role.Tab, interactionSource = interaction,
                                indication = LocalIndication.current, onClick = { onSelect(tab) })
                            .padding(horizontal = PocketMetrics.xxs, vertical = PocketMetrics.xxs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs, Alignment.CenterVertically),
                    ) {
                        Icon(painterResource(tab.icon), null, Modifier.size(PocketMetrics.floatingNavIcon), tint = ink)
                        Text(tab.label, style = MaterialTheme.typography.labelSmall, color = ink)
                    }
                }
            }
        }
    }
}
