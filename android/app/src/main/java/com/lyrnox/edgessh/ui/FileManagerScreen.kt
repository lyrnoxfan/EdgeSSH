package com.lyrnox.edgessh.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import androidx.navigation.NavController
import com.lyrnox.edgessh.data.FingerprintStore
import com.lyrnox.edgessh.data.HostStore
import com.lyrnox.edgessh.ssh.FingerprintUnknownException
import com.lyrnox.edgessh.ssh.RemotePaths
import com.lyrnox.edgessh.ssh.SftpManager
import com.lyrnox.edgessh.ssh.SshConnection
import com.lyrnox.edgessh.ssh.connectionErrorMessage
import java.io.File
import java.nio.file.Files
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.schmizz.sshj.sftp.Response.StatusCode
import net.schmizz.sshj.sftp.SFTPException

private fun fileError(error: Exception): String = when (error) {
    is SFTPException -> when (error.statusCode) {
        StatusCode.PERMISSION_DENIED -> "没有访问权限，请检查远端文件权限"
        StatusCode.NO_SUCH_FILE, StatusCode.NO_SUCH_PATH -> "文件或目录已不存在，请刷新"
        StatusCode.FILE_ALREADY_EXISTS -> "已存在同名文件或目录"
        StatusCode.WRITE_PROTECT -> "远端目录为只读"
        StatusCode.NO_SPACE_ON_FILESYSTEM, StatusCode.QUOTA_EXCEEDED -> "远端空间或配额不足"
        StatusCode.OP_UNSUPPORTED -> "服务器不支持此操作"
        else -> "请检查远端权限、同名文件和网络连接"
    }
    is SecurityException -> "请重新选择文件并允许访问"
    else -> error.message?.take(160) ?: "请检查文件权限和网络连接"
}

private fun formatSize(bytes: Long): String = when {
    bytes < 0 -> "大小未知"
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}

private fun Context.displayName(uri: Uri): String {
    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        val index = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && c.moveToFirst()) c.getString(index) else null
    }
    return RemotePaths.checkedName(name ?: "upload_${System.currentTimeMillis()}")
}

private fun openWithExternalApp(context: Context, file: File): Boolean = try {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "打开文件"))
    true
} catch (_: Exception) {
    false
}

internal data class UploadRequest(val uri: Uri, val name: String, val destination: String)

/** 导航条目拥有此 ViewModel。旋转屏幕和系统文件选择器都不应断开 SFTP。 */
class FileManagerViewModel(app: Application, private val hostId: String) : AndroidViewModel(app) {
    private val appCtx get() = getApplication<Application>()
    private val fingerprints by lazy { FingerprintStore(appCtx) }
    private var conn: SshConnection? = null
    private var sftpMgr: SftpManager? = null
    private var operation: Job? = null

    var connecting by mutableStateOf(false)
        private set
    var fpPrompt by mutableStateOf<FingerprintUnknownException?>(null)
        private set
    var fatalError by mutableStateOf<String?>(null)
        private set
    var path by mutableStateOf("/")
        private set
    var entries by mutableStateOf(emptyList<SftpManager.Entry>())
        private set
    var loading by mutableStateOf(false)
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set
    internal var directoryError by mutableStateOf<String?>(null)
        private set
    internal var transfer by mutableStateOf<String?>(null)
        private set
    internal var transferred by mutableLongStateOf(0L)
        private set
    internal var pendingOpen by mutableStateOf<File?>(null)
        private set
    internal var pendingUpload by mutableStateOf<UploadRequest?>(null)
        private set

    init { connect() }

    fun connect() = startConnection(null)

    fun acceptFingerprint() {
        fpPrompt?.let { startConnection(it) }
    }

    private fun startConnection(trust: FingerprintUnknownException?) {
        if (connecting || loading) return
        connecting = true
        fatalError = null
        fpPrompt = null
        directoryError = null
        errorMsg = null
        val oldMgr = sftpMgr
        val oldConn = conn
        sftpMgr = null
        conn = null
        operation = viewModelScope.launch {
            var candidate: SshConnection? = null
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    oldMgr?.close()
                    oldConn?.disconnect()
                }
                withContext(Dispatchers.IO) {
                    val host = HostStore(appCtx).get(hostId) ?: error("找不到该主机")
                    val credentials = buildSshCredentials(appCtx, host)
                    if (trust != null) fingerprints.put(trust.hostname, trust.port, trust.sha256Fingerprint)
                    val connection = SshConnection(fingerprints)
                    candidate = connection
                    connection.connect(host, credentials, 15_000)
                }
                val connected = checkNotNull(candidate)
                conn = connected
                sftpMgr = SftpManager(connected)
                candidate = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: FingerprintUnknownException) {
                fpPrompt = e
            } catch (e: Exception) {
                fatalError = connectionErrorMessage(e)
            } finally {
                candidate?.let { withContext(NonCancellable + Dispatchers.IO) { it.disconnect() } }
                connecting = false
            }
            if (sftpMgr != null) refresh()
        }
    }

    /** 主线程串行提交。加载成功时同时替换路径与列表，失败时仍保留原目录。 */
    private fun runOperation(
        errorPrefix: String,
        transferLabel: String? = null,
        block: suspend (SftpManager) -> Unit,
    ) {
        val mgr = sftpMgr ?: return
        if (loading || connecting) return
        loading = true
        errorMsg = null
        transferred = 0L
        transfer = transferLabel
        operation = viewModelScope.launch {
            try {
                block(mgr)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                errorMsg = "$errorPrefix：${fileError(e)}"
            } finally {
                loading = false
                transfer = null
            }
        }
    }

    private suspend fun loadDirectory(mgr: SftpManager, target: String) {
        try {
            val loaded = mgr.listDir(target)
            entries = loaded
            path = target
            directoryError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (path != target) throw e
            entries = emptyList()
            directoryError = fileError(e)
        }
    }

    fun refresh() = runOperation("读取目录失败") { loadDirectory(it, path) }

    fun enter(dir: SftpManager.Entry) {
        if (dir.isDir && !dir.isLink) runOperation("打开目录失败") { loadDirectory(it, dir.path) }
    }

    fun goUp() {
        if (path != "/") runOperation("返回上级失败") { loadDirectory(it, RemotePaths.parent(path)) }
    }

    fun mkdir(name: String) = runOperation("新建文件夹失败") {
        it.mkdir(RemotePaths.join(path, name))
        loadDirectory(it, path)
    }

    fun rename(entry: SftpManager.Entry, newName: String) = runOperation("重命名失败") {
        it.rename(entry.path, RemotePaths.join(RemotePaths.parent(entry.path), newName))
        loadDirectory(it, path)
    }

    fun delete(entry: SftpManager.Entry) = runOperation("删除失败") {
        try {
            it.delete(entry)
        } finally {
            // 目录删除可能只完成一部分，失败也要刷新。
            loadDirectory(it, path)
        }
    }

    private fun progressReporter(): (Long) -> Unit {
        var last = 0L
        return { bytes ->
            val now = SystemClock.elapsedRealtime()
            if (now - last >= 120 || last == 0L) {
                transferred = bytes
                last = now
            }
        }
    }

    fun download(entry: SftpManager.Entry, onDone: (File) -> Unit = { pendingOpen = it }) =
        runOperation("下载失败", "正在下载 ${entry.name}") { mgr ->
            val local = withContext(Dispatchers.IO) {
                val name = RemotePaths.checkedName(entry.name)
                val base = appCtx.getExternalFilesDir("downloads") ?: File(appCtx.cacheDir, "shared")
                Files.createDirectories(base.toPath())
                // 独立目录避免覆盖同名文件，也避免复用已授予其他应用的 URI。
                val dir = Files.createTempDirectory(base.toPath(), "file-").toFile()
                val file = File(dir, name)
                try {
                    mgr.download(entry.path, file, progressReporter())
                    file
                } catch (failure: Throwable) {
                    dir.delete()
                    throw failure
                }
            }
            onDone(local)
        }

    internal fun consumeOpen() { pendingOpen = null }

    fun upload(uri: Uri) = runOperation("上传失败", "正在准备上传") { mgr ->
        val name = withContext(Dispatchers.IO) { appCtx.displayName(uri) }
        val request = UploadRequest(uri, name, RemotePaths.join(path, name))
        val existing = entries.firstOrNull { it.name == name }
        if (existing == null) {
            uploadFile(mgr, request, overwrite = false)
        } else {
            check(!existing.isDir && !existing.isLink) { "已有同名目录或链接，请先更名" }
            pendingUpload = request
        }
    }

    internal fun confirmUpload(overwrite: Boolean) {
        val request = pendingUpload ?: return
        pendingUpload = null
        if (overwrite) runOperation("上传失败", "正在上传 ${request.name}") {
            uploadFile(it, request, overwrite = true)
        }
    }

    private suspend fun uploadFile(mgr: SftpManager, request: UploadRequest, overwrite: Boolean) {
        transfer = "正在上传 ${request.name}"
        withContext(Dispatchers.IO) {
            val input = appCtx.contentResolver.openInputStream(request.uri) ?: error("打不开选中的文件")
            input.use { mgr.uploadStream(it, request.destination, overwrite, progressReporter()) }
        }
        transfer = null
        loadDirectory(mgr, path)
        errorMsg = "已上传 ${request.name}"
    }

    internal fun cancelTransfer() {
        if (transfer == null) return
        operation?.cancel()
        transfer = null
        errorMsg = "已请求取消传输"
    }

    fun showNotice(message: String) { errorMsg = message }
    fun clearError() { errorMsg = null }

    fun dispose() {
        val job = operation
        operation = null
        job?.cancel()
        val mgr = sftpMgr
        val connection = conn
        sftpMgr = null
        conn = null
        // viewModelScope 在 onCleared 前已被取消，另在 IO 上等临时文件清理完再关通道。
        if (connection != null) CoroutineScope(Dispatchers.IO).launch {
            job?.join()
            mgr?.close()
            connection.disconnect()
        }
    }

    override fun onCleared() = dispose()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileManagerScreen(nav: NavController, hostId: String) {
    val context = LocalContext.current
    val vm: FileManagerViewModel = viewModel(
        key = "files-$hostId",
        factory = HostScopedFactory(context.applicationContext as Application, hostId, ::FileManagerViewModel),
    )
    val snackbar = remember { SnackbarHostState() }
    var mkdirDialog by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SftpManager.Entry?>(null) }
    var deleteTarget by remember { mutableStateOf<SftpManager.Entry?>(null) }
    val idle = !vm.loading && !vm.connecting && vm.fatalError == null && vm.fpPrompt == null
    val writable = idle && vm.directoryError == null
    var uploadDir by rememberSaveable(hostId) { mutableStateOf<String?>(null) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            if (writable && uploadDir == vm.path) vm.upload(uri)
            else vm.showNotice("远端目录已变化，请重新选择上传文件")
        }
        uploadDir = null
    }
    fun selectFile() {
        uploadDir = vm.path
        pickFile.launch(arrayOf("*/*"))
    }
    BackHandler(enabled = idle && vm.path != "/") { vm.goUp() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    vm.pendingOpen?.let { file ->
        LaunchedEffect(file, lifecycle) {
            lifecycle.withResumed {
                vm.consumeOpen()
                if (!openWithExternalApp(context, file)) vm.showNotice("已下载到 ${file.absolutePath}，未能打开")
            }
        }
    }
    vm.errorMsg?.let { message ->
        LaunchedEffect(message) {
            snackbar.showSnackbar(message)
            vm.clearError()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("远程文件", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = vm::refresh, enabled = idle) { Icon(Icons.Filled.Refresh, "刷新") }
                    IconButton(onClick = { mkdirDialog = true }, enabled = writable) {
                        Icon(EdgeIcons.NewFolder, "新建文件夹")
                    }
                    IconButton(onClick = { selectFile() }, enabled = writable) {
                        Icon(EdgeIcons.Upload, "上传文件")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                vm.connecting -> FileCenterMessage("正在连接 SFTP…") { CircularProgressIndicator() }
                vm.fatalError != null -> FileCenterMessage("连接失败", vm.fatalError) {
                    Button(onClick = vm::connect) { Text("重新连接") }
                }
                vm.fpPrompt != null -> Unit
                else -> {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = vm::goUp, enabled = idle && vm.path != "/") {
                                Icon(EdgeIcons.Up, "上级目录")
                            }
                            Box(Modifier.weight(1f)) {
                                SelectionContainer {
                                    Text(vm.path, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (vm.directoryError == null && !vm.loading) {
                                Text("${vm.entries.size} 项", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (vm.loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    vm.transfer?.let { label ->
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatSize(vm.transferred), style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = vm::cancelTransfer) { Text("取消传输") }
                        }
                    }
                    when {
                        vm.directoryError != null -> FileCenterMessage("读取目录失败", vm.directoryError) {
                            Button(onClick = vm::refresh, enabled = idle) { Text("重试") }
                            TextButton(onClick = vm::connect, enabled = idle) { Text("重新连接") }
                        }
                        vm.entries.isEmpty() && !vm.loading -> FileCenterMessage("此文件夹为空") {
                            Button(onClick = { selectFile() }) { Text("上传文件") }
                        }
                        else -> key(vm.path) {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(vm.entries, key = { it.path }) { entry ->
                                    RemoteFileRow(entry, idle, onEnter = { vm.enter(entry) },
                                        onDownload = { vm.download(entry) }, onRename = { renameTarget = entry },
                                        onDelete = { deleteTarget = entry })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    vm.fpPrompt?.let { HostKeyDialog(it, vm::acceptFingerprint, { nav.popBackStack() }) }
    if (mkdirDialog) NameInputDialog("新建文件夹", "", "创建", {
        mkdirDialog = false
        vm.mkdir(it)
    }, { mkdirDialog = false })
    renameTarget?.let { entry ->
        NameInputDialog("重命名", entry.name, "保存", {
            renameTarget = null
            vm.rename(entry, it)
        }, { renameTarget = null })
    }
    deleteTarget?.let { entry ->
        val detail = when {
            entry.isLink -> "仅删除链接，目标文件保持不变。"
            entry.isDir -> "文件夹及其全部内容将被永久删除。"
            else -> "删除后无法恢复。"
        }
        FileConfirmation("删除「${entry.name}」？", detail, "删除", {
            deleteTarget = null
            vm.delete(entry)
        }, { deleteTarget = null })
    }
    vm.pendingUpload?.let { request ->
        FileConfirmation("覆盖同名文件？", "「${request.name}」已存在，上传后将替换原文件。", "覆盖",
            { vm.confirmUpload(true) }, { vm.confirmUpload(false) })
    }
}

@Composable
private fun RemoteFileRow(
    entry: SftpManager.Entry,
    enabled: Boolean,
    onEnter: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val details = remember(entry) {
        val type = when {
            entry.isLink -> "符号链接"
            entry.isDir -> "文件夹"
            else -> formatSize(entry.size)
        }
        if (entry.lastModified <= 0) type else {
            val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            "$type · ${date.format(Date(entry.lastModified))}"
        }
    }
    ListItem(
        headlineContent = { Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(details, style = MaterialTheme.typography.bodySmall) },
        leadingContent = {
            val icon = when {
                entry.isLink -> EdgeIcons.Link
                entry.isDir -> EdgeIcons.Folder
                else -> EdgeIcons.File
            }
            Icon(icon, null, tint = if (entry.isDir) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        trailingContent = {
            Box {
                IconButton(onClick = { expanded = true }, enabled = enabled) {
                    Icon(Icons.Filled.MoreVert, "${entry.name} 的操作")
                }
                DropdownMenu(expanded && enabled, onDismissRequest = { expanded = false }) {
                    if (!entry.isDir && !entry.isLink) DropdownMenuItem(
                        text = { Text("下载并打开") }, leadingIcon = { Icon(EdgeIcons.Download, null) },
                        onClick = { expanded = false; onDownload() },
                    )
                    DropdownMenuItem(
                        text = { Text("重命名") }, leadingIcon = { Icon(EdgeIcons.Rename, null) },
                        onClick = { expanded = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { expanded = false; onDelete() },
                    )
                }
            }
        },
        modifier = Modifier.clickable(enabled = enabled) {
            if (entry.isDir) onEnter() else expanded = true
        },
    )
}

@Composable
private fun FileCenterMessage(title: String, message: String? = null, actions: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!message.isNullOrBlank()) Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            actions()
        }
    }
}

@Composable
private fun FileConfirmation(title: String, message: String, label: String, confirm: () -> Unit, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = confirm) { Text(label, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}

@Composable
private fun NameInputDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    val error = RemotePaths.nameError(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("名称") },
                isError = text.isNotEmpty() && error != null,
                supportingText = { if (error != null) Text(error) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = error == null && text != initial) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
