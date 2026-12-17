package com.nothing.browse.data

import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.mutableStateListOf
import com.nothing.browse.NothingBrowseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Chiffrement AES-GCM par une clé du coffre matériel d'Android (jamais lisible hors de l'appli). */
object KeystoreCrypto {
    private fun key(alias: String): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    fun encrypt(alias: String, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(alias))
        val iv = c.iv
        return byteArrayOf(1, iv.size.toByte()) + iv + c.doFinal(data)
    }

    fun decrypt(alias: String, blob: ByteArray): ByteArray {
        require(blob.size > 2 && blob[0] == 1.toByte()) { "format inconnu" }
        val n = blob[1].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(alias), GCMParameterSpec(128, blob, 2, n))
        return c.doFinal(blob, 2 + n, blob.size - 2 - n)
    }

    fun delete(alias: String) {
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) }
    }
}

data class LoginItem(
    val guid: String,
    val origin: String,
    val formActionOrigin: String?,
    val httpRealm: String?,
    val username: String,
    val password: String,
    val created: Long,
    val lastUsed: Long,
    val timesUsed: Int,
) {
    val host: String get() = runCatching { Uri.parse(origin).host }.getOrNull()?.removePrefix("www.") ?: origin

    fun toGecko(): Autocomplete.LoginEntry = Autocomplete.LoginEntry.Builder()
        .guid(guid).origin(origin)
        .formActionOrigin(if (formActionOrigin == null && httpRealm == null) "" else formActionOrigin)
        .httpRealm(httpRealm)
        .username(username).password(password).build()

    fun toJson(): JSONObject = JSONObject().put("guid", guid).put("origin", origin)
        .put("form", formActionOrigin ?: JSONObject.NULL).put("realm", httpRealm ?: JSONObject.NULL)
        .put("user", username).put("pass", password).put("created", created).put("used", lastUsed).put("times", timesUsed)

    companion object {
        fun fromJson(o: JSONObject) = LoginItem(
            o.optString("guid").ifBlank { UUID.randomUUID().toString() }, o.optString("origin"),
            if (o.isNull("form")) null else o.optString("form").ifBlank { null },
            if (o.isNull("realm")) null else o.optString("realm").ifBlank { null },
            o.optString("user"), o.optString("pass"), o.optLong("created"), o.optLong("used"), o.optInt("times"),
        )
    }
}

/**
 * Mots de passe d'un espace (normal ou secret) : fichier chiffré par une clé du coffre
 * matériel d'Android. Rien n'est envoyé nulle part.
 */
class LoginVault(private val app: NothingBrowseApp, val secret: Boolean) {
    private val file = if (secret) File(app.filesDir, "secret/logins.bin") else File(app.filesDir, "logins.bin")
    private val alias = if (secret) "nb_logins_secret" else "nb_logins"
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null
    private var loaded = false

    val items = mutableStateListOf<LoginItem>()
    /** Sites pour lesquels l'utilisateur a choisi « Jamais ». */
    val never = mutableStateListOf<String>()

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        runCatching {
            val o = JSONObject(String(KeystoreCrypto.decrypt(alias, file.readBytes())))
            val a = o.optJSONArray("logins") ?: JSONArray()
            for (i in 0 until a.length()) items += LoginItem.fromJson(a.getJSONObject(i))
            val n = o.optJSONArray("never") ?: JSONArray()
            for (i in 0 until n.length()) never += n.getString(i)
        }
    }

    /** Identifiants d'un site (domaine de base ou sous-domaine). */
    fun forDomain(domain: String): List<LoginItem> {
        ensureLoaded()
        val d = domain.lowercase().removePrefix("www.")
        return items.filter { val h = it.host.lowercase(); h == d || h.endsWith(".$d") || d.endsWith(".$h") }
    }

    fun find(origin: String, username: String): LoginItem? {
        ensureLoaded()
        return items.firstOrNull { it.origin == origin && it.username == username }
    }

    fun upsert(e: Autocomplete.LoginEntry): LoginItem {
        ensureLoaded()
        val now = System.currentTimeMillis()
        val idx = items.indexOfFirst { (e.guid != null && it.guid == e.guid) || (it.origin == e.origin && it.username == e.username) }
        val item = if (idx >= 0) items[idx].copy(
            username = e.username, password = e.password, formActionOrigin = e.formActionOrigin ?: items[idx].formActionOrigin,
            httpRealm = e.httpRealm ?: items[idx].httpRealm, lastUsed = now,
        ) else LoginItem(
            e.guid ?: UUID.randomUUID().toString(), e.origin, e.formActionOrigin, e.httpRealm, e.username, e.password, now, now, 1,
        )
        if (idx >= 0) items[idx] = item else items.add(0, item)
        persist()
        return item
    }

    fun add(item: LoginItem) {
        ensureLoaded()
        val idx = items.indexOfFirst { it.guid == item.guid || (it.origin == item.origin && it.username == item.username) }
        if (idx >= 0) items[idx] = item.copy(guid = items[idx].guid) else items.add(0, item)
        persist()
    }

    fun update(old: LoginItem, new: LoginItem) {
        val idx = items.indexOfFirst { it.guid == old.guid }
        if (idx >= 0) items[idx] = new else items.add(0, new)
        persist()
    }

    fun markUsed(e: Autocomplete.LoginEntry) {
        ensureLoaded()
        val idx = items.indexOfFirst { it.guid == e.guid }
        if (idx >= 0) { items[idx] = items[idx].copy(lastUsed = System.currentTimeMillis(), timesUsed = items[idx].timesUsed + 1); persist() }
    }

    fun remove(item: LoginItem) { items.removeAll { it.guid == item.guid }; persist() }

    fun setNever(host: String, on: Boolean) {
        ensureLoaded()
        if (on) { if (host !in never) never += host } else never.remove(host)
        persist()
    }

    fun isNever(host: String): Boolean { ensureLoaded(); return host in never }

    fun wipe() {
        items.clear(); never.clear()
        saveJob?.cancel()
        file.delete()
        KeystoreCrypto.delete(alias)
    }

    fun toJson(): JSONObject {
        ensureLoaded()
        return JSONObject().put("logins", JSONArray().apply { items.forEach { put(it.toJson()) } })
            .put("never", JSONArray(never.toList()))
    }

    /** Fusionne une sauvegarde (le mot de passe le plus récent l'emporte). */
    fun merge(o: JSONObject): Int {
        ensureLoaded()
        var n = 0
        val a = o.optJSONArray("logins") ?: JSONArray()
        for (i in 0 until a.length()) {
            val it2 = LoginItem.fromJson(a.getJSONObject(i))
            val idx = items.indexOfFirst { it.origin == it2.origin && it.username == it2.username }
            if (idx < 0) { items += it2; n++ } else if (it2.lastUsed > items[idx].lastUsed) { items[idx] = it2.copy(guid = items[idx].guid); n++ }
        }
        val nv = o.optJSONArray("never") ?: JSONArray()
        for (i in 0 until nv.length()) nv.getString(i).let { if (it !in never) never += it }
        persist()
        return n
    }

    private fun persist() {
        val data = toJson().toString().toByteArray()
        saveJob?.cancel()
        saveJob = io.launch {
            delay(300)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(KeystoreCrypto.encrypt(alias, data))
            tmp.renameTo(file)
        }
    }
}

/**
 * Lien entre le moteur de connexion de Gecko et les deux coffres. Gecko ne dit pas de quel
 * onglet vient une demande : c'est l'espace affiché (normal ou secret déverrouillé) qui répond.
 */
class LoginStorage(private val app: NothingBrowseApp) : Autocomplete.StorageDelegate {
    val normal = LoginVault(app, secret = false)
    val secret = LoginVault(app, secret = true)
    private var lastPromptSave: Pair<String, Long>? = null

    fun vault(secretSpace: Boolean) = if (secretSpace) secret else normal
    private fun active(): LoginVault = vault(app.tabs.secretMode && app.vault.unlocked)

    override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>> {
        if (!app.prefs.settings.value.savePasswords) return GeckoResult.fromValue(emptyArray())
        val found = active().forDomain(domain).map { it.toGecko() }.toTypedArray()
        if (com.nothing.browse.BuildConfig.DEBUG) android.util.Log.i("NBTest", "identifiants demandés pour $domain : ${found.size}")
        return GeckoResult.fromValue(found)
    }

    override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>> {
        if (!app.prefs.settings.value.savePasswords) return GeckoResult.fromValue(emptyArray())
        val v = active().also { it.ensureLoaded() }
        return GeckoResult.fromValue(v.items.map { it.toGecko() }.toTypedArray())
    }

    /** Enregistré depuis la fenêtre « Enregistrer le mot de passe ? » (l'onglet, donc l'espace, est connu). */
    fun saveFromPrompt(e: Autocomplete.LoginEntry, secretSpace: Boolean) {
        vault(secretSpace).upsert(e)
        lastPromptSave = (e.origin + "|" + e.username + "|" + e.password) to System.currentTimeMillis()
    }

    override fun onLoginSave(login: Autocomplete.LoginEntry) {
        val key = login.origin + "|" + login.username + "|" + login.password
        val last = lastPromptSave
        if (last != null && last.first == key && System.currentTimeMillis() - last.second < 10_000) return
        active().upsert(login)
    }

    override fun onLoginUsed(login: Autocomplete.LoginEntry, usedFields: Int) {
        active().markUsed(login)
    }
}
