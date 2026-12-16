package com.example.quranplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

class PlaybackService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): PlaybackService = this@PlaybackService
    }

    private val binder = LocalBinder()
    lateinit var player: ExoPlayer
        private set

    private var currentTitle: String = "Quran translation"
    private var stateListener: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        player = ExoPlayer.Builder(this).build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val mgr = getSystemService(NotificationManager::class.java)
                val text = if (isPlaying) "Playing: $currentTitle" else "Paused: $currentTitle"
                mgr.notify(NOTIFICATION_ID, notification(text, ongoing = isPlaying))
                stateListener?.invoke()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                stateListener?.invoke()
            }
        })
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun setOnStateChangedListener(listener: (() -> Unit)?) {
        stateListener = listener
    }

    fun play(file: File, title: String, startMs: Long) {
        currentTitle = title
        startForeground(NOTIFICATION_ID, notification("Playing: $title", ongoing = true))
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.seekTo(startMs.coerceAtLeast(0L))
        player.playWhenReady = true
    }

    fun resume() {
        if (player.currentMediaItem != null) {
            startForeground(NOTIFICATION_ID, notification("Playing: $currentTitle", ongoing = true))
            player.play()
        }
    }

    fun pause() {
        player.pause()
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIFICATION_ID, notification("Paused: $currentTitle", ongoing = false))
    }

    fun stopPlayback() {
        player.stop()
        player.clearMediaItems()
    }

    fun setPlaybackSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio playback",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String, ongoing: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Quran Translation Player")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification("Ready for offline playback", ongoing = false))
        return START_STICKY
    }

    override fun onDestroy() {
        stateListener = null
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "quran_audio"
        private const val NOTIFICATION_ID = 41
    }
}
