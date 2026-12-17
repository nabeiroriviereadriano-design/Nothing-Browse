package com.nothing.browse.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.io.OutputStream

enum class Category(val dir: String) {
    IMAGE(Environment.DIRECTORY_PICTURES),
    VIDEO(Environment.DIRECTORY_MOVIES),
    AUDIO(Environment.DIRECTORY_MUSIC),
    FILE(Environment.DIRECTORY_DOWNLOADS),
}

/** Enregistre les fichiers dans les dossiers publics : Movies, Music, Download / Nothing Browse. */
object MediaExporter {
    const val FOLDER = "Nothing Browse"

    fun mimeOf(name: String, fallback: String? = null): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "mkv" -> "video/x-matroska"
                "m4a" -> "audio/mp4"
                "opus" -> "audio/ogg"
                else -> fallback ?: "application/octet-stream"
            }
    }

    fun categoryFor(mime: String): Category = when {
        mime.startsWith("image/") -> Category.IMAGE
        mime.startsWith("video/") -> Category.VIDEO
        mime.startsWith("audio/") -> Category.AUDIO
        else -> Category.FILE
    }

    class Target(val uri: Uri, val out: OutputStream, val file: File?, val displayName: String)

    /** Crée l'entrée de destination ; appeler [finish] une fois l'écriture terminée. */
    fun create(ctx: Context, displayName: String, mime: String, cat: Category): Target {
        val name = sanitize(displayName)
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = when (cat) {
                Category.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                Category.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                Category.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                Category.FILE -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${cat.dir}/$FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(collection, values) ?: error("Écriture impossible dans ${cat.dir}")
            val out = ctx.contentResolver.openOutputStream(uri) ?: error("Écriture impossible")
            return Target(uri, out, null, name)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(cat.dir), FOLDER).apply { mkdirs() }
            var f = File(dir, name)
            var n = 1
            while (f.exists()) {
                f = File(dir, name.substringBeforeLast('.') + " ($n)." + name.substringAfterLast('.', "bin")); n++
            }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            return Target(uri, f.outputStream(), f, f.name)
        }
    }

    fun finish(ctx: Context, t: Target, mime: String) {
        runCatching { t.out.close() }
        if (t.file == null && Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            ctx.contentResolver.update(t.uri, v, null, null)
        } else if (t.file != null && !t.file.path.startsWith(ctx.filesDir.path)) {
            MediaScannerConnection.scanFile(ctx, arrayOf(t.file.absolutePath), arrayOf(mime), null)
        }
    }

    fun abort(ctx: Context, t: Target) {
        runCatching { t.out.close() }
        runCatching { if (t.file != null) t.file.delete() else ctx.contentResolver.delete(t.uri, null, null) }
    }

    /** Espace secret : fichier dans le dossier privé de l'appli (invisible pour la galerie). */
    fun createPrivate(ctx: Context, displayName: String, dir: File): Target {
        val f = uniqueFile(dir, sanitize(displayName))
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        return Target(uri, f.outputStream(), f, f.name)
    }

    fun exportPrivate(ctx: Context, src: File, dir: File): Pair<Uri, String> {
        val f = uniqueFile(dir, sanitize(src.name))
        if (!src.renameTo(f)) { src.copyTo(f, overwrite = true); src.delete() }
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f) to f.name
    }

    private fun uniqueFile(dir: File, name: String): File {
        dir.mkdirs()
        var f = File(dir, name)
        var n = 1
        while (f.exists()) {
            val base = name.substringBeforeLast('.')
            val ext = name.substringAfterLast('.', "")
            f = File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"); n++
        }
        return f
    }

    /** Copie un fichier terminé vers le dossier public ; renvoie son Uri. */
    fun export(ctx: Context, src: File, mime: String, onProgress: ((Float) -> Unit)? = null): Pair<Uri, String> {
        val t = create(ctx, src.name, mime, categoryFor(mime))
        try {
            src.inputStream().use { copy(it, t.out, src.length(), onProgress) }
            finish(ctx, t, mime)
            return t.uri to t.displayName
        } catch (e: Exception) {
            abort(ctx, t); throw e
        }
    }

    fun copy(input: InputStream, out: OutputStream, total: Long, onProgress: ((Float) -> Unit)?): Long {
        val buf = ByteArray(256 * 1024)
        var done = 0L
        var last = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            if (onProgress != null && total > 0 && done - last > 512 * 1024) {
                last = done; onProgress(done * 100f / total)
            }
        }
        out.flush()
        return done
    }

    private fun sanitize(n: String): String {
        val clean = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().ifBlank { "fichier" }
        return if (clean.length > 150) clean.take(110) + "…" + clean.takeLast(30) else clean
    }
}
