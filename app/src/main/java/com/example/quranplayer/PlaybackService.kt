package com.example.quranplayer

import android.app.*
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

class PlaybackService : Service() {
    inner class LocalBinder : Binder() { fun getService() = this@PlaybackService }
    private val binder = LocalBinder()
    lateinit var player: ExoPlayer
        private set

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) startForeground(NOTIFICATION_ID, notification("Playing Quran translation"))
            }
        })
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun play(file: File, title: String, startMs: Long) {
        startForeground(NOTIFICATION_ID, notification("Playing $title"))
        player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
        player.prepare()
        player.seekTo(startMs.coerceAtLeast(0))
        player.playWhenReady = true
    }

    fun pause() { player.pause() }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Audio playback", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Quran Translation Player")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires a foreground service started with startForegroundService()
        // to promote itself promptly, even before the first track is selected.
        startForeground(NOTIFICATION_ID, notification("Ready for offline playback"))
        return START_STICKY
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "quran_audio"
        private const val NOTIFICATION_ID = 41
    }
}
