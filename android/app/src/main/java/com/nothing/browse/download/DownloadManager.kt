package com.nothing.browse.download

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nothing.browse.MainActivity
import com.nothing.browse.NothingBrowseApp
import com.nothing.browse.R
import com.nothing.browse.browser.SessionDelegates
import com.nothing.browse.browser.Tab
import com.nothing.browse.browser.UiPrompt
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class JobStatus { QUEUED, RUNNING, SAVING, DONE, FAILED, CANCELLED }
enum class JobKind { MEDIA, FILE }

class DownloadJob(
    val id: Long,
    val kind: JobKind,
    title: String,
    val sourceUrl: String,
    val pageUrl: String?,
    val referer: String?,
    val format: String?,
    val audioFormat: String?,
    val quality: String,
    val private: Boolean,
    val created: Long,
    /** Adresses dont les cookies sont transmis à yt-dlp. */
    val cookieUrls: List<String> = emptyList(),
    /** Espace secret : fichier gardé dans le dossier privé de l'appli, hors galerie. */
    val secret: Boolean = false,
    /** Magasin de cookies (conteneur) de l'onglet d'origine. */
    val cookieStore: String? = null,
    /** Sous-titres à intégrer à la vidéo (code de langue yt-dlp), null : aucun. */
    val subLang: String? = null,
    val subAuto: Boolean = false,
) {
    /** Sous-titres abandonnés (indisponibles) : vidéo téléchargée sans. */
    @Volatile var noSubs = false
    var title by mutableStateOf(title)
    var status by mutableStateOf(JobStatus.QUEUED)
    var progress by mutableFloatStateOf(0f)
    var speed by mutableStateOf("")
    var eta by mutableLongStateOf(-1L)
    var phase by mutableStateOf("En attente")
    var error by mutableStateOf<String?>(null)
    var uri by mutableStateOf<String?>(null)
    var fileName by mutableStateOf<String?>(null)
    var mime by mutableStateOf<String?>(null)
    var size by mutableLongStateOf(0L)
    var finishedAt by mutableLongStateOf(0L)
    /** Élément de la galerie de l'appli correspondant (0 : aucun). */
    var libraryId by mutableLongStateOf(0L)

    val processId get() = "dl-$id"
    val active get() = status == JobStatus.QUEUED || status == JobStatus.RUNNING || status == JobStatus.SAVING

    @Volatile var cancelRequested = false
    @Volatile var response: WebResponse? = null
    var job: Job? = null
}

/** File d'attente des téléchargements (vidéos via yt-dlp, fichiers via Gecko). */
class DownloadManager(private val app: NothingBrowseApp) {
    val jobs = mutableStateListOf<DownloadJob>()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(app.prefs.settings.value.concurrentDownloads.coerceIn(1, 4))
    private val store = File(app.filesDir, "downloads.json")
    private val workRoot = File(app.getExternalFilesDir(null) ?: app.filesDir, "work")
    private var nextId = 1L

    init {
        load()
        io.launch {
            CookieFile.cleanupAll(app)
            if (jobs.none { it.active }) workRoot.deleteRecursively()
        }
    }

    fun activeCount(): Int = jobs.count { it.active }

    // ---- Entrées ----

    fun enqueueMedia(
        info: MediaInfo,
        option: QualityOption,
        pageUrl: String?,
        private: Boolean,
        cookieUrls: List<String>,
        secret: Boolean = false,
        cookieStore: String? = null,
        sub: SubTrack? = null,
    ): DownloadJob {
        val job = DownloadJob(
            id = nextId++,
            kind = JobKind.MEDIA,
            title = info.title,
            sourceUrl = info.sourceUrl,
            pageUrl = pageUrl,
            referer = info.referer ?: pageUrl,
            format = option.format,
            audioFormat = option.audioFormat,
            quality = option.label,
            private = private,
            created = System.currentTimeMillis(),
            cookieUrls = cookieUrls,
            secret = secret,
            cookieStore = cookieStore,
            subLang = sub?.lang?.takeIf { !option.audioOnly },
            subAuto = sub?.auto == true,
        )
        job.size = option.size ?: 0L
        add(job)
        return job
    }

    fun enqueueFile(
        url: String, name: String, mime: String?, size: Long, referer: String?, private: Boolean,
        response: WebResponse?, secret: Boolean = false,
    ): DownloadJob {
        val job = DownloadJob(
            id = nextId++, kind = JobKind.FILE, title = name, sourceUrl = url, pageUrl = referer, referer = referer,
            format = null, audioFormat = null, quality = "Fichier", private = private, created = System.currentTimeMillis(),
            secret = secret,
        )
        job.mime = mime
        job.size = size
        job.fileName = name
        job.response = response
        add(job)
        return job
    }

    private fun add(job: DownloadJob) {
        jobs.add(0, job)
        persist()
        ensurePermissions()
        DownloadService.start(app)
        launch(job)
        app.prompts.toast(if (job.secret) "Téléchargement lancé (espace secret)" else "Téléchargement lancé : ${job.title.take(40)}")
    }

    /** Réponse que GeckoView ne peut pas afficher (pièce jointe, APK, ZIP…). */
    fun onExternalResponse(tab: Tab, r: WebResponse) {
        val ct = header(r, "content-type")
        val cd = header(r, "content-disposition")
        val len = header(r, "content-length")?.toLongOrNull() ?: 0L
        val name = URLUtil.guessFileName(r.uri, cd, ct?.substringBefore(';'))
        if (ct?.contains("x-xpinstall") == true || SessionDelegates.isXpi(r.uri)) {
            runCatching { r.body?.close() }
            app.extensions.install(r.uri)
            return
        }
        val start = { enqueueFile(r.uri, name, ct?.substringBefore(';'), len, tab.url, tab.private, r, tab.secret) }
        if (!app.prefs.settings.value.askFileDownload) { start(); return }
        app.prompts.show(
            UiPrompt.Confirm(
                "Télécharger ce fichier ?",
                name + if (len > 0) "\n" + formatBytes(len) else "",
                "Télécharger", "Annuler",
            ) { ok -> if (ok == true) start() else runCatching { r.body?.close() } }
        )
    }

    /** Lien / image depuis le menu contextuel, avec les cookies du navigateur. */
    fun downloadLink(url: String, referer: String?, private: Boolean, secret: Boolean = false) {
        val name = URLUtil.guessFileName(url, null, null)
        enqueueFile(url, name, null, 0L, referer, private, null, secret)
    }

    // ---- Actions ----

    fun cancel(job: DownloadJob) {
        job.cancelRequested = true
        if (job.kind == JobKind.MEDIA) YoutubeDL.getInstance().destroyProcessById(job.processId)
        runCatching { job.response?.body?.close() }
        job.job?.cancel()
        if (job.status == JobStatus.QUEUED) setFinal(job, JobStatus.CANCELLED, null)
    }

    fun retry(job: DownloadJob) {
        if (job.active) return
        job.cancelRequested = false
        job.error = null
        job.progress = 0f
        job.status = JobStatus.QUEUED
        job.phase = "En attente"
        job.response = null
        DownloadService.start(app)
        launch(job)
    }

    fun remove(job: DownloadJob, deleteFile: Boolean) {
        if (job.active) cancel(job)
        jobs.remove(job)
        if (deleteFile && job.libraryId != 0L && app.library.byId(job.libraryId) != null) {
            app.library.byId(job.libraryId)?.let { app.library.delete(it, everywhere = true) }
        } else if (deleteFile) {
            if (job.secret) job.fileName?.let { File(secretDir(), it).delete() }
            else job.uri?.let { u -> runCatching { app.contentResolver.delete(Uri.parse(u), null, null) } }
        }
        persist()
    }

    /** Copie le fichier dans la galerie du téléphone (Images, Films ou Musique › Nothing Browse). */
    fun toPhoneGallery(job: DownloadJob) {
        val item = app.library.byId(job.libraryId)
        app.scope.launch {
            val msg = if (item != null) app.library.toPhoneGallery(item) else withContext(Dispatchers.IO) {
                val f = job.fileName?.let { File(secretDir(), it) }?.takeIf { it.exists() }
                    ?: return@withContext "Fichier introuvable"
                runCatching { MediaExporter.export(app, f, job.mime ?: MediaExporter.mimeOf(f.name)); "Ajouté à la galerie du téléphone" }
                    .getOrDefault("Copie impossible")
            }
            app.prompts.toast(msg)
        }
    }

    /** Supprime tous les téléchargements de l'espace secret (fichiers compris). */
    fun wipeSecret() {
        jobs.filter { it.secret }.forEach { if (it.active) cancel(it) }
        jobs.removeAll { it.secret }
        app.library.wipeSecret()
        secretDir().deleteRecursively()
        persist()
    }

    fun secretDir(): File = File(app.filesDir, "secret/downloads").apply { mkdirs() }

    fun clearFinished(secret: Boolean = false) {
        jobs.removeAll { !it.active && it.secret == secret }
        persist()
    }

    // ---- Exécution ----

    private fun launch(job: DownloadJob) {
        job.job = io.launch {
            slots.withPermit {
                if (job.cancelRequested) { setFinal(job, JobStatus.CANCELLED, null); return@withPermit }
                job.status = JobStatus.RUNNING
                try {
                    if (job.kind == JobKind.MEDIA) runMedia(job) else runFile(job)
                } catch (e: CancellationException) {
                    setFinal(job, JobStatus.CANCELLED, null)
                } catch (e: YoutubeDL.CanceledException) {
                    setFinal(job, JobStatus.CANCELLED, null)
                } catch (e: Throwable) {
                    if (job.cancelRequested) setFinal(job, JobStatus.CANCELLED, null)
                    else setFinal(job, JobStatus.FAILED, Ytdlp.readableError(e))
                }
            }
        }
    }

    private suspend fun runMedia(job: DownloadJob) {
        job.phase = "Préparation…"
        val dir = File(workRoot, "job-${job.id}")
        val cookies = if (job.cookieUrls.isNotEmpty()) CookieFile.create(app, job.cookieUrls, job.private, job.cookieStore) else null
        var part = 0
        var last = 0L
        val speedRe = Regex("at\\s+~?\\s*([\\d.]+\\s*[KMGT]?i?B/s)")
        try {
            job.phase = "Téléchargement…"
            val progress: (Float, Long, String) -> Unit = { p, eta, line ->
                when {
                    line.startsWith("[download] Destination:") -> {
                        part++
                        job.phase = if (part > 1) "Téléchargement (piste ${part})…" else "Téléchargement…"
                    }
                    line.startsWith("[Merger]") -> job.phase = "Fusion audio + vidéo…"
                    line.startsWith("[ExtractAudio]") -> job.phase = "Conversion audio…"
                    line.startsWith("[Fixup") || line.startsWith("[VideoConvertor]") -> job.phase = "Finalisation…"
                }
                val now = SystemClock.uptimeMillis()
                if (p >= 0 && now - last > 300) {
                    last = now
                    job.progress = p
                    job.eta = eta
                    speedRe.find(line)?.let { job.speed = it.groupValues[1].replace("iB", "o").replace("B/s", "o/s") }
                }
            }
            val out = try {
                app.ytdlp.download(job, dir, cookies, progress)
            } catch (e: Exception) {
                // Sous-titres introuvables ou refusés (trop de demandes) : la vidéo passe avant.
                if (job.subLang == null || job.noSubs || job.cancelRequested || e is YoutubeDL.CanceledException || e is CancellationException) throw e
                job.noSubs = true
                part = 0
                job.phase = "Nouvel essai sans sous-titres…"
                app.ytdlp.download(job, dir, cookies, progress)
            }
            if (job.cancelRequested) throw CancellationException()
            job.status = JobStatus.SAVING
            job.phase = "Enregistrement…"
            val mime = MediaExporter.mimeOf(out.name, if (job.audioFormat != null) "audio/mpeg" else "video/mp4")
            // Galerie de l'appli (stockage privé), copie éventuelle dans celle du téléphone.
            val lib = app.library
            val (uri, name) = withContext(Dispatchers.IO) { MediaExporter.exportPrivate(app, out, lib.dir(job.secret)) }
            val subs = job.subLang?.takeIf { !job.noSubs && job.audioFormat == null }?.removeSuffix("-orig")
            val item = lib.addPrivate(File(lib.dir(job.secret), name), mime, job.title, job.quality, job.pageUrl ?: job.sourceUrl, job.secret, subs)
            job.libraryId = item.id
            if (job.noSubs) app.prompts.toast("Sous-titres indisponibles : vidéo téléchargée sans")
            if (!job.secret && app.prefs.settings.value.autoPhoneGallery) lib.toPhoneGallery(item)
            job.size = item.size
            job.mime = mime
            job.fileName = name
            job.uri = uri.toString()
            setFinal(job, JobStatus.DONE, null)
        } finally {
            cookies?.delete()
            dir.deleteRecursively()
        }
    }

    private suspend fun runFile(job: DownloadJob) {
        job.phase = "Connexion…"
        val response = job.response ?: fetch(job)
        job.response = null
        val body = response.body ?: throw IOException("Réponse vide (${response.statusCode})")
        if (response.statusCode >= 400) { runCatching { body.close() }; throw IOException("Erreur HTTP ${response.statusCode}") }
        response.setReadTimeoutMillis(60_000)
        val ct = header(response, "content-type")?.substringBefore(';')
        val total = header(response, "content-length")?.toLongOrNull() ?: job.size
        if (job.fileName == null || job.mime == null) {
            val n = URLUtil.guessFileName(response.uri, header(response, "content-disposition"), ct)
            job.fileName = n
            job.title = n
        }
        val name = job.fileName!!
        val mime = ct?.takeIf { it != "application/octet-stream" } ?: MediaExporter.mimeOf(name, ct)
        job.mime = mime
        job.size = total
        job.phase = "Téléchargement…"
        val lib = app.library
        val toLibrary = lib.isMedia(mime)
        val target = when {
            toLibrary -> MediaExporter.createPrivate(app, name, lib.dir(job.secret))
            job.secret -> MediaExporter.createPrivate(app, name, secretDir())
            else -> MediaExporter.create(app, name, mime, MediaExporter.categoryFor(mime))
        }
        var lastT = SystemClock.uptimeMillis()
        var lastBytes = 0L
        try {
            withContext(Dispatchers.IO) {
                body.use { input ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    while (true) {
                        if (job.cancelRequested) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        target.out.write(buf, 0, n)
                        done += n
                        val now = SystemClock.uptimeMillis()
                        if (now - lastT > 500) {
                            val bps = (done - lastBytes) * 1000 / (now - lastT)
                            lastT = now; lastBytes = done
                            job.speed = formatBytes(bps) + "/s"
                            if (total > 0) {
                                job.progress = done * 100f / total
                                job.eta = if (bps > 0) (total - done) / bps else -1
                            }
                        }
                    }
                    job.size = done
                }
            }
            job.status = JobStatus.SAVING
            MediaExporter.finish(app, target, mime)
            job.fileName = target.displayName
            job.uri = target.uri.toString()
            if (toLibrary && target.file != null) {
                val item = lib.addPrivate(target.file, mime, job.title, job.quality, job.pageUrl ?: job.sourceUrl, job.secret)
                job.libraryId = item.id
                if (!job.secret && app.prefs.settings.value.autoPhoneGallery) lib.toPhoneGallery(item)
            }
            setFinal(job, JobStatus.DONE, null)
        } catch (e: Throwable) {
            MediaExporter.abort(app, target)
            throw e
        }
    }

    private suspend fun fetch(job: DownloadJob): WebResponse = withContext(Dispatchers.Main) {
        val req = WebRequest.Builder(job.sourceUrl).apply { job.referer?.let { referrer(it) } }.build()
        val flags = when {
            job.private -> GeckoWebExecutor.FETCH_FLAGS_PRIVATE
            job.secret -> GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS // ne pas mélanger les cookies des deux espaces
            else -> GeckoWebExecutor.FETCH_FLAGS_NONE
        }
        suspendCancellableCoroutine { cont ->
            GeckoWebExecutor(app.runtime).fetch(req, flags).accept(
                { r -> if (r != null) cont.resume(r) else cont.resumeWithException(IOException("Pas de réponse")) },
                { e -> cont.resumeWithException(e ?: IOException("Échec réseau")) },
            )
        }
    }

    private fun setFinal(job: DownloadJob, status: JobStatus, error: String?) {
        job.status = status
        job.error = error
        job.finishedAt = System.currentTimeMillis()
        job.phase = when (status) {
            JobStatus.DONE -> "Terminé"
            JobStatus.FAILED -> "Échec"
            JobStatus.CANCELLED -> "Annulé"
            else -> job.phase
        }
        if (status == JobStatus.DONE) job.progress = 100f
        app.scope.launch { persist() }
        if (status == JobStatus.DONE || status == JobStatus.FAILED) notifyFinished(job)
    }

    private fun notifyFinished(job: DownloadJob) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = Intent(app, MainActivity::class.java).setAction(MainActivity.ACTION_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(app, job.id.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val ok = job.status == JobStatus.DONE
        val n = NotificationCompat.Builder(app, NothingBrowseApp.CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(if (ok) "Téléchargement terminé" else "Téléchargement échoué")
            .setContentText(if (job.secret) "Espace secret" else if (job.private) "Onglet privé" else job.title)
            .setSubText(if (job.secret) null else if (ok) job.quality else job.error)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        app.getSystemService(NotificationManager::class.java).notify(1000 + job.id.toInt(), n)
    }

    private fun ensurePermissions() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(app, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) com.nothing.browse.browser.ActivityBridge.requestPermissions?.invoke(needed.toTypedArray()) { }
    }

    // ---- Sauvegarde ----

    private fun persist() {
        val arr = JSONArray()
        jobs.filter { !it.private }.take(300).forEach { j ->
            arr.put(
                JSONObject()
                    .put("id", j.id).put("kind", j.kind.name).put("title", j.title).put("src", j.sourceUrl)
                    .put("page", j.pageUrl ?: "").put("ref", j.referer ?: "").put("fmt", j.format ?: "")
                    .put("afmt", j.audioFormat ?: "").put("q", j.quality).put("created", j.created)
                    .put("status", (if (j.active) JobStatus.FAILED else j.status).name)
                    .put("error", if (j.active) "Interrompu" else (j.error ?: ""))
                    .put("uri", j.uri ?: "").put("name", j.fileName ?: "").put("mime", j.mime ?: "")
                    .put("size", j.size).put("done", j.finishedAt)
                    .put("cookies", JSONArray(j.cookieUrls))
                    .put("secret", j.secret)
                    .put("lib", j.libraryId)
                    .put("store", j.cookieStore ?: "")
                    .put("sub", j.subLang ?: "").put("subAuto", j.subAuto)
            )
        }
        val text = arr.toString()
        io.launch {
            val tmp = File(store.parentFile, "downloads.json.tmp")
            tmp.writeText(text)
            tmp.renameTo(store)
        }
    }

    private fun load() {
        val arr = runCatching { JSONArray(store.readText()) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cookies = o.optJSONArray("cookies")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()
            val j = DownloadJob(
                id = o.optLong("id"),
                kind = runCatching { JobKind.valueOf(o.optString("kind")) }.getOrDefault(JobKind.MEDIA),
                title = o.optString("title"),
                sourceUrl = o.optString("src"),
                pageUrl = o.optString("page").ifBlank { null },
                referer = o.optString("ref").ifBlank { null },
                format = o.optString("fmt").ifBlank { null },
                audioFormat = o.optString("afmt").ifBlank { null },
                quality = o.optString("q"),
                private = false,
                created = o.optLong("created"),
                cookieUrls = cookies,
                secret = o.optBoolean("secret", false),
                cookieStore = o.optString("store").ifBlank { null },
                subLang = o.optString("sub").ifBlank { null },
                subAuto = o.optBoolean("subAuto"),
            )
            j.status = runCatching { JobStatus.valueOf(o.optString("status")) }.getOrDefault(JobStatus.FAILED)
            j.error = o.optString("error").ifBlank { null }
            j.uri = o.optString("uri").ifBlank { null }
            j.fileName = o.optString("name").ifBlank { null }
            j.mime = o.optString("mime").ifBlank { null }
            j.size = o.optLong("size")
            j.finishedAt = o.optLong("done")
            j.libraryId = o.optLong("lib", 0L)
            j.progress = if (j.status == JobStatus.DONE) 100f else 0f
            j.phase = when (j.status) {
                JobStatus.DONE -> "Terminé"
                JobStatus.CANCELLED -> "Annulé"
                else -> "Échec"
            }
            jobs += j
            nextId = maxOf(nextId, j.id + 1)
        }
    }

    companion object {
        fun header(r: WebResponse, name: String): String? =
            r.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }
}
