package com.lyrnox.edgessh.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.lyrnox.edgessh.data.FingerprintStore
import com.lyrnox.edgessh.data.HostStore
import com.lyrnox.edgessh.data.Snippet
import com.lyrnox.edgessh.data.SnippetStore
import com.lyrnox.edgessh.ssh.FingerprintUnknownException
import com.lyrnox.edgessh.ssh.SshConnection
import com.lyrnox.edgessh.ssh.connectionErrorMessage
import com.lyrnox.edgessh.terminal.InputBacklogException
import com.lyrnox.edgessh.terminal.SshTerminalController
import com.lyrnox.edgessh.terminal.TerminalClient
import com.lyrnox.edgessh.terminal.TerminalText
import com.termux.view.TerminalView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TerminalUiState {
    data object Connecting : TerminalUiState
    data class FingerprintPrompt(val prompt: FingerprintUnknownException) : TerminalUiState
    data class Connected(val title: String, val endpoint: String) : TerminalUiState
    data class Error(val message: String) : TerminalUiState
    data object Disconnected : TerminalUiState
}

internal data class PastePrompt(val text: String, val execute: Boolean)

/** 导航条目拥有连接。旋转屏幕或临时打开文件管理时仅解绑视图，返回即恢复会话。 */
class TerminalViewModel(app: Application, private val hostId: String) : AndroidViewModel(app) {
    private val appCtx get() = getApplication<Application>()
    private var sessionJob: Job? = null
    var uiState by mutableStateOf<TerminalUiState>(TerminalUiState.Connecting)
        private set
    var controller by mutableStateOf<SshTerminalController?>(null)
        private set
    internal var pendingPaste by mutableStateOf<PastePrompt?>(null)
        private set
    internal val client = TerminalClient({ controller }) { requestPaste(it) }

    init { connect() }

    fun connect() = startSession(null)

    fun acceptFingerprint() {
        val prompt = (uiState as? TerminalUiState.FingerprintPrompt)?.prompt ?: return
        startSession(prompt)
    }

    private fun startSession(trust: FingerprintUnknownException?) {
        disconnect()
        uiState = TerminalUiState.Connecting
        sessionJob = viewModelScope.launch {
            // 每次尝试仅清理自己的实例；迟到的旧连接绝不会关闭新连接或覆盖其状态。
            var connection: SshConnection? = null
            var owned: SshTerminalController? = null
            try {
                val conn = withContext(Dispatchers.IO) {
                    val store = FingerprintStore(appCtx)
                    if (trust != null) store.put(trust.hostname, trust.port, trust.sha256Fingerprint)
                    SshConnection(store)
                }
                connection = conn
                val host = withContext(Dispatchers.IO) {
                    val target = HostStore(appCtx).get(hostId) ?: error("找不到主机，可能已被删除")
                    conn.connect(target, buildSshCredentials(appCtx, target), 15_000)
                    target
                }
                // TerminalSession 的 Handler 必须在主线程创建。Shell 成功后才显示键盘。
                val ctl = SshTerminalController(conn, client)
                owned = ctl
                withContext(Dispatchers.IO) { ctl.start(80, 24) }
                controller = ctl
                uiState = TerminalUiState.Connected(host.name, host.endpoint)
                val cause = ctl.awaitDisconnect()
                uiState = when (cause) {
                    null -> TerminalUiState.Disconnected
                    is InputBacklogException -> TerminalUiState.Error(cause.message.orEmpty())
                    else -> TerminalUiState.Error("终端连接中断，请检查网络后重连。")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: FingerprintUnknownException) {
                ensureActive()
                uiState = TerminalUiState.FingerprintPrompt(e)
            } catch (e: Exception) {
                ensureActive()
                uiState = TerminalUiState.Error(connectionErrorMessage(e))
            } finally {
                if (isActive) {
                    controller = null
                    pendingPaste = null
                }
                withContext(NonCancellable + Dispatchers.IO) {
                    owned?.close() ?: connection?.disconnect()
                }
            }
        }
    }

    fun disconnect() {
        sessionJob?.cancel()
        sessionJob = null
        controller = null
        pendingPaste = null
        uiState = TerminalUiState.Disconnected
    }

    fun fillSnippet(snippet: Snippet) = requestPaste(snippet.command, fillOnly = true)
    fun runSnippet(snippet: Snippet) = requestPaste(snippet.command, execute = true)

    private fun requestPaste(raw: String, execute: Boolean = false, fillOnly: Boolean = false) {
        if (controller == null) return
        if (raw.length > TerminalText.MAX_LENGTH) {
            Toast.makeText(appCtx, "文字过长，请分段粘贴（每次最多 32768 个字符）", Toast.LENGTH_SHORT).show()
            return
        }
        val text = if (fillOnly) TerminalText.forFill(raw) else TerminalText.forPaste(raw)
        if (text.isEmpty()) return
        if (execute || '\n' in text || '\t' in text) {
            pendingPaste = PastePrompt(text, execute)
        } else {
            controller?.termSession?.emulator?.paste(text)
        }
    }

    fun dismissPaste() { pendingPaste = null }

    fun confirmPaste() {
        val prompt = pendingPaste ?: return
        pendingPaste = null
        val session = controller?.termSession ?: return
        session.emulator.paste(prompt.text)
        if (prompt.execute) session.write("\r")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(nav: NavController, hostId: String) {
    val app = LocalContext.current.applicationContext as Application
    val vm: TerminalViewModel = viewModel(
        key = "terminal-$hostId",
        factory = HostScopedFactory(app, hostId, ::TerminalViewModel),
    )
    val state = vm.uiState
    val connected = state as? TerminalUiState.Connected
    val controller = vm.controller
    var showSnippets by remember(controller) { mutableStateOf(false) }
    var confirmExit by remember(controller) { mutableStateOf<Boolean?>(null) }
    val back: () -> Unit = {
        if (connected == null) nav.popBackStack() else confirmExit = true
    }
    BackHandler(enabled = connected != null, onBack = back)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(connected?.title ?: "SSH 终端", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        if (connected != null) Text(
                            "已连接 · ${connected.endpoint}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    if (connected != null) {
                        IconButton(onClick = { nav.navigate(Routes.files(hostId)) }) {
                            Icon(EdgeIcons.Folder, "文件管理")
                        }
                        IconButton(onClick = { showSnippets = true }) { Icon(EdgeIcons.Code, "命令片段") }
                        IconButton(onClick = { confirmExit = false }) { Icon(Icons.Filled.Close, "断开连接") }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.Center) {
            when (state) {
                TerminalUiState.Connecting -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("正在建立 SSH 连接…")
                    TextButton(onClick = vm::disconnect) { Text("取消连接") }
                }
                is TerminalUiState.FingerprintPrompt -> HostKeyDialog(
                    prompt = state.prompt,
                    onTrust = vm::acceptFingerprint,
                    onDismiss = { nav.popBackStack() },
                )
                is TerminalUiState.Error, TerminalUiState.Disconnected -> {
                    val error = state as? TerminalUiState.Error
                    Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (error == null) "连接已断开" else "连接异常", style = MaterialTheme.typography.titleLarge)
                        if (error != null) Text(error.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = vm::connect, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Refresh, null)
                            Spacer(Modifier.width(8.dp))
                            Text("重新连接")
                        }
                        OutlinedButton(onClick = back, modifier = Modifier.fillMaxWidth()) { Text("返回") }
                    }
                }
                is TerminalUiState.Connected -> if (controller != null) key(controller) {
                    Column(Modifier.fillMaxSize().background(Color(0xFF071D20))) {
                        AndroidView(
                            factory = { context ->
                                TerminalView(context, null).also { vm.client.attach(it, controller) }
                            },
                            onReset = null,
                            onRelease = vm.client::detach,
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 5.dp, vertical = 3.dp),
                        )
                        TerminalKeys(vm.client, controller)
                    }
                }
            }
        }
    }

    confirmExit?.let { leave ->
        AlertDialog(
            onDismissRequest = { confirmExit = null },
            title = { Text("断开 SSH 连接？") },
            text = { Text("当前终端会话将结束，前台运行的命令可能会中断。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = null
                    vm.disconnect()
                    if (leave) nav.popBackStack()
                }) { Text(if (leave) "断开并返回" else "断开连接") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = null }) { Text("保持连接") } },
        )
    }
    if (showSnippets) SnippetPickerDialog(
        onFill = { showSnippets = false; vm.fillSnippet(it) },
        onRun = { showSnippets = false; vm.runSnippet(it) },
        onDismiss = { showSnippets = false },
    )
    vm.pendingPaste?.let { prompt ->
        AlertDialog(
            onDismissRequest = vm::dismissPaste,
            title = { Text(if (prompt.execute) "执行此片段？" else "确认粘贴？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(if (prompt.execute) "将向当前终端发送以下内容并回车。" else "文字包含换行或制表符，可能触发命令执行或补全。")
                    Spacer(Modifier.height(12.dp))
                    Text(prompt.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmPaste) { Text(if (prompt.execute) "执行" else "粘贴") } },
            dismissButton = { TextButton(onClick = vm::dismissPaste) { Text("取消") } },
        )
    }
}

@Composable
private fun TerminalKeys(client: TerminalClient, controller: SshTerminalController) {
    val mint = Color(0xFF85EDCE)
    Row(Modifier.fillMaxWidth().background(Color(0xFF0D3033)).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = client::keyboard) { Icon(EdgeIcons.Keyboard, "显示键盘", tint = mint) }
        IconButton(onClick = client::pasteClipboard) { Icon(EdgeIcons.Paste, "粘贴", tint = mint) }
        @Composable fun shortcut(label: String, action: () -> Unit) {
            TextButton(onClick = action, modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
                Text(label, color = mint, fontFamily = FontFamily.Monospace)
            }
        }
        shortcut("Esc") { client.key(KeyEvent.KEYCODE_ESCAPE) }
        shortcut("Tab") { client.key(KeyEvent.KEYCODE_TAB) }
        shortcut("Ctrl+C") { controller.termSession.write("\u0003") }
        shortcut("↑") { client.key(KeyEvent.KEYCODE_DPAD_UP) }
        shortcut("↓") { client.key(KeyEvent.KEYCODE_DPAD_DOWN) }
        shortcut("←") { client.key(KeyEvent.KEYCODE_DPAD_LEFT) }
        shortcut("→") { client.key(KeyEvent.KEYCODE_DPAD_RIGHT) }
        shortcut("Ctrl+D") { controller.termSession.write("\u0004") }
        shortcut("Ctrl+L") { controller.termSession.write("\u000c") }
        shortcut("Home") { client.key(KeyEvent.KEYCODE_MOVE_HOME) }
        shortcut("End") { client.key(KeyEvent.KEYCODE_MOVE_END) }
    }
}

@Composable
private fun SnippetPickerDialog(onFill: (Snippet) -> Unit, onRun: (Snippet) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val snippets by produceState<List<Snippet>?>(initialValue = null) {
        value = try {
            withContext(Dispatchers.IO) { SnippetStore(context).list() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(context, "读取命令片段失败，请检查本机存储", Toast.LENGTH_LONG).show()
            onDismiss()
            null
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("命令片段") },
        text = {
            val list = snippets
            when {
                list == null -> CircularProgressIndicator()
                list.isEmpty() -> Text("还没有片段，请先在「命令片段」中添加。")
                else -> Column {
                    Text("点按填入单行文本，点播放按钮确认执行。", style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(list, key = { it.id }) { snippet ->
                            ListItem(
                                headlineContent = { Text(snippet.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(snippet.command, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) },
                                trailingContent = {
                                    IconButton(onClick = { onRun(snippet) }) { Icon(Icons.Filled.PlayArrow, "执行片段") }
                                },
                                modifier = Modifier.clickable { onFill(snippet) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
