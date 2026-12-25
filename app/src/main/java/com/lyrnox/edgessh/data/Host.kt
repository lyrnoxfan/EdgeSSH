package com.lyrnox.edgessh.data

import java.util.UUID

/**
 * 一台 SSH 主机。密码 / 私钥等敏感字段不放在这里，
 * 由 [CredentialStore] 按 host id 加密保存。
 */
data class Host(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val hostname: String,
    val port: Int = 22,
    val username: String,
    val authType: String = AUTH_PASSWORD,
    val group: String = "",
) {
    /** 仅用于展示和检索，持久化仍使用原有字段。 */
    val endpoint: String
        get() {
            val address = if (':' in hostname) "[${hostname.removeSurrounding("[", "]")}]" else hostname
            return "$username@$address:$port"
        }

    fun matches(query: String): Boolean = query.trim().let { term ->
        term.isEmpty() || name.contains(term, ignoreCase = true) ||
            endpoint.contains(term, ignoreCase = true) || group.contains(term, ignoreCase = true)
    }

    companion object {
        const val AUTH_PASSWORD = "password"
        const val AUTH_KEY = "key"
    }
}
