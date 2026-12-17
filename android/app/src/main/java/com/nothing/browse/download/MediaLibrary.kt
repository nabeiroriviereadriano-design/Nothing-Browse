package com.nothing.browse.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import com.nothing.browse.NothingBrowseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class MediaKind { PHOTO, VIDEO, AUDIO }

/** Un fichier de la galerie de l'appli. */
class MediaItem(
    val id: Long,
    val secret: Boolean,
    title: String,
    val mime: String,
    val created: Long,
    val quality: String,
    val sourceUrl: String?,
    fileName: String?,
    publicUri: String?,
    size: Long,
) {
    var title by mutableStateOf(title)
    /** Copie dans le stockage privé de l'appli (null : seulement dans la galerie du téléphone). */
    var fileName by mutableStateOf(fileName)
    /** Copie dans la galerie du téléphone (MediaStore), si elle existe. */
    var publicUri by mutableStateOf(publicUri)
    var size by mutableLongStateOf(size)
    var durationMs by mutableLongStateOf(0L)
    /** Langue des sous-titres intégrés à la vidéo (null : aucun). */
    var subLang: String? = null
    /** Position de lecture mémorisée (reprise), en ms. */
    var position = 0L

    val kind: MediaKind
        get() = when {
            mime.startsWith("image/") -> MediaKind.PHOTO
            mime.startsWith("audio/") -> MediaKind.AUDIO
            else -> MediaKind.VIDEO
        }
    val inPhoneGallery get() = publicUri != null
    val inApp get() = fileName != null
}

/**
 * Galerie de l'appli : photos, vidéos et sons téléchargés, rangés dans le stockage privé
 * (invisible pour les autres applis), un par espace (normal / secret). Chaque fichier peut
 * être copié dans la galerie du téléphone (Images, Films, Musique › Nothing Browse).
 */
class MediaLibrary(private val app: NothingBrowseApp) {
    val items = mutableStateListOf<MediaItem>()
    private val store = File(app.filesDir, "gallery.json")
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null
    private var nextId = 1L
    private val thumbs = object : LruCache<Long, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 4
    }
    private val decodeGate = Semaphore(3)

    init { load() }

    fun dir(secret: Boolean): File =
        File(app.filesDir, if (secret) "secret/downloads" else "library").apply { mkdirs() }

    private fun thumbDir(secret: Boolean): File =
        File(app.filesDir, if (secret) "secret/thumbs" else "thumbs").apply { mkdirs() }

    fun fileOf(item: MediaItem): File? = item.fileName?.let { File(dir(item.secret), it) }?.takeIf { it.exists() }

    /** Adresse lisible par le lecteur et les autres applis (copie privée en priorité). */
    fun uriOf(item: MediaItem): Uri? =
        fileOf(item)?.let { FileProvider.getUriForFile(app, app.packageName + ".files", it) }
            ?: item.publicUri?.let { Uri.parse(it) }

    fun byId(id: Long) = items.firstOrNull { it.id == id }

    fun visible(secret: Boolean, kind: MediaKind?): List<MediaItem> =
        items.filter { it.secret == secret && (kind == null || it.kind == kind) && (it.inApp || it.inPhoneGallery) }

    fun isMedia(mime: String?) = mime != null && (mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/"))

    /** Ajoute un fichier déjà rangé dans [dir]. */
    fun addPrivate(
        file: File, mime: String, title: String, quality: String, sourceUrl: String?, secret: Boolean, subLang: String? = null,
    ): MediaItem {
        val item = MediaItem(nextId++, secret, title, mime, System.currentTimeMillis(), quality, sourceUrl, file.name, null, file.length())
        item.subLang = subLang
        app.scope.launch { items.add(0, item); persistLater() }
        return item
    }

    /** Mémorise où la lecture s'est arrêtée. */
    fun setPosition(item: MediaItem, ms: Long) {
        if (item.position == ms) return
        item.position = ms
        persistLater()
    }

    // ---- Galerie du téléphone ----

    /** Copie dans la galerie du téléphone ; renvoie un message lisible. */
    suspend fun toPhoneGallery(item: MediaItem): String = withContext(Dispatchers.IO) {
        if (item.inPhoneGallery) return@withContext "Déjà dans la galerie du téléphone"
        val f = fileOf(item) ?: return@withContext "Fichier introuvable"
        try {
            val (uri, _) = MediaExporter.export(app, f, item.mime)
            withContext(Dispatchers.Main) { item.publicUri = uri.toString(); persistLater() }
            "Ajouté à la galerie du téléphone (${MediaExporter.categoryFor(item.mime).dir} › ${MediaExporter.FOLDER})"
        } catch (e: Exception) {
            "Copie impossible : ${e.message ?: "erreur"}"
        }
    }

    /** Retire la copie du téléphone (le fichier reste dans l'appli). */
    fun removeFromPhoneGallery(item: MediaItem): Boolean {
        val u = item.publicUri ?: return true
        if (!item.inApp) return false
        val ok = runCatching { app.contentResolver.delete(Uri.parse(u), null, null) >= 0 }.getOrDefault(false)
        if (ok) { item.publicUri = null; persistLater() }
        return ok
    }

    /** Supprime de l'appli ; [everywhere] supprime aussi la copie du téléphone. */
    fun delete(item: MediaItem, everywhere: Boolean) {
        fileOf(item)?.delete()
        File(thumbDir(item.secret), "${item.id}.jpg").delete()
        thumbs.remove(item.id)
        if (everywhere) item.publicUri?.let { u -> runCatching { app.contentResolver.delete(Uri.parse(u), null, null) } }
        items.remove(item)
        persistLater()
    }

    fun wipeSecret() {
        items.removeAll { it.secret }
        File(app.filesDir, "secret/thumbs").deleteRecursively()
        dir(true).deleteRecursively()
        persistLater()
    }

    // ---- Miniatures ----

    fun cachedThumb(item: MediaItem): ImageBitmap? = thumbs.get(item.id)

    /** Miniature carrée (~320 px), mise en cache en mémoire et sur disque. */
    suspend fun thumbnail(item: MediaItem): ImageBitmap? {
        thumbs.get(item.id)?.let { return it }
        return withContext(Dispatchers.IO) {
            decodeGate.withPermit {
                thumbs.get(item.id)?.let { return@withPermit it }
                val disk = File(thumbDir(item.secret), "${item.id}.jpg")
                val bmp: Bitmap? = if (disk.exists()) BitmapFactory.decodeFile(disk.path) else runCatching {
                    makeThumb(item)?.also { b ->
                        disk.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    }
                }.getOrNull()
                bmp?.asImageBitmap()?.also { thumbs.put(item.id, it) }
            }
        }
    }

    private fun makeThumb(item: MediaItem): Bitmap? {
        val uri = uriOf(item) ?: return null
        return when (item.kind) {
            MediaKind.PHOTO -> decodeSampled(uri, 360)
            MediaKind.VIDEO -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(app, uri)
                    val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    if (d > 0 && item.durationMs == 0L) app.scope.launch { item.durationMs = d; persistLater() }
                    val frame = r.getFrameAtTime((d * 1000 / 10).coerceAtLeast(0), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: r.frameAtTime
                    frame?.let { scaleDown(it, 360) }
                } finally {
                    runCatching { r.release() }
                }
            }
            MediaKind.AUDIO -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(app, uri)
                    val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    if (d > 0 && item.durationMs == 0L) app.scope.launch { item.durationMs = d; persistLater() }
                    r.embeddedPicture?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { scaleDown(it, 360) } }
                } finally {
                    runCatching { r.release() }
                }
            }
        }
    }

    /** Photo réduite à la taille de l'écran pour la visionneuse. */
    suspend fun fullImage(item: MediaItem, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val uri = uriOf(item) ?: return@withContext null
        runCatching { decodeSampled(uri, maxPx)?.asImageBitmap() }.getOrNull()
    }

    private fun decodeSampled(uri: Uri, maxPx: Int): Bitmap? {
        val cr = app.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxPx || o.outHeight / (sample * 2) >= maxPx) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        return cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
    }

    private fun scaleDown(b: Bitmap, maxPx: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= maxPx) return b
        val f = maxPx.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    // ---- Sauvegarde ----

    private fun persistLater() {
        saveJob?.cancel()
        saveJob = app.scope.launch {
            delay(600)
            val arr = JSONArray()
            items.forEach { i ->
                arr.put(
                    JSONObject().put("id", i.id).put("secret", i.secret).put("title", i.title).put("mime", i.mime)
                        .put("created", i.created).put("q", i.quality).put("src", i.sourceUrl ?: "")
                        .put("file", i.fileName ?: "").put("pub", i.publicUri ?: "").put("size", i.size)
                        .put("dur", i.durationMs).put("sub", i.subLang ?: "").put("pos", i.position)
                )
            }
            val text = arr.toString()
            io.launch {
                val tmp = File(store.parentFile, "gallery.json.tmp")
                tmp.writeText(text)
                tmp.renameTo(store)
            }
        }
    }

    private fun load() {
        val arr = runCatching { JSONArray(store.readText()) }.getOrNull()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val item = MediaItem(
                    o.optLong("id"), o.optBoolean("secret"), o.optString("title"), o.optString("mime"),
                    o.optLong("created"), o.optString("q"), o.optString("src").ifBlank { null },
                    o.optString("file").ifBlank { null }, o.optString("pub").ifBlank { null }, o.optLong("size"),
                )
                item.durationMs = o.optLong("dur")
                item.subLang = o.optString("sub").ifBlank { null }
                item.position = o.optLong("pos")
                items += item
                nextId = maxOf(nextId, item.id + 1)
            }
        }
    }

    /**
     * Première ouverture : reprend les vidéos téléchargées par les versions précédentes
     * (galerie du téléphone pour l'espace normal, dossier privé pour l'espace secret).
     */
    fun migrateFrom(jobs: List<DownloadJob>) {
        if (app.prefs.libraryMigrated) return
        app.prefs.libraryMigrated = true
        jobs.filter { it.status == JobStatus.DONE && isMedia(it.mime) && it.libraryId == 0L }.forEach { j ->
            val mime = j.mime ?: return@forEach
            val privateName = if (j.secret) j.fileName?.takeIf { File(dir(true), it).exists() } else null
            val pub = if (!j.secret) j.uri else null
            if (privateName == null && pub == null) return@forEach
            val item = MediaItem(nextId++, j.secret, j.title, mime, j.finishedAt.takeIf { it > 0 } ?: j.created,
                j.quality, j.pageUrl ?: j.sourceUrl, privateName, pub, j.size)
            items += item
            j.libraryId = item.id
        }
        items.sortByDescending { it.created }
        persistLater()
    }
}
