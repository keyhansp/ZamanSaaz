package ir.zamansaz.pro.video

import android.app.PictureInPictureParams
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.AudioSink
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Image
import android.util.TypedValue
import android.graphics.Typeface
import java.io.File
import android.provider.OpenableColumns
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealDeep
import ir.zamansaz.pro.ui.theme.TealNeon
import ir.zamansaz.pro.ui.theme.ZamanSazTheme
import ir.zamansaz.pro.util.JalaliDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

class VideoPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_VIDEO_URI = "extra_video_uri"
        const val EXTRA_VIDEO_TITLE = "extra_video_title"
        const val EXTRA_VIDEO_FOLDER = "extra_video_folder"
        const val EXTRA_PLAYLIST_URIS = "extra_playlist_uris"
        const val EXTRA_PLAYLIST_TITLES = "extra_playlist_titles"
        const val EXTRA_PLAYLIST_FOLDERS = "extra_playlist_folders"
        const val EXTRA_PLAYLIST_INDEX = "extra_playlist_index"

        fun launch(
            context: Context,
            uri: Uri,
            title: String,
            folderPath: String = "",
            playlistUris: List<String> = emptyList(),
            playlistTitles: List<String> = emptyList(),
            playlistFolders: List<String> = emptyList(),
            startIndex: Int = 0
        ) {
            val intent = Intent(context, VideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_VIDEO_URI, uri.toString())
                putExtra(EXTRA_VIDEO_TITLE, title)
                putExtra(EXTRA_VIDEO_FOLDER, folderPath)
                if (playlistUris.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_PLAYLIST_URIS, ArrayList(playlistUris))
                    putStringArrayListExtra(EXTRA_PLAYLIST_TITLES, ArrayList(playlistTitles))
                    putStringArrayListExtra(EXTRA_PLAYLIST_FOLDERS, ArrayList(playlistFolders))
                    putExtra(EXTRA_PLAYLIST_INDEX, startIndex)
                }
            }
            context.startActivity(intent)
        }
    }

    private var player: ExoPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    @OptIn(UnstableApi::class)
    private val audioDelayProcessor = AudioDelayProcessor()
    private var videoUriStr: String = ""
    private var bgAudioEnabled: Boolean = false
    private val inPipMode = mutableStateOf(false)

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val viewData = if (intent.action == Intent.ACTION_VIEW) intent.data else null
        videoUriStr = intent.getStringExtra(EXTRA_VIDEO_URI) ?: viewData?.toString() ?: ""
        val videoTitle = intent.getStringExtra(EXTRA_VIDEO_TITLE) ?: run {
            if (viewData != null) resolveDisplayName(viewData) else "Zurvan Cinema"
        }
        val videoFolder = intent.getStringExtra(EXTRA_VIDEO_FOLDER) ?: ""
        val playlistUris = intent.getStringArrayListExtra(EXTRA_PLAYLIST_URIS)?.toList() ?: listOf(videoUriStr)
        val playlistTitles = intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES)?.toList() ?: listOf(videoTitle)
        val playlistFolders = intent.getStringArrayListExtra(EXTRA_PLAYLIST_FOLDERS)?.toList() ?: listOf(videoFolder)
        val startIndex = intent.getIntExtra(EXTRA_PLAYLIST_INDEX, 0).coerceIn(0, (playlistUris.size - 1).coerceAtLeast(0))
        if (videoUriStr.isBlank()) {
            finish()
            return
        }

        val prefs = getSharedPreferences("zamansaz_cinema_video", Context.MODE_PRIVATE)
        val savedPos = prefs.getLong("pos_${videoUriStr.hashCode()}", 0L)

        val exo = buildUniversalPlayer(preferSw = false)
        exo.setMediaItem(MediaItem.fromUri(Uri.parse(videoUriStr)))
        exo.prepare()
        if (savedPos > 3000L) exo.seekTo(savedPos)
        exo.playWhenReady = true
        player = exo

        setContent {
            ZamanSazTheme(darkTheme = true, dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                CinemaPlayerUi(
                    activity = this,
                    initialPlayer = exo,
                    videoUri = Uri.parse(videoUriStr),
                    title = videoTitle,
                    folderPath = videoFolder,
                    playlistUris = playlistUris,
                    playlistTitles = playlistTitles,
                    playlistFolders = playlistFolders,
                    initialIndex = startIndex,
                    onActiveUriChanged = { newUri -> videoUriStr = newUri },
                    isPip = inPipMode.value,
                    onBgAudioChanged = { bgAudioEnabled = it },
                    onRebuildDecoder = { preferSw -> rebuildPlayerWithDecoder(preferSw) },
                    onAudioBoostChange = { boostPct -> applyAudioBoost(boostPct) },
                    onAudioDelayChange = { ms -> audioDelayProcessor.setDelayMs(ms) },
                    onEnterPip = { triggerPip() },
                    onToggleOrientation = { toggleOrientation() },
                    onClose = { saveCurrentPosition(); finish() }
                )
                }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)?.substringBeforeLast('.') ?: "Zurvan Cinema"
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Zurvan Cinema"
    }

    @OptIn(UnstableApi::class)
    private fun buildUniversalPlayer(preferSw: Boolean): ExoPlayer {
        // Universal All-Codec RenderersFactory (HW + Jellyfin FFmpeg SW for AC3/EAC3/DTS/TrueHD/FLAC/Opus/etc.)
        val rf = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(audioDelayProcessor))
                    .build()
            }
        }
            .setExtensionRendererMode(
                if (preferSw) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            )
            .setEnableDecoderFallback(true)

        val audioAttrs = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()

        return ExoPlayer.Builder(this, rf)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun rebuildPlayerWithDecoder(preferSw: Boolean): ExoPlayer {
        val old = player
        val curPos = old?.currentPosition ?: 0L
        val wasPlaying = old?.playWhenReady ?: true
        val curSpeed = old?.playbackParameters?.speed ?: 1f
        old?.release()
        loudnessEnhancer?.release()
        loudnessEnhancer = null

        val next = buildUniversalPlayer(preferSw)
        next.setMediaItem(MediaItem.fromUri(Uri.parse(videoUriStr)))
        next.prepare()
        next.seekTo(curPos)
        next.playbackParameters = PlaybackParameters(curSpeed)
        next.playWhenReady = wasPlaying
        player = next
        Toast.makeText(this, if (preferSw) "FFmpeg Software Decoder (SW) enabled" else "Hardware Decoder (HW+) enabled", Toast.LENGTH_SHORT).show()
        return next
    }

    @OptIn(UnstableApi::class)
    private fun applyAudioBoost(boostPercent: Int) {
        val p = player ?: return
        val sid = p.audioSessionId
        if (sid <= 0) return
        try {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = LoudnessEnhancer(sid)
            }
            val extraMb = ((boostPercent - 100).coerceIn(0, 100)) * 15 // up to +1500 mB (200% boost)
            loudnessEnhancer?.enabled = extraMb > 0
            loudnessEnhancer?.setTargetGain(extraMb)
        } catch (_: Exception) {}
    }

    private fun triggerPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
                Toast.makeText(this, "Picture-in-Picture is not supported on this device", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode.value = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!bgAudioEnabled && player?.isPlaying == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            triggerPip()
        }
    }

    private fun toggleOrientation() {
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun saveCurrentPosition() {
        val p = player ?: return
        val pos = p.currentPosition
        val dur = p.duration
        val prefs = getSharedPreferences("zamansaz_cinema_video", Context.MODE_PRIVATE)
        if (dur > 0 && pos > dur - 5000L) {
            prefs.edit().remove("pos_${videoUriStr.hashCode()}").apply()
        } else if (pos > 2000L) {
            prefs.edit().putLong("pos_${videoUriStr.hashCode()}", pos).apply()
        }
    }

    override fun onPause() {
        super.onPause()
        saveCurrentPosition()
        if (!inPipMode.value && !bgAudioEnabled) {
            player?.pause()
        }
    }

    override fun onDestroy() {
        saveCurrentPosition()
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        player?.release()
        player = null
        super.onDestroy()
    }
}

private fun fmtVideoTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    val raw = if (h > 0) "${h}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    return raw
}

@OptIn(UnstableApi::class)
@Composable
private fun CinemaPlayerUi(
    activity: VideoPlayerActivity,
    initialPlayer: ExoPlayer,
    videoUri: Uri,
    title: String,
    folderPath: String = "",
    playlistUris: List<String> = listOf(videoUri.toString()),
    playlistTitles: List<String> = listOf(title),
    playlistFolders: List<String> = listOf(folderPath),
    initialIndex: Int = 0,
    onActiveUriChanged: (String) -> Unit = {},
    isPip: Boolean,
    onBgAudioChanged: (Boolean) -> Unit,
    onRebuildDecoder: (Boolean) -> ExoPlayer,
    onAudioBoostChange: (Int) -> Unit,
    onAudioDelayChange: (Int) -> Unit = {},
    onEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("zamansaz_cinema_video", Context.MODE_PRIVATE) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var activePlayer by remember { mutableStateOf(initialPlayer) }
    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }

    var showControls by remember { mutableStateOf(true) }
    var touchLocked by remember { mutableStateOf(false) }
    var hudText by remember { mutableStateOf<String?>(null) }

    // PotPlayer / MX Player Pro States
    var speed by remember { mutableFloatStateOf(1.0f) }
    var longPressBoost by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(VideoAspectMode.FIT) }
    var videoZoom by remember { mutableFloatStateOf(1.0f) }
    var mirrorFlip by remember { mutableStateOf(false) }
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    var nightFilter by remember { mutableStateOf(false) }
    var preferSwDecoder by remember { mutableStateOf(false) }
    var bgAudioPlay by remember { mutableStateOf(false) }
    var audioBoostPct by remember { mutableIntStateOf(100) } // 100..200%
    var brightness by remember { mutableFloatStateOf(0.55f) }

    // A-B Repeat & Subtitle Repeat
    var pointA by remember { mutableStateOf<Long?>(null) }
    var pointB by remember { mutableStateOf<Long?>(null) }
    var repeatCurrentSub by remember { mutableStateOf(false) }

    // Dual External Subtitles + Live Sync + Styling (PotPlayer Signature!)
    var primarySubCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var secondarySubCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var subOffsetMs by remember { mutableLongStateOf(0L) }
    var subFontSizeSp by remember { mutableFloatStateOf(prefs.getFloat("sub_size_sp", 20f)) }
    var subColorIdx by remember { mutableIntStateOf(prefs.getInt("sub_color_idx", 0)) }
    var subBgIdx by remember { mutableIntStateOf(prefs.getInt("sub_bg_idx", 0)) } // 0=Transparent, 1=Semi-Dark, 2=Deep Black, 3=Navy, 4=Charcoal
    var subFontStyleIdx by remember { mutableIntStateOf(prefs.getInt("sub_font_idx", 0)) } // 0=PotPlayer Crisp, 1=Regular, 2=Serif, 3=Mono
    var subBottomPadDp by remember { mutableFloatStateOf(28f) }
    var audioDelayMs by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosMs by remember { mutableLongStateOf(0L) }
    var scrubPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }

    // Scene Bookmarks
    var bookmarks by remember {
        mutableStateOf<List<VideoBookmark>>(
            try {
                val raw = prefs.getString("vbm_${videoUri.toString().hashCode()}", null)
                if (raw == null) emptyList()
                else {
                    val arr = JSONArray(raw)
                    List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        VideoBookmark(o.getLong("id"), o.getLong("pos"), o.getString("note"))
                    }
                }
            } catch (_: Exception) { emptyList() }
        )
    }

    // Series / Course Playlist State + Auto-Next + Sleep Timer
    var currentIndex by remember { mutableIntStateOf(initialIndex) }
    val activeVideoUri = remember(currentIndex, playlistUris) {
        Uri.parse(playlistUris.getOrElse(currentIndex) { videoUri.toString() })
    }
    val activeTitle = remember(currentIndex, playlistTitles) {
        playlistTitles.getOrElse(currentIndex) { title }
    }
    val activeFolderPath = remember(currentIndex, playlistFolders) {
        playlistFolders.getOrElse(currentIndex) { folderPath }
    }
    var autoNextEnabled by remember { mutableStateOf(prefs.getBoolean("v_auto_next", true)) }
    var sleepRemainingSec by remember { mutableIntStateOf(0) }
    var stopAtEndOfVideo by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var lastEndedIndex by remember { mutableIntStateOf(-1) }

    fun switchToEpisode(targetIdx: Int) {
        if (targetIdx !in playlistUris.indices) return
        // Save current episode resume position
        val curPos = activePlayer.currentPosition
        val curDur = activePlayer.duration
        if (curDur > 10_000L && curPos > 3000L && curPos < curDur - 8000L) {
            prefs.edit().putLong("pos_${activeVideoUri.toString().hashCode()}", curPos).apply()
        }
        val nextUriStr = playlistUris[targetIdx]
        val nextTitle = playlistTitles.getOrElse(targetIdx) { "Episode ${targetIdx + 1}" }
        currentIndex = targetIdx
        lastEndedIndex = -1
        onActiveUriChanged(nextUriStr)
        pointA = null
        pointB = null
        primarySubCues = emptyList()
        secondarySubCues = emptyList()
        subOffsetMs = 0L

        val savedNextPos = prefs.getLong("pos_${nextUriStr.hashCode()}", 0L)
        activePlayer.setMediaItem(MediaItem.fromUri(Uri.parse(nextUriStr)))
        activePlayer.prepare()
        if (savedNextPos > 3000L) activePlayer.seekTo(savedNextPos)
        activePlayer.playWhenReady = true
        hudText = "🎬 ${targetIdx + 1}/${playlistUris.size}: $nextTitle"
    }

    // Auto-Load Sibling .srt / .vtt Subtitle alongside Video File
    LaunchedEffect(activeVideoUri, activeFolderPath, activeTitle) {
        if (activeFolderPath.isNotBlank() && primarySubCues.isEmpty()) {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val dir = File(activeFolderPath)
                    if (dir.exists() && dir.isDirectory) {
                        val base = activeTitle.substringBeforeLast('.')
                        val candidates = listOf(
                            File(dir, "$base.srt"),
                            File(dir, "$base.vtt"),
                            File(dir, "$base.fa.srt"),
                            File(dir, "$base.per.srt"),
                            File(dir, "$base.en.srt")
                        )
                        val match = candidates.firstOrNull { it.exists() && it.canRead() }
                        if (match != null) {
                            match.name to SubtitleFileParser.parse(SubtitleFileParser.decodeBytesSmart(match.readBytes()))
                        } else null
                    } else null
                } catch (_: Exception) { null }
            }
            if (loaded != null && loaded.second.isNotEmpty()) {
                primarySubCues = loaded.second
                hudText = "💬 Auto-loaded: ${loaded.first}"
            }
        }
    }

    // Video Sleep Timer 1-Second Ticker
    LaunchedEffect(sleepRemainingSec, isPlaying) {
        if (sleepRemainingSec > 0 && isPlaying) {
            delay(1000L)
            val next = sleepRemainingSec - 1
            sleepRemainingSec = next
            if (next == 0) {
                activePlayer.pause()
                hudText = "🌙 Sleep Timer paused video"
            }
        }
    }

    // Dialogs
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }

    // File pickers for Primary & Secondary Subtitles (SRT / VTT / ASS)
    val pickPrimarySub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    val parsed = SubtitleFileParser.parse(SubtitleFileParser.decodeBytesSmart(bytes))
                    primarySubCues = parsed
                    hudText = "💬 Primary subtitle loaded (${parsed.size} lines)"
                }
            } catch (_: Exception) {}
        }
    }
    val pickSecondarySub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    val parsed = SubtitleFileParser.parse(SubtitleFileParser.decodeBytesSmart(bytes))
                    secondarySubCues = parsed
                    hudText = "💬 Secondary dual-subtitle loaded"
                }
            } catch (_: Exception) {}
        }
    }

    // Position ticker + A-B Repeat + Subtitle Sentence Repeat
    LaunchedEffect(activePlayer) {
        while (true) {
            delay(120L)
            val pos = activePlayer.currentPosition.coerceAtLeast(0L)
            val dur = activePlayer.duration.coerceAtLeast(1L)
            isPlaying = activePlayer.isPlaying
            positionMs = pos
            durationMs = dur

            if (pointA != null && pointB != null && isPlaying && pos >= pointB!!) {
                activePlayer.seekTo(pointA!!)
            } else if (repeatCurrentSub && primarySubCues.isNotEmpty() && isPlaying) {
                val adj = pos - subOffsetMs
                val activeCue = primarySubCues.find { adj in it.startMs..it.endMs }
                if (activeCue != null && adj >= activeCue.endMs - 140L) {
                    activePlayer.seekTo((activeCue.startMs + subOffsetMs).coerceAtLeast(0L))
                }
            }

            if (activePlayer.playbackState == Player.STATE_ENDED && lastEndedIndex != currentIndex) {
                lastEndedIndex = currentIndex
                if (stopAtEndOfVideo) {
                    stopAtEndOfVideo = false
                    activePlayer.pause()
                    hudText = "🌙 Stopped at end of video"
                } else if (autoNextEnabled && currentIndex + 1 < playlistUris.size) {
                    switchToEpisode(currentIndex + 1)
                }
            }
        }
    }

    LaunchedEffect(hudText) {
        if (hudText != null) {
            delay(1400L)
            hudText = null
        }
    }

    // Debounced Seekbar Scene Thumbnail Preview (YouTube / VLC style)
    LaunchedEffect(isScrubbing, scrubPosMs / 1000L, activeVideoUri) {
        if (!isScrubbing) {
            scrubPreviewBmp = null
            return@LaunchedEffect
        }
        delay(90L)
        val targetMs = scrubPosMs
        val bmp = withContext(Dispatchers.IO) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, activeVideoUri)
                val frame = mmr.getFrameAtTime(targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) Bitmap.createScaledBitmap(frame, 180, 102, true) else null
            } catch (_: Exception) {
                null
            } finally {
                try { mmr.release() } catch (_: Exception) {}
            }
        }
        if (isScrubbing) scrubPreviewBmp = bmp
    }

    // Active subtitle text calculation (with live PotPlayer sync offset!)
    val activePrimaryText = remember(primarySubCues, positionMs, subOffsetMs) {
        val adj = positionMs - subOffsetMs
        primarySubCues.find { adj in it.startMs..it.endMs }?.text
    }
    val activeSecondaryText = remember(secondarySubCues, positionMs, subOffsetMs) {
        val adj = positionMs - subOffsetMs
        secondarySubCues.find { adj in it.startMs..it.endMs }?.text
    }
    val subColor = when (subColorIdx) {
        1 -> Color(0xFFFDE047) // PotPlayer Yellow
        2 -> Color(0xFF22D3EE) // Cyan
        3 -> Color(0xFF4ADE80) // Mint Green
        4 -> Color(0xFFFB923C) // Warm Orange
        5 -> Color(0xFF60A5FA) // Sky Blue
        else -> Color.White
    }
    val subBgColor = when (subBgIdx) {
        0 -> Color.Transparent              // Transparent (None)
        1 -> Color.Black.copy(alpha = 0.55f) // Semi-Dark
        2 -> Color.Black.copy(alpha = 0.85f) // Deep Black
        3 -> Color(0xCC0F172A)              // Dark Navy
        4 -> Color(0xCC262626)              // Charcoal
        else -> Color.Transparent
    }
    val subFontFamily = when (subFontStyleIdx) {
        2 -> FontFamily.Serif
        3 -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    val subFontWeight = when (subFontStyleIdx) {
        1 -> FontWeight.Medium
        else -> FontWeight.Bold
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Video Surface (Media3 PlayerView with Aspect Ratio, Zoom, Mirror Flip & Rotation)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = activePlayer
                }
            },
            update = { pv ->
                pv.player = activePlayer
                pv.resizeMode = when (aspectMode) {
                    VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    VideoAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    VideoAspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                    VideoAspectMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                }
                pv.subtitleView?.let { sv ->
                    val tf = when (subFontStyleIdx) {
                        1 -> Typeface.SANS_SERIF
                        2 -> Typeface.SERIF
                        3 -> Typeface.MONOSPACE
                        else -> Typeface.DEFAULT_BOLD
                    }
                    sv.setStyle(
                        CaptionStyleCompat(
                            subColor.toArgb(),
                            subBgColor.toArgb(),
                            android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            android.graphics.Color.BLACK,
                            tf
                        )
                    )
                    sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPip) 11f else subFontSizeSp)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = (if (mirrorFlip) -1f else 1f) * videoZoom
                    scaleY = videoZoom
                    rotationZ = rotationDeg
                }
        )

        // Optional Warm Night Eye-Care Filter Overlay
        if (nightFilter) {
            Box(Modifier.fillMaxSize().background(Color(0x28FF8A00)))
        }

        // MX Player + PotPlayer Gesture Layer (disabled in PiP)
        if (!isPip) {
            var dragType by remember { mutableIntStateOf(0) } // 1=Brightness, 2=Volume, 3=Seek
            var dragAccumX by remember { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(touchLocked, speed) {
                        detectTapGestures(
                            onTap = { showControls = !showControls },
                            onDoubleTap = { offset ->
                                if (!touchLocked) {
                                    val isRight = offset.x > size.width / 2f
                                    val delta = if (isRight) 10_000L else -10_000L
                                    val nextPos = (activePlayer.currentPosition + delta).coerceIn(0L, durationMs)
                                    activePlayer.seekTo(nextPos)
                                    hudText = if (isRight) "⏩ +10s" else "⏪ -10s"
                                }
                            },
                            onLongPress = {
                                if (!touchLocked) {
                                    longPressBoost = true
                                    activePlayer.playbackParameters = PlaybackParameters(2.0f)
                                    hudText = "⚡ 2.0x Speed (Hold)"
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (longPressBoost) {
                                    longPressBoost = false
                                    activePlayer.playbackParameters = PlaybackParameters(speed)
                                    hudText = "Normal Speed (${speed}x)"
                                }
                            }
                        )
                    }
                    .pointerInput(touchLocked) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                if (touchLocked) { dragType = 0; return@detectDragGestures }
                                dragType = 0
                                dragAccumX = 0f
                            },
                            onDragEnd = {
                                if (dragType == 3 && abs(dragAccumX) > 20f) {
                                    val shiftMs = (dragAccumX * 60f).toLong()
                                    val next = (activePlayer.currentPosition + shiftMs).coerceIn(0L, durationMs)
                                    activePlayer.seekTo(next)
                                }
                                dragType = 0
                            },
                            onDrag = { change, dragAmount ->
                                if (touchLocked) return@detectDragGestures
                                if (dragType == 0) {
                                    dragType = if (abs(dragAmount.x) > abs(dragAmount.y)) {
                                        3
                                    } else if (change.position.x < size.width / 2f) {
                                        1
                                    } else {
                                        2
                                    }
                                }
                                when (dragType) {
                                    1 -> {
                                        brightness = (brightness - dragAmount.y / 600f).coerceIn(0.05f, 1.0f)
                                        val lp = activity.window.attributes
                                        lp.screenBrightness = brightness
                                        activity.window.attributes = lp
                                        hudText = "☀️ Brightness: ${(brightness * 100).roundToInt()}%"
                                    }
                                    2 -> {
                                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        if (dragAmount.y < -18f) {
                                            if (curVol < maxVol) {
                                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, curVol + 1, 0)
                                                hudText = "🔊 Volume: ${((curVol + 1) * 100) / maxVol}%"
                                            } else {
                                                audioBoostPct = (audioBoostPct + 10).coerceAtMost(200)
                                                onAudioBoostChange(audioBoostPct)
                                                hudText = "📢 Audio Boost: ${audioBoostPct}%"
                                            }
                                        } else if (dragAmount.y > 18f) {
                                            if (audioBoostPct > 100) {
                                                audioBoostPct = (audioBoostPct - 10).coerceAtLeast(100)
                                                onAudioBoostChange(audioBoostPct)
                                                hudText = "📢 Audio Boost: ${audioBoostPct}%"
                                            } else {
                                                val nextV = (curVol - 1).coerceAtLeast(0)
                                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                                                hudText = "🔊 Volume: ${(nextV * 100) / maxVol}%"
                                            }
                                        }
                                    }
                                    3 -> {
                                        dragAccumX += dragAmount.x
                                        val sec = (dragAccumX * 0.06f).roundToInt()
                                        hudText = "⏱️ ${if (sec >= 0) "+" else ""}${sec}s"
                                    }
                                }
                            }
                        )
                    }
            )
        }

        // Dual Subtitles Overlay (Primary Bottom + Secondary Top — PotPlayer Signature!)
        if (!activeSecondaryText.isNullOrBlank() && !isPip) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp, start = 20.dp, end = 20.dp)
            ) {
                Text(
                    activeSecondaryText,
                    color = AmberWarm,
                    fontSize = (subFontSizeSp - 2f).coerceAtLeast(12f).sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
        if (!activePrimaryText.isNullOrBlank()) {
            val effSize = (if (isPip) 11f else subFontSizeSp).sp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (if (showControls && !isPip) 148f else subBottomPadDp).dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(subBgColor)
                    .padding(horizontal = if (subBgIdx == 0) 6.dp else 12.dp, vertical = if (subBgIdx == 0) 2.dp else 6.dp),
                contentAlignment = Alignment.Center
            ) {
                // PotPlayer Windows-Style Crisp Black Stroke Outline Layer
                Text(
                    text = activePrimaryText,
                    style = TextStyle(
                        color = Color.Black,
                        fontSize = effSize,
                        fontFamily = subFontFamily,
                        fontWeight = subFontWeight,
                        textAlign = TextAlign.Center,
                        lineHeight = (if (isPip) 14f else subFontSizeSp * 1.32f).sp,
                        drawStyle = Stroke(width = 6f, join = StrokeJoin.Round)
                    )
                )
                // Foreground Subtitle Layer with Subtle Drop Shadow
                Text(
                    text = activePrimaryText,
                    style = TextStyle(
                        color = subColor,
                        fontSize = effSize,
                        fontFamily = subFontFamily,
                        fontWeight = subFontWeight,
                        textAlign = TextAlign.Center,
                        lineHeight = (if (isPip) 14f else subFontSizeSp * 1.32f).sp,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.92f),
                            offset = Offset(2f, 2f),
                            blurRadius = 4f
                        )
                    )
                )
            }
        }

        // Center Gesture HUD Pill
        hudText?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(msg, color = TealNeon, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
            }
        }

        // Controls Overlay (Hidden in PiP)
        if (!isPip && showControls) {
            if (touchLocked) {
                // Kids / Touch Lock Unlock Pill
                FilledTonalButton(
                    onClick = { touchLocked = false; hudText = "🔓 Screen unlocked" },
                    modifier = Modifier.align(Alignment.TopStart).padding(20.dp)
                ) {
                    Icon(Icons.Rounded.LockOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Unlock Screen", fontSize = 12.sp)
                }
            } else {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White) }
                    val epTag = if (playlistUris.size > 1) " [${currentIndex + 1}/${playlistUris.size}]" else ""
                    val sleepTag = when {
                        sleepRemainingSec > 0 -> " • 🌙 ${sleepRemainingSec / 60}:${(sleepRemainingSec % 60).toString().padStart(2, '0')}"
                        stopAtEndOfVideo -> " • 🌙 End"
                        else -> ""
                    }
                    Text("$activeTitle$epTag$sleepTag", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        preferSwDecoder = !preferSwDecoder
                        activePlayer = onRebuildDecoder(preferSwDecoder)
                    }) {
                        Text(if (preferSwDecoder) "SW (FFmpeg)" else "HW+", color = TealNeon, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                    IconButton(onClick = onEnterPip) { Icon(Icons.Rounded.PictureInPictureAlt, "Picture-in-Picture", tint = Color.White) }
                    IconButton(onClick = { showTracksDialog = true }) { Icon(Icons.Rounded.Audiotrack, "Audio & Embedded Subtitles", tint = Color.White) }
                    IconButton(onClick = { showSubtitleSheet = true }) { Icon(Icons.Rounded.Subtitles, "Dual Subtitles & Sync", tint = TealNeon) }
                    IconButton(onClick = { showSettingsSheet = true }) { Icon(Icons.Rounded.Tune, "PotPlayer Controls", tint = Color.White) }
                }

                // Bottom Pro Controls Dock
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Floating Seekbar Scene Thumbnail Preview
                    if (isScrubbing) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xEE0D1219),
                                border = androidx.compose.foundation.BorderStroke(1.5.dp, TealNeon)
                            ) {
                                Column(
                                    modifier = Modifier.padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val bmp = scrubPreviewBmp
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Preview",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.width(156.dp).height(88.dp).clip(RoundedCornerShape(8.dp))
                                        )
                                    }
                                    Text(
                                        fmtVideoTime(scrubPosMs),
                                        color = TealNeon,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    // Seekbar
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmtVideoTime(if (isScrubbing) scrubPosMs else positionMs), color = TealNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Slider(
                            value = (if (isScrubbing) scrubPosMs else positionMs).toFloat().coerceIn(0f, durationMs.toFloat()),
                            onValueChange = {
                                isScrubbing = true
                                scrubPosMs = it.toLong()
                            },
                            onValueChangeFinished = {
                                activePlayer.seekTo(scrubPosMs)
                                isScrubbing = false
                            },
                            valueRange = 0f..durationMs.toFloat(),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                        )
                        Text(fmtVideoTime(durationMs), color = Color.White, fontSize = 11.sp)
                    }

                    // Main Transport Row (Frame-Step, -10s, Play/Pause, +10s, +1 Frame)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { touchLocked = true; hudText = "🔒 Screen locked" }) {
                            Icon(Icons.Rounded.Lock, "Touch Lock", tint = Color.White)
                        }
                        IconButton(onClick = {
                            activePlayer.pause()
                            activePlayer.seekTo((activePlayer.currentPosition - 33L).coerceAtLeast(0L))
                            hudText = "⏮️ -1 Frame"
                        }) { Icon(Icons.Rounded.SkipPrevious, "-1 Frame", tint = Color.White) }
                        IconButton(onClick = { activePlayer.seekTo((activePlayer.currentPosition - 10_000L).coerceAtLeast(0L)) }) {
                            Icon(Icons.Rounded.Replay10, "-10s", tint = Color.White)
                        }
                        FilledIconButton(
                            onClick = { if (isPlaying) activePlayer.pause() else activePlayer.play() },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TealDeep, contentColor = Color.White),
                            modifier = Modifier.size(50.dp)
                        ) {
                            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", Modifier.size(30.dp))
                        }
                        IconButton(onClick = { activePlayer.seekTo((activePlayer.currentPosition + 10_000L).coerceAtMost(durationMs)) }) {
                            Icon(Icons.Rounded.Forward10, "+10s", tint = Color.White)
                        }
                        IconButton(onClick = {
                            activePlayer.pause()
                            activePlayer.seekTo((activePlayer.currentPosition + 33L).coerceAtMost(durationMs))
                            hudText = "⏭️ +1 Frame"
                        }) { Icon(Icons.Rounded.SkipNext, "+1 Frame", tint = Color.White) }
                        IconButton(onClick = onToggleOrientation) {
                            Icon(Icons.Rounded.ScreenRotation, "Rotate Screen", tint = Color.White)
                        }
                    }

                    // PotPlayer Pro Quick Strip
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = pointA != null,
                                onClick = {
                                    when {
                                        pointA == null -> { pointA = positionMs; hudText = "🔁 Point A set" }
                                        pointB == null -> { pointB = (positionMs).coerceAtLeast(pointA!! + 1000L); activePlayer.seekTo(pointA!!); hudText = "🔁 A↔B Loop active" }
                                        else -> { pointA = null; pointB = null; hudText = "A↔B Loop off" }
                                    }
                                },
                                label = { Text("🔁 A↔B", fontSize = 11.sp) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    val next = (activePlayer.currentPosition + 85_000L).coerceAtMost(durationMs)
                                    activePlayer.seekTo(next)
                                    hudText = "⏩ Skipped Intro (+85s)"
                                },
                                label = { Text("⏩ Skip Intro", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = repeatCurrentSub,
                                onClick = { repeatCurrentSub = !repeatCurrentSub; hudText = if (repeatCurrentSub) "🔁 Subtitle sentence repeat ON" else "Subtitle repeat OFF" },
                                label = { Text("💬 Repeat Line", fontSize = 11.sp) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
                                    val nextIdx = (speeds.indexOfFirst { abs(it - speed) < 0.05f } + 1) % speeds.size
                                    speed = speeds[nextIdx]
                                    activePlayer.playbackParameters = PlaybackParameters(speed)
                                    hudText = "⚡ Speed: ${speed}x"
                                },
                                label = { Text("⚡ ${speed}x", fontSize = 11.sp) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    val modes = VideoAspectMode.entries
                                    aspectMode = modes[(aspectMode.ordinal + 1) % modes.size]
                                    hudText = "📐 ${aspectMode.label}"
                                },
                                label = { Text("📐 ${aspectMode.label}", fontSize = 11.sp) }
                            )
                        }
                        item {
                            AssistChip(onClick = { showBookmarkDialog = true }, label = { Text("🔖 Bookmark", fontSize = 11.sp) })
                        }
                        if (playlistUris.size > 1) {
                            item {
                                AssistChip(
                                    onClick = { if (currentIndex > 0) switchToEpisode(currentIndex - 1) else hudText = "First episode" },
                                    label = { Text("⏮ Prev Ep", fontSize = 11.sp) }
                                )
                            }
                            item {
                                AssistChip(
                                    onClick = { if (currentIndex + 1 < playlistUris.size) switchToEpisode(currentIndex + 1) else hudText = "Last episode" },
                                    label = { Text("⏭ Next Ep", fontSize = 11.sp) }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = autoNextEnabled,
                                    onClick = {
                                        autoNextEnabled = !autoNextEnabled
                                        prefs.edit().putBoolean("v_auto_next", autoNextEnabled).apply()
                                        hudText = if (autoNextEnabled) "⏭️ Auto-Next Episode ON" else "Auto-Next Episode OFF"
                                    },
                                    label = { Text("🔄 Auto-Next", fontSize = 11.sp) }
                                )
                            }
                        }
                        item {
                            val slLbl = when {
                                sleepRemainingSec > 0 -> "🌙 ${sleepRemainingSec / 60}m"
                                stopAtEndOfVideo -> "🌙 End Ep"
                                else -> "🌙 Sleep"
                            }
                            FilterChip(
                                selected = sleepRemainingSec > 0 || stopAtEndOfVideo,
                                onClick = { showSleepDialog = true },
                                label = { Text(slLbl, fontSize = 11.sp) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        val ok = captureFrameToGallery(context, activeVideoUri, positionMs)
                                        hudText = if (ok) "📸 Screenshot saved to Gallery" else "Failed to capture frame"
                                    }
                                },
                                label = { Text("📸 Screenshot", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = bgAudioPlay,
                                onClick = {
                                    bgAudioPlay = !bgAudioPlay
                                    onBgAudioChanged(bgAudioPlay)
                                    hudText = if (bgAudioPlay) "🎧 Background Audio ON" else "Background Audio OFF"
                                },
                                label = { Text("🎧 Bg Audio", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
    }

    // PotPlayer F7 Control Panel Dialog (Zoom, Mirror, Rotate, Audio Boost 200%, Night Filter, Bookmarks)
    if (showSettingsSheet) {
        AlertDialog(
            onDismissRequest = { showSettingsSheet = false },
            title = { Text("🎛️ PotPlayer Video & Audio Controls") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("🔍 Zoom: ${String.format("%.1f", videoZoom)}x", fontSize = 12.sp, color = TealNeon)
                    Slider(value = videoZoom, onValueChange = { videoZoom = it }, valueRange = 1.0f..3.0f)

                    Text("📢 Audio Boost: ${audioBoostPct}%", fontSize = 12.sp, color = TealNeon)
                    Slider(value = audioBoostPct.toFloat(), onValueChange = {
                        audioBoostPct = it.roundToInt()
                        onAudioBoostChange(audioBoostPct)
                    }, valueRange = 100f..200f)

                    Text("🔊 Audio Delay (A-V Sync): ${if (audioDelayMs >= 0) "+" else ""}${audioDelayMs} ms", fontSize = 12.sp, color = TealNeon)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(-100 to "-100", -50 to "-50", 0 to "0ms", 50 to "+50", 100 to "+100").forEach { (delta, lbl) ->
                            OutlinedButton(
                                onClick = {
                                    audioDelayMs = if (delta == 0) 0 else (audioDelayMs + delta).coerceIn(-500, 500)
                                    onAudioDelayChange(audioDelayMs)
                                    hudText = "🔊 Audio Delay: ${if (audioDelayMs >= 0) "+" else ""}${audioDelayMs}ms"
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
                            ) { Text(lbl, fontSize = 10.sp) }
                        }
                    }

                    Text("⚡ Speed (0.25x – 4.0x): ${String.format("%.2f", speed)}x", fontSize = 12.sp, color = TealNeon)
                    Slider(value = speed, onValueChange = {
                        speed = (it * 20).roundToInt() / 20f
                        activePlayer.playbackParameters = PlaybackParameters(speed)
                    }, valueRange = 0.25f..4.0f)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = mirrorFlip, onClick = { mirrorFlip = !mirrorFlip }, label = { Text("🪞 Mirror") })
                        FilterChip(selected = nightFilter, onClick = { nightFilter = !nightFilter }, label = { Text("🌙 Night Filter") })
                        AssistChip(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }, label = { Text("↻ Rotate 90°") })
                    }

                    if (bookmarks.isNotEmpty()) {
                        Text("🔖 Video Bookmarks:", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        bookmarks.forEach { bm ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { activePlayer.seekTo(bm.positionMs); showSettingsSheet = false }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(fmtVideoTime(bm.positionMs), color = TealNeon, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(Modifier.width(8.dp))
                                Text(bm.note, modifier = Modifier.weight(1f), fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showSettingsSheet = false }) { Text("Close") } }
        )
    }

    // PotPlayer Dual Subtitle & Live Sync Dialog
    if (showSubtitleSheet) {
        AlertDialog(
            onDismissRequest = { showSubtitleSheet = false },
            title = { Text("💬 Dual Subtitles & Live Sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { pickPrimarySub.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                            Text("📂 Primary Sub", fontSize = 11.sp)
                        }
                        FilledTonalButton(onClick = { pickSecondarySub.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                            Text("📂 Secondary Sub", fontSize = 11.sp)
                        }
                    }
                    Text("⏱️ Live Sync: ${if (subOffsetMs >= 0) "+" else ""}${String.format("%.1f", subOffsetMs / 1000f)}s", fontWeight = FontWeight.Bold, color = TealNeon)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(-500L to "-0.5s", -100L to "-0.1s", 0L to "Reset", 100L to "+0.1s", 500L to "+0.5s").forEach { (delta, lbl) ->
                            OutlinedButton(
                                onClick = { subOffsetMs = if (delta == 0L) 0L else subOffsetMs + delta },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
                            ) { Text(lbl, fontSize = 10.sp) }
                        }
                    }
                    // Live PotPlayer Subtitle Style Preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1F2937))
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(subBgColor)
                                .padding(horizontal = if (subBgIdx == 0) 6.dp else 10.dp, vertical = if (subBgIdx == 0) 2.dp else 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "PotPlayer Subtitle Preview — زیرنویس نمونه",
                                style = TextStyle(
                                    color = Color.Black,
                                    fontSize = subFontSizeSp.coerceAtMost(22f).sp,
                                    fontFamily = subFontFamily,
                                    fontWeight = subFontWeight,
                                    textAlign = TextAlign.Center,
                                    drawStyle = Stroke(width = 5f, join = StrokeJoin.Round)
                                )
                            )
                            Text(
                                text = "PotPlayer Subtitle Preview — زیرنویس نمونه",
                                style = TextStyle(
                                    color = subColor,
                                    fontSize = subFontSizeSp.coerceAtMost(22f).sp,
                                    fontFamily = subFontFamily,
                                    fontWeight = subFontWeight,
                                    textAlign = TextAlign.Center,
                                    shadow = Shadow(Color.Black, Offset(2f, 2f), 3f)
                                )
                            )
                        }
                    }

                    Text("🔠 Subtitle Size: ${subFontSizeSp.roundToInt()} sp", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = subFontSizeSp,
                        onValueChange = {
                            subFontSizeSp = it
                            prefs.edit().putFloat("sub_size_sp", it).apply()
                        },
                        valueRange = 12f..34f
                    )

                    Text("🎨 Text Color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(
                            listOf(
                                0 to "⚪ White",
                                1 to "🟡 Yellow",
                                2 to "🔵 Cyan",
                                3 to "🟢 Green",
                                4 to "🟠 Orange",
                                5 to "💠 Sky Blue"
                            )
                        ) { (idx, lbl) ->
                            FilterChip(
                                selected = subColorIdx == idx,
                                onClick = {
                                    subColorIdx = idx
                                    prefs.edit().putInt("sub_color_idx", idx).apply()
                                },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }

                    Text("🖼️ Background Color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(
                            listOf(
                                0 to "🚫 Transparent",
                                1 to "🌫️ Semi-Dark",
                                2 to "⬛ Black",
                                3 to "🌌 Navy",
                                4 to "🪨 Charcoal"
                            )
                        ) { (idx, lbl) ->
                            FilterChip(
                                selected = subBgIdx == idx,
                                onClick = {
                                    subBgIdx = idx
                                    prefs.edit().putInt("sub_bg_idx", idx).apply()
                                },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }

                    Text("✒️ Font Style (PotPlayer Windows)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(
                            listOf(
                                0 to "PotPlayer Crisp",
                                1 to "PotPlayer Regular",
                                2 to "Cinema Serif",
                                3 to "Monospace"
                            )
                        ) { (idx, lbl) ->
                            FilterChip(
                                selected = subFontStyleIdx == idx,
                                onClick = {
                                    subFontStyleIdx = idx
                                    prefs.edit().putInt("sub_font_idx", idx).apply()
                                },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showSubtitleSheet = false }) { Text("Close") } }
        )
    }

    // Multi-Audio & Embedded Subtitle Track Picker (for MKV / Dual-Audio Movies)
    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("🌙 Video Sleep Timer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Automatically pause playback:", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "1h").forEach { (min, lbl) ->
                            FilledTonalButton(
                                onClick = {
                                    sleepRemainingSec = min * 60
                                    stopAtEndOfVideo = false
                                    showSleepDialog = false
                                    hudText = if (min == 0) "🌙 Sleep Timer OFF" else "🌙 Sleep Timer: ${min}m"
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)
                            ) { Text(lbl, fontSize = 11.sp) }
                        }
                    }
                    Button(
                        onClick = {
                            sleepRemainingSec = 0
                            stopAtEndOfVideo = true
                            showSleepDialog = false
                            hudText = "🌙 Will stop at end of current video"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Stop at End of Current Video", fontSize = 12.sp) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showSleepDialog = false }) { Text("Close") } }
        )
    }

    if (showTracksDialog) {
        val currentTracks: Tracks = activePlayer.currentTracks
        val audioGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val textGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            title = { Text("🎵 Audio Tracks & Embedded Subtitles") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Audio Tracks:", fontWeight = FontWeight.Bold, color = TealNeon)
                    if (audioGroups.isEmpty()) Text("No extra audio tracks in this file.", fontSize = 12.sp)
                    audioGroups.forEachIndexed { gIdx, group ->
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val label = fmt.label ?: fmt.language ?: "Audio ${gIdx + 1}"
                            FilledTonalButton(
                                onClick = {
                                    activePlayer.trackSelectionParameters = activePlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                                        .build()
                                    hudText = "🔊 Audio: $label"
                                    showTracksDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("🔊 $label (${fmt.sampleMimeType?.substringAfter('/') ?: ""})") }
                        }
                    }

                    Text("Embedded Subtitles (MKV / MP4):", fontWeight = FontWeight.Bold, color = AmberWarm)
                    if (textGroups.isEmpty()) Text("No embedded subtitles — load an external SRT/ASS file from Subtitles.", fontSize = 12.sp)
                    textGroups.forEachIndexed { gIdx, group ->
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val label = fmt.label ?: fmt.language ?: "Subtitle ${gIdx + 1}"
                            OutlinedButton(
                                onClick = {
                                    activePlayer.trackSelectionParameters = activePlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                                        .build()
                                    hudText = "💬 Embedded Sub: $label"
                                    showTracksDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("💬 $label") }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showTracksDialog = false }) { Text("Close") } }
        )
    }

    // Add Scene Bookmark Dialog
    if (showBookmarkDialog) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = { Text("🔖 Add Scene Bookmark at ${fmtVideoTime(positionMs)}") },
            text = { OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Scene note...") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    val next = (bookmarks + VideoBookmark(positionMs = positionMs, note = note.ifBlank { "Bookmarked scene" })).sortedBy { it.positionMs }
                    bookmarks = next
                    val arr = JSONArray()
                    next.forEach { arr.put(JSONObject().put("id", it.id).put("pos", it.positionMs).put("note", it.note)) }
                    prefs.edit().putString("vbm_${videoUri.toString().hashCode()}", arr.toString()).apply()
                    hudText = "🔖 Scene bookmark saved"
                    showBookmarkDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBookmarkDialog = false }) { Text("Cancel") } }
        )
    }
}

private suspend fun captureFrameToGallery(context: Context, uri: Uri, positionMs: Long): Boolean = withContext(Dispatchers.IO) {
    val mmr = MediaMetadataRetriever()
    try {
        mmr.setDataSource(context, uri)
        val bmp = mmr.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: mmr.getFrameAtTime(positionMs * 1000L)
            ?: return@withContext false

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Zurvan_Frame_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ZurvanCinema")
            }
        }
        val outUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        context.contentResolver.openOutputStream(outUri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        true
    } catch (_: Exception) {
        false
    } finally {
        try { mmr.release() } catch (_: Exception) {}
    }
}
