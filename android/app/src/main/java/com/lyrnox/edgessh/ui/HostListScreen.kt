package com.lyrnox.edgessh.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.lyrnox.edgessh.data.CredentialStore
import com.lyrnox.edgessh.data.Host
import com.lyrnox.edgessh.data.HostStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HostListViewModel(app: Application) : AndroidViewModel(app) {
    private val appCtx get() = getApplication<Application>()
    private var loadJob: Job? = null
    var hosts by mutableStateOf(emptyList<Host>())
        private set
    var query by mutableStateOf("")
        private set
    // null 为全部，空字符串为未分组，不用显示文案作为筛选键。
    var group by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var pendingDelete by mutableStateOf<Host?>(null)
        private set
    var deleting by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    val filtered by derivedStateOf {
        hosts.filter { (group == null || it.group == group) && it.matches(query) }
    }

    fun updateQuery(q: String) { query = q }
    fun clearNotice() { notice = null }
    fun selectGroup(value: String?) { group = value }

    fun reload() {
        if (deleting) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = hosts.isEmpty()
            loadFailed = false
            try {
                hosts = withContext(Dispatchers.IO) {
                    HostStore(appCtx).list().sortedBy { it.name.lowercase() }
                }
                if (hosts.none { it.group == group }) group = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            }
            loading = false
        }
    }

    fun confirmDelete(host: Host) { pendingDelete = host }
    fun cancelDelete() { if (!deleting) pendingDelete = null }

    fun doDelete() {
        val host = pendingDelete ?: return
        if (deleting) return
        deleting = true
        loadJob?.cancel()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val credentials = CredentialStore(appCtx)
                    HostStore(appCtx).delete(host.id)
                    credentials.clear(host.id)
                }
                notice = "已删除主机「${host.name}」"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "删除未完成，请检查主机列表及本地凭据"
            }
            pendingDelete = null
            deleting = false
            reload()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostListScreen(nav: NavController) {
    val vm: HostListViewModel = viewModel()
    val focus = LocalFocusManager.current
    val snackbar = remember { SnackbarHostState() }
    val add = { nav.navigate(Routes.hostEdit()) }
    LifecycleResumeEffect(vm) {
        vm.reload()
        onPauseOrDispose { focus.clearFocus() }
    }
    LaunchedEffect(vm.notice) {
        vm.notice?.let {
            snackbar.showSnackbar(it)
            vm.clearNotice()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(EdgeIcons.Terminal, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text("EdgeSSH", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    TextButton(onClick = { nav.navigate(Routes.SNIPPETS) }) {
                        Icon(EdgeIcons.Code, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("命令片段")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (vm.hosts.isNotEmpty() && !vm.loadFailed) {
                FloatingActionButton(
                    onClick = add,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) { Icon(Icons.Filled.Add, "新增主机") }
            }
        },
    ) { padding ->
        val body = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        when {
            vm.loading -> Box(body, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            vm.loadFailed -> HostPlaceholder(
                body, "主机列表读取失败", "请检查设备存储和解锁状态后重试。", "重新加载", vm::reload,
            )
            vm.hosts.isEmpty() -> HostPlaceholder(
                body, "添加第一台主机", "保存 SSH 连接信息，之后点按主机即可打开终端。", "新增主机", add,
            )
            else -> Box(body, contentAlignment = Alignment.TopCenter) {
                val groups = remember(vm.hosts) { vm.hosts.map { it.group }.distinct().sorted() }
                val results = vm.filtered
                LazyColumn(
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "search") {
                        OutlinedTextField(
                            value = vm.query,
                            onValueChange = vm::updateQuery,
                            label = { Text("搜索主机") },
                            placeholder = { Text("名称、地址、用户名或分组", maxLines = 1) },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            trailingIcon = {
                                if (vm.query.isNotEmpty()) IconButton(onClick = { vm.updateQuery("") }) {
                                    Icon(Icons.Filled.Close, "清空搜索")
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                            shape = MaterialTheme.shapes.large,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (groups.any { it.isNotEmpty() }) item(key = "groups") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = vm.group == null,
                                    onClick = { vm.selectGroup(null) },
                                    label = { Text("全部") },
                                )
                            }
                            items(groups, key = { it }) { group ->
                                FilterChip(
                                    selected = vm.group == group,
                                    onClick = { vm.selectGroup(if (vm.group == group) null else group) },
                                    label = {
                                        Text(group.ifEmpty { "未分组" }, Modifier.widthIn(max = 160.dp),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                )
                            }
                        }
                    }
                    item(key = "summary") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("主机 · ${results.size}", style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite })
                            if (results.isNotEmpty()) Text("点按连接终端", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (results.isEmpty()) item(key = "noResults") {
                        Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("没有匹配的主机")
                            TextButton(onClick = { vm.updateQuery(""); vm.selectGroup(null); focus.clearFocus() }) {
                                Text("清空搜索和筛选")
                            }
                        }
                    }
                    items(results, key = { "host:${it.id}" }) { host ->
                        HostRow(
                            host = host,
                            onConnect = { nav.navigate(Routes.terminal(host.id)) },
                            onFiles = { nav.navigate(Routes.files(host.id)) },
                            onEdit = { nav.navigate(Routes.hostEdit(host.id)) },
                            onDelete = { vm.confirmDelete(host) },
                        )
                    }
                }
            }
        }
    }
    vm.pendingDelete?.let { host ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text("删除主机？") },
            text = { Text("将移除「${host.name}」及其保存在本机的登录凭据。此操作不会删除远端文件。") },
            confirmButton = {
                TextButton(onClick = vm::doDelete, enabled = !vm.deleting,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(if (vm.deleting) "删除中…" else "删除")
                }
            },
            dismissButton = { TextButton(onClick = vm::cancelDelete, enabled = !vm.deleting) { Text("取消") } },
        )
    }
}

@Composable
private fun HostPlaceholder(modifier: Modifier, title: String, detail: String, action: String, onClick: () -> Unit) {
    LazyColumn(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        contentPadding = PaddingValues(28.dp),
    ) {
        item {
            Icon(EdgeIcons.Server, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(detail, Modifier.widthIn(max = 320.dp), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            Button(onClick = onClick) { Text(action) }
        }
    }
}

@Composable
private fun HostRow(host: Host, onConnect: () -> Unit, onFiles: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "连接终端", onClick = onConnect)
                .padding(start = 14.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = MaterialTheme.shapes.medium, color = colors.secondaryContainer) {
                Icon(EdgeIcons.Server, null, Modifier.padding(10.dp).size(22.dp), tint = colors.onSecondaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(host.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(host.endpoint, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val method = if (host.authType == Host.AUTH_KEY) "私钥认证" else "密码认证"
                Text(if (host.group.isBlank()) method else "$method · ${host.group}", color = colors.primary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "${host.name}的更多操作") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("文件管理") }, leadingIcon = { Icon(EdgeIcons.Folder, null) },
                        onClick = { menu = false; onFiles() })
                    DropdownMenuItem(text = { Text("编辑主机") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                        onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("删除主机", color = colors.error) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.error) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
