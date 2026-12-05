package com.chrisshen.komangapocket.android

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class PocketTab(val label: String, @get:DrawableRes val icon: Int) {
    Home("首页", R.drawable.ic_pocket_tab_home),
    Library("漫画库", R.drawable.ic_pocket_tab_library),
    Me("我的", R.drawable.ic_pocket_tab_me),
}

@Composable
internal fun PocketFloatingNavigation(selected: PocketTab, onSelect: (PocketTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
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
            Row(Modifier.selectableGroup().padding(PocketMetrics.xxs)) {
                PocketTab.entries.forEach { tab ->
                    val isSelected = selected == tab
                    val ink = if (isSelected) colors.primary else colors.onSurface
                    val background = if (isSelected) colors.onSurface.copy(alpha = 0.08f) else Color.Transparent
                    Column(
                        modifier = Modifier.weight(1f).heightIn(min = PocketMetrics.floatingNavTabHeight)
                            .clip(CircleShape).background(background)
                            .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(tab) })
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
