package com.chrisshen.komangapocket.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp

@Composable
internal fun PocketWelcome(scrollClearance: Dp, model: PocketModel?, onConnect: () -> Unit, onDemo: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = PocketMetrics.gutter, top = PocketMetrics.lg,
                end = PocketMetrics.gutter, bottom = PocketMetrics.lg + scrollClearance),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.lg),
    ) {
        Masthead(editorial = true)
        Image(
            painterResource(R.drawable.welcome_manga_panel), contentDescription = null,
            modifier = Modifier.widthIn(max = PocketMetrics.compactGrid).fillMaxWidth().aspectRatio(1.33f)
                .align(Alignment.CenterHorizontally), contentScale = ContentScale.Fit,
        )
        if (model?.connecting == true) {
            PocketLoading("正在连接 Komga")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                Text("连接 Komga", style = MaterialTheme.typography.titleLarge)
                Text("添加你的服务器，打开自己的漫画库。", color = colors.onSurfaceVariant)
                val error = model?.connectionError
                if (error != null) Text(error, color = colors.error)
            }
            Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                if (model?.savedServer != null) {
                    Button(onClick = model::reconnect, shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch)) { Text("重新连接") }
                    TextButton(onClick = onConnect) { Text("编辑服务器") }
                } else {
                    Button(onClick = onConnect, shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch)) { Text("添加 Komga 服务器") }
                }
                TextButton(onClick = onDemo) { Text("浏览演示漫画库") }
            }
        }
    }
}

@Composable
internal fun KomgaServerForm(model: PocketModel, onBack: () -> Unit) {
    val saved = model.savedServer?.credentials
    var address by rememberSaveable { mutableStateOf(saved?.address.orEmpty()) }
    var auth by rememberSaveable { mutableStateOf(saved?.auth ?: KomgaAuth.Password) }
    var username by rememberSaveable { mutableStateOf(saved?.username.orEmpty()) }
    var secret by remember(auth) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val ready = !model.connecting && address.isNotBlank() && secret.isNotEmpty() &&
        (auth == KomgaAuth.ApiKey || username.isNotBlank())
    val colors = MaterialTheme.colorScheme

    fun submit() {
        if (!ready) return
        keyboard?.hide()
        model.connect(KomgaCredentials(address, auth, if (auth == KomgaAuth.Password) username else "", secret))
    }

    Scaffold(containerColor = colors.background, contentWindowInsets = WindowInsets.safeDrawing) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.widthIn(max = PocketMetrics.mediumGrid).fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.sm),
                verticalArrangement = Arrangement.spacedBy(PocketMetrics.md),
            ) {
                IconButton(onClick = onBack, enabled = !model.connecting) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
                Text("添加 Komga 服务器", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(
                    value = address, onValueChange = { address = it; model.clearConnectionError() },
                    label = { Text("服务器地址") }, placeholder = { Text("https://komga.example.com") },
                    singleLine = true, enabled = !model.connecting, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                if (address.trim().startsWith("http://", ignoreCase = true)) {
                    Text("此地址使用 HTTP，登录信息通过未加密连接发送。", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                    FilterChip(selected = auth == KomgaAuth.Password, onClick = {
                        auth = KomgaAuth.Password
                        model.clearConnectionError()
                    }, label = { Text("账号密码") }, enabled = !model.connecting)
                    FilterChip(selected = auth == KomgaAuth.ApiKey, onClick = {
                        auth = KomgaAuth.ApiKey
                        model.clearConnectionError()
                    }, label = { Text("API Key") }, enabled = !model.connecting)
                }
                if (auth == KomgaAuth.Password) {
                    OutlinedTextField(
                        value = username, onValueChange = { username = it; model.clearConnectionError() },
                        label = { Text("邮箱或用户名") }, singleLine = true, enabled = !model.connecting,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    )
                }
                OutlinedTextField(
                    value = secret, onValueChange = { secret = it; model.clearConnectionError() },
                    label = { Text(if (auth == KomgaAuth.Password) "密码" else "API Key") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !model.connecting,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password, imeAction = ImeAction.Done,
                    ), keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                model.connectionError?.let { Text(it, color = colors.error) }
                Button(
                    onClick = ::submit, enabled = ready, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch),
                ) { Text(if (model.connecting) "正在连接" else "连接服务器") }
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
