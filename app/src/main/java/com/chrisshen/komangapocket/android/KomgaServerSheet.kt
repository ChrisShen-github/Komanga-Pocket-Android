package com.chrisshen.komangapocket.android

import androidx.compose.animation.animateColorAsState

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KomgaServerSheet(model: PocketModel, editingServerId: String? = null, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val canDismiss = !model.connecting
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !model.connecting },
    )
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = { if (!model.connecting) onDismiss() },
        sheetState = sheetState,
        sheetMaxWidth = 540.dp,
        sheetGesturesEnabled = canDismiss,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        containerColor = colors.background,
        contentColor = colors.onBackground,
        scrimColor = Color.Black.copy(alpha = 0.20f),
        dragHandle = null,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = canDismiss,
            shouldDismissOnClickOutside = canDismiss,
        ),
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        // Set the height on content so the sheet can anchor against the full window.
        Column(Modifier.fillMaxHeight(0.94f).fillMaxWidth()) {
            Button(
                onClick = {
                    keyboard?.hide()
                    scope.launch {
                        sheetState.hide()
                        if (!sheetState.isVisible) onDismiss()
                    }
                },
                enabled = canDismiss,
                modifier = Modifier.padding(start = PocketMetrics.md, top = PocketMetrics.md)
                    .heightIn(min = PocketMetrics.touch),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.surface, contentColor = colors.primary,
                    disabledContainerColor = colors.surfaceVariant, disabledContentColor = colors.quietInk,
                ),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
            ) {
                Text("取消", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyLarge)
            }
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                val top = if (maxHeight < 410.dp) PocketMetrics.md else 38.dp
                KomgaServerForm(
                    model,
                    editingServerId,
                    Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = PocketMetrics.gutter).padding(top = top, bottom = PocketMetrics.xl),
                )
            }
        }
    }
}

@Composable
private fun KomgaServerForm(model: PocketModel, editingServerId: String?, modifier: Modifier) {
    val saved = model.savedServers.firstOrNull { it.id == editingServerId }?.credentials
    var address by rememberSaveable(editingServerId) { mutableStateOf(saved?.address.orEmpty()) }
    var auth by rememberSaveable(editingServerId) { mutableStateOf(saved?.auth ?: KomgaAuth.Password) }
    var username by rememberSaveable(editingServerId) { mutableStateOf(saved?.username.orEmpty()) }
    var secret by remember(auth) { mutableStateOf("") }
    val passwordLogin = auth == KomgaAuth.Password
    val busy = model.connecting
    val ready = !busy && address.isNotBlank() &&
        if (passwordLogin) username.isNotBlank() && secret.isNotEmpty() else secret.isNotBlank()
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var addressFocused by remember { mutableStateOf(false) }
    val usernameFocus = remember { FocusRequester() }
    val secretFocus = remember { FocusRequester() }
    val errorLocation = remember { BringIntoViewRequester() }
    val submitInteraction = remember { MutableInteractionSource() }

    fun submit() {
        if (!ready) return
        focus.clearFocus()
        keyboard?.hide()
        model.connect(KomgaCredentials(address, auth, if (passwordLogin) username else "", secret))
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                val iconSize = with(LocalDensity.current) { 34.sp.toDp() }
                Image(painterResource(R.drawable.app_icon), contentDescription = null,
                    modifier = Modifier.size(iconSize).clip(RoundedCornerShape(22)))
                Text("Komanga Pocket", style = typography.displaySmall.copy(
                    fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = 0.sp))
            }
            HorizontalDivider(color = colors.outlineVariant)
            Text("连接漫画库",
                style = typography.headlineSmall.copy(fontSize = 34.sp, lineHeight = 43.sp),
                modifier = Modifier.semantics { heading() })
        }
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            ConnectionInput(
                label = "Komga 服务器地址", value = address,
                onValueChange = { address = it; model.clearConnectionError() },
                enabled = !busy, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next,
                onImeAction = { if (passwordLogin) usernameFocus.requestFocus() else secretFocus.requestFocus() },
                placeholder = "https://manga.example.com",
                inputModifier = Modifier.onFocusChanged { addressFocused = it.isFocused },
            )
            if (address.trim().startsWith("http://", ignoreCase = true)) {
                Text("此地址使用 HTTP，登录信息通过未加密连接发送。",
                    style = typography.bodySmall, color = colors.onSurfaceVariant)
            }
            ConnectionAuthPicker(auth, enabled = !busy) {
                if (auth != it) {
                    if (!addressFocused) focus.clearFocus()
                    auth = it
                    model.clearConnectionError()
                }
            }
            if (passwordLogin) {
                ConnectionInput(
                    label = "邮箱或用户名", value = username,
                    onValueChange = { username = it; model.clearConnectionError() },
                    enabled = !busy, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next,
                    onImeAction = { secretFocus.requestFocus() }, contentType = ContentType.Username,
                    inputModifier = Modifier.focusRequester(usernameFocus),
                )
            }
            ConnectionInput(
                label = if (passwordLogin) "密码" else "API Key", value = secret,
                onValueChange = { secret = it; model.clearConnectionError() },
                enabled = !busy, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go,
                onImeAction = ::submit, contentType = if (passwordLogin) ContentType.Password else null,
                inputModifier = Modifier.focusRequester(secretFocus),
            )
        }
        model.connectionError?.let { error ->
            LaunchedEffect(error) { errorLocation.bringIntoView() }
            Row(
                Modifier.fillMaxWidth().bringIntoViewRequester(errorLocation)
                    .background(colors.errorContainer, RoundedCornerShape(10.dp))
                    .padding(PocketMetrics.sm).semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null,
                    modifier = Modifier.size(20.dp), tint = colors.onErrorContainer)
                Text(error, style = typography.bodyMedium, color = colors.onErrorContainer)
            }
        }
        Button(
            onClick = ::submit, enabled = ready, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch).pocketPress(submitInteraction, 0.98f),
            interactionSource = submitInteraction,
            colors = ButtonDefaults.buttonColors(
                disabledContainerColor = if (busy) colors.primary else colors.surfaceVariant,
                disabledContentColor = if (busy) colors.onPrimary else colors.quietInk,
            ),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = colors.onPrimary, strokeWidth = 2.dp)
                }
                Text(if (busy) "正在连接…" else "连接服务器", style = typography.titleMedium,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ConnectionAuthPicker(auth: KomgaAuth, enabled: Boolean, onSelect: (KomgaAuth) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Text("认证方式", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
        BoxWithConstraints(
            Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                .padding(PocketMetrics.xxs).selectableGroup(),
        ) {
            val stack = maxWidth < 210.dp || LocalDensity.current.fontScale >= 1.6f
            if (stack) {
                Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                    KomgaAuth.entries.forEach { choice ->
                        ConnectionAuthOption(choice, auth == choice, enabled, Modifier.fillMaxWidth()) { onSelect(choice) }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                    KomgaAuth.entries.forEach { choice ->
                        ConnectionAuthOption(choice, auth == choice, enabled, Modifier.weight(1f)) { onSelect(choice) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionAuthOption(
    choice: KomgaAuth, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (selected) colors.surface else Color.Transparent, PocketMotion.selection(), label = "Auth background",
    )
    val ink by animateColorAsState(
        if (selected) colors.primary else colors.onSurfaceVariant, PocketMotion.selection(), label = "Auth ink",
    )
    Box(
        modifier.heightIn(min = PocketMetrics.touch).clip(MaterialTheme.shapes.small)
            .background(background)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = PocketMetrics.xs, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val title = if (choice == KomgaAuth.Password) "密码登录" else "API Key"
        Text(title, color = ink,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun ConnectionInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
    placeholder: String? = null,
    contentType: ContentType? = null,
    inputModifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val shape = RoundedCornerShape(10.dp)
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Text(label, style = typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.semantics { hideFromAccessibility() })
        BasicTextField(
            value = value, onValueChange = onValueChange, enabled = enabled, singleLine = true,
            modifier = inputModifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .semantics {
                    contentDescription = label
                    if (contentType != null) this.contentType = contentType
                },
            textStyle = typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onNext = { onImeAction() }, onGo = { onImeAction() }),
            visualTransformation = if (keyboardType == KeyboardType.Password) PasswordVisualTransformation()
                else VisualTransformation.None,
            decorationBox = { innerField ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch)
                        .background(colors.surface, shape)
                        .border(if (focused) 1.5.dp else 1.dp, if (focused) colors.primary else colors.outline, shape)
                        .padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, style = typography.bodyLarge, color = colors.quietInk,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { hideFromAccessibility() })
                    }
                    innerField()
                }
            },
        )
    }
}
