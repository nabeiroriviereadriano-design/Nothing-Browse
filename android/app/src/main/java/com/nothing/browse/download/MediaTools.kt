package com.nothing.browse.download

import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.NothingBrowseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

enum class ToolKind(val label: String) { TRIM("Découpe"), AUDIO("Extraction du son"), COMPRESS("Compression") }
enum class ToolStatus { RUNNING, DONE, FAILED, CANCELLED }

/** Un traitement ffmpeg en cours ou terminé. */
class ToolJob(val id: Long, val kind: ToolKind, val itemId: Long, val title: String) {
    var progress by mutableFloatStateOf(0f)
    var status by mutableStateOf(ToolStatus.RUNNING)
    var error by mutableStateOf<String?>(null)
    var resultId by mutableStateOf(0L)
    @Volatile var process: Process? = null
    @Volatile var cancelled = false
}

/** Infos techniques d'un fichier vidéo ou audio. */
data class MediaProbe(val durationMs: Long, val width: Int, val height: Int, val rotation: Int, val hasVideo: Boolean) {
    /** Côté le plus court affiché (« 720p », « 1080p »…). */
    val shortSide get() = minOf(width, height)
}

/**
 * Outils de la galerie : couper, extraire le son en MP3, compresser. Utilise le ffmpeg
 * déjà embarqué pour yt-dlp ; le résultat est ajouté à la galerie, l'original est gardé.
 */
class MediaTools(private val app: NothingBrowseApp) {
    val jobs = mutableStateListOf<ToolJob>()
    val active: Int get() = jobs.count { it.status == ToolStatus.RUNNING }
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var seq = 1L

    fun jobsFor(itemId: Long) = jobs.filter { it.itemId == itemId }

    fun probe(item: MediaItem): MediaProbe? {
        val uri = app.library.uriOf(item) ?: return null
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(app, uri)
            fun i(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            MediaProbe(
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: item.durationMs,
                i(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                i(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                i(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes",
            )
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    // ---- Traitements ----

    /** Garde le passage [startMs]–[endMs] ; [precise] réencode la vidéo (coupe à l'image près). */
    fun trim(item: MediaItem, startMs: Long, endMs: Long, precise: Boolean) {
        val video = item.kind == MediaKind.VIDEO
        val reencode = precise && video
        val ext = if (reencode) "mp4" else extOf(item)
        start(item, ToolKind.TRIM, "extrait", ext, if (reencode) "video/mp4" else item.mime, endMs - startMs) { input, out ->
            buildList {
                addAll(listOf("-ss", sec(startMs), "-i", input.path, "-t", sec(endMs - startMs)))
                addAll(listOf("-map", "0:v:0?", "-map", "0:a?"))
                if (reencode) {
                    addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k"))
                } else {
                    addAll(listOf("-c", "copy", "-avoid_negative_ts", "make_zero"))
                }
                if (ext == "mp4" || ext == "m4a" || ext == "mov") addAll(listOf("-movflags", "+faststart"))
                add(out.path)
            }
        }
    }

    /** Son seul en MP3 (qualité ~190 kb/s). */
    fun extractAudio(item: MediaItem) {
        start(item, ToolKind.AUDIO, "audio", "mp3", "audio/mpeg", item.durationMs) { input, out ->
            listOf("-i", input.path, "-map", "0:a:0", "-vn", "-c:a", "libmp3lame", "-q:a", "2", out.path)
        }
    }

    /** Vidéo plus légère : [target] = hauteur visée (720, 480, 360). */
    fun compress(item: MediaItem, target: Int, probe: MediaProbe?) {
        val crf = when { target >= 720 -> "24"; target >= 480 -> "26"; else -> "28" }
        val portrait = probe != null && (if (probe.rotation % 180 != 0) probe.width < probe.height else probe.height > probe.width)
        val needScale = probe == null || probe.shortSide == 0 || probe.shortSide > target
        start(item, ToolKind.COMPRESS, "${target}p", "mp4", "video/mp4", item.durationMs) { input, out ->
            buildList {
                addAll(listOf("-i", input.path, "-map", "0:v:0", "-map", "0:a?"))
                if (needScale) addAll(listOf("-vf", if (portrait) "scale=$target:-2" else "scale=-2:$target"))
                addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", crf, "-pix_fmt", "yuv420p"))
                addAll(listOf("-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", out.path))
            }
        }
    }

    fun cancel(job: ToolJob) {
        job.cancelled = true
        runCatching { job.process?.destroy() }
    }

    // ---- Exécution ----

    private fun extOf(item: MediaItem): String {
        val n = item.fileName ?: ""
        val e = n.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return e.ifBlank { if (item.kind == MediaKind.AUDIO) "m4a" else "mp4" }
    }

    private fun sec(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)

    private fun start(
        item: MediaItem, kind: ToolKind, suffix: String, ext: String, mime: String, durationMs: Long,
        args: (input: File, output: File) -> List<String>,
    ) {
        val job = ToolJob(seq++, kind, item.id, item.title)
        jobs.add(0, job)
        DownloadService.start(app)
        io.launch {
            val work = File(app.cacheDir, "tools/job-${job.id}").apply { deleteRecursively(); mkdirs() }
            try {
                if (!app.ytdlp.awaitReady()) throw IOException("ffmpeg indisponible")
                val input = app.library.fileOf(item) ?: copyIn(item, work)
                val out = File(work, safeName("${item.title} ($suffix)") + "." + ext)
                val dur = durationMs.takeIf { it > 0 } ?: probe(item)?.durationMs ?: 0L
                run(job, args(input, out), dur)
                if (job.cancelled) throw CancelException()
                if (!out.exists() || out.length() == 0L) throw IOException("fichier vide")
                val lib = app.library
                val (_, name) = MediaExporter.exportPrivate(app, out, lib.dir(item.secret))
                val quality = when (kind) {
                    ToolKind.TRIM -> "Extrait"
                    ToolKind.AUDIO -> "MP3"
                    ToolKind.COMPRESS -> suffix
                }
                val res = withContext(Dispatchers.Main) {
                    lib.addPrivate(File(lib.dir(item.secret), name), mime, "${item.title} ($suffix)", quality, item.sourceUrl, item.secret)
                }
                job.resultId = res.id
                job.progress = 100f
                job.status = ToolStatus.DONE
                app.prompts.toast("${kind.label} terminée : ajoutée à la galerie")
            } catch (e: CancelException) {
                job.status = ToolStatus.CANCELLED
            } catch (e: Throwable) {
                Log.e(TAG, "outil", e)
                if (job.cancelled) job.status = ToolStatus.CANCELLED
                else {
                    job.status = ToolStatus.FAILED
                    job.error = e.message?.take(200) ?: "erreur"
                    app.prompts.toast("${kind.label} impossible")
                }
            } finally {
                work.deleteRecursively()
            }
        }
    }

    private class CancelException : Exception()

    private fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").take(100).trim().ifBlank { "media" }

    /** Fichier seulement dans la galerie du téléphone : copie temporaire. */
    private fun copyIn(item: MediaItem, work: File): File {
        val uri = app.library.uriOf(item) ?: throw IOException("fichier introuvable")
        val f = File(work, "source." + extOf(item))
        app.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
            ?: throw IOException("fichier illisible")
        return f
    }

    private fun run(job: ToolJob, args: List<String>, durationMs: Long) {
        val bin = File(app.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val pk = File(app.noBackupFilesDir, "youtubedl-android/packages")
        val cmd = listOf(bin.path, "-hide_banner", "-nostdin", "-y", "-progress", "pipe:1", "-nostats") + args
        Log.i(TAG, cmd.joinToString(" "))
        val pb = ProcessBuilder(cmd)
        pb.environment().apply {
            this["LD_LIBRARY_PATH"] = listOf("python", "ffmpeg", "aria2c").joinToString(":") { File(pk, "$it/usr/lib").path }
            this["TMPDIR"] = app.cacheDir.path
            this["HOME"] = app.filesDir.path
        }
        val p = pb.start()
        job.process = p
        val err = StringBuffer()
        val errThread = Thread {
            runCatching {
                p.errorStream.bufferedReader().forEachLine { l ->
                    if (err.length > 6000) err.delete(0, 3000)
                    err.append(l).append('\n')
                }
            }
        }.apply { start() }
        p.inputStream.bufferedReader().forEachLine { l ->
            val us = when {
                l.startsWith("out_time_us=") -> l.substringAfter('=').toLongOrNull()
                l.startsWith("out_time_ms=") -> l.substringAfter('=').toLongOrNull()
                else -> null
            }
            if (us != null && durationMs > 0) job.progress = (us / 1000f / durationMs * 100f).coerceIn(0f, 99f)
        }
        val code = p.waitFor()
        errThread.join(2000)
        job.process = null
        if (job.cancelled) return
        if (code != 0) {
            val last = err.lines().lastOrNull { it.isNotBlank() } ?: "code $code"
            Log.e(TAG, err.toString().takeLast(2000))
            throw IOException(last)
        }
    }

    companion object { private const val TAG = "MediaTools" }
}
