package dev.shugyo

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.shugyo.game.PodcastPlayer

/**
 * Keeps a podcast episode playing with the screen off or in another app, with a notification that
 * shows the episode and has play/pause and stop.
 */
class PodcastService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PodcastPlayer.toggle()
            ACTION_STOP -> PodcastPlayer.stop()
        }
        val s = PodcastPlayer.current
        if (s.episode == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        channel(this)
        try {
            ServiceCompat.startForeground(this, ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "podcast"
        private const val ID = 7701
        private const val ACTION_TOGGLE = "dev.shugyo.podcast.TOGGLE"
        private const val ACTION_STOP = "dev.shugyo.podcast.STOP"

        private fun channel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Podcast", NotificationManager.IMPORTANCE_LOW))
        }

        private fun notification(ctx: Context): android.app.Notification {
            val s = PodcastPlayer.current
            val ep = s.episode
            val part = ep?.let { it.segments.getOrNull(it.segmentAt(s.line))?.title }.orEmpty()
            fun action(a: String) = PendingIntent.getService(
                ctx, a.hashCode(), Intent(ctx, PodcastService::class.java).setAction(a),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_mono)
                .setContentTitle("🎧 " + (ep?.title ?: "Podcast"))
                .setContentText(if (s.playing) part else "Paused · $part")
                .setContentIntent(open)
                .setOngoing(s.playing)
                .setSilent(true)
                .addAction(0, if (s.playing) "Pause" else "Play", action(ACTION_TOGGLE))
                .addAction(0, "Stop", action(ACTION_STOP))
                .build()
        }

        /** Refreshes the notification (or ends the service when nothing is loaded). */
        fun update(ctx: Context) {
            val s = PodcastPlayer.current
            if (s.episode == null) {
                ctx.stopService(Intent(ctx, PodcastService::class.java))
                return
            }
            try {
                channel(ctx)
                ctx.getSystemService(NotificationManager::class.java).notify(ID, notification(ctx))
            } catch (e: Exception) {
                // No notification permission: it still plays.
            }
        }
    }
}
