package com.chrisshen.komangapocket.android

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val historyDate = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)

@Composable
internal fun PocketReadingHistory(model: PocketModel, scrollClearance: Dp) {
    val records = model.localCollection.shelf.history
    val color = MaterialTheme.colorScheme
    if (records.isEmpty()) {
        CollectionsEmpty("暂无阅读记录")
        return
    }
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = collectionPadding(scrollClearance),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        items(records, key = { it.chapter.id }) { entry ->
            Surface(shape = MaterialTheme.shapes.large, color = color.surface) {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, enabled = !model.openingReader) {
                        model.openHistory(entry)
                    }.padding(PocketMetrics.sm),
                    horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(entry.series, Modifier.width(PocketMetrics.historyCoverWidth))
                    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                        Text(entry.series.title, style = MaterialTheme.typography.titleMedium)
                        Text(entry.chapter.title, style = MaterialTheme.typography.bodyMedium, color = color.onSurfaceVariant)
                        val progress = if (entry.completed) "已读完" else "第 ${entry.page} 页 / 共 ${entry.chapter.pageCount} 页"
                        Text(progress, style = MaterialTheme.typography.bodySmall, color = color.primary)
                        Text(historyDate.format(Instant.ofEpochMilli(entry.updated).atZone(ZoneId.systemDefault())),
                            style = MaterialTheme.typography.bodySmall, color = color.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PocketReadingStatistics(shelf: PocketShelf) {
    val color = MaterialTheme.colorScheme
    val stats = listOf(
        "阅读天数" to shelf.readingDays.size,
        "读完章节" to shelf.history.count { it.completed },
        "阅读过的作品" to shelf.history.distinctBy { it.series.id }.size,
    )
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
        for ((label, number) in stats) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = color.surface) {
                Column(
                    Modifier.padding(PocketMetrics.lg), horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
                ) {
                    Text(number.toString(), style = MaterialTheme.typography.displaySmall, color = color.primary)
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = color.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun PocketDownloadList(model: PocketModel, scrollClearance: Dp) {
    val downloads = model.downloads
    val entries = downloads.items
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val canConnect = model.online != null
    val context = LocalContext.current
    if (entries.isEmpty()) {
        CollectionsEmpty("暂无下载")
        return
    }
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = collectionPadding(scrollClearance),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        item {
            AccountGroup {
                AccountRow("列表中的下载占用", Formatter.formatFileSize(context, entries.sumOf(PocketDownload::totalBytes)))
            }
        }
        item {
            Text("章节", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = PocketMetrics.md, top = PocketMetrics.md).semantics { heading() })
        }
        items(entries, key = { it.id }) { item ->
            DownloadRow(item, downloads.transferring == item.id, downloads.failures[item.id], canConnect,
                onOpen = { model.openDownloaded(item) }, onPause = { downloads.pause(item) },
                onResume = { downloads.request(item.series, item.chapter, replaceOutdated = item.outdated) },
                onRemove = { removing = item.id }, opening = model.openingReader,
            )
        }
    }
    entries.firstOrNull { it.id == removing }?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除下载？") },
            text = { Text(item.chapter.title) },
            confirmButton = { TextButton(onClick = { downloads.remove(item); removing = null }) { Text("删除下载") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun DownloadRow(
    item: PocketDownload, active: Boolean, failure: String?, canConnect: Boolean,
    onOpen: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onRemove: () -> Unit, opening: Boolean,
) {
    val context = LocalContext.current
    val color = MaterialTheme.colorScheme
    var more by remember { mutableStateOf(false) }
    val status = downloadStatus(item, active, failure != null)
    val detail = when {
        item.outdated -> "已保留旧版"
        item.complete -> Formatter.formatFileSize(context, item.totalBytes)
        else -> failure
    }
    Surface(shape = MaterialTheme.shapes.large, color = color.surface) {
        Column(Modifier.fillMaxWidth().padding(PocketMetrics.md), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
            Text(item.series.title, style = MaterialTheme.typography.titleMedium)
            Text(item.chapter.title, style = MaterialTheme.typography.bodyMedium, color = color.onSurfaceVariant)
            Text(listOfNotNull(status, detail).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = if (failure == null) color.onSurfaceVariant else color.error)
            if (active) LinearProgressIndicator(
                progress = { item.pages.size.toFloat() / item.chapter.pageCount },
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                verticalArrangement = Arrangement.Center,
            ) {
                when {
                    item.outdated -> TextButton(onClick = onResume, enabled = canConnect) { Text("重新下载") }
                    item.complete -> TextButton(onClick = onOpen, enabled = !opening) { Text("阅读") }
                    active || item.queuedAt != null && failure == null ->
                        TextButton(onClick = onPause) { Text("暂停") }
                    item.damaged -> TextButton(onClick = onResume) { Text("修复") }
                    else -> TextButton(onClick = onResume) { Text("继续下载") }
                }
                Box {
                    TextButton(onClick = { more = true }) { Text("更多") }
                    PocketActionMenu(expanded = more, onDismissRequest = { more = false }) {
                        PocketActionMenuItem("删除下载", destructive = true) {
                            more = false
                            onRemove()
                        }
                    }
                }
            }
        }
    }
}

internal fun downloadStatus(item: PocketDownload, active: Boolean, failed: Boolean): String {
    val count = "${item.pages.size} / ${item.chapter.pageCount} 页"
    return when {
        item.outdated -> "下载版本已过期"
        item.complete -> "已下载"
        failed -> "下载失败 · $count"
        active && item.damaged -> "正在修复 · $count"
        active -> "下载中 · $count"
        item.queuedAt != null -> "排队中 · $count"
        item.damaged -> "存在损坏页面 · $count"
        else -> "已暂停 · $count"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PocketFavoritesSheet(
    collection: PocketLocalCollection,
    subject: KomgaSeries?,
    onOpen: (KomgaSeries) -> Unit,
    onDismiss: () -> Unit,
) {
    val folders = collection.shelf.folders
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var proposed by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = folders.firstOrNull { it.id == selectedId }
    val color = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = color.background,
        sheetMaxWidth = PocketMetrics.accountMax,
        shape = RoundedCornerShape(topStart = PocketMetrics.xl, topEnd = PocketMetrics.xl),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(.94f).fillMaxWidth()) {
            AccountTitleBar(selected?.name ?: if (subject == null) "我的收藏夹" else "添加到收藏",
                onBack = if (selected == null) null else ({ selectedId = null }), onDone = onDismiss)
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = collectionPadding(PocketMetrics.md),
                verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                if (selected == null) {
                    items(folders, key = { it.id }) { folder ->
                        FavoriteFolderRow(folder, subject,
                            onTap = {
                                if (subject == null) selectedId = folder.id else collection.toggle(subject, folder.id)
                            },
                            onRename = {
                                editId = folder.id
                                proposed = folder.name
                                naming = true
                            },
                            onRemove = { removing = folder.id },
                        )
                    }
                    item {
                        AccountGroup {
                            AccountRow("新建收藏夹", accent = true, onClick = {
                                editId = null
                                proposed = ""
                                naming = true
                            }) {
                                Icon(Icons.Filled.CreateNewFolder, null, tint = color.primary)
                            }
                        }
                    }
                } else if (selected.series.isEmpty()) {
                    item { CollectionsEmpty("收藏夹暂无作品") }
                } else items(selected.series, key = { it.id }) { entry ->
                    AccountGroup { AccountLink(entry.title) { onOpen(entry) } }
                }
            }
        }
    }
    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(if (editId == null) "新建收藏夹" else "收藏夹名称") },
            text = { OutlinedTextField(proposed, { proposed = it }, label = { Text("名称") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val id = editId
                    if (id == null) collection.createFolder(proposed, subject) else collection.renameFolder(id, proposed)
                    naming = false
                }, enabled = proposed.isNotBlank()) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("取消") } },
        )
    }
    folders.firstOrNull { it.id == removing }?.let { folder ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除收藏夹？") },
            text = { Text(folder.name) },
            confirmButton = { TextButton(onClick = { collection.removeFolder(folder.id); removing = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun FavoriteFolderRow(
    folder: PocketFavoriteFolder,
    subject: KomgaSeries?,
    onTap: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val color = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val contains = subject != null && folder.series.any { it.id == subject.id }
    Surface(shape = MaterialTheme.shapes.large, color = color.surface) {
        Row(Modifier.fillMaxWidth().padding(start = PocketMetrics.md), verticalAlignment = Alignment.CenterVertically) {
            if (subject != null) Icon(Icons.Filled.Folder, null, tint = color.onSurfaceVariant)
            Row(
                Modifier.weight(1f).heightIn(min = PocketMetrics.touch).clickable(role = Role.Button, onClick = onTap)
                    .padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs),
                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(folder.name, Modifier.weight(1f))
                if (subject == null) Text("${folder.series.size} 部", color = color.onSurfaceVariant)
                if (contains) Icon(Icons.Filled.Check, "已收藏", tint = color.primary)
            }
            if (subject == null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreHoriz, "收藏夹操作") }
                PocketActionMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    PocketActionMenuItem("重命名") {
                        menu = false
                        onRename()
                    }
                    PocketActionMenuItem("删除收藏夹", destructive = true) {
                        menu = false
                        onRemove()
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionsEmpty(label: String) {
    Text(label, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth().padding(PocketMetrics.xl).semantics { heading() })
}

private fun collectionPadding(clearance: Dp) = PaddingValues(
    start = PocketMetrics.md, end = PocketMetrics.md, top = PocketMetrics.sm,
    bottom = PocketMetrics.xl + clearance,
)
