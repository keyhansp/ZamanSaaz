package ir.zamansaz.pro.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import ir.zamansaz.pro.MainActivity

/**
 * Unified Foreground Media3 MediaSessionService.
 * Uses a SINGLE shared ExoPlayer instance so the Android Notification Shade
 * Media Control (with Album Art, Seekbar, Prev/Play-Pause/Next), Lockscreen,
 * and Bluetooth Headphone buttons ALWAYS stay 100% synced with the in-app player.
 */
class MusicPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    companion object {
        @Volatile
        private var playerInstance: ExoPlayer? = null

        @OptIn(UnstableApi::class)
        @Synchronized
        fun getOrCreatePlayer(context: Context): ExoPlayer {
            playerInstance?.let { return it }
            val appCtx = context.applicationContext
            val audioAttrs = AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build()

            return ExoPlayer.Builder(appCtx)
                .setAudioAttributes(audioAttrs, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
                .also { playerInstance = it }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = getOrCreatePlayer(this)

        // Ensure Android System Media Notification is always provided & styled cleanly
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this))

        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_TAB, 4) // Open Music Tab
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 404, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(pendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
