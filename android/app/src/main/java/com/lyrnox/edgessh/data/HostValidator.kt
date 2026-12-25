package com.lyrnox.edgessh.data

import java.net.IDN

/** 离线校验，不解析 DNS，也不在错误消息中返回输入内容。 */
object HostValidator {
    enum class Field { NAME, ADDRESS, PORT, USERNAME, PASSWORD, KEY }

    fun validate(
        name: String,
        hostname: String,
        port: String,
        username: String,
        authType: String,
        password: String,
        privateKey: String,
        reuseCredential: Boolean = false,
    ): Map<Field, String> = buildMap {
        if (name.isBlank()) put(Field.NAME, "请输入主机名称")
        if (!validAddress(hostname.trim())) {
            put(Field.ADDRESS, "请输入域名或 IP 地址，端口请单独填写")
        }
        if (parsePort(port) == null) put(Field.PORT, "请输入 1 至 65535 的整数")
        if (username.isBlank() || username.trim().any { it.isISOControl() }) {
            put(Field.USERNAME, "请输入有效的用户名")
        }
        if (reuseCredential) return@buildMap
        if (authType == Host.AUTH_KEY) {
            val key = privateKey.trim()
            if (key.isBlank()) put(Field.KEY, "请粘贴私钥，包含首尾标记")
            else if (key.startsWith("ssh-") || key.startsWith("ecdsa-") ||
                key.startsWith("-----BEGIN PUBLIC KEY-----")
            ) put(Field.KEY, "这是公钥，请粘贴对应的私钥")
        } else if (password.isEmpty()) {
            put(Field.PASSWORD, "请输入登录密码")
        }
    }

    fun parsePort(text: String): Int? = text.trim().takeIf { value -> value.all { it in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1..65535 }

    fun normalizeAddress(text: String): String = text.trim().removeSurrounding("[", "]")

    private fun validAddress(text: String): Boolean {
        if (text.isEmpty() || text.any { it.isWhitespace() || it.isISOControl() }) return false
        if (':' in text) return validIpv6(normalizeAddress(text))
        // 保留内网短名、下划线别名和带尾点的绝对域名。
        val ascii = try {
            IDN.toASCII(text).removeSuffix(".")
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (ascii.length !in 1..253) return false
        if ('.' in ascii && ascii.all { it.isDigit() || it == '.' }) return validIpv4(ascii)
        return ascii.split('.').all { label ->
            label.length in 1..63 && !label.startsWith('-') && !label.endsWith('-') &&
                label.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        }
    }

    private fun validIpv4(text: String): Boolean {
        val parts = text.split('.')
        return parts.size == 4 && parts.all { part ->
            part.length in 1..3 && part.all { it in '0'..'9' } && part.toInt() <= 255
        }
    }

    private fun validIpv6(text: String): Boolean {
        if ('%' in text) {
            val zone = text.substringAfter('%')
            if (zone.isEmpty() || zone.any { !it.isLetterOrDigit() && it !in "-_." }) return false
        }
        var address = text.substringBefore('%')
        if ('.' in address) {
            if (!validIpv4(address.substringAfterLast(':'))) return false
            address = address.substringBeforeLast(':') + ":0:0"
        }
        val halves = address.split("::")
        if (halves.size > 2) return false
        // :: 至少补一个 16 位段；末尾嵌入的 IPv4 占两段。
        var count = 0
        for (half in halves) {
            if (half.isEmpty()) continue
            for (part in half.split(':')) {
                if (part.length in 1..4 && part.all { it in "0123456789abcdefABCDEF" }) count++
                else return false
            }
        }
        return if (halves.size == 2) count < 8 else count == 8
    }
}
