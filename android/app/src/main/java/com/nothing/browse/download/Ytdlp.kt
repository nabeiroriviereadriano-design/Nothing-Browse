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
                version.value = currentVersion()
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

    private fun currentVersion(): String? =
        YoutubeDL.getInstance().versionName(app) ?: YoutubeDL.getInstance().version(app)

    suspend fun awaitReady(): Boolean = ready.await()

    /** Met à jour yt-dlp depuis GitHub ; renvoie un message lisible. */
    suspend fun update(): String = withContext(Dispatchers.IO) {
        if (!awaitReady()) return@withContext "yt-dlp n'a pas pu démarrer : ${initError.orEmpty()}"
        updateLock.withLock {
            if (busy.get() > 0 || app.downloads.activeCount() > 0) return@withLock "Mise à jour reportée : des téléchargements sont en cours."
            state.value = State.UPDATING
            try {
                val channel = if (app.prefs.settings.value.ytdlpNightly) YoutubeDL.UpdateChannel.NIGHTLY
                else YoutubeDL.UpdateChannel.STABLE
                val res = YoutubeDL.getInstance().updateYoutubeDL(app, channel)
                app.prefs.lastYtdlpUpdate = System.currentTimeMillis()
                version.value = currentVersion()
                if (res == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) "yt-dlp est déjà à jour (${version.value})"
                else "yt-dlp mis à jour : ${version.value}"
            } catch (e: Exception) {
                Log.e(TAG, "update", e)
                "Mise à jour de yt-dlp impossible (connexion ?)"
            } finally {
                state.value = State.READY
            }
        }
    }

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
