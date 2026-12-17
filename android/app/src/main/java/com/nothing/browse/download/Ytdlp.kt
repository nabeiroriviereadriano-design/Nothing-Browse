package com.nothing.browse.download

import android.util.Log
import com.nothing.browse.NothingBrowseApp
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/** yt-dlp embarqué (Python + QuickJS + ffmpeg fournis par youtubedl-android). */
class Ytdlp(private val app: NothingBrowseApp) {
    enum class State { INIT, READY, UPDATING, ERROR }

    val state = MutableStateFlow(State.INIT)
    val version = MutableStateFlow<String?>(null)
    var initError: String? = null
        private set

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Boolean>()
    private val updateLock = Mutex()
    private val seq = AtomicInteger(1)
    /** Analyses + téléchargements en cours : yt-dlp ne doit pas être remplacé pendant ce temps. */
    private val busy = AtomicInteger(0)

    private suspend fun <T> using(block: suspend () -> T): T {
        while (state.value == State.UPDATING) delay(200)
        busy.incrementAndGet()
        try { return block() } finally { busy.decrementAndGet() }
    }

    val userAgent: String by lazy { GeckoSession.getDefaultUserAgent() }

    fun start() {
        io.launch {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                version.value = app.prefs.ytdlpVersion ?: probeVersion()?.also { app.prefs.ytdlpVersion = it }
                state.value = State.READY
                ready.complete(true)
            } catch (e: Throwable) {
                Log.e(TAG, "init", e)
                initError = e.message ?: e.javaClass.simpleName
                state.value = State.ERROR
                ready.complete(false)
                return@launch
            }
            val s = app.prefs.settings.value
            // yt-dlp vieillit vite (YouTube change souvent) : mise à jour quotidienne.
            if (s.ytdlpAutoUpdate && System.currentTimeMillis() - app.prefs.lastYtdlpUpdate > 20 * 3600_000L) {
                runCatching { update() }
            }
        }
    }

    suspend fun awaitReady(): Boolean = ready.await()

    /**
     * Met à jour yt-dlp depuis GitHub ; renvoie un message lisible.
     * Téléchargement direct de la release (pas l'API GitHub, souvent limitée).
     */
    suspend fun update(): String = withContext(Dispatchers.IO) {
        if (!awaitReady()) return@withContext "yt-dlp n'a pas pu démarrer : ${initError.orEmpty()}"
        updateLock.withLock {
            if (busy.get() > 0 || app.downloads.activeCount() > 0) return@withLock "Mise à jour reportée : des téléchargements sont en cours."
            state.value = State.UPDATING
            try {
                val repo = if (app.prefs.settings.value.ytdlpNightly) "yt-dlp/yt-dlp-nightly-builds" else "yt-dlp/yt-dlp"
                val tag = latestTag(repo) ?: throw IOException("version introuvable")
                if (tag == version.value) {
                    app.prefs.lastYtdlpUpdate = System.currentTimeMillis()
                    return@withLock "yt-dlp est déjà à jour ($tag)"
                }
                installBinary("https://github.com/$repo/releases/download/$tag/yt-dlp")
                app.prefs.lastYtdlpUpdate = System.currentTimeMillis()
                app.prefs.ytdlpVersion = tag
                version.value = tag
                "yt-dlp mis à jour : $tag"
            } catch (e: Exception) {
                Log.e(TAG, "update", e)
                "Mise à jour de yt-dlp impossible (connexion ?)"
            } finally {
                state.value = State.READY
            }
        }
    }

    /** Dernière version : redirection de /releases/latest vers /releases/tag/<version>. */
    private fun latestTag(repo: String): String? {
        val c = (URL("https://github.com/$repo/releases/latest").openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "NothingBrowse")
        }
        return try {
            c.responseCode
            c.getHeaderField("Location")?.substringAfterLast("/tag/", "")?.trim()?.ifBlank { null }
        } finally {
            c.disconnect()
        }
    }

    private fun installBinary(url: String) {
        val target = File(File(File(app.noBackupFilesDir, YoutubeDL.baseName), YoutubeDL.ytdlpDirName), YoutubeDL.ytdlpBin)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "yt-dlp.download")
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "NothingBrowse")
        }
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it, 128 * 1024) } }
        } finally {
            c.disconnect()
        }
        // Le binaire yt-dlp « zipapp » commence par un shebang Python et pèse plusieurs Mo.
        val head = tmp.inputStream().use { val b = ByteArray(2); it.read(b); String(b) }
        if (tmp.length() < 1_000_000 || head != "#!") { tmp.delete(); throw IOException("fichier yt-dlp invalide") }
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
        }
    }

    /** Version réellement installée (yt-dlp --version), mémorisée. */
    private fun probeVersion(): String? = runCatching {
        val r = YoutubeDLRequest(emptyList<String>())
        r.addOption("--version")
        YoutubeDL.getInstance().execute(r, null, false, null).out.trim().lineSequence().firstOrNull()?.trim()
    }.getOrNull()

    /** Analyse une page ou un flux : titre + qualités disponibles. */
    suspend fun analyze(url: String, referer: String?, cookies: File?): MediaInfo = withContext(Dispatchers.IO) {
        if (!awaitReady()) throw YoutubeDLException("yt-dlp indisponible : ${initError.orEmpty()}")
        using { analyzeNow(url, referer, cookies) }
    }

    private fun analyzeNow(url: String, referer: String?, cookies: File?): MediaInfo {
        val req = YoutubeDLRequest(url)
        req.addOption("-J")
        req.addOption("--no-playlist")
        req.addOption("--no-warnings")
        req.addOption("--socket-timeout", "20")
        req.addOption("--extractor-retries", "2")
        req.addOption("--user-agent", userAgent)
        if (!referer.isNullOrBlank()) req.addOption("--referer", referer)
        if (cookies != null && cookies.length() > 0) req.addOption("--cookies", cookies.absolutePath)
        val pid = "an-${seq.getAndIncrement()}"
        val res = YoutubeDL.getInstance().execute(req, pid, false, null)
        val json = res.out.lineSequence().firstOrNull { it.trimStart().startsWith("{") }
            ?: throw YoutubeDLException("Réponse vide")
        return MediaParser.parse(JSONObject(json), url, referer)
    }

    /**
     * Télécharge [job] dans [dir] ; renvoie le fichier final.
     * [onProgress] : pourcentage (0–100), secondes restantes, ligne brute de yt-dlp.
     */
    suspend fun download(job: DownloadJob, dir: File, cookies: File?, onProgress: (Float, Long, String) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (!awaitReady()) throw YoutubeDLException("yt-dlp indisponible : ${initError.orEmpty()}")
            using { downloadNow(job, dir, cookies, onProgress) }
        }

    private fun downloadNow(job: DownloadJob, dir: File, cookies: File?, onProgress: (Float, Long, String) -> Unit): File {
            dir.deleteRecursively()
            dir.mkdirs()
            val s = app.prefs.settings.value
            val req = YoutubeDLRequest(job.sourceUrl)
            req.addOption("--no-playlist")
            req.addOption("--newline")
            req.addOption("--no-mtime")
            req.addOption("--no-warnings")
            req.addOption("--socket-timeout", "30")
            req.addOption("--retries", "10")
            req.addOption("--fragment-retries", "10")
            req.addOption("--concurrent-fragments", "4")
            req.addOption("--user-agent", userAgent)
            req.addOption("--trim-filenames", "120")
            if (!job.referer.isNullOrBlank()) req.addOption("--referer", job.referer)
            if (cookies != null && cookies.length() > 0) req.addOption("--cookies", cookies.absolutePath)
            req.addOption("-f", job.format ?: "bv*+ba/b")
            if (job.audioFormat != null) {
                req.addOption("-x")
                req.addOption("--audio-format", job.audioFormat)
                req.addOption("--audio-quality", "0")
                req.addOption("-o", File(dir, "%(title).90B.%(ext)s").absolutePath)
            } else {
                if (s.preferH264) req.addOption("-S", "res,fps,vcodec:h264,acodec:m4a")
                req.addOption("--merge-output-format", "mp4")
                val sub = job.subLang
                if (sub != null && !job.noSubs) {
                    // Sous-titres intégrés à la vidéo (lisibles aussi par la galerie du téléphone).
                    if (job.subAuto) req.addOption("--write-auto-subs")
                    req.addOption("--sub-langs", sub)
                    req.addOption("--sub-format", "srt/vtt/best")
                    req.addOption("--convert-subs", "srt")
                    req.addOption("--embed-subs")
                }
                req.addOption("-o", File(dir, "%(title).90B [%(height)sp].%(ext)s").absolutePath)
            }
            YoutubeDL.getInstance().execute(req, job.processId, false, onProgress)
            return dir.listFiles()
                ?.filter { f ->
                    f.isFile && f.length() > 0 && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl") &&
                        !f.name.contains(".temp.") && !f.name.endsWith(".json")
                }
                ?.maxByOrNull { it.length() }
                ?: throw YoutubeDLException("Fichier introuvable après le téléchargement")
        }

    fun cancel(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    companion object {
        private const val TAG = "Ytdlp"

        /** Dernière ligne « ERROR: » de yt-dlp, en clair. */
        fun readableError(e: Throwable): String {
            val raw = e.message.orEmpty()
            val line = raw.lineSequence().lastOrNull { it.contains("ERROR") }?.substringAfter("ERROR:")?.trim()
                ?: raw.lineSequence().lastOrNull { it.isNotBlank() }?.trim()
                ?: e.javaClass.simpleName
            return when {
                line.contains("Unsupported URL", true) -> "Site non reconnu par yt-dlp"
                line.contains("DRM", true) -> "Vidéo protégée par DRM : téléchargement impossible"
                line.contains("Sign in to confirm", true) || line.contains("login", true) && line.contains("required", true) ->
                    "Le site demande d'être connecté : connectez-vous dans le navigateur puis réessayez"
                line.contains("HTTP Error 403", true) -> "Accès refusé par le serveur (403). Relancez la lecture puis réessayez."
                line.contains("HTTP Error 404", true) -> "Vidéo introuvable (404)"
                line.contains("timed out", true) -> "Le serveur ne répond pas"
                line.contains("Private video", true) -> "Vidéo privée"
                line.contains("not available", true) -> "Vidéo indisponible"
                else -> line.take(220)
            }
        }
    }
}
