package com.chrisshen.komangapocket.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun PocketWelcome(scrollClearance: Dp, model: PocketModel?, onConnect: () -> Unit, onDemo: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = PocketMetrics.gutter, top = 10.dp,
                end = PocketMetrics.gutter, bottom = PocketMetrics.xl + scrollClearance),
        verticalArrangement = Arrangement.spacedBy(27.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Masthead()
            HorizontalDivider(color = colors.outlineVariant)
        }
        val illustrationShape = RoundedCornerShape(5.dp)
        Column(
            Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Image(
                painterResource(R.drawable.welcome_manga_panel), contentDescription = null,
                modifier = Modifier.widthIn(max = 396.dp).fillMaxWidth().aspectRatio(1.5f)
                    .clip(illustrationShape).border(PocketMetrics.hairline, colors.outlineVariant, illustrationShape),
                contentScale = ContentScale.Fit,
            )
            if (model?.connecting == true) {
                PocketLoading("正在连接 Komga")
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                ) {
                    Text("尚未连接漫画库", style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                    model?.connectionError?.let { Text(it, color = colors.error, textAlign = TextAlign.Center) }
                    val primaryInteraction = remember { MutableInteractionSource() }
                    val primaryModifier = Modifier.heightIn(min = PocketMetrics.touch).pocketPress(primaryInteraction, 0.98f)
                    if (model?.savedServer != null) {
                        Button(onClick = model::reconnect, shape = RoundedCornerShape(10.dp),
                            modifier = primaryModifier, interactionSource = primaryInteraction) { Text("重新连接") }
                        TextButton(onClick = onConnect) { Text("编辑服务器") }
                    } else {
                        Button(onClick = onConnect, shape = RoundedCornerShape(10.dp),
                            modifier = primaryModifier, interactionSource = primaryInteraction) {
                            Text("添加 Komga 服务器", style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center)
                        }
                    }
                    TextButton(onClick = onDemo) { Text("浏览演示漫画库") }
                }
            }
        }
    }
}

@Composable
internal fun PocketConnectionDialogs(model: PocketModel) {
    val conflict = model.syncConflict
    val problem = model.problem
    if (model.showSyncConflict && conflict != null) {
        val remote = conflict.remote?.let { if (it.completed) "已读完" else "第 ${it.page} 页" } ?: "暂无阅读记录"
        val local = if (conflict.local.completed) "已读完" else "第 ${conflict.local.page} 页"
        AlertDialog(
            onDismissRequest = model::dismissConflict,
            title = { Text("阅读位置不同") },
            text = { Text("${conflict.title}\n本机 $local\n服务器 $remote") },
            confirmButton = { TextButton(onClick = { model.resolveConflict(conflict, true) }) { Text("保留本机位置") } },
            dismissButton = { TextButton(onClick = { model.resolveConflict(conflict, false) }) { Text("使用服务器位置") } },
        )
    } else if (problem != null) {
        AlertDialog(
            onDismissRequest = model::dismissProblem, text = { Text(problem) },
            confirmButton = { TextButton(onClick = model::dismissProblem) { Text("确定") } },
        )
    }
}

@Composable
internal fun PocketLoading(message: String) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PocketRetry(message: String, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text("重试") }
    }
}
