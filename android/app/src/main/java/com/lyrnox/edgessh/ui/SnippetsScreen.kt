package com.lyrnox.edgessh.ui

import android.app.Application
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.lyrnox.edgessh.data.Snippet
import com.lyrnox.edgessh.data.SnippetStore
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SnippetsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SnippetStore(app)
    var snippets by mutableStateOf(emptyList<Snippet>())
        private set
    var editing by mutableStateOf<Snippet?>(null)
        private set
    var deleting by mutableStateOf<Snippet?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    init { refresh() }

    fun refresh(change: () -> Unit = {}) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                snippets = withContext(Dispatchers.IO) { change(); store.list() }
                dismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "读写加密片段失败，请检查设备存储后重试"
            } finally {
                busy = false
            }
        }
    }

    fun edit(item: Snippet = Snippet(UUID.randomUUID().toString(), "", "")) { editing = item }
    fun confirmDelete(item: Snippet) { deleting = item }
    fun dismiss() { editing = null; deleting = null; error = null }
    fun save() {
        val item = editing ?: return
        if (item.title.isBlank() || item.command.isBlank()) return
        // Whitespace and indentation can be meaningful in a multi-line command.
        refresh { store.save(item.copy(title = item.title.trim())) }
    }
    fun delete() {
        val item = deleting ?: return
        refresh { store.delete(item.id) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnippetsScreen(nav: NavController) {
    val vm: SnippetsViewModel = viewModel()
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(vm.snippets, query) {
        val term = query.trim()
        vm.snippets.filter { it.title.contains(term, true) || it.command.contains(term, true) }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("命令片段") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            if (!vm.busy && vm.error == null) {
                ExtendedFloatingActionButton(
                    onClick = { vm.edit() },
                    icon = { Icon(Icons.Default.Add, null) }, text = { Text("新建片段") },
                )
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.snippets.isNotEmpty()) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text("搜索标题或命令") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Clear, "清空搜索")
                        }
                    },
                    singleLine = true, shape = MaterialTheme.shapes.large,
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            if (vm.error != null && vm.editing == null && vm.deleting == null) {
                Text(vm.error.orEmpty(), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { vm.refresh() }) { Text("重新加载") }
            } else if (results.isEmpty() && !vm.busy) {
                Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(EdgeIcons.Terminal, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text(if (vm.snippets.isEmpty()) "收藏常用命令" else "没有匹配的片段", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (vm.snippets.isEmpty()) "在这里保存命令，连接主机后从终端调用。片段仅在本机加密存储。" else "试试其他关键词",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(results, key = { it.id }) { snippet ->
                        Card(onClick = { vm.edit(snippet) }, enabled = !vm.busy) {
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(snippet.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = { vm.edit(snippet.copy(id = UUID.randomUUID().toString(), title = "${snippet.title} 副本")) }, enabled = !vm.busy) {
                                    Icon(EdgeIcons.Copy, "创建副本")
                                }
                                IconButton(onClick = { vm.confirmDelete(snippet) }, enabled = !vm.busy) {
                                    Icon(Icons.Default.Delete, "删除 ${snippet.title}")
                                }
                            }
                            Text(
                                snippet.command, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                maxLines = 4, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    val dismiss = { if (!vm.busy) vm.dismiss() }
    vm.editing?.let { item ->
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (vm.snippets.any { it.id == item.id }) "编辑片段" else "新建片段") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = item.title, onValueChange = { vm.edit(item.copy(title = it)) },
                        enabled = !vm.busy, label = { Text("标题") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = item.command, onValueChange = { vm.edit(item.copy(command = it)) },
                        enabled = !vm.busy, label = { Text("命令") }, minLines = 3, maxLines = 8,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::save, enabled = !vm.busy && item.title.isNotBlank() && item.command.isNotBlank()) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = dismiss, enabled = !vm.busy) { Text("取消") } },
        )
    }
    vm.deleting?.let { item ->
        AlertDialog(
            onDismissRequest = dismiss, title = { Text("删除片段") },
            text = { Text(vm.error ?: "确定删除「${item.title}」吗？") },
            confirmButton = {
                TextButton(onClick = vm::delete, enabled = !vm.busy) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = dismiss, enabled = !vm.busy) { Text("取消") } },
        )
    }
}
