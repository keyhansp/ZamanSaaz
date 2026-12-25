package ir.zamansaz.pro.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.layout.*
import androidx.glance.text.*
import ir.zamansaz.pro.MainActivity
import ir.zamansaz.pro.music.MusicPlaybackService

class MusicWidgetPlayPauseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val prefs = context.getSharedPreferences(ZurvanMusicWidget.PREFS_NAME, Context.MODE_PRIVATE)
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            try {
                val player = MusicPlaybackService.getOrCreatePlayer(context)
                if (player.mediaItemCount > 0) {
                    if (player.isPlaying) {
                        player.pause()
                        prefs.edit().putBoolean("is_playing", false).apply()
                    } else {
                        player.play()
                        prefs.edit().putBoolean("is_playing", true).apply()
                    }
                }
            } catch (_: Exception) {
            }
        }
        ZurvanMusicWidget().update(context, glanceId)
    }
}

class MusicWidgetPrevAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Handler(Looper.getMainLooper()).post {
            try {
                val player = MusicPlaybackService.getOrCreatePlayer(context)
                if (player.mediaItemCount > 0) {
                    if (player.currentPosition > 3500L) player.seekTo(0L) else player.seekToPrevious()
                }
            } catch (_: Exception) {
            }
        }
        ZurvanMusicWidget().update(context, glanceId)
    }
}

class MusicWidgetNextAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Handler(Looper.getMainLooper()).post {
            try {
                val player = MusicPlaybackService.getOrCreatePlayer(context)
                if (player.mediaItemCount > 0) {
                    player.seekToNext()
                }
            } catch (_: Exception) {
            }
        }
        ZurvanMusicWidget().update(context, glanceId)
    }
}

class ZurvanMusicWidget : GlanceAppWidget() {

    companion object {
        const val PREFS_NAME = "zurvan_music_widget"

        suspend fun saveAndRefresh(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            formatBadge: String = ""
        ) {
            try {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString("title", title)
                    .putString("artist", artist)
                    .putBoolean("is_playing", isPlaying)
                    .putString("badge", formatBadge)
                    .apply()
                ZurvanMusicWidget().updateAll(context)
            } catch (_: Exception) {
            }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val title = prefs.getString("title", null) ?: "Zurvan Sonic Ultra"
        val artist = prefs.getString("artist", null) ?: "Tap to open Music Player"
        val isPlaying = prefs.getBoolean("is_playing", false)
        val badge = prefs.getString("badge", "") ?: ""

        provideContent {
            GlanceTheme {
                MusicWidgetContent(
                    title = title,
                    artist = artist,
                    isPlaying = isPlaying,
                    badge = badge
                )
            }
        }
    }

    @Composable
    private fun MusicWidgetContent(
        title: String,
        artist: String,
        isPlaying: Boolean,
        badge: String
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = GlanceModifier
                        .size(44.dp)
                        .background(GlanceTheme.colors.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isPlaying) "♫" else "♪",
                        style = TextStyle(
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = GlanceTheme.colors.primary
                        )
                    )
                }
                Spacer(modifier = GlanceModifier.width(10.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = title,
                        style = TextStyle(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = GlanceTheme.colors.onSurface
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = if (badge.isNotBlank()) "$artist • $badge" else artist,
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = GlanceTheme.colors.secondary
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(10.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .padding(vertical = 8.dp)
                        .clickable(actionRunCallback<MusicWidgetPrevAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⏮",
                        style = TextStyle(fontSize = 16.sp, color = GlanceTheme.colors.onSurface)
                    )
                }
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(GlanceTheme.colors.primary)
                        .padding(vertical = 8.dp)
                        .clickable(actionRunCallback<MusicWidgetPlayPauseAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isPlaying) "⏸" else "▶",
                        style = TextStyle(
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = GlanceTheme.colors.onPrimary
                        )
                    )
                }
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .padding(vertical = 8.dp)
                        .clickable(actionRunCallback<MusicWidgetNextAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⏭",
                        style = TextStyle(fontSize = 16.sp, color = GlanceTheme.colors.onSurface)
                    )
                }
            }
        }
    }
}

class ZurvanMusicWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZurvanMusicWidget()
}
