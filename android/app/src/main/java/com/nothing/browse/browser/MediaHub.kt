package com.nothing.browse.browser

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.NothingBrowseApp
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/** Média (son ou vidéo) d'un onglet, tel que GeckoView le décrit. */
class ActiveMedia(val tab: Tab, val session: GeckoSession, var ms: MediaSession) {
    var title: String? = null
    var artist: String? = null
    var album: String? = null
    var artwork: Bitmap? = null
    var playing by mutableStateOf(false)
    var features = 0L
    var position = 0.0
    var duration = 0.0
    var rate = 1.0
    var positionAt = SystemClock.elapsedRealtime()
    var pausedAt = 0L

    fun has(feature: Long) = features and feature != 0L

    /** Position estimée (secondes) à l'instant présent. */
    fun positionNow(): Double =
        if (!playing) position else position + (SystemClock.elapsedRealtime() - positionAt) / 1000.0 * rate
}

/**
 * Sons et vidéos des pages : notification avec commandes (écran verrouillé, casque Bluetooth),
 * lecture qui continue appli quittée ou écran éteint, et fenêtre « image dans l'image ».
 */
object MediaHub {
    private lateinit var app: NothingBrowseApp
    private val byTab = LinkedHashMap<Long, ActiveMedia>()
    private val main = Handler(Looper.getMainLooper())

    /** Média mis en avant (le dernier lancé). */
    var current by mutableStateOf<ActiveMedia?>(null)
        private set

    /** Appli visible à l'écran (premier plan ou fenêtre image dans l'image). */
    var appVisible = true
        private set
    var inPip = false
        private set

    /** Appelé à chaque changement utile pour l'image dans l'image (MainActivity). */
    var onChanged: (() -> Unit)? = null

    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocus = false

    fun init(app: NothingBrowseApp) { this.app = app }

    fun attach(tab: Tab, session: GeckoSession) {
        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                val m = byTab[tab.id]?.takeIf { it.session === session }?.also { it.ms = mediaSession }
                    ?: ActiveMedia(tab, session, mediaSession).also { byTab[tab.id] = it }
                if (current == null || current?.playing != true) current = m
                refresh()
            }

            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                val m = byTab[tab.id]?.takeIf { it.session === session } ?: return
                m.playing = false
                keepActive(m, false)
                byTab.remove(tab.id)
                if (current === m) current = byTab.values.lastOrNull { it.playing } ?: byTab.values.lastOrNull()
                refresh()
            }

            override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
                val m = byTab[tab.id] ?: return
                m.title = meta.title?.ifBlank { null }
                m.artist = meta.artist?.ifBlank { null }
                m.album = meta.album?.ifBlank { null }
                meta.artwork?.getBitmap(320)?.accept({ b -> if (b != null) { m.artwork = b; refresh() } }, { })
                refresh()
            }

            override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) {
                byTab[tab.id]?.features = features
                refresh()
            }

            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                val m = byTab[tab.id] ?: return
                m.playing = true
                m.positionAt = SystemClock.elapsedRealtime()
                current = m
                requestFocus()
                refresh()
            }

            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                val m = byTab[tab.id] ?: return
                m.position = m.positionNow()
                m.playing = false
                m.pausedAt = SystemClock.elapsedRealtime()
                refresh()
            }

            override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                val m = byTab[tab.id] ?: return
                m.playing = false
                m.pausedAt = SystemClock.elapsedRealtime()
                refresh()
            }

            override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) {
                val m = byTab[tab.id] ?: return
                m.position = state.position
                m.duration = state.duration
                m.rate = if (state.playbackRate > 0) state.playbackRate else 1.0
                m.positionAt = SystemClock.elapsedRealtime()
                MediaPlaybackService.instance?.render()
            }

            override fun onFullscreen(
                session: GeckoSession,
                mediaSession: MediaSession,
                enabled: Boolean,
                meta: MediaSession.ElementMetadata?,
            ) {
                if (meta != null && meta.width > 0 && meta.height > 0) {
                    tab.videoW = meta.width.toInt()
                    tab.videoH = meta.height.toInt()
                }
                onChanged?.invoke()
            }
        }
    }

    /** L'onglet est fermé ou sa session remplacée. */
    fun forget(tab: Tab) {
        val m = byTab.remove(tab.id) ?: return
        if (current === m) current = byTab.values.lastOrNull()
        refresh()
    }

    // ---- Commandes ----

    fun play() { current?.ms?.play() }
    fun pause() { current?.ms?.pause() }
    fun toggle() { val m = current ?: return; if (m.playing) m.ms.pause() else m.ms.play() }
    fun next() { current?.ms?.nextTrack() }
    fun previous() { current?.ms?.previousTrack() }
    fun seekTo(seconds: Double) {
        val m = current ?: return
        m.ms.seekTo(seconds, true)
        m.position = seconds
        m.positionAt = SystemClock.elapsedRealtime()
    }

    /** Met tout en pause (fenêtre fermée, lecture en arrière-plan désactivée). */
    fun pauseAll() { byTab.values.filter { it.playing }.forEach { it.ms.pause() } }

    /** Ferme la notification : pause et oubli. */
    fun stopAll() {
        pauseAll()
        byTab.values.forEach { keepActive(it, false) }
        abandonFocus()
        MediaPlaybackService.stop(app)
    }

    // ---- Cycle de vie de l'appli ----

    fun setVisible(visible: Boolean) {
        appVisible = visible || inPip
        if (!appVisible && !app.prefs.settings.value.backgroundPlay) pauseAll()
        refresh()
    }

    fun setPip(on: Boolean) {
        inPip = on
        onChanged?.invoke()
    }

    // ---- État ----

    private fun keepActive(m: ActiveMedia, keep: Boolean) {
        runCatching { m.session.sessionPictureInPicture.setKeepActive(keep) }
        // La page n'est plus affichée nulle part : elle redevient inactive (pause des vidéos muettes, etc.).
        if (!keep && !appVisible && m.session.isOpen) runCatching { m.session.setActive(false) }
    }

    fun refresh() {
        val bg = app.prefs.settings.value.backgroundPlay
        byTab.values.forEach { m -> keepActive(m, bg && m.playing && !m.tab.secret) }
        val m = current
        val recentPause = m != null && !m.playing && SystemClock.elapsedRealtime() - m.pausedAt < PAUSE_KEEP_MS
        // Pas de notification pour l'espace secret : rien ne doit en apparaître hors de l'appli.
        val show = m != null && !m.tab.secret && (m.playing || recentPause)
        if (show) MediaPlaybackService.update(app) else MediaPlaybackService.stop(app)
        main.removeCallbacks(expire)
        if (show && !m!!.playing) main.postDelayed(expire, PAUSE_KEEP_MS + 1000)
        if (m == null || byTab.values.none { it.playing }) abandonFocus()
        onChanged?.invoke()
    }

    private val expire = Runnable { refresh() }

    /** Vidéo de l'onglet affiché en cours de lecture : candidate à l'image dans l'image. */
    fun pipCandidate(): ActiveMedia? {
        val m = current ?: return null
        if (!m.playing || m.tab.secret) return null
        val tm = app.tabs
        if (tm.secretMode || m.tab !== tm.current) return null
        if (!m.tab.fullscreen && !m.tab.videoPlaying && !VIDEO_FILE.containsMatchIn(m.tab.url)) return null
        return m
    }

    // ---- Focus audio (appel téléphonique, autre appli qui joue du son) ----

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; pauseAll() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocus = byTab.values.any { it.playing }
                pauseAll()
            }
            AudioManager.AUDIOFOCUS_GAIN -> { if (resumeOnFocus) play(); resumeOnFocus = false }
        }
    }

    private fun requestFocus() {
        if (focusRequest != null) return
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
            )
            .setOnAudioFocusChangeListener(focusListener, main)
            .setWillPauseWhenDucked(false)
            .build()
        runCatching { am.requestAudioFocus(req) }
        focusRequest = req
    }

    private fun abandonFocus() {
        val r = focusRequest ?: return
        focusRequest = null
        runCatching { (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(r) }
    }

    private const val PAUSE_KEEP_MS = 5 * 60_000L
    /** Fichier vidéo ouvert directement dans un onglet. */
    private val VIDEO_FILE = Regex("\\.(mp4|m4v|webm|mkv|mov|ogv)(\\?|#|$)", RegexOption.IGNORE_CASE)
}
