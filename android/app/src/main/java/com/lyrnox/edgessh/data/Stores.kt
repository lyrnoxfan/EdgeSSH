package com.lyrnox.edgessh.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.lyrnox.edgessh.ssh.HostPins
import org.json.JSONArray
import org.json.JSONObject

private val preferences = mutableMapOf<String, SharedPreferences>()

/** 每个文件只初始化一次，且仅持有 Application，避免每次导航都访问 Keystore。 */
private fun securePrefs(context: Context, name: String): SharedPreferences = synchronized(preferences) {
    preferences.getOrPut(name) { createPreferences(context.applicationContext, name) }
}

private fun createPreferences(context: Context, name: String): SharedPreferences {
    val masterKey = MasterKey.Builder(context.applicationContext)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
    return EncryptedSharedPreferences.create(
        context.applicationContext,
        name,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
}

/** 主机密码 / 私钥 / passphrase，按 host id 加密存放。 */
class CredentialStore(context: Context) {
    private val prefs by lazy { securePrefs(context, "edgessh_creds") }

    fun setPassword(hostId: String, password: String) {
        prefs.edit {
            putString("pw_$hostId", password)
            remove("key_$hostId")
            remove("pp_$hostId")
        }
    }

    fun getPassword(hostId: String): String? = prefs.getString("pw_$hostId", null)

    fun setPrivateKey(hostId: String, pem: String, passphrase: String?) {
        prefs.edit {
            remove("pw_$hostId")
            putString("key_$hostId", pem)
            putString("pp_$hostId", passphrase)
        }
    }

    fun getPrivateKey(hostId: String): String? = prefs.getString("key_$hostId", null)

    fun getPassphrase(hostId: String): String? = prefs.getString("pp_$hostId", null)

    fun clear(hostId: String) {
        prefs.edit {
            remove("pw_$hostId")
            remove("key_$hostId")
            remove("pp_$hostId")
        }
    }
}

/** 主机列表（含非敏感字段），整体加密存放。 */
class HostStore(context: Context) {
    private val prefs by lazy { securePrefs(context, "edgessh_hosts") }

    fun list(): List<Host> {
        val raw = prefs.getString("hosts_json", null) ?: return emptyList()
        // Never turn a decoding failure into an empty list that the next save would overwrite.
        val arr = JSONArray(raw)
        return List(arr.length()) { i -> arr.getJSONObject(i).toHost() }
    }

    fun get(id: String): Host? = list().firstOrNull { it.id == id }

    fun save(host: Host) = synchronized(prefs) {
        persist(list().upsert(host, Host::id))
    }

    fun delete(id: String) = synchronized(prefs) {
        persist(list().filterNot { it.id == id })
    }

    private fun persist(hosts: List<Host>) {
        val arr = JSONArray()
        hosts.forEach { arr.put(it.toJson()) }
        prefs.edit { putString("hosts_json", arr.toString()) }
    }

    private fun Host.toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("hostname", hostname)
        .put("port", port)
        .put("username", username)
        .put("authType", authType)
        .put("group", group)

    private fun JSONObject.toHost(): Host = Host(
        id = getString("id"),
        name = getString("name"),
        hostname = getString("hostname"),
        port = optInt("port", 22),
        username = getString("username"),
        authType = optString("authType", Host.AUTH_PASSWORD),
        group = optString("group", ""),
    )
}

/** 已确认的主机密钥指纹（known_hosts 等价物），加密存放。 */
class FingerprintStore(context: Context) : HostPins {
    private val prefs by lazy { securePrefs(context, "edgessh_hosts") }

    private fun key(hostname: String, port: Int) = "fp_${hostname.lowercase()}_$port"

    override fun get(hostname: String, port: Int): String? =
        prefs.getString(key(hostname, port), null)

    override fun put(hostname: String, port: Int, fingerprint: String) {
        prefs.edit { putString(key(hostname, port), fingerprint) }
    }
}

internal fun <T> List<T>.upsert(item: T, id: (T) -> String): List<T> {
    val index = indexOfFirst { id(it) == id(item) }
    return if (index < 0) this + item else toMutableList().apply { set(index, item) }
}

internal fun decodeSnippets(raw: String): List<Snippet> {
    val arr = JSONArray(raw)
    return List(arr.length()) { i ->
        val o = arr.getJSONObject(i)
        Snippet(o.getString("id"), o.getString("title"), o.getString("command"))
    }
}

/** 旧版明文仅在加密副本成功落盘后清除。所有调用由 IO 线程发起。 */
class SnippetStore(context: Context) {
    private val app = context.applicationContext
    private val prefs by lazy { securePrefs(app, "edgessh_snippets_secure") }
    private val legacy by lazy { app.getSharedPreferences("edgessh_snippets", Context.MODE_PRIVATE) }
    private val key = "snippets_json"

    fun list(): List<Snippet> = synchronized(prefs) {
        val old = legacy.getString(key, null)
        val raw = prefs.getString(key, null) ?: old ?: return emptyList()
        val snippets = decodeSnippets(raw)
        if (old != null) {
            check(prefs.edit().putString(key, raw).commit()) { "片段加密迁移失败" }
            legacy.edit { remove(key) }
        }
        snippets
    }

    fun save(snippet: Snippet) = synchronized(prefs) {
        persist(list().upsert(snippet, Snippet::id))
    }

    fun delete(id: String) = synchronized(prefs) { persist(list().filterNot { it.id == id }) }

    private fun persist(snippets: List<Snippet>) {
        val arr = JSONArray()
        snippets.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("command", it.command))
        }
        check(prefs.edit().putString(key, arr.toString()).commit()) { "片段保存失败" }
    }
}
