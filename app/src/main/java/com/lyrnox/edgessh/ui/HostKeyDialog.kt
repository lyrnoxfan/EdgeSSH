package com.lyrnox.edgessh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lyrnox.edgessh.ssh.FingerprintUnknownException

@Composable
internal fun HostKeyDialog(
    prompt: FingerprintUnknownException,
    onTrust: () -> Unit,
    onDismiss: () -> Unit,
) {
    val changed = prompt.previousFingerprint != null
    var verified by remember(prompt) { mutableStateOf(false) }
    val accent = if (changed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (changed) Icons.Default.Warning else Icons.Default.Lock, null, tint = accent) },
        title = { Text(if (changed) "主机密钥已变更" else "首次连接 · 核对指纹") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${prompt.hostname}  ·  ${prompt.port}  ·  ${prompt.keyAlgorithm}")
                Text(
                    if (changed) "与上次保存的密钥不一致。可能是服务器重装，也可能连接到了另一台设备。请先通过可信渠道核对新指纹。"
                    else "请与服务器管理面板或管理员提供的主机指纹核对。确认后将保存到本机。",
                    color = accent,
                )
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        prompt.previousFingerprint?.let {
                            Text("上次保存", style = MaterialTheme.typography.labelMedium)
                            Text(it, fontFamily = FontFamily.Monospace)
                            Text("本次收到", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(prompt.sha256Fingerprint, fontFamily = FontFamily.Monospace)
                    }
                }
                if (changed) {
                    TextButton(onClick = { verified = !verified }) {
                        Checkbox(checked = verified, onCheckedChange = null)
                        Text("  已独立核对新指纹")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onTrust, enabled = !changed || verified) {
                Text(if (changed) "替换并连接" else "信任并连接")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
