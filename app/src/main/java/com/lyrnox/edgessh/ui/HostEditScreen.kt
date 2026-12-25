package com.lyrnox.edgessh.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.lyrnox.edgessh.data.CredentialStore
import com.lyrnox.edgessh.data.Host
import com.lyrnox.edgessh.data.HostStore
import com.lyrnox.edgessh.data.HostValidator
import com.lyrnox.edgessh.data.HostValidator.Field
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 草稿仅保存在本页面的 ViewModel 中，旋转屏幕时保留，凭据不写入 savedInstanceState。 */
private class HostEditViewModel(app: Application, id: String) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()
    private val isNew = id == "new"
    private val hostId = if (isNew) UUID.randomUUID().toString() else id
    private var original by mutableStateOf<Host?>(null)
    private var storedCredential by mutableStateOf(false)
    var replaceCredential by mutableStateOf(false)
    var confirmReuse by mutableStateOf(false)
    var name by mutableStateOf("")
    var hostname by mutableStateOf("")
    var port by mutableStateOf("22")
    var username by mutableStateOf("root")
    var group by mutableStateOf("")
    var authType by mutableStateOf(Host.AUTH_PASSWORD)
    var password by mutableStateOf("")
    var privateKey by mutableStateOf("")
    var passphrase by mutableStateOf("")
    var loading by mutableStateOf(!isNew)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set
    var submitted by mutableStateOf(false)
        private set

    val canReuse: Boolean get() = storedCredential && authType == original?.authType
    val reuse: Boolean get() = canReuse && !replaceCredential
    private val destinationChanged: Boolean get() = original?.let {
        !HostValidator.normalizeAddress(hostname).equals(it.hostname, ignoreCase = true) ||
            HostValidator.parsePort(port) != it.port || username.trim() != it.username
    } ?: false
    val dirty: Boolean get() = name != original?.name.orEmpty() || hostname != original?.hostname.orEmpty() ||
        port != (original?.port ?: 22).toString() || username != (original?.username ?: "root") ||
        group != original?.group.orEmpty() || authType != (original?.authType ?: Host.AUTH_PASSWORD) ||
        password.isNotEmpty() || privateKey.isNotEmpty() || passphrase.isNotEmpty()

    val errors by derivedStateOf {
        if (!submitted) emptyMap() else HostValidator.validate(
            name, hostname, port, username, authType, password, privateKey, reuse,
        )
    }

    init { if (!isNew) load() }

    fun load() {
        loading = true
        loadFailed = false
        viewModelScope.launch {
            try {
                val (host, hasCredential) = withContext(Dispatchers.IO) {
                    val host = checkNotNull(HostStore(context).get(hostId))
                    val creds = CredentialStore(context)
                    // 保留旧凭据时，不将原密码、私钥或口令回填到输入框。
                    val present = if (host.authType == Host.AUTH_KEY) !creds.getPrivateKey(hostId).isNullOrBlank()
                        else !creds.getPassword(hostId).isNullOrEmpty()
                    host to present
                }
                original = host
                storedCredential = hasCredential
                name = host.name
                hostname = host.hostname
                port = host.port.toString()
                username = host.username
                group = host.group
                authType = host.authType
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            }
            loading = false
        }
    }

    /** 提交时返回首个无效字段，供界面直接聚焦。 */
    fun save(reuseApproved: Boolean = false): Field? {
        if (saving || saved || loading || loadFailed) return null
        submitted = true
        errors.keys.firstOrNull()?.let { return it }
        if (reuse && destinationChanged && !reuseApproved) {
            confirmReuse = true
            return null
        }
        confirmReuse = false
        val host = Host(
            id = hostId,
            name = name.trim(),
            hostname = HostValidator.normalizeAddress(hostname),
            port = checkNotNull(HostValidator.parsePort(port)),
            username = username.trim(),
            authType = authType,
            group = group.trim(),
        )
        val previous = original
        val keep = reuse
        val secret = if (authType == Host.AUTH_KEY) privateKey.trim() else password
        val phrase = passphrase.ifEmpty { null }
        saving = true
        saveFailed = false
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val hosts = HostStore(context)
                    val creds = if (keep) null else CredentialStore(context)
                    hosts.save(host)
                    if (creds != null) {
                        try {
                            if (host.authType == Host.AUTH_KEY) creds.setPrivateKey(hostId, secret, phrase)
                            else creds.setPassword(hostId, secret)
                        } catch (e: Exception) {
                            // 两个存储不共享事务。凭据写入失败时尽量恢复原记录。
                            if (previous == null) hosts.delete(hostId) else hosts.save(previous)
                            throw e
                        }
                    }
                }
                saved = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saveFailed = true
            }
            saving = false
        }
        return null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostEditScreen(nav: NavController, id: String) {
    val app = LocalContext.current.applicationContext as Application
    val vm: HostEditViewModel = viewModel(factory = HostScopedFactory(app, id, ::HostEditViewModel))
    val focus = LocalFocusManager.current
    val targets = remember { Field.entries.associateWith { FocusRequester() } }
    val snackbar = remember { SnackbarHostState() }
    var discard by remember { mutableStateOf(false) }
    val enabled = !vm.saving && !vm.saved
    fun goBack() {
        if (!enabled) return
        if (vm.dirty) discard = true else nav.popBackStack()
    }
    fun submit() {
        val invalid = vm.save()
        if (invalid != null) targets.getValue(invalid).requestFocus() else focus.clearFocus()
    }
    BackHandler(enabled = vm.dirty || !enabled, onBack = ::goBack)
    LaunchedEffect(vm.saved) { if (vm.saved) nav.popBackStack() }
    LaunchedEffect(vm.saveFailed) {
        if (vm.saveFailed) snackbar.showSnackbar("保存失败，请检查本机存储后重试")
    }
    val ready = !vm.loading && !vm.loadFailed
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(if (id == "new") "新增主机" else "编辑主机") },
                navigationIcon = {
                    IconButton(onClick = ::goBack, enabled = enabled) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    if (ready) TextButton(onClick = ::submit, enabled = enabled) {
                        Text(if (vm.saving) "保存中…" else "保存")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.Center) {
            when {
                vm.loading -> CircularProgressIndicator()
                vm.loadFailed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("主机不存在或本机存储读取失败")
                    TextButton(onClick = vm::load) { Text("重新加载") }
                }
                else -> Column(
                    Modifier.widthIn(max = 640.dp).fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionTitle("连接信息")
                    HostInput("主机名称", vm.name, { vm.name = it }, enabled, targets[Field.NAME],
                        vm.errors[Field.NAME], hint = "例如：开发服务器")
                    HostInput("地址", vm.hostname, { vm.hostname = it }, enabled, targets[Field.ADDRESS],
                        vm.errors[Field.ADDRESS], hint = "域名、IPv4 或 IPv6", keyboard = KeyboardType.Uri)
                    HostInput("端口", vm.port, { vm.port = it }, enabled, targets[Field.PORT],
                        vm.errors[Field.PORT], keyboard = KeyboardType.Number)
                    HostInput("用户名", vm.username, { vm.username = it }, enabled, targets[Field.USERNAME],
                        vm.errors[Field.USERNAME])
                    HostInput("分组（选填）", vm.group, { vm.group = it }, enabled, hint = "例如：开发环境",
                        onDone = { focus.clearFocus() })
                    Spacer(Modifier.height(2.dp))
                    SectionTitle("登录方式")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(Host.AUTH_PASSWORD, Host.AUTH_KEY).forEachIndexed { index, type ->
                            SegmentedButton(
                                selected = vm.authType == type,
                                enabled = enabled,
                                onClick = { focus.clearFocus(); vm.authType = type },
                                shape = SegmentedButtonDefaults.itemShape(index, 2),
                            ) { Text(if (type == Host.AUTH_KEY) "私钥" else "密码") }
                        }
                    }
                    if (vm.canReuse) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(if (vm.reuse) "沿用已保存的凭据" else "保存后替换原凭据",
                                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(enabled = enabled, onClick = {
                                focus.clearFocus()
                                vm.replaceCredential = !vm.replaceCredential
                                if (!vm.replaceCredential) {
                                    if (vm.authType == Host.AUTH_PASSWORD) vm.password = ""
                                    else {
                                        vm.privateKey = ""
                                        vm.passphrase = ""
                                    }
                                }
                            }) { Text(if (vm.reuse) "更换凭据" else "取消更换") }
                        }
                    }
                    if (!vm.reuse) {
                        if (vm.authType == Host.AUTH_KEY) {
                            HostInput("私钥（OpenSSH 或 PEM）", vm.privateKey, { vm.privateKey = it },
                                enabled, targets[Field.KEY], vm.errors[Field.KEY],
                                keyboard = KeyboardType.Password, multiline = true, hint = "粘贴完整私钥，包含首尾标记")
                            HostInput("私钥口令（选填）", vm.passphrase, { vm.passphrase = it }, enabled,
                                keyboard = KeyboardType.Password, onDone = ::submit)
                        } else {
                            HostInput("登录密码", vm.password, { vm.password = it }, enabled, targets[Field.PASSWORD],
                                vm.errors[Field.PASSWORD], keyboard = KeyboardType.Password, onDone = ::submit)
                        }
                        Text("登录凭据仅加密保存在这台设备上。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = ::submit, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                        Text(if (vm.saving) "正在保存…" else "保存主机")
                    }
                }
            }
        }
    }
    if (vm.confirmReuse) AlertDialog(
        onDismissRequest = { vm.confirmReuse = false },
        title = { Text("沿用原登录凭据？") },
        text = { Text("登录目标已更改。下次连接将使用原凭据登录 ${vm.hostname.trim()}（端口 ${vm.port.trim()}，用户 ${vm.username.trim()}）。") },
        confirmButton = { TextButton(onClick = { vm.save(reuseApproved = true) }) { Text("沿用并保存") } },
        dismissButton = { TextButton(onClick = { vm.confirmReuse = false }) { Text("返回检查") } },
    )
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text("放弃未保存的更改？") },
        text = { Text("返回后，本次填写的内容将会丢失。") },
        confirmButton = { TextButton(onClick = { discard = false; nav.popBackStack() }) {
            Text("放弃更改", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("继续编辑") } },
    )
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun HostInput(
    label: String,
    value: String,
    update: (String) -> Unit,
    enabled: Boolean,
    target: FocusRequester? = null,
    message: String? = null,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    multiline: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val secret = keyboard == KeyboardType.Password
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = update,
        enabled = enabled,
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        isError = message != null,
        supportingText = message?.let { { Text(it) } },
        singleLine = !multiline,
        minLines = if (multiline) 4 else 1,
        maxLines = if (multiline) 8 else 1,
        shape = MaterialTheme.shapes.medium,
        visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) {
            {
                IconButton(onClick = { reveal = !reveal }, enabled = enabled) {
                    Icon(if (reveal) EdgeIcons.Hidden else EdgeIcons.Visible,
                        if (reveal) "隐藏$label" else "显示$label")
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboard,
            autoCorrectEnabled = false,
            imeAction = when {
                onDone != null -> ImeAction.Done
                multiline -> ImeAction.Default
                else -> ImeAction.Next
            },
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth()
            .then(if (target == null) Modifier else Modifier.focusRequester(target))
            .semantics { if (message != null) { error(message); liveRegion = LiveRegionMode.Polite } },
    )
}
