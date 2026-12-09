package com.nothing.browse.download

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nothing.browse.MainActivity
import com.nothing.browse.NothingBrowseApp
import com.nothing.browse.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Garde l'application en vie pendant les téléchargements et affiche leur progression. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, build(), type)
        } catch (e: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        if (loop?.isActive != true) loop = scope.launch {
            delay(800)
            while (isActive) {
                val dm = NothingBrowseApp.instance.downloads
                if (dm.activeCount() == 0) {
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
                runCatching { NotificationManagerCompat.from(this@DownloadService).notify(NOTIF_ID, build()) }
                delay(1000)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ : limite de durée des services « dataSync ».
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun build(): Notification {
        val dm = NothingBrowseApp.instance.downloads
        val active = dm.jobs.filter { it.active }
        val running = active.filter { it.status != JobStatus.QUEUED }
        val pct = if (running.isEmpty()) 0 else running.map { it.progress }.average().toInt().coerceIn(0, 100)
        val title = when (active.size) {
            0 -> "Téléchargements terminés"
            1 -> if (active[0].secret) "Téléchargement en cours" else if (active[0].private) "Téléchargement (onglet privé)" else active[0].title
            else -> "${active.size} téléchargements en cours"
        }
        val text = running.firstOrNull()?.let { j ->
            listOf(j.phase, j.speed.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")
        } ?: "En attente…"
        val open = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_DOWNLOADS)
        val pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, NothingBrowseApp.CH_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, pct, running.isEmpty() || running.all { it.progress <= 0f })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val NOTIF_ID = 42

        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java)) }
        }
    }
}
