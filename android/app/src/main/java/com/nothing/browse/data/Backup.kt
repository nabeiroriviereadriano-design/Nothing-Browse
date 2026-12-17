package com.nothing.browse.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.BuildConfig
import com.nothing.browse.NothingBrowseApp
import com.nothing.browse.download.DownloadService
import com.nothing.browse.download.MediaExporter
import com.nothing.browse.download.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Fichier chiffré par mot de passe (PBKDF2 + AES-256-GCM par blocs de 1 Mo) : un bloc
 * modifié, retiré ou ajouté rend la sauvegarde illisible au lieu de la corrompre en silence.
 */
object BackupCrypto {
    private val MAGIC = "NBBACKUP".toByteArray()
    private const val VERSION = 1
    private const val ITERATIONS = 210_000
    const val CHUNK = 1 shl 20

    class WrongPassword : IOException("Mot de passe incorrect")

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun nonce(prefix: ByteArray, counter: Int) = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()

    fun encrypt(out: OutputStream, password: String): OutputStream {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val prefix = ByteArray(8).also { SecureRandom().nextBytes(it) }
        out.write(MAGIC)
        out.write(VERSION)
        out.write(salt)
        out.write(ByteBuffer.allocate(4).putInt(ITERATIONS).array())
        out.write(prefix)
        return EncryptStream(out, key(password, salt, ITERATIONS), prefix)
    }

    fun decrypt(input: InputStream, password: String): InputStream {
        val head = ByteArray(MAGIC.size).also { readFully(input, it) }
        if (!head.contentEquals(MAGIC)) throw IOException("Ce fichier n'est pas une sauvegarde Nothing Browse")
        if (input.read() != VERSION) throw IOException("Sauvegarde d'une version plus récente : mettez l'appli à jour")
        val salt = ByteArray(16).also { readFully(input, it) }
        val iterations = ByteArray(4).also { readFully(input, it) }.let { ByteBuffer.wrap(it).int }
        val prefix = ByteArray(8).also { readFully(input, it) }
        return DecryptStream(input, key(password, salt, iterations), prefix)
    }

    fun readFully(input: InputStream, b: ByteArray) {
        var off = 0
        while (off < b.size) {
            val n = input.read(b, off, b.size - off)
            if (n < 0) throw EOFException("Fichier tronqué")
            off += n
        }
    }

    private class EncryptStream(out: OutputStream, private val key: SecretKeySpec, private val prefix: ByteArray) : FilterOutputStream(out) {
        private val buf = ByteArray(CHUNK)
        private var len = 0
        private var counter = 0
        private var closed = false

        override fun write(b: Int) { if (len == CHUNK) flushChunk(false); buf[len++] = b.toByte() }

        override fun write(b: ByteArray, off: Int, n: Int) {
            var o = off
            var left = n
            while (left > 0) {
                if (len == CHUNK) flushChunk(false)
                val k = minOf(left, CHUNK - len)
                System.arraycopy(b, o, buf, len, k)
                len += k; o += k; left -= k
            }
        }

        private fun flushChunk(last: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, counter)))
            c.updateAAD(byteArrayOf(if (last) 1 else 0))
            val enc = c.doFinal(buf, 0, len)
            out.write(ByteBuffer.allocate(5).putInt(enc.size).put(if (last) 1 else 0).array())
            out.write(enc)
            counter++
            len = 0
        }

        override fun flush() { out.flush() }

        override fun close() {
            if (closed) return
            closed = true
            flushChunk(true)
            out.flush()
            out.close()
        }
    }

    private class DecryptStream(private val input: InputStream, private val key: SecretKeySpec, private val prefix: ByteArray) : InputStream() {
        private var buf = ByteArray(0)
        private var pos = 0
        private var counter = 0
        private var ended = false

        private fun next(): Boolean {
            if (ended) return false
            val head = ByteArray(5)
            readFully(input, head)
            val n = ByteBuffer.wrap(head, 0, 4).int
            val last = head[4] == 1.toByte()
            if (n < 16 || n > CHUNK + 16) throw IOException("Sauvegarde endommagée")
            val enc = ByteArray(n).also { readFully(input, it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, counter)))
            c.updateAAD(byteArrayOf(if (last) 1 else 0))
            buf = try {
                c.doFinal(enc)
            } catch (e: AEADBadTagException) {
                throw if (counter == 0) WrongPassword() else IOException("Sauvegarde endommagée")
            }
            pos = 0
            counter++
            if (last) ended = true
            return true
        }

        override fun read(): Int {
            while (pos >= buf.size) if (!next()) return -1
            return buf[pos++].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= buf.size) if (!next()) return -1
            val k = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, k)
            pos += k
            return k
        }

        override fun close() = input.close()
    }
}

/** Ce que contient une sauvegarde (lu dans son en-tête). */
data class BackupSummary(
    val created: Long,
    val version: String,
    val parts: Set<String>,
    val galleryCount: Int,
    val secret: Boolean,
)

/**
 * Sauvegarde chiffrée sans compte : favoris, historique, réglages, extensions, mots de passe,
 * onglets, espace secret et (au choix) photos et vidéos de la galerie, dans un seul fichier.
 */
class BackupManager(private val app: NothingBrowseApp) {
    var running by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var status by mutableStateOf("")
        private set

    companion object {
        const val BOOKMARKS = "bookmarks"
        const val SETTINGS = "settings"
        const val EXTENSIONS = "extensions"
        const val PASSWORDS = "passwords"
        const val TABS = "tabs"
        const val GALLERY = "gallery"
        const val SECRET = "secret"
        const val EXT = ".nbbackup"
        private const val TAG = "Backup"
    }

    fun gallerySize(secret: Boolean): Long =
        app.library.visible(secret, null).sumOf { app.library.fileOf(it)?.length() ?: 0L }

    // ---- Export ----

    suspend fun export(uri: Uri, password: String, parts: Set<String>): String = withContext(Dispatchers.IO) {
        running = true; progress = 0f; status = "Préparation…"
        DownloadService.start(app)
        try {
            val withSecret = SECRET in parts && app.vault.configured
            val galleryItems = if (GALLERY in parts) {
                withContext(Dispatchers.Main) {
                    app.library.items.filter { (withSecret || !it.secret) && it.inApp }.toList()
                }
            } else emptyList()
            val total = galleryItems.sumOf { app.library.fileOf(it)?.length() ?: 0L }.coerceAtLeast(1L)
            var done = 0L
            val snapshot = withContext(Dispatchers.Main) { collect(parts, withSecret, galleryItems) }
            val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Emplacement inaccessible")
            ZipOutputStream(BackupCrypto.encrypt(out.buffered(256 * 1024), password)).use { zip ->
                zip.setLevel(6)
                snapshot.forEach { (name, json) ->
                    zip.putNextEntry(ZipEntry(name)); zip.write(json.toByteArray()); zip.closeEntry()
                }
                galleryItems.forEach { item ->
                    val f = app.library.fileOf(item) ?: return@forEach
                    status = "Galerie : ${item.title.take(40)}"
                    // Vidéos et photos déjà compressées : stockées telles quelles (plus rapide).
                    zip.setLevel(0)
                    zip.putNextEntry(ZipEntry("gallery/${item.id}"))
                    f.inputStream().use { input ->
                        val b = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(b)
                            if (n < 0) break
                            zip.write(b, 0, n)
                            done += n
                            progress = done.toFloat() / total
                        }
                    }
                    zip.closeEntry()
                    zip.setLevel(6)
                }
            }
            progress = 1f
            "Sauvegarde enregistrée"
        } catch (e: Exception) {
            Log.e(TAG, "export", e)
            runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) }
            "Sauvegarde impossible : ${e.message ?: "erreur"}"
        } finally {
            running = false; status = ""
        }
    }

    /** Données à sauvegarder (lues sur le fil principal, puis écrites ailleurs). */
    private fun collect(parts: Set<String>, withSecret: Boolean, gallery: List<MediaItem>): List<Pair<String, String>> {
        val list = ArrayList<Pair<String, String>>()
        val partsOut = parts.filter { it != SECRET || withSecret }.toMutableSet()
        list += "manifest.json" to JSONObject()
            .put("app", "Nothing Browse").put("version", BuildConfig.VERSION_NAME).put("created", System.currentTimeMillis())
            .put("parts", JSONArray(partsOut.toList())).put("gallery", gallery.size).put("secret", withSecret).toString()
        fun bookmarks(store: BookmarkStore) = JSONArray().apply {
            store.items.forEach { put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time).put("p", it.pinned)) }
        }
        fun history(store: HistoryStore) = JSONArray().apply {
            store.items.forEach { put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time)) }
        }
        if (BOOKMARKS in parts) {
            list += "bookmarks.json" to bookmarks(app.bookmarks).toString()
            list += "history.json" to history(app.history).toString()
        }
        if (SETTINGS in parts) {
            val o = JSONObject()
            app.prefs.exportAll().forEach { (k, v) -> if (v != null) o.put(k, v) }
            list += "settings.json" to o.toString()
        }
        if (EXTENSIONS in parts) {
            list += "extensions.json" to JSONArray().apply {
                app.extensions.installed.forEach { put(JSONObject().put("id", it.id).put("name", it.metaData.name ?: it.id).put("enabled", it.metaData.enabled)) }
            }.toString()
        }
        if (PASSWORDS in parts) list += "logins.json" to app.logins.normal.toJson().toString()
        if (TABS in parts) list += "tabs.json" to app.tabs.exportTabs(secret = false).toString()
        if (gallery.isNotEmpty()) {
            list += "gallery.json" to JSONArray().apply {
                gallery.forEach {
                    put(
                        JSONObject().put("id", it.id).put("secret", it.secret).put("title", it.title).put("mime", it.mime)
                            .put("created", it.created).put("q", it.quality).put("src", it.sourceUrl ?: "")
                            .put("name", it.fileName ?: "").put("dur", it.durationMs).put("sub", it.subLang ?: "")
                    )
                }
            }.toString()
        }
        if (withSecret) {
            list += "secret/vault.json" to app.vault.exportState().toString()
            list += "secret/bookmarks.json" to bookmarks(app.secretBookmarks).toString()
            list += "secret/history.json" to history(app.secretHistory).toString()
            list += "secret/logins.json" to app.logins.secret.toJson().toString()
            list += "secret/tabs.json" to app.tabs.exportTabs(secret = true).toString()
        }
        return list
    }

    // ---- Import ----

    /** Lit l'en-tête : vérifie le mot de passe et indique ce que contient le fichier. */
    suspend fun inspect(uri: Uri, password: String): BackupSummary = withContext(Dispatchers.IO) {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException("Fichier illisible")
        ZipInputStream(BackupCrypto.decrypt(input.buffered(), password)).use { zip ->
            val e = zip.nextEntry ?: throw IOException("Sauvegarde vide")
            if (e.name != "manifest.json") throw IOException("Sauvegarde endommagée")
            val m = JSONObject(String(zip.readBytes()))
            val parts = m.optJSONArray("parts")?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet()
            BackupSummary(m.optLong("created"), m.optString("version"), parts, m.optInt("gallery"), m.optBoolean("secret"))
        }
    }

    suspend fun restore(uri: Uri, password: String, parts: Set<String>): String = withContext(Dispatchers.IO) {
        running = true; progress = 0f; status = "Lecture…"
        DownloadService.start(app)
        val report = ArrayList<String>()
        val galleryIndex = HashMap<Long, JSONObject>()
        var galleryAdded = 0
        val extensions = ArrayList<JSONObject>()
        try {
            val size = runCatching {
                app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()?.takeIf { it > 0 } ?: 1L
            val counting = CountingInput(app.contentResolver.openInputStream(uri) ?: throw IOException("Fichier illisible"))
            ZipInputStream(BackupCrypto.decrypt(counting.buffered(), password)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    progress = (counting.count.toFloat() / size).coerceIn(0f, 0.99f)
                    val name = e.name
                    val secretPart = name.startsWith("secret/")
                    if (secretPart && SECRET !in parts) continue
                    when {
                        name == "manifest.json" -> {}
                        name.startsWith("gallery/") -> {
                            if (GALLERY !in parts) continue
                            val id = name.removePrefix("gallery/").toLongOrNull() ?: continue
                            val meta = galleryIndex[id] ?: continue
                            val secret = meta.optBoolean("secret")
                            if (secret && SECRET !in parts) continue
                            status = "Galerie : ${meta.optString("title").take(40)}"
                            if (restoreMedia(zip, meta)) galleryAdded++
                        }
                        name == "gallery.json" -> if (GALLERY in parts) {
                            val a = JSONArray(String(zip.readBytes()))
                            for (i in 0 until a.length()) a.getJSONObject(i).let { galleryIndex[it.optLong("id")] = it }
                        }
                        else -> {
                            val text = String(zip.readBytes())
                            withContext(Dispatchers.Main) { applyEntry(name, text, parts, report, extensions) }
                        }
                    }
                }
            }
            if (galleryAdded > 0) report += "$galleryAdded photos et vidéos"
            if (extensions.isNotEmpty()) {
                status = "Extensions…"
                val n = reinstallExtensions(extensions)
                if (n > 0) report += "$n extensions"
            }
            progress = 1f
            if (report.isEmpty()) "Rien à restaurer" else "Restauré : " + report.joinToString(", ")
        } catch (e: BackupCrypto.WrongPassword) {
            "Mot de passe incorrect"
        } catch (e: Exception) {
            Log.e(TAG, "restore", e)
            "Restauration impossible : ${e.message ?: "erreur"}"
        } finally {
            running = false; status = ""
        }
    }

    private fun applyEntry(name: String, text: String, parts: Set<String>, report: MutableList<String>, ext: MutableList<JSONObject>) {
        when (name) {
            "bookmarks.json" -> if (BOOKMARKS in parts) { app.bookmarks.merge(JSONArray(text)); report += "favoris" }
            "history.json" -> if (BOOKMARKS in parts) app.history.merge(JSONArray(text))
            "settings.json" -> if (SETTINGS in parts) { app.prefs.importAll(JSONObject(text)); report += "réglages" }
            "extensions.json" -> if (EXTENSIONS in parts) {
                val a = JSONArray(text)
                for (i in 0 until a.length()) ext += a.getJSONObject(i)
            }
            "logins.json" -> if (PASSWORDS in parts) { val n = app.logins.normal.merge(JSONObject(text)); report += "$n mots de passe" }
            "tabs.json" -> if (TABS in parts) { val n = app.tabs.importTabs(JSONArray(text), secret = false); if (n > 0) report += "$n onglets" }
            "secret/vault.json" -> {
                // Le code de l'espace secret du téléphone est gardé s'il existe déjà.
                if (!app.vault.configured) app.vault.importState(JSONObject(text))
                report += "espace secret"
            }
            "secret/bookmarks.json" -> app.secretBookmarks.merge(JSONArray(text))
            "secret/history.json" -> app.secretHistory.merge(JSONArray(text))
            "secret/logins.json" -> app.logins.secret.merge(JSONObject(text))
            "secret/tabs.json" -> app.tabs.importTabs(JSONArray(text), secret = true)
        }
    }

    private suspend fun restoreMedia(zip: ZipInputStream, meta: JSONObject): Boolean {
        val secret = meta.optBoolean("secret")
        val title = meta.optString("title")
        val lib = app.library
        val dup = withContext(Dispatchers.Main) {
            lib.items.any { it.secret == secret && it.title == title && it.created == meta.optLong("created") }
        }
        if (dup) return false
        val name = meta.optString("name").ifBlank { "media" }
        val tmp = File(app.cacheDir, "restore-" + System.nanoTime())
        tmp.outputStream().use { zip.copyTo(it, 256 * 1024) }
        val renamed = File(app.cacheDir, name).also { it.delete() }
        tmp.renameTo(renamed)
        val (_, finalName) = MediaExporter.exportPrivate(app, renamed, lib.dir(secret))
        withContext(Dispatchers.Main) {
            val item = lib.addPrivate(
                File(lib.dir(secret), finalName), meta.optString("mime"), title, meta.optString("q"),
                meta.optString("src").ifBlank { null }, secret, meta.optString("sub").ifBlank { null },
            )
            item.durationMs = meta.optLong("dur")
        }
        return true
    }

    /** Réinstalle depuis addons.mozilla.org les extensions absentes (sans compte). */
    private suspend fun reinstallExtensions(list: List<JSONObject>): Int {
        val installed = withContext(Dispatchers.Main) { app.extensions.installed.map { it.id }.toSet() }
        var n = 0
        for (o in list) {
            val id = o.optString("id")
            if (id.isBlank() || id in installed) continue
            val url = runCatching { amoDownloadUrl(id) }.getOrNull() ?: continue
            withContext(Dispatchers.Main) { app.extensions.installSilently(url, id) }
            n++
        }
        return n
    }

    private fun amoDownloadUrl(id: String): String? {
        val c = URL("https://addons.mozilla.org/api/v5/addons/addon/" + URLEncoder.encode(id, "UTF-8") + "/")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        return try {
            if (c.responseCode != 200) null
            else JSONObject(c.inputStream.bufferedReader().readText())
                .optJSONObject("current_version")?.optJSONObject("file")?.optString("url")?.ifBlank { null }
        } finally {
            c.disconnect()
        }
    }

    private class CountingInput(private val inner: InputStream) : InputStream() {
        var count = 0L
        override fun read(): Int = inner.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) count += it }
        override fun close() = inner.close()
    }

    fun defaultName(ctx: Context): String {
        val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.FRANCE).format(java.util.Date())
        return "Nothing Browse $d$EXT"
    }
}
