package com.chrisshen.komangapocket.android

import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview

@Composable
internal fun PocketLockSetting(lock: PocketAppLock) {
    AccountRow("应用锁", checked = lock.enabled, enabled = !lock.busy, onClick = lock::toggle) {
        Switch(checked = lock.enabled, onCheckedChange = null, enabled = !lock.busy)
    }
    lock.message?.let {
        LockMessage(it, Modifier.padding(horizontal = PocketMetrics.md).padding(bottom = PocketMetrics.sm))
    }
}

@Composable
private fun LockMessage(message: String, modifier: Modifier = Modifier) {
    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun PocketLockScreen(lock: PocketAppLock) {
    LockContent(lock.busy, lock.message, lock::unlock)
}

@Composable
private fun LockContent(busy: Boolean, message: String?, unlock: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState()).padding(PocketMetrics.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PocketMetrics.md, Alignment.CenterVertically),
        ) {
            Image(painterResource(R.drawable.app_icon), contentDescription = null,
                modifier = Modifier.size(PocketMetrics.lockIcon).clip(MaterialTheme.shapes.large))
            Text("Komanga Pocket", style = MaterialTheme.typography.displaySmall, color = colors.onBackground,
                textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, Modifier.size(PocketMetrics.md), tint = colors.onSurfaceVariant)
                Text("应用已锁定", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            message?.let { LockMessage(it) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = PocketMetrics.xs)) {
                val button = Modifier.widthIn(min = PocketMetrics.detailCover).heightIn(min = PocketMetrics.touch)
                Button(onClick = { unlock(false) }, enabled = !busy, interactionSource = press,
                    shape = MaterialTheme.shapes.medium, modifier = button.pocketPress(press)) {
                    Text(if (busy) "正在验证…" else "解锁")
                }
                if (Build.VERSION.SDK_INT >= 28 && !busy) {
                    TextButton(onClick = { unlock(true) }, modifier = button) { Text("使用锁屏密码") }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LockPreview() {
    PocketTheme { LockContent(false, null) {} }
}
