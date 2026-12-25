package com.lyrnox.edgessh.ssh

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.userauth.UserAuthException

interface HostPins {
    fun get(hostname: String, port: Int): String?
    fun put(hostname: String, port: Int, fingerprint: String)
}

/** OpenSSH fingerprints the SSH wire blob, not the JCA SubjectPublicKeyInfo. */
internal fun hostFingerprint(key: PublicKey): String =
    sha256(Buffer.PlainBuffer().putPublicKey(key).compactData)

private fun sha256(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
}

internal enum class KeyStatus { UNKNOWN, TRUSTED, MIGRATE, CHANGED }

internal fun keyStatus(saved: String?, current: String, key: PublicKey): KeyStatus = when {
    saved == null -> KeyStatus.UNKNOWN
    saved == current -> KeyStatus.TRUSTED
    // v1.0 used key.encoded. Only migrate if the very same key matches that old pin.
    key.encoded?.let(::sha256) == saved -> KeyStatus.MIGRATE
    else -> KeyStatus.CHANGED
}

internal fun connectionErrorMessage(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(8).toList()
    return when {
        causes.any { it is UnknownHostException } -> "找不到主机，请检查地址和网络连接"
        causes.any { it is SocketTimeoutException } -> "连接超时，请检查网络或稍后重试"
        causes.any { it is ConnectException } -> "连接失败，请检查主机地址、端口和 SSH 服务"
        causes.any { it is UserAuthException } -> "认证失败，请核对用户名、密码或私钥与口令"
        error is IllegalStateException -> error.message ?: "主机配置异常，请重新编辑"
        else -> "SSH 连接失败，请检查网络、认证方式和服务器配置"
    }
}
