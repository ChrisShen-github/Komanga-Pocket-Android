package com.chrisshen.komangapocket.android

import android.text.format.Formatter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PocketCacheSettings(model: PocketModel) {
    val account = model.savedServer?.scope ?: return
    val context = LocalContext.current
    val jobs = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var bytes by remember(account) { mutableStateOf<Long?>(null) }
    var confirmsClear by remember(account) { mutableStateOf(false) }
    var clearing by remember(account) { mutableStateOf(false) }
    var error by remember(account) { mutableStateOf<String?>(null) }
    LaunchedEffect(account) { bytes = model.cacheSize(account) }

    AccountGroup {
        AccountRow("漫画库与封面", bytes?.let { Formatter.formatFileSize(context, it) } ?: "正在计算…")
        AccountDivider()
        TextButton(
            onClick = { confirmsClear = true },
            enabled = (bytes ?: 0) > 0 && !clearing,
            modifier = Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch),
            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
        ) {
            Text(if (clearing) "正在清除…" else "清除缓存")
        }
    }
    Text(
        "清除本机自动缓存的目录、封面和页图。已下载章节、阅读进度和收藏仍可使用。",
        color = colors.quietInk,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = PocketMetrics.md),
    )
    if (confirmsClear) {
        AlertDialog(
            onDismissRequest = { confirmsClear = false },
            title = { Text("清除本机缓存？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmsClear = false
                        clearing = true
                        jobs.launch {
                            try {
                                model.clearCache(account)
                                bytes = model.cacheSize(account)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "部分本机缓存暂时无法清除，请重试。"
                            } finally {
                                clearing = false
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("清除缓存") }
            },
            dismissButton = { TextButton(onClick = { confirmsClear = false }) { Text("取消") } },
        )
    }
    error?.let {
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("清除缓存失败") },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("好") } },
        )
    }
}
