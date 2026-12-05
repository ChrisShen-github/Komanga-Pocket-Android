package com.chrisshen.komangapocket.android

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp

internal enum class PocketAccountPage(val title: String) {
    Servers("服务器"),
    Appearance("外观"),
    Reader("阅读偏好"),
    About("关于"),
}

@Composable
internal fun PocketAccount(
    scrollClearance: Dp,
    model: PocketModel?,
    demo: Boolean,
    onConnect: () -> Unit,
    onDemo: () -> Unit,
    onPage: (PocketAccountPage) -> Unit,
) {
    val saved = model?.savedServer
    val colors = MaterialTheme.colorScheme
    val busy = model?.connecting == true
    AccountColumn(scrollClearance) {
        AccountGroup("Komga 服务器") {
            if (saved != null) {
                val status = when {
                    busy -> "正在检查"
                    model.connectionError != null -> "需要检查"
                    model.online != null -> "已连接"
                    else -> "等待检查"
                }
                AccountRow("当前服务器", saved.displayName)
                AccountDivider()
                AccountRow("账号", saved.identity.name)
                AccountDivider()
                AccountRow("连接状态", status)
                AccountDivider()
                AccountLink("管理服务器") { onPage(PocketAccountPage.Servers) }
                AccountDivider()
                AccountRow("检查连接", accent = true, enabled = !busy, onClick = model::reconnect)
            } else {
                AccountRow("添加 Komga 服务器", accent = true, enabled = model != null && !busy, onClick = onConnect)
                if (!demo) {
                    AccountDivider()
                    AccountRow("浏览演示漫画库", accent = true, enabled = !busy, onClick = onDemo)
                }
            }
            model?.connectionError?.let { error ->
                AccountDivider()
                Text(error, style = MaterialTheme.typography.bodyMedium, color = colors.error,
                    modifier = Modifier.padding(PocketMetrics.md))
            }
        }
        if (model?.syncConflict != null || model?.syncPending == true) {
            AccountGroup("阅读") {
                if (model.syncConflict != null) {
                    AccountRow("处理不同的阅读位置", accent = true, onClick = model::presentConflict)
                }
                if (model.syncPending) {
                    if (model.syncConflict != null) AccountDivider()
                    AccountRow("重试同步", accent = true, onClick = model::flushProgress)
                }
            }
        }
        AccountGroup("设置") {
            AccountLink("外观") { onPage(PocketAccountPage.Appearance) }
            AccountDivider()
            AccountLink("阅读偏好") { onPage(PocketAccountPage.Reader) }
            AccountDivider()
            AccountLink("关于") { onPage(PocketAccountPage.About) }
        }
    }
}

@Composable
internal fun PocketAccountDestination(
    page: PocketAccountPage,
    scrollClearance: Dp,
    model: PocketModel,
    onBack: () -> Unit,
    onConnect: () -> Unit,
) {
    Column(Modifier.widthIn(max = PocketMetrics.accountMax).fillMaxWidth()) {
        AccountTitleBar(page.title, onBack = onBack)
        AccountColumn(scrollClearance) {
            when (page) {
                PocketAccountPage.Servers -> ServerSettings(model, onConnect)
                PocketAccountPage.Appearance -> AccountGroup {
                    AccountPicker("主题", model.settings.appearance, PocketAppearance.entries,
                        PocketAppearance::label, model.settings::updateAppearance)
                }
                PocketAccountPage.Reader -> ReaderPreferenceRows(model.settings)
                PocketAccountPage.About -> AboutSettings()
            }
        }
    }
}

@Composable
private fun AccountTitleBar(title: String, onBack: (() -> Unit)? = null, onDone: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(horizontal = PocketMetrics.md, vertical = PocketMetrics.xs)
        .heightIn(min = PocketMetrics.touch)) {
        Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = PocketMetrics.accountRow)
                .semantics { heading() })
        if (onBack != null) {
            IconButton(onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart).clip(CircleShape).background(colors.surface)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
        }
        if (onDone != null) {
            TextButton(onClick = onDone,
                modifier = Modifier.align(Alignment.CenterEnd).clip(CircleShape).background(colors.surface)) {
                Text("完成")
            }
        }
    }
}

@Composable
private fun ServerSettings(model: PocketModel, onConnect: () -> Unit) {
    val server = model.savedServer
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemoval by rememberSaveable { mutableStateOf(false) }
    AccountGroup {
        if (server != null) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = PocketMetrics.accountRow).padding(
                    start = PocketMetrics.md, top = PocketMetrics.xs, bottom = PocketMetrics.xs,
                ),
                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                    Text(server.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(server.identity.name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (model.online != null) Icon(Icons.Filled.Check, "当前服务器", tint = colors.primary)
                Box {
                    IconButton(onClick = { menuOpen = true }, enabled = !model.connecting) {
                        Icon(Icons.Filled.MoreHoriz, "服务器操作")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("移除连接", color = colors.error) }, onClick = {
                            menuOpen = false
                            confirmRemoval = true
                        })
                    }
                }
            }
            AccountDivider()
        }
        AccountRow(if (server == null) "添加 Komga 服务器" else "更换服务器",
            accent = true, enabled = !model.connecting, onClick = onConnect)
    }
    if (confirmRemoval && server != null) {
        AlertDialog(
            onDismissRequest = { confirmRemoval = false },
            title = { Text("移除连接？") },
            text = { Text("会移除「${server.displayName}」在此设备上保存的登录信息。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemoval = false
                    model.disconnect()
                }) { Text("移除连接", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PocketReaderSettingsSheet(settings: PocketSettings, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = PocketMetrics.accountMax,
        shape = RoundedCornerShape(topStart = PocketMetrics.xl, topEnd = PocketMetrics.xl),
    ) {
        Column(Modifier.fillMaxHeight(.94f).fillMaxWidth()) {
            AccountTitleBar("阅读设置", onDone = onDismiss)
            val reader = settings.reader
            val paper = MaterialTheme.colorScheme.settingsPaper
            AccountColumn(PocketMetrics.md) {
                AccountGroup("阅读模式", paper) { AccountRow("模式", "单页") }
                AccountGroup("阅读方向", paper) {
                    AccountPicker("漫画翻页", reader.rightToLeft, listOf(true, false),
                        { if (it) "从右向左" else "从左向右" }) {
                        settings.updateReader(reader.copy(rightToLeft = it))
                    }
                    AccountDivider()
                    AccountRow("进度条", "从左向右递增")
                }
                AccountGroup("图片适配", paper) { ReaderFitPicker(settings) }
                AccountGroup("预载", paper) { ReadAheadPicker(settings) }
            }
        }
    }
}

@Composable
private fun ReaderPreferenceRows(settings: PocketSettings) {
    val reader = settings.reader
    AccountGroup(paper = MaterialTheme.colorScheme.settingsPaper) {
        AccountRow("阅读模式", "单页")
        AccountDivider()
        ReaderFitPicker(settings)
        AccountDivider()
        AccountRow(
            "从右向左阅读",
            onClick = { settings.updateReader(reader.copy(rightToLeft = !reader.rightToLeft)) },
            checked = reader.rightToLeft,
            trailing = { Switch(checked = reader.rightToLeft, onCheckedChange = null) },
        )
        AccountDivider()
        ReadAheadPicker(settings)
    }
}

@Composable
private fun ReaderFitPicker(settings: PocketSettings) {
    val reader = settings.reader
    AccountPicker("适配方式", reader.fit, PocketReaderFit.entries, PocketReaderFit::label) {
        settings.updateReader(reader.copy(fit = it))
    }
}

@Composable
private fun ReadAheadPicker(settings: PocketSettings) {
    val reader = settings.reader
    AccountPicker("提前加载", reader.readAhead, PocketSettings.ReadAheadPages, {
        if (it == 0) "关闭" else "$it 页"
    }) { settings.updateReader(reader.copy(readAhead = it)) }
}

@Composable
private fun AboutSettings() {
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    AccountGroup(paper = MaterialTheme.colorScheme.settingsPaper) {
        AccountRow("应用", "Komanga Pocket")
        AccountDivider()
        AccountRow("版本", version)
        AccountDivider()
        AccountRow("漫画来源", "Komga")
    }
}

@Composable
private fun AccountColumn(scrollClearance: Dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = PocketMetrics.accountMax).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = PocketMetrics.md, end = PocketMetrics.md, top = PocketMetrics.sm,
                bottom = PocketMetrics.xl + scrollClearance),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.accountGroupSpacing),
        content = content,
    )
}

@Composable
private fun AccountGroup(
    title: String? = null,
    paper: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
        title?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PocketMetrics.md).semantics { heading() })
        }
        Surface(Modifier.fillMaxWidth(), color = paper,
            shape = RoundedCornerShape(PocketMetrics.accountGroupRadius)) {
            Column(content = content)
        }
    }
}

@Composable
private fun AccountDivider() {
    HorizontalDivider(Modifier.padding(horizontal = PocketMetrics.md), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun AccountLink(label: String, onClick: () -> Unit) {
    AccountRow(label, onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun <T> AccountPicker(label: String, choice: T, options: List<T>, text: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AccountRow(label, text(choice), valueAccent = true, onClick = { open = true }) {
            Icon(Icons.Filled.UnfoldMore, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(PocketMetrics.md))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(text(option)) }, leadingIcon = {
                    Icon(Icons.Filled.Check, if (choice == option) "已选中" else null,
                        tint = if (choice == option) MaterialTheme.colorScheme.primary else Color.Transparent)
                }, onClick = {
                    open = false
                    onSelect(option)
                })
            }
        }
    }
}

@Composable
private fun AccountRow(
    label: String,
    value: String? = null,
    accent: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    checked: Boolean? = null,
    valueAccent: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val action = when {
        onClick == null -> Modifier
        checked == null -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        else -> Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = { onClick() })
    }
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = PocketMetrics.accountRow)
            .padding(horizontal = PocketMetrics.md, vertical = PocketMetrics.xs),
        horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(if (value == null) 1f else .42f),
            style = MaterialTheme.typography.bodyLarge,
            color = when {
                !enabled -> colors.onSurfaceVariant
                accent -> colors.primary
                else -> colors.onSurface
            })
        value?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge,
                color = if (valueAccent) colors.primary else colors.onSurfaceVariant,
                textAlign = TextAlign.End, modifier = Modifier.weight(.58f))
        }
        trailing?.invoke()
    }
}

private val SavedKomgaServer.displayName: String
    get() = Uri.parse(credentials.address).encodedAuthority ?: credentials.address
