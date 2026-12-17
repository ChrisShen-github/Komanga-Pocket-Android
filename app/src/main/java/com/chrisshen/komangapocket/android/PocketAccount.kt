package com.chrisshen.komangapocket.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

internal enum class PocketAccountPage(val title: String) {
    Servers("服务器"),
    History("阅读历史"),
    Statistics("本机阅读统计"),
    Downloads("下载"),
    Cache("缓存"),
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
    onFavorites: () -> Unit,
    appLock: PocketAppLock?,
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
                if (model?.savedServers?.isNotEmpty() == true) {
                    AccountDivider()
                    AccountLink("管理服务器") { onPage(PocketAccountPage.Servers) }
                }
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
        if (model != null && (saved != null || model.syncConflict != null || model.syncPending)) {
            AccountGroup("阅读") {
                if (saved != null) {
                    AccountLink("阅读历史") { onPage(PocketAccountPage.History) }
                    AccountDivider()
                    AccountLink("阅读统计") { onPage(PocketAccountPage.Statistics) }
                    AccountDivider()
                    AccountLink("下载") { onPage(PocketAccountPage.Downloads) }
                    AccountDivider()
                    AccountRow("我的收藏", accent = true, onClick = onFavorites)
                    AccountDivider()
                    AccountLink("缓存") { onPage(PocketAccountPage.Cache) }
                }
                if (model.syncConflict != null) {
                    if (saved != null) AccountDivider()
                    AccountRow("处理不同的阅读位置", accent = true, onClick = model::presentConflict)
                }
                if (model.syncPending) {
                    if (saved != null || model.syncConflict != null) AccountDivider()
                    AccountRow("重试同步", accent = true, onClick = model::flushProgress)
                }
            }
        }
        AccountGroup("设置") {
            AccountLink("外观") { onPage(PocketAccountPage.Appearance) }
            AccountDivider()
            if (appLock != null) {
                PocketLockSetting(appLock)
                AccountDivider()
            }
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
    onConnect: (String?) -> Unit,
) {
    Column(Modifier.widthIn(max = PocketMetrics.accountMax).fillMaxWidth()) {
        AccountTitleBar(page.title, onBack = onBack)
        if (page == PocketAccountPage.History || page == PocketAccountPage.Downloads) {
            if (page == PocketAccountPage.History) PocketReadingHistory(model, scrollClearance)
            else PocketDownloadList(model, scrollClearance)
            return@Column
        }
        AccountColumn(scrollClearance) {
            when (page) {
                PocketAccountPage.Servers -> ServerSettings(model, onConnect)
                PocketAccountPage.Statistics -> PocketReadingStatistics(model.localCollection.shelf)
                PocketAccountPage.History, PocketAccountPage.Downloads -> Unit
                PocketAccountPage.Cache -> PocketCacheSettings(model)
                PocketAccountPage.Appearance -> AccountGroup {
                    AccountPicker("主题", model.settings.appearance, PocketAppearance.entries,
                        PocketAppearance::label, onSelect = model.settings::updateAppearance)
                }
                PocketAccountPage.Reader -> ReaderPreferenceRows(model.settings)
                PocketAccountPage.About -> AboutSettings()
            }
        }
    }
}

@Composable
internal fun AccountTitleBar(title: String, onBack: (() -> Unit)? = null, onDone: (() -> Unit)? = null) {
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
private fun ServerSettings(model: PocketModel, onConnect: (String?) -> Unit) {
    val activeServerId = model.savedServer?.id
    val colors = MaterialTheme.colorScheme
    var menuServerId by remember { mutableStateOf<String?>(null) }
    var renameServerId by rememberSaveable { mutableStateOf<String?>(null) }
    var removeServerId by rememberSaveable { mutableStateOf<String?>(null) }
    var nickname by rememberSaveable { mutableStateOf("") }
    AccountGroup {
        for (server in model.savedServers) {
            val current = server.id == activeServerId
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = PocketMetrics.accountRow)
                        .selectable(selected = current, enabled = !model.connecting,
                            role = Role.RadioButton, onClick = { model.selectServer(server.id) })
                        .padding(start = PocketMetrics.md, top = PocketMetrics.sm, bottom = PocketMetrics.sm),
                    horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                        Text(server.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(server.identity.name, style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    if (current) Icon(Icons.Filled.Check, "当前服务器", tint = colors.primary)
                }
                Box {
                    IconButton(onClick = { menuServerId = server.id }, enabled = !model.connecting) {
                        Icon(Icons.Filled.MoreHoriz, "${server.displayName}的服务器操作")
                    }
                    PocketActionMenu(expanded = menuServerId == server.id, onDismissRequest = { menuServerId = null }) {
                        PocketActionMenuItem("重命名") {
                            menuServerId = null
                            renameServerId = server.id
                            nickname = server.nickname
                        }
                        PocketActionMenuItem("编辑连接") {
                            menuServerId = null
                            onConnect(server.id)
                        }
                        PocketActionMenuItem("移除连接", destructive = true) {
                            menuServerId = null
                            removeServerId = server.id
                        }
                    }
                }
            }
            AccountDivider()
        }
        Row(
            Modifier.fillMaxWidth().background(colors.settingsPaper)
                .clickable(enabled = !model.connecting, role = Role.Button, onClick = { onConnect(null) })
                .heightIn(min = PocketMetrics.accountRow).padding(horizontal = PocketMetrics.md),
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (model.connecting) colors.onSurfaceVariant else colors.primary
            Icon(Icons.Filled.Add, contentDescription = null, tint = tint)
            Text("新增服务器", style = MaterialTheme.typography.bodyLarge, color = tint)
        }
    }
    model.serverManagementError?.let { error ->
        Text(error, style = MaterialTheme.typography.bodyMedium, color = colors.error,
            modifier = Modifier.padding(horizontal = PocketMetrics.md))
    }
    renameServerId?.let { id ->
        AlertDialog(
            onDismissRequest = { renameServerId = null },
            title = { Text("服务器名称") },
            text = {
                OutlinedTextField(value = nickname, onValueChange = { nickname = it },
                    singleLine = true, label = { Text("昵称") })
            },
            confirmButton = {
                TextButton(onClick = { model.renameServer(id, nickname); renameServerId = null }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameServerId = null }) { Text("取消") } },
        )
    }
    model.savedServers.firstOrNull { it.id == removeServerId }?.let { server ->
        AlertDialog(
            onDismissRequest = { removeServerId = null },
            title = { Text("移除连接？") },
            text = { Text("会移除「${server.displayName}」在此设备上的登录信息、下载、收藏和阅读记录。") },
            confirmButton = {
                TextButton(onClick = {
                    removeServerId = null
                    model.removeServer(server.id)
                }) { Text("移除连接", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { removeServerId = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PocketReaderSettingsSheet(
    settings: PocketSettings,
    bookmarks: Set<Int> = emptySet(),
    onBookmark: (Int) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val paperBackground = MaterialTheme.colorScheme.background
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = paperBackground,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = PocketMetrics.accountMax,
        shape = RoundedCornerShape(topStart = PocketMetrics.xl, topEnd = PocketMetrics.xl),
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = settings.reader.background == PocketReaderBackground.Light,
            isAppearanceLightNavigationBars = paperBackground.luminance() > 0.5f,
        ),
    ) {
        Column(Modifier.fillMaxHeight(.94f).fillMaxWidth()) {
            AccountTitleBar("阅读设置", onDone = onDismiss)
            val reader = settings.reader
            val paper = MaterialTheme.colorScheme.settingsPaper
            AccountColumn(PocketMetrics.md) {
                AccountGroup("阅读模式", paper) { ReaderModePicker("模式", settings) }
                AccountGroup("阅读方向", paper) {
                    AccountPicker("漫画翻页", reader.rightToLeft, listOf(true, false),
                        { if (it) "从右向左" else "从左向右" }) {
                        settings.updateReader(reader.copy(rightToLeft = it))
                    }
                    AccountDivider()
                    AccountPicker("进度条", reader.progressRightToLeft, listOf(false, true),
                        { if (it) "从右向左递增" else "从左向右递增" }) {
                        settings.updateReader(reader.copy(progressRightToLeft = it))
                    }
                }
                AccountGroup("图片适配", paper) { ReaderFitPicker(settings) }
                Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                    AccountGroup("手势", paper) {
                        ReaderGestureRows(settings)
                        AccountDivider()
                        AccountRow(
                            "双指缩放",
                            onClick = { settings.updateReader(reader.copy(allowsZoom = !reader.allowsZoom)) },
                            checked = reader.allowsZoom,
                            trailing = { Switch(checked = reader.allowsZoom, onCheckedChange = null) },
                        )
                    }
                    Text(
                        "滑动翻页和边缘点按用于单页、双页。点按画面中央可显示或隐藏工具栏。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = PocketMetrics.md),
                    )
                }
                AccountGroup("显示", paper) {
                    AccountPicker("页面背景", reader.background, PocketReaderBackground.entries,
                        PocketReaderBackground::label) {
                        settings.updateReader(reader.copy(background = it))
                    }
                    AccountDivider()
                    ReaderBrightnessSetting(settings)
                }
                AccountGroup("预加载", paper) { ReadAheadPicker(settings, label = "提前加载页数") }
                if (bookmarks.isNotEmpty()) {
                    AccountGroup("本章书签", paper) {
                        bookmarks.sorted().forEachIndexed { index, page ->
                            if (index > 0) AccountDivider()
                            Row(
                                Modifier.fillMaxWidth().clickable(role = Role.Button) { onBookmark(page) }
                                    .heightIn(min = PocketMetrics.accountRow).padding(horizontal = PocketMetrics.md),
                                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Bookmark, null, Modifier.size(PocketMetrics.md),
                                    tint = MaterialTheme.colorScheme.primary)
                                Text("第 ${page + 1} 页", style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPreferenceRows(settings: PocketSettings) {
    val reader = settings.reader
    AccountGroup(paper = MaterialTheme.colorScheme.settingsPaper) {
        ReaderModePicker("阅读模式", settings)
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
        ReaderGestureRows(settings)
        AccountDivider()
        ReadAheadPicker(settings)
    }
}

@Composable
private fun ReaderModePicker(label: String, settings: PocketSettings) {
    val reader = settings.reader
    AccountPicker(label, reader.mode, PocketReaderMode.entries, PocketReaderMode::label) {
        settings.updateReader(reader.copy(mode = it))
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
private fun ReadAheadPicker(settings: PocketSettings, label: String = "提前加载") {
    val reader = settings.reader
    AccountPicker(label, reader.readAhead, PocketSettings.ReadAheadPages, {
        if (it == 0) "关闭" else "$it 页"
    }) { settings.updateReader(reader.copy(readAhead = it)) }
}

@Composable
private fun ReaderGestureRows(settings: PocketSettings) {
    val reader = settings.reader
    AccountPicker("翻页手势", reader.turnGesture, PocketReaderTurnGesture.entries, PocketReaderTurnGesture::label) {
        settings.updateReader(reader.copy(turnGesture = it))
    }
    when (reader.turnGesture) {
        PocketReaderTurnGesture.Swipe -> {
            AccountDivider()
            AccountPicker(
                "滑动前进方向", reader.swipeDirection, PocketReaderTurnDirection.entries,
                text = {
                    when (it) {
                        PocketReaderTurnDirection.Following -> if (reader.rightToLeft) "随阅读方向（右滑到下一页）"
                            else "随阅读方向（左滑到下一页）"
                        PocketReaderTurnDirection.Left -> "左滑到下一页"
                        PocketReaderTurnDirection.Right -> "右滑到下一页"
                    }
                },
                stackedValue = true,
            ) { settings.updateReader(reader.copy(swipeDirection = it)) }
        }
        PocketReaderTurnGesture.Tap -> {
            AccountDivider()
            AccountPicker(
                "点按前进区域", reader.tapDirection, PocketReaderTurnDirection.entries,
                text = {
                    when (it) {
                        PocketReaderTurnDirection.Following -> if (reader.rightToLeft) "随阅读方向（点左侧到下一页）"
                            else "随阅读方向（点右侧到下一页）"
                        PocketReaderTurnDirection.Left -> "点左侧到下一页"
                        PocketReaderTurnDirection.Right -> "点右侧到下一页"
                    }
                },
                stackedValue = true,
            ) { settings.updateReader(reader.copy(tapDirection = it)) }
            AccountDivider()
            AccountPicker("边缘点按宽度", reader.tapWidth, PocketSettings.EdgeTapWidths, { "每侧 $it%" }) {
                settings.updateReader(reader.copy(tapWidth = it))
            }
        }
        PocketReaderTurnGesture.Off -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderBrightnessSetting(settings: PocketSettings) {
    val colors = MaterialTheme.colorScheme
    val brightness = settings.reader.brightness
    val range = PocketSettings.BrightnessRange
    val percent = "${(brightness * 100).roundToInt()}%"
    val fraction = (brightness - range.start) / (range.endInclusive - range.start)
    DisposableEffect(settings) {
        onDispose { settings.saveReaderBrightness() }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = PocketMetrics.md, vertical = PocketMetrics.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
            Text("页图亮度", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(percent, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
            Icon(Icons.Filled.LightMode, null, Modifier.size(PocketMetrics.md), tint = colors.onSurfaceVariant)
            Slider(
                value = brightness,
                onValueChange = settings::previewReaderBrightness,
                onValueChangeFinished = settings::saveReaderBrightness,
                valueRange = range,
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = "页图亮度"
                    stateDescription = percent
                },
                thumb = {
                    Box(
                        Modifier.width(PocketMetrics.xl).height(PocketMetrics.lg)
                            .shadow(PocketMetrics.xxs, CircleShape)
                            .background(colors.settingsPaper, CircleShape)
                            .border(PocketMetrics.hairline, colors.outlineVariant, CircleShape),
                    )
                },
                track = {
                    Box(Modifier.fillMaxWidth().height(PocketMetrics.xxs)
                        .background(colors.outlineVariant, CircleShape)) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary, CircleShape))
                    }
                },
            )
            Icon(Icons.Filled.LightMode, null, Modifier.size(PocketMetrics.lg), tint = colors.onSurfaceVariant)
        }
        if (brightness < range.endInclusive) {
            TextButton(
                onClick = {
                    settings.previewReaderBrightness(range.endInclusive)
                    settings.saveReaderBrightness()
                },
                modifier = Modifier.align(Alignment.End),
            ) { Text("重置亮度") }
        }
    }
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
        AccountRow("作者", "菜菜子")
        AccountDivider()
        AccountRow("版本", version)
        AccountDivider()
        AccountRow("漫画来源", "Komga")
    }
}

@Composable
internal fun AccountColumn(scrollClearance: Dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = PocketMetrics.accountMax).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = PocketMetrics.md, end = PocketMetrics.md, top = PocketMetrics.sm,
                bottom = PocketMetrics.xl + scrollClearance),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.accountGroupSpacing),
        content = content,
    )
}

@Composable
internal fun AccountGroup(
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
internal fun AccountDivider() {
    HorizontalDivider(Modifier.padding(horizontal = PocketMetrics.md), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun AccountLink(label: String, onClick: () -> Unit) {
    AccountRow(label, onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun <T> AccountPicker(
    label: String,
    choice: T,
    options: List<T>,
    text: (T) -> String,
    stackedValue: Boolean = false,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val chevrons: @Composable () -> Unit = {
        Icon(Icons.Filled.UnfoldMore, null, tint = colors.primary, modifier = Modifier.size(PocketMetrics.md))
    }
    Box {
        if (stackedValue) {
            Column(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }
                    .padding(horizontal = PocketMetrics.md, vertical = PocketMetrics.sm),
                verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
            ) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text(choice), style = MaterialTheme.typography.bodyLarge, color = colors.primary,
                        modifier = Modifier.weight(1f, fill = false))
                    chevrons()
                }
            }
        } else {
            AccountRow(label, text(choice), valueAccent = true, onClick = { open = true }, trailing = chevrons)
        }
        PocketOptionMenu(label, open, onDismissRequest = { open = false }, choice = choice,
            options = options, text = text) { option ->
            open = false
            onSelect(option)
        }
    }
}

@Composable
internal fun AccountRow(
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
