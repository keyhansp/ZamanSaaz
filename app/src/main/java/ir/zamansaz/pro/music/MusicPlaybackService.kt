package ir.zamansaz.pro.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import ir.zamansaz.pro.MainActivity

/**
 * Unified Foreground Media3 MediaLibraryService (Android Auto + Lockscreen + Notification Shade + BT).
 * Uses a SINGLE shared ExoPlayer instance so Android Auto head units, Notification Shade,
 * Lockscreen, Glance Widget, and Bluetooth Headphone buttons stay 100% synced.
 */
class MusicPlaybackService : MediaLibraryService() {
    private var mediaLibrarySession: MediaLibrarySession? = null

    companion object {
        private const val ROOT_ID = "zurvan_root"
        private const val CAT_ALL = "zurvan_all"
        private const val CAT_SHUFFLE = "zurvan_shuffle"
        private const val CAT_FOLDERS = "zurvan_folders"
        private const val FOLDER_PREFIX = "zurvan_folder:"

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

    private fun browsableItem(id: String, title: String, subtitle: String = ""): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()
    }

    private fun trackToMediaItem(t: AudioTrackItem): MediaItem {
        return MediaItem.Builder()
            .setMediaId(t.uri.toString())
            .setUri(t.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artist)
                    .setAlbumTitle(t.album)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return Futures.immediateFuture(
                LibraryResult.ofItem(browsableItem(ROOT_ID, "Zurvan Music"), params)
            )
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val cached = MusicLibraryScanner.loadCache(applicationContext)
            val items: List<MediaItem> = when {
                parentId == ROOT_ID -> listOf(
                    browsableItem(CAT_SHUFFLE, "🔀 Random Play", "Shuffled library (${cached.size} tracks)"),
                    browsableItem(CAT_ALL, "🎵 All Songs", "${cached.size} tracks"),
                    browsableItem(CAT_FOLDERS, "📁 Folders", "Browse by folder")
                )
                parentId == CAT_ALL -> cached.map { trackToMediaItem(it) }
                parentId == CAT_SHUFFLE -> cached.shuffled().map { trackToMediaItem(it) }
                parentId == CAT_FOLDERS -> cached
                    .groupBy { it.folderName }
                    .entries
                    .sortedBy { it.key.lowercase() }
                    .map { (folder, list) ->
                        browsableItem("$FOLDER_PREFIX$folder", folder, "${list.size} tracks")
                    }
                parentId.startsWith(FOLDER_PREFIX) -> {
                    val folder = parentId.removePrefix(FOLDER_PREFIX)
                    cached.filter { it.folderName == folder }.map { trackToMediaItem(it) }
                }
                else -> emptyList()
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val cached = MusicLibraryScanner.loadCache(applicationContext)
            val byUri = cached.associateBy { it.uri.toString() }
            val resolved = mediaItems.map { item ->
                if (item.localConfiguration != null) {
                    item
                } else {
                    byUri[item.mediaId]?.let { trackToMediaItem(it) }
                        ?: item.buildUpon().setUri(Uri.parse(item.mediaId)).build()
                }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = getOrCreatePlayer(this)

        setMediaNotificationProvider(DefaultMediaNotificationProvider(this))

        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_TAB, 4) // Open Music Tab
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 404, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(pendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        super.onDestroy()
    }
}
