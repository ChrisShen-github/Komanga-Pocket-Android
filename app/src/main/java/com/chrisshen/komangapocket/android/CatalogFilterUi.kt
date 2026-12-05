package com.chrisshen.komangapocket.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.Collator

internal enum class CatalogSheet { Filters, Order, Layout }

internal const val DemoCatalogLibraryId = "demo"

private enum class CatalogSecondary(val title: String, val all: String) {
    Author("作者", "所有作者"),
    Tag("标签", "全部标签"),
    Folder("收藏夹", "不限收藏夹"),
}

@Composable
internal fun CatalogToolButtons(
    filters: CatalogFilters,
    order: CatalogOrder,
    layout: CatalogLayout,
    onOpen: (CatalogSheet) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        val filterTitle = if (filters.count == 0) "筛选" else "筛选 ${filters.count}"
        CatalogTool(filterTitle, Icons.Filled.FilterList, filters.count != 0) { onOpen(CatalogSheet.Filters) }
        CatalogTool("排序", Icons.Filled.SwapVert, order != CatalogOrder.Shelf) { onOpen(CatalogSheet.Order) }
        CatalogTool("布局", Icons.Filled.GridView, layout != CatalogLayout.Standard) { onOpen(CatalogSheet.Layout) }
    }
}

@Composable
private fun CatalogTool(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val background by animateColorAsState(
        if (active) colors.primaryContainer else colors.surface, PocketMotion.reveal(), label = "Catalog tool fill",
    )
    val ink by animateColorAsState(
        if (active) colors.primary else colors.onSurface, PocketMotion.reveal(), label = "Catalog tool ink",
    )
    val outline by animateColorAsState(
        if (active) colors.primaryContainer else colors.outlineVariant, PocketMotion.reveal(), label = "Catalog tool outline",
    )
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = PocketMetrics.touch).pocketPress(interactions),
        interactionSource = interactions,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = background,
            contentColor = ink,
        ),
        border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, outline),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = PocketMetrics.sm),
    ) {
        Row(Modifier.animateContentSize(animationSpec = PocketMotion.layout()),
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, Modifier.size(PocketMetrics.md))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AppliedCatalogFilters(
    filters: CatalogFilters,
    libraries: List<KomgaLibrary>,
    folders: List<CatalogFavoriteFolder>,
    onChange: (CatalogFilters) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        libraries.firstOrNull { it.id == filters.libraryId }?.let {
            CatalogRemoveChip(it.name) { onChange(filters.copy(libraryId = null)) }
        }
        filters.readingStatus?.let {
            CatalogRemoveChip(it.label) { onChange(filters.copy(readingStatus = null)) }
        }
        filters.author?.let { CatalogRemoveChip(it) { onChange(filters.copy(author = null)) } }
        filters.tag?.let { CatalogRemoveChip(it) { onChange(filters.copy(tag = null)) } }
        folders.firstOrNull { it.id == filters.folderId }?.let {
            CatalogRemoveChip(it.name) { onChange(filters.copy(folderId = null)) }
        }
    }
}

@Composable
private fun CatalogRemoveChip(title: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    FilterChip(
        selected = true,
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = "清除筛选：$title" }.heightIn(min = PocketMetrics.touch)
            .pocketPress(interactions),
        interactionSource = interactions,
        label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = null, Modifier.size(PocketMetrics.md)) },
        shape = RoundedCornerShape(9.dp),
        border = null,
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.primaryContainer,
            selectedLabelColor = colors.onSurface, selectedTrailingIconColor = colors.onSurface),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CatalogFilterSheet(
    current: CatalogFilters,
    libraries: List<KomgaLibrary>,
    folders: List<CatalogFavoriteFolder>,
    index: PocketLoad<List<KomgaSeries>>,
    onRetry: () -> Unit,
    onApply: (CatalogFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var draft by rememberSaveable(stateSaver = CatalogFilters.Saver) { mutableStateOf(current) }
    var destination by rememberSaveable { mutableStateOf<CatalogSecondary?>(null) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val filterScroll = rememberScrollState()
    val all = (index as? PocketLoad.Ready)?.value
    val authors = remember(all) { all.orEmpty().flatMap(KomgaSeries::authors).distinct().sortedWith(Collator.getInstance()) }
    val tags = remember(all) { all.orEmpty().flatMap(KomgaSeries::tags).distinct().sortedWith(Collator.getInstance()) }

    LaunchedEffect(folders) {
        if (draft.folderId != null && folders.none { it.id == draft.folderId }) {
            draft = draft.copy(folderId = null)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = colors.surface,
        sheetMaxWidth = PocketMetrics.accountMax,
        shape = RoundedCornerShape(topStart = PocketMetrics.lg, topEnd = PocketMetrics.lg),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = destination == null),
    ) {
        BackHandler(destination != null) { destination = null }
        AnimatedContent(
            targetState = destination,
            transitionSpec = {
                val direction = if (targetState == null) {
                    AnimatedContentTransitionScope.SlideDirection.End
                } else {
                    AnimatedContentTransitionScope.SlideDirection.Start
                }
                (slideIntoContainer(direction, PocketMotion.layout()) + fadeIn(PocketMotion.reveal()))
                    .togetherWith(slideOutOfContainer(direction, PocketMotion.layout()) + fadeOut(PocketMotion.reveal()))
                    .using(SizeTransform { _, _ -> PocketMotion.layout() })
            },
            label = "Catalog filter page",
        ) { secondary ->
            if (secondary != null) {
                val options = when (secondary) {
                    CatalogSecondary.Author -> authors.map { it to it }
                    CatalogSecondary.Tag -> tags.map { it to it }
                    CatalogSecondary.Folder -> folders.map { it.id to it.name }
                }
                val selection = when (secondary) {
                    CatalogSecondary.Author -> draft.author
                    CatalogSecondary.Tag -> draft.tag
                    CatalogSecondary.Folder -> draft.folderId
                }
                CatalogFilterOptionPage(secondary, options, selection, onBack = { destination = null }) { value ->
                    draft = when (secondary) {
                        CatalogSecondary.Author -> draft.copy(author = value)
                        CatalogSecondary.Tag -> draft.copy(tag = value)
                        CatalogSecondary.Folder -> draft.copy(folderId = value)
                    }
                    destination = null
                }
            } else {
                Column(Modifier.fillMaxWidth().fillMaxHeight(.56f)) {
                    CatalogSheetHeading("筛选漫画", "已选 ${draft.count} 项", onDismiss)
                    HorizontalDivider(color = colors.outlineVariant)
                    Column(Modifier.weight(1f).verticalScroll(filterScroll).padding(
                        horizontal = PocketMetrics.gutter, vertical = PocketMetrics.md,
                    ), verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                        CatalogFilterGroup("漫画库") {
                            CatalogFilterChip("全部漫画库", draft.libraryId == null) {
                                draft = draft.copy(libraryId = null)
                            }
                            libraries.forEach { library ->
                                CatalogFilterChip(library.name, draft.libraryId == library.id) {
                                    draft = draft.copy(libraryId = library.id)
                                }
                            }
                        }
                        CatalogFilterGroup("阅读状态") {
                            CatalogFilterChip("全部状态", draft.readingStatus == null) {
                                draft = draft.copy(readingStatus = null)
                            }
                            CatalogReadingStatus.entries.forEach { status ->
                                CatalogFilterChip(status.label, draft.readingStatus == status) {
                                    draft = draft.copy(readingStatus = status)
                                }
                            }
                        }
                        if (authors.isNotEmpty() || tags.isNotEmpty() || folders.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceVariant,
                                border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, colors.outlineVariant),
                            ) {
                                Column {
                                    if (authors.isNotEmpty()) CatalogSecondaryRow(CatalogSecondary.Author,
                                        draft.author) { destination = CatalogSecondary.Author }
                                    if (tags.isNotEmpty()) {
                                        if (authors.isNotEmpty()) CatalogSecondaryDivider()
                                        CatalogSecondaryRow(CatalogSecondary.Tag, draft.tag) { destination = CatalogSecondary.Tag }
                                    }
                                    if (folders.isNotEmpty()) {
                                        if (authors.isNotEmpty() || tags.isNotEmpty()) CatalogSecondaryDivider()
                                        CatalogSecondaryRow(CatalogSecondary.Folder,
                                            folders.firstOrNull { it.id == draft.folderId }?.name) {
                                            destination = CatalogSecondary.Folder
                                        }
                                    }
                                }
                            }
                        }
                        when (index) {
                            is PocketLoad.Failed -> PocketRetry(index.message, onRetry)
                            PocketLoad.Loading -> PocketLoading("正在加载作者和标签")
                            else -> Unit
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.xs),
                        horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { draft = CatalogFilters() }, enabled = draft.count > 0) { Text("重置") }
                        Button(onClick = { onApply(draft) }, shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).heightIn(min = PocketMetrics.touch)) { Text("显示结果") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogSecondaryDivider() {
    HorizontalDivider(Modifier.padding(horizontal = PocketMetrics.sm),
        color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun CatalogFilterOptionPage(
    kind: CatalogSecondary,
    options: List<Pair<String, String>>,
    selected: String?,
    onBack: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    var text by rememberSaveable(kind) { mutableStateOf("") }
    val filtered = remember(options, text) {
        options.filter { (_, name) -> name.contains(text.trim(), ignoreCase = true) }
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(.90f)) {
        CatalogSheetHeading(kind.title, onClose = onBack, returnsToFilters = true)
        OutlinedTextField(value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = PocketMetrics.gutter),
            label = { Text("搜索${kind.title}") }, singleLine = true)
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = PocketMetrics.gutter)) {
            item { CatalogOption(kind.all, selected == null) { onSelect(null) } }
            items(filtered, key = { it.first }) { (id, name) ->
                CatalogOption(name, id == selected) { onSelect(id) }
            }
            if (filtered.isEmpty()) item {
                Text("没有匹配的${kind.title}", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(PocketMetrics.md))
            }
        }
    }
}

@Composable
private fun CatalogFilterGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) { content() }
    }
}

@Composable
private fun CatalogFilterChip(title: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val background by animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceVariant,
        PocketMotion.reveal(), label = "Filter chip fill")
    val ink by animateColorAsState(if (selected) colors.primary else colors.onSurface,
        PocketMotion.reveal(), label = "Filter chip ink")
    FilterChip(
        selected = selected, onClick = onClick,
        modifier = Modifier.heightIn(min = PocketMetrics.touch).pocketPress(interactions)
            .animateContentSize(animationSpec = PocketMotion.reveal()),
        interactionSource = interactions,
        label = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (selected) ({
            Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(PocketMetrics.md))
        }) else null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = background,
            selectedContainerColor = background,
            labelColor = ink,
            selectedLabelColor = ink,
            selectedLeadingIconColor = ink,
        ),
        shape = RoundedCornerShape(9.dp), border = null,
    )
}

@Composable
private fun CatalogSecondaryRow(kind: CatalogSecondary, current: String?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch)
        .pocketPress(interactions, scale = 0.99f)
        .selectable(selected = current != null, interactionSource = interactions, indication = LocalIndication.current,
            onClick = onClick, role = Role.Button)
        .padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Text(kind.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(.45f))
        Text(current ?: kind.all, style = MaterialTheme.typography.bodyMedium,
            color = if (current == null) colors.onSurfaceVariant else colors.primary,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(.55f))
        Icon(Icons.Filled.ChevronRight, contentDescription = null, Modifier.size(PocketMetrics.md))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> CatalogChoiceSheet(
    title: String, options: List<T>, current: T, label: (T) -> String, onSelect: (T) -> Unit, onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = PocketMetrics.accountMax, containerColor = colors.surface,
    ) {
        CatalogSheetHeading(title, onClose = onDismiss)
        HorizontalDivider(color = colors.outlineVariant)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.md),
            verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
            options.forEach { option -> CatalogOption(label(option), current == option) { onSelect(option) } }
        }
    }
}

@Composable
private fun CatalogOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch).pocketPress(interactions, scale = 0.99f)
        .clip(RoundedCornerShape(14.dp))
        .background(if (selected) colors.surfaceVariant else colors.surface)
        .selectable(selected, interactionSource = interactions, indication = LocalIndication.current,
            onClick = onClick, role = Role.RadioButton)
        .padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (selected) colors.primary else colors.onSurface,
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary)
    }
}

@Composable
private fun CatalogSheetHeading(
    title: String,
    subtitle: String? = null,
    onClose: () -> Unit,
    returnsToFilters: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
        if (returnsToFilters) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回筛选")
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (!returnsToFilters) {
            IconButton(onClick = onClose,
                modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                Icon(Icons.Filled.Close, contentDescription = "关闭")
            }
        }
    }
}
