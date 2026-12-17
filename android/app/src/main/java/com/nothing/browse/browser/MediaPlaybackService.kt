package com.nothing.browse.browser

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nothing.browse.MainActivity
import com.nothing.browse.NothingBrowseApp
import com.nothing.browse.R

/**
 * Lecture en cours : notification avec commandes (écran verrouillé, montre, casque) et
 * service au premier plan qui garde l'appli en vie quand on la quitte.
 */
class MediaPlaybackService : Service() {
    private var session: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        session = MediaSession(this, "NothingBrowse").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = MediaHub.play()
                override fun onPause() = MediaHub.pause()
                override fun onSkipToNext() = MediaHub.next()
                override fun onSkipToPrevious() = MediaHub.previous()
                override fun onSeekTo(pos: Long) = MediaHub.seekTo(pos / 1000.0)
                override fun onStop() = MediaHub.stopAll()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_PLAY -> MediaHub.play()
            ACT_PAUSE -> MediaHub.pause()
            ACT_TOGGLE -> MediaHub.toggle()
            ACT_NEXT -> MediaHub.next()
            ACT_PREV -> MediaHub.previous()
            ACT_STOP -> { MediaHub.stopAll(); return START_NOT_STICKY }
        }
        if (!render()) {
            // Démarré au premier plan : Android exige une notification avant tout arrêt.
            runCatching {
                val n = Notification.Builder(this, NothingBrowseApp.CH_MEDIA).setSmallIcon(R.drawable.ic_stat_play)
                    .setContentTitle("Lecture terminée").build()
                val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
                ServiceCompat.startForeground(this, NOTIF_ID, n, type)
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Met à jour la notification et l'état visible par le système ; false s'il n'y a rien à montrer. */
    fun render(): Boolean {
        val m = MediaHub.current ?: return false
        val s = session ?: return false
        val private = m.tab.private
        val title = if (private) "Lecture en cours" else m.title ?: m.tab.displayTitle
        val subtitle = if (private) "Onglet privé" else m.artist ?: hostOf(m.tab.url)

        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
        if (!private) m.album?.let { meta.putString(MediaMetadata.METADATA_KEY_ALBUM, it) }
        if (m.duration > 0 && m.duration.isFinite()) meta.putLong(MediaMetadata.METADATA_KEY_DURATION, (m.duration * 1000).toLong())
        if (!private) m.artwork?.let { meta.putBitmap(MediaMetadata.METADATA_KEY_ART, it) }
        s.setMetadata(meta.build())

        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (m.has(org.mozilla.geckoview.MediaSession.Feature.SEEK_TO) || m.duration > 0) actions = actions or PlaybackState.ACTION_SEEK_TO
        if (m.has(org.mozilla.geckoview.MediaSession.Feature.NEXT_TRACK)) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (m.has(org.mozilla.geckoview.MediaSession.Feature.PREVIOUS_TRACK)) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    if (m.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (m.positionNow() * 1000).toLong().coerceAtLeast(0L),
                    if (m.playing) m.rate.toFloat() else 0f,
                )
                .build()
        )

        val open = PendingIntent.getActivity(
            this, 7, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val list = ArrayList<Notification.Action>()
        val compact = ArrayList<Int>()
        if (m.has(org.mozilla.geckoview.MediaSession.Feature.PREVIOUS_TRACK)) list += action(R.drawable.ic_np_prev, "Précédent", ACT_PREV)
        compact += list.size
        list += if (m.playing) action(R.drawable.ic_np_pause, "Pause", ACT_PAUSE) else action(R.drawable.ic_np_play, "Lecture", ACT_PLAY)
        if (m.has(org.mozilla.geckoview.MediaSession.Feature.NEXT_TRACK)) { compact += list.size; list += action(R.drawable.ic_np_next, "Suivant", ACT_NEXT) }
        list += action(R.drawable.ic_np_close, "Fermer", ACT_STOP)

        val n = Notification.Builder(this, NothingBrowseApp.CH_MEDIA)
            .setSmallIcon(R.drawable.ic_stat_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(open)
            .setDeleteIntent(pending(ACT_STOP))
            .setVisibility(if (private) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC)
            .setOngoing(m.playing)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(*compact.take(3).toIntArray()))
            .apply {
                if (!private) m.artwork?.let { setLargeIcon(it) }
                list.forEach { addAction(it) }
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        return try {
            ServiceCompat.startForeground(this, NOTIF_ID, n, type)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun pending(act: String): PendingIntent = PendingIntent.getService(
        this, act.hashCode(), Intent(this, MediaPlaybackService::class.java).setAction(act),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(icon: Int, label: String, act: String) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), label, pending(act)).build()

    override fun onDestroy() {
        if (instance === this) instance = null
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        const val ACT_PLAY = "nb.media.PLAY"
        const val ACT_PAUSE = "nb.media.PAUSE"
        const val ACT_TOGGLE = "nb.media.TOGGLE"
        const val ACT_NEXT = "nb.media.NEXT"
        const val ACT_PREV = "nb.media.PREV"
        const val ACT_STOP = "nb.media.STOP"
        private const val NOTIF_ID = 43

        @Volatile var instance: MediaPlaybackService? = null
            private set

        fun update(ctx: Context) {
            val s = instance
            if (s != null) { if (!s.render()) s.stopSelf(); return }
            // Démarrage depuis l'arrière-plan refusé par Android 12+ : sans gravité (pas de notification).
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MediaPlaybackService::class.java)) }
        }

        fun stop(ctx: Context) {
            val s = instance ?: return
            ServiceCompat.stopForeground(s, ServiceCompat.STOP_FOREGROUND_REMOVE)
            s.stopSelf()
        }

        /** Intention de commande (actions de la fenêtre image dans l'image). */
        fun command(ctx: Context, act: String): PendingIntent = PendingIntent.getService(
            ctx, 100 + act.hashCode() % 1000, Intent(ctx, MediaPlaybackService::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
