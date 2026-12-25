package com.lyrnox.edgessh.ssh

import com.lyrnox.edgessh.data.Host
import java.security.PublicKey
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.password.PasswordFinder
import net.schmizz.sshj.userauth.password.Resource

class FingerprintUnknownException(
    val hostname: String,
    val port: Int,
    val sha256Fingerprint: String,
    val keyAlgorithm: String,
    val previousFingerprint: String? = null,
) : Exception(if (previousFingerprint == null) "首次连接，需核对主机指纹" else "主机密钥已变更")

// Avoid data class toString() exposing credentials in diagnostics.
class SshCredentials(
    val password: String? = null,
    val privateKeyPem: String? = null,
    val passphrase: String? = null,
)

data class ShellHandle(
    val session: Session,
    val shell: Session.Shell,
    val stdin: java.io.OutputStream,
    val stdout: java.io.InputStream,
)

/** One connection attempt owns one verifier. sshj invokes it on its transport thread. */
private class PinnedHostVerifier(private val store: HostPins) : HostKeyVerifier {
    @Volatile var prompt: FingerprintUnknownException? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val fp = hostFingerprint(key)
        val known = store.get(hostname, port)
        return when (keyStatus(known, fp, key)) {
            KeyStatus.TRUSTED -> true
            KeyStatus.MIGRATE -> {
                store.put(hostname, port, fp)
                true
            }
            KeyStatus.UNKNOWN, KeyStatus.CHANGED -> {
                prompt = FingerprintUnknownException(hostname, port, fp, KeyType.fromKey(key).toString(), known)
                false // Throwing here would wrap the UI prompt in a transport exception.
            }
        }
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
}

/** Each instance owns at most one client. Blocking channel operations run on IO. */
class SshConnection(private val fingerprints: HostPins) {
    private val active = AtomicReference<SSHClient?>()
    val isConnected: Boolean get() = active.get()?.isAuthenticated == true

    suspend fun connect(host: Host, creds: SshCredentials, timeoutMs: Int = 15000) {
        var attempt: SSHClient? = null
        val verifier = PinnedHostVerifier(fingerprints)
        try {
            withContext(Dispatchers.IO) {
                val client = SSHClient()
                attempt = client
                active.getAndSet(client)?.closeQuietly()
                ensureActive()
                client.addHostKeyVerifier(verifier)
                client.connectTimeout = timeoutMs
                client.timeout = timeoutMs // Socket timeout for banner and handshake, set before connect.
                client.transport.timeoutMs = timeoutMs
                client.connect(host.hostname, host.port)
                ensureActive()
                client.socket.soTimeout = 0 // An idle terminal is not a failed connection.
                client.socket.keepAlive = true
                if (host.authType == Host.AUTH_KEY) {
                    val pem = checkNotNull(creds.privateKeyPem?.takeIf { it.isNotBlank() }) { "请先填写私钥" }
                    val finder = creds.passphrase?.let { pass ->
                        object : PasswordFinder {
                            override fun reqPassword(resource: Resource<*>?) = pass.toCharArray()
                            override fun shouldRetry(resource: Resource<*>?) = false
                        }
                    }
                    client.authPublickey(host.username, client.loadKeys(pem, null, finder))
                } else {
                    // sshj already tries keyboard-interactive for password prompts. Never replay
                    // the password as an answer to unrelated challenges (OTP, new password...).
                    client.authPassword(host.username, checkNotNull(creds.password) { "请先填写密码" })
                }
                ensureActive()
                if (active.get() !== client) throw CancellationException("连接已被替换")
            }
        } catch (failure: Throwable) {
            // Also covers cancellation while dispatching the successful result back to the UI.
            attempt?.let { client ->
                active.compareAndSet(client, null)
                withContext(NonCancellable + Dispatchers.IO) { client.closeQuietly() }
            }
            if (failure is CancellationException) throw failure
            throw verifier.prompt ?: failure
        }
    }

    private fun connected(): SSHClient = checkNotNull(active.get()?.takeIf { it.isAuthenticated }) { "SSH 未连接" }

    fun openShell(cols: Int, rows: Int): ShellHandle {
        val session = connected().startSession()
        try {
            session.allocatePTY("xterm-256color", cols, rows, 0, 0, emptyMap())
            val shell = session.startShell()
            return ShellHandle(session, shell, shell.outputStream, shell.inputStream)
        } catch (failure: Throwable) {
            runCatching { session.close() }
            throw failure
        }
    }

    fun openSftp(): SFTPClient = connected().newSFTPClient()

    fun disconnect() {
        active.getAndSet(null)?.closeQuietly()
    }

    private fun SSHClient.closeQuietly() {
        runCatching { disconnect() }.onFailure { runCatching { socket?.close() } }
    }
}
