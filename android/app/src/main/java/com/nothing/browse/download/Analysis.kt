package com.nothing.browse.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.NothingBrowseApp
import com.nothing.browse.browser.DetectedMedia
import com.nothing.browse.browser.hostOf
import com.nothing.browse.browser.isWebUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

enum class SourceStatus { LOADING, OK, ERROR }

class SourceState(val label: String, val url: String, val referer: String?, val isPage: Boolean) {
    var status by mutableStateOf(SourceStatus.LOADING)
    var info by mutableStateOf<MediaInfo?>(null)
    var error by mutableStateOf<String?>(null)
}

/**
 * Recherche des vidéos d'une page : la page entière via yt-dlp (YouTube et ~1 800 sites)
 * + chaque flux repéré par le détecteur (sites non reconnus, lecteurs intégrés).
 */
class Analysis(
    private val app: NothingBrowseApp,
    val pageUrl: String,
    val pageTitle: String,
    val private: Boolean,
    media: List<DetectedMedia>,
    focusUrl: String? = null,
    val secret: Boolean = false,
    val cookieStore: String? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val sources = mutableStateListOf<SourceState>()
    var finished by mutableStateOf(false)
        private set
    private var cookieFile: File? = null
    val cookieUrls: List<String>

    init {
        val list = ArrayList<SourceState>()
        if (focusUrl != null && isWebUrl(focusUrl)) list += SourceState("Vidéo sélectionnée", focusUrl, pageUrl, false)
        if (isWebUrl(pageUrl)) list += SourceState(hostOf(pageUrl).ifBlank { "Page" }, pageUrl, null, true)
        val streams = media
            .filter { it.url != focusUrl }
            .sortedWith(compareBy<DetectedMedia> { kindRank(it.kind) }.thenByDescending { it.size })
            .take(5)
        streams.forEach { m ->
            val label = when (m.kind) {
                "hls" -> "Flux HLS · ${hostOf(m.url)}"
                "dash" -> "Flux DASH · ${hostOf(m.url)}"
                else -> "Fichier vidéo · ${hostOf(m.url)}" + if (m.size > 0) " · " + formatBytes(m.size) else ""
            }
            list += SourceState(label, m.url, m.frameUrl.ifBlank { pageUrl }, false)
        }
        sources.addAll(list)
        cookieUrls = (listOf(pageUrl) + list.map { it.url } + list.mapNotNull { it.referer }).filter { isWebUrl(it) }.distinct()
    }

    private fun kindRank(k: String) = when (k) { "hls" -> 0; "dash" -> 1; else -> 2 }

    fun start() {
        if (sources.isEmpty()) { finished = true; return }
        scope.launch {
            cookieFile = CookieFile.create(app, cookieUrls, private, cookieStore)
            val gate = Semaphore(3)
            sources.map { s ->
                async {
                    gate.withPermit {
                        try {
                            val info = app.ytdlp.analyze(s.url, s.referer, cookieFile)
                            if (info.options.isEmpty()) {
                                s.error = "Aucun format téléchargeable"
                                s.status = SourceStatus.ERROR
                            } else {
                                s.info = info
                                s.status = SourceStatus.OK
                            }
                        } catch (e: Throwable) {
                            s.error = Ytdlp.readableError(e)
                            s.status = SourceStatus.ERROR
                        }
                    }
                }
            }.awaitAll()
            finished = true
            cookieFile?.delete()
            cookieFile = null
        }
    }

    fun choose(source: SourceState, option: QualityOption, sub: SubTrack? = null): DownloadJob? {
        val info = source.info ?: return null
        return app.downloads.enqueueMedia(
            info.copy(title = info.title.ifBlank { pageTitle }),
            option,
            pageUrl,
            private,
            cookieUrls,
            secret,
            cookieStore,
            sub,
        )
    }

    fun dispose() {
        scope.cancel()
        cookieFile?.delete()
    }
}
