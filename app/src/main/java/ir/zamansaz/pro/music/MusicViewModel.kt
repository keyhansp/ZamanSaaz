package ir.zamansaz.pro.music

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Visualizer
import java.io.File
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import ir.zamansaz.pro.widget.ZurvanMusicWidget
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class AudioOutputRoute(val code: String, val label: String) {
    SPEAKER("SPEAKER", "🔊 Phone Speaker"),
    WIRED("WIRED", "🎧 Wired Headphones"),
    BLUETOOTH("BLUETOOTH", "🔵 Bluetooth Audio")
}

data class MusicDspState(
    val masterEnabled: Boolean = true,
    val presetIndex: Int = 0,
    val preampDb: Float = 0f,         // -12f..+12f (Poweramp Preamp)
    val toneBassDb: Float = 0f,       // -10f..+10f (Poweramp Bass Knob)
    val toneTrebleDb: Float = 0f,     // -10f..+10f (Poweramp Treble Knob)
    val bandGainsDb: List<Float> = List(20) { 0f },
    val xBass: Int = 0,               // 0..1000
    val xWide: Int = 0,               // 0..1000
    val crystalizer: Int = 0,         // 0..100
    val agcEnabled: Boolean = false,
    val loudnessMb: Int = 0,          // 0..1200
    val reverb: ReverbRoom = ReverbRoom.NONE,
    val stereoBalance: Float = 0f,    // -1f..+1f
    val speed: Float = 1.0f,          // 0.5f..2.0f
    val pitchSemitones: Int = 0,      // -12..+12
    val crossfadeSec: Int = 0,        // 0..10
    val skipIntervalSec: Int = 10,    // 5, 10, 15, 30
    val skipSilence: Boolean = false,
    val replayGainEnabled: Boolean = true
)

data class MusicPlaybackState(
    val currentTrack: AudioTrackItem? = null,
    val currentAlbumArt: Bitmap? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: MusicRepeatMode = MusicRepeatMode.ALL,
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val sleepRemainingSec: Int = 0,
    val sleepSongsRemaining: Int = 0, // Musicolet-style Stop after N songs
    val shakeToNext: Boolean = false,
    val keepScreenOn: Boolean = false,
    val activeQueueSlot: Int = 0      // 0=Main, 1=Focus, 2=Workout
)

class MusicViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {

    private val prefs = application.getSharedPreferences("zamansaz_sonic_music", Context.MODE_PRIVATE)
    private val dspEngine = JetAudioDspEngine()
    private var exoPlayer: ExoPlayer? = null
    private var mediaControllerStarted = false

    private val sensorManager = application.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var lastShakeTime = 0L

    private val _library = MutableStateFlow<List<AudioTrackItem>>(emptyList())
    val library: StateFlow<List<AudioTrackItem>> = _library.asStateFlow()

    private val _sortOrder = MutableStateFlow(loadSortOrder())
    val sortOrder: StateFlow<MusicSortOrder> = _sortOrder.asStateFlow()

    private val _sortAscending = MutableStateFlow(prefs.getBoolean("sort_asc", false))
    val sortAscending: StateFlow<Boolean> = _sortAscending.asStateFlow()

    // 3 Independent Musicolet-Style Queues
    private val multiQueues = Array<MutableList<AudioTrackItem>>(3) { mutableListOf() }
    private val multiQueueIndices = IntArray(3) { 0 }

    private val _queue = MutableStateFlow<List<AudioTrackItem>>(emptyList())
    val queue: StateFlow<List<AudioTrackItem>> = _queue.asStateFlow()

    private val _playback = MutableStateFlow(MusicPlaybackState())
    val playback: StateFlow<MusicPlaybackState> = _playback.asStateFlow()

    private val _miniPlayerDismissed = MutableStateFlow(false)
    val miniPlayerDismissed: StateFlow<Boolean> = _miniPlayerDismissed.asStateFlow()

    private val _requestedSubTab = MutableStateFlow<Int?>(null)
    val requestedSubTab: StateFlow<Int?> = _requestedSubTab.asStateFlow()

    fun requestSubTab(tabIndex: Int) { _requestedSubTab.value = tabIndex }
    fun clearRequestedSubTab() { _requestedSubTab.value = null }

    private val _dsp = MutableStateFlow(MusicDspState())
    val dsp: StateFlow<MusicDspState> = _dsp.asStateFlow()

    private val _customPresets = MutableStateFlow<Map<String, List<Float>>>(loadCustomPresets())
    val customPresets: StateFlow<Map<String, List<Float>>> = _customPresets.asStateFlow()

    private val _perSongEqMap = MutableStateFlow<Map<String, Int>>(loadPerSongEq())
    val perSongEqMap: StateFlow<Map<String, Int>> = _perSongEqMap.asStateFlow()

    private val _favorites = MutableStateFlow<Set<String>>(loadFavorites())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _playlists = MutableStateFlow<Map<String, List<String>>>(loadPlaylists())
    val playlists: StateFlow<Map<String, List<String>>> = _playlists.asStateFlow()

    private val _playCounts = MutableStateFlow<Map<String, Int>>(loadPlayCounts())
    val playCounts: StateFlow<Map<String, Int>> = _playCounts.asStateFlow()

    private val _recentlyPlayed = MutableStateFlow<List<String>>(loadRecentlyPlayed())
    val recentlyPlayed: StateFlow<List<String>> = _recentlyPlayed.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<AudioBookmark>>(emptyList())
    val bookmarks: StateFlow<List<AudioBookmark>> = _bookmarks.asStateFlow()

    private val _lyrics = MutableStateFlow<List<LrcLine>>(emptyList())
    val lyrics: StateFlow<List<LrcLine>> = _lyrics.asStateFlow()

    private val _visualizerBars = MutableStateFlow(List(24) { 0.12f })
    val visualizerBars: StateFlow<List<Float>> = _visualizerBars.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _toastMsg = MutableStateFlow<String?>(null)
    val toastMsg: StateFlow<String?> = _toastMsg.asStateFlow()

    // ═══ Sonic Ultra v2: Folder Blacklist, Min Duration, Auto-EQ per Output Route, Real FFT Visualizer & Resume ═══
    private val _blacklistedFolders = MutableStateFlow<Set<String>>(
        prefs.getStringSet("blacklisted_folders", emptySet())?.toSet() ?: emptySet()
    )
    val blacklistedFolders: StateFlow<Set<String>> = _blacklistedFolders.asStateFlow()

    private val _minDurationSec = MutableStateFlow(prefs.getInt("min_duration_sec", 30))
    val minDurationSec: StateFlow<Int> = _minDurationSec.asStateFlow()

    private val _activeOutputRoute = MutableStateFlow(AudioOutputRoute.SPEAKER)
    val activeOutputRoute: StateFlow<AudioOutputRoute> = _activeOutputRoute.asStateFlow()

    private val _autoEqByRoute = MutableStateFlow(prefs.getBoolean("auto_eq_by_route", true))
    val autoEqByRoute: StateFlow<Boolean> = _autoEqByRoute.asStateFlow()

    private val _routeEqPresets = MutableStateFlow<Map<String, Int>>(loadRouteEqPresets())
    val routeEqPresets: StateFlow<Map<String, Int>> = _routeEqPresets.asStateFlow()

    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var hardwareVisualizer: Visualizer? = null
    private var crossfadeDeck: ExoPlayer? = null
    @Volatile private var crossfadeActive: Boolean = false
    private var crossfadeJob: Job? = null
    private val _autoPlayOnConnect = MutableStateFlow(prefs.getBoolean("auto_play_connect", false))
    val autoPlayOnConnect: StateFlow<Boolean> = _autoPlayOnConnect.asStateFlow()

    private val _activeReplayGainDb = MutableStateFlow<Float?>(null)
    val activeReplayGainDb: StateFlow<Float?> = _activeReplayGainDb.asStateFlow()
    @Volatile private var liveFftBars: List<Float>? = null
    private var sessionRestored = false

    private var tickerJob: Job? = null
    private var sleepJob: Job? = null
    private var fadeJob: Job? = null
    private var mediaStoreObserver: ContentObserver? = null

    init {
        ensurePlayerReady()
        restoreSavedDsp()
        loadCachedAndAutoSyncLibrary()
        registerMediaStoreAutoObserver()
        registerAudioOutputObserver()
        startPositionAndVisualizerLoop()
    }

    private fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(getApplication(), perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun loadCachedAndAutoSyncLibrary() {
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { MusicLibraryScanner.loadCache(getApplication()) }
            if (cached.isNotEmpty()) {
                val restoredLib = applyTagOverrides(cached)
                _library.value = restoredLib
                restorePlaybackSessionIfNeeded(restoredLib)
            }
            if (hasAudioPermission()) {
                scanLibrary(silent = cached.isNotEmpty())
            }
        }
    }

    private fun registerMediaStoreAutoObserver() {
        try {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    if (hasAudioPermission()) scanLibrary(silent = true)
                }
            }
            getApplication<Application>().contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            mediaStoreObserver = observer
        } catch (_: Exception) {
        }
    }

    @OptIn(UnstableApi::class)
    private fun ensurePlayerReady(): ExoPlayer {
        exoPlayer?.let { return it }
        val app = getApplication<Application>()

        // CRITICAL FIX: Always use the SINGLE shared ExoPlayer from MusicPlaybackService!
        val player = MusicPlaybackService.getOrCreatePlayer(app)
        player.repeatMode = Player.REPEAT_MODE_ALL
        applySkipSilenceToPlayer(player, _dsp.value.skipSilence)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playback.value = _playback.value.copy(isPlaying = isPlaying)
                if (isPlaying) {
                    _miniPlayerDismissed.value = false
                    val sid = player.audioSessionId
                    if (sid > 0) dspEngine.attachToSession(sid)
                    bindMediaSessionService()
                }
                refreshMusicWidget()
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) {
                    dspEngine.attachToSession(audioSessionId)
                    attachHardwareVisualizer(audioSessionId)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val st = _playback.value
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && st.sleepSongsRemaining > 0) {
                    val nextRem = st.sleepSongsRemaining - 1
                    _playback.value = st.copy(sleepSongsRemaining = nextRem)
                    if (nextRem == 0) {
                        player.pause()
                        _toastMsg.value = "🌙 Sleep timer song limit reached — playback stopped"
                        return
                    }
                }
                val idx = player.currentMediaItemIndex
                val q = _queue.value
                if (idx in q.indices) {
                    multiQueueIndices[st.activeQueueSlot] = idx
                    onActiveTrackChanged(q[idx])
                }
            }
        })

        exoPlayer = player
        val sid = player.audioSessionId
        if (sid > 0) dspEngine.attachToSession(sid)
        bindMediaSessionService()
        return player
    }

    private fun bindMediaSessionService() {
        if (mediaControllerStarted) return
        mediaControllerStarted = true
        val app = getApplication<Application>()
        try {
            val token = SessionToken(app, ComponentName(app, MusicPlaybackService::class.java))
            MediaController.Builder(app, token).buildAsync()
        } catch (_: Exception) {
            mediaControllerStarted = false
        }
    }

    private fun onActiveTrackChanged(track: AudioTrackItem) {
        val key = track.uri.toString()
        recordPlayStats(key)

        // Poweramp-style Per-Song EQ Auto-Switch
        _perSongEqMap.value[key]?.let { savedPreset ->
            if (savedPreset in JetAudioPresets.all32.indices) {
                applyEqPreset(savedPreset, silent = true)
            }
        }

        _playback.value = _playback.value.copy(
            currentTrack = track,
            durationMs = track.durationMs.coerceAtLeast(exoPlayer?.duration?.coerceAtLeast(0L) ?: 0L),
            pointAMs = null,
            pointBMs = null
        )
        loadSavedLyricsFor(track)
        loadBookmarksFor(track)
        if (track.durationMs >= 15L * 60_000L) {
            val savedPos = prefs.getLong("podcast_pos_${key.hashCode()}", 0L)
            if (savedPos in 5_000L until (track.durationMs - 10_000L)) {
                exoPlayer?.seekTo(savedPos)
                _toastMsg.value = "⏩ Resumed podcast at ${savedPos / 60_000L}:${((savedPos / 1000L) % 60L).toString().padStart(2, '0')}"
            }
        }
        savePlaybackSession()
        refreshMusicWidget()
        viewModelScope.launch {
            val rgDb = withContext(Dispatchers.IO) {
                MusicLibraryScanner.readReplayGainDb(getApplication(), track.uri)
            }
            _activeReplayGainDb.value = rgDb
            applyReplayGainVolume()
        }

        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                MusicLibraryScanner.loadAlbumArt(getApplication(), track.uri)
            }
            _playback.value = _playback.value.copy(currentAlbumArt = bmp)
            // Update active MediaItem artwork so System Notification Shade & Lockscreen display cover art!
            val artBytes = withContext(Dispatchers.IO) {
                MusicLibraryScanner.loadAlbumArtJpegBytes(getApplication(), track.uri)
            }
            if (artBytes != null) {
                try {
                    val p = exoPlayer ?: return@launch
                    val curIdx = p.currentMediaItemIndex
                    val curItem = p.currentMediaItem ?: return@launch
                    if (curItem.mediaId == track.uri.toString()) {
                        val updatedMeta = curItem.mediaMetadata.buildUpon()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setAlbumTitle(track.album)
                            .setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                            .build()
                        p.replaceMediaItem(curIdx, curItem.buildUpon().setMediaMetadata(updatedMeta).build())
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun scanLibrary(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _isScanning.value = true
            val scanned = withContext(Dispatchers.IO) {
                MusicLibraryScanner.scanDeviceAudio(getApplication())
            }
            val directFiles = _library.value.filter { it.folderName == "Direct Files" }
            val merged = applyTagOverrides((scanned + directFiles).distinctBy { it.uri.toString() })
            _library.value = merged
            restorePlaybackSessionIfNeeded(merged)
            withContext(Dispatchers.IO) { MusicLibraryScanner.saveCache(getApplication(), merged) }
            _isScanning.value = false
            if (!silent) {
                _toastMsg.value = if (merged.isEmpty()) {
                    "No audio files found — use + Open File to pick tracks"
                } else {
                    "🎵 ${merged.size} audio tracks cached (auto-sync enabled)"
                }
            }
        }
    }

    fun importDirectAudioUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        uris.forEach { uri ->
            try {
                app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                uris.map { MusicLibraryScanner.inspectSingleUri(app, it) }
            }
            val merged = applyTagOverrides((imported + _library.value).distinctBy { it.uri.toString() })
            _library.value = merged
            withContext(Dispatchers.IO) { MusicLibraryScanner.saveCache(app, merged) }
            playQueue(imported, 0)
            _toastMsg.value = "🎧 ${imported.size} audio file(s) imported & playing"
        }
    }

    // Sorting Controls (8 Modes + Asc/Desc)
    fun setSortOrder(order: MusicSortOrder) {
        _sortOrder.value = order
        prefs.edit().putInt("sort_order", order.ordinal).apply()
    }

    fun toggleSortDirection() {
        val next = !_sortAscending.value
        _sortAscending.value = next
        prefs.edit().putBoolean("sort_asc", next).apply()
    }

    fun sortedTracks(input: List<AudioTrackItem>): List<AudioTrackItem> {
        val counts = _playCounts.value
        val asc = _sortAscending.value
        val sorted = when (_sortOrder.value) {
            MusicSortOrder.DATE_ADDED -> input.sortedBy { it.dateAddedSec }
            MusicSortOrder.TITLE -> input.sortedBy { it.title.lowercase() }
            MusicSortOrder.ARTIST -> input.sortedBy { it.artist.lowercase() }
            MusicSortOrder.ALBUM -> input.sortedBy { it.album.lowercase() }
            MusicSortOrder.DURATION -> input.sortedBy { it.durationMs }
            MusicSortOrder.SIZE -> input.sortedBy { it.sizeBytes }
            MusicSortOrder.FOLDER -> input.sortedBy { it.folderName.lowercase() }
            MusicSortOrder.MOST_PLAYED -> input.sortedBy { counts[it.uri.toString()] ?: 0 }
        }
        return if (asc) sorted else sorted.reversed()
    }

    // Multiple Queues (Musicolet Signature Feature)
    fun switchQueueSlot(slot: Int) {
        val safe = slot.coerceIn(0, 2)
        if (safe == _playback.value.activeQueueSlot) return
        val curSlot = _playback.value.activeQueueSlot
        multiQueues[curSlot] = _queue.value.toMutableList()
        multiQueueIndices[curSlot] = exoPlayer?.currentMediaItemIndex?.coerceAtLeast(0) ?: 0

        _playback.value = _playback.value.copy(activeQueueSlot = safe)
        val targetQueue = multiQueues[safe].toList()
        _queue.value = targetQueue
        if (targetQueue.isNotEmpty()) {
            playQueue(targetQueue, multiQueueIndices[safe].coerceIn(0, targetQueue.lastIndex))
        }
        val names = listOf("Main", "Focus", "Workout")
        _toastMsg.value = "🎶 Active Queue: ${names[safe]}"
    }

    fun playNextInQueue(track: AudioTrackItem) {
        val player = ensurePlayerReady()
        val curList = _queue.value.toMutableList()
        if (curList.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        val insertIdx = (player.currentMediaItemIndex + 1).coerceIn(0, curList.size)
        curList.add(insertIdx, track)
        _queue.value = curList
        multiQueues[_playback.value.activeQueueSlot] = curList
        player.addMediaItem(insertIdx, toMediaItem(track))
        _toastMsg.value = "⏭️ Playing \"${track.title}\" next"
    }

    fun addToQueueEnd(tracks: List<AudioTrackItem>) {
        if (tracks.isEmpty()) return
        val player = ensurePlayerReady()
        if (_queue.value.isEmpty()) {
            playQueue(tracks, 0)
            return
        }
        val curList = _queue.value.toMutableList()
        curList.addAll(tracks)
        _queue.value = curList
        multiQueues[_playback.value.activeQueueSlot] = curList
        tracks.forEach { player.addMediaItem(toMediaItem(it)) }
        _toastMsg.value = "➕ Added ${tracks.size} track(s) to queue"
    }

    fun moveQueueItem(fromIdx: Int, toIdx: Int) {
        val list = _queue.value.toMutableList()
        if (fromIdx !in list.indices || toIdx !in list.indices || fromIdx == toIdx) return
        val item = list.removeAt(fromIdx)
        list.add(toIdx, item)
        _queue.value = list
        multiQueues[_playback.value.activeQueueSlot] = list
        exoPlayer?.moveMediaItem(fromIdx, toIdx)
    }

    fun removeQueueItem(idx: Int) {
        val list = _queue.value.toMutableList()
        if (idx !in list.indices) return
        list.removeAt(idx)
        _queue.value = list
        multiQueues[_playback.value.activeQueueSlot] = list
        exoPlayer?.removeMediaItem(idx)
    }

    private fun toMediaItem(t: AudioTrackItem): MediaItem = MediaItem.Builder()
        .setUri(t.uri)
        .setMediaId(t.uri.toString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .setAlbumTitle(t.album)
                .build()
        )
        .build()

    fun playTrackFromLibrary(track: AudioTrackItem, sourceList: List<AudioTrackItem> = _library.value) {
        val list = if (sourceList.isEmpty()) listOf(track) else sourceList
        val idx = list.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
        playQueue(list, idx)
    }

    fun dismissMiniPlayer() {
        try {
            exoPlayer?.pause()
        } catch (_: Exception) {}
        _miniPlayerDismissed.value = true
        refreshMusicWidget()
    }

    fun playQueue(tracks: List<AudioTrackItem>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        _miniPlayerDismissed.value = false
        val player = ensurePlayerReady()
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        _queue.value = tracks
        multiQueues[_playback.value.activeQueueSlot] = tracks.toMutableList()
        multiQueueIndices[_playback.value.activeQueueSlot] = safeIdx

        player.setMediaItems(tracks.map { toMediaItem(it) }, safeIdx, 0L)
        player.prepare()
        applyPlaybackSpeedAndPitch()
        val fadeSec = _dsp.value.crossfadeSec
        if (fadeSec > 0) {
            player.volume = 0.05f
            player.play()
            rampVolume(0.05f, 1.0f, fadeSec * 500L)
        } else {
            player.volume = 1.0f
            player.play()
        }
        onActiveTrackChanged(tracks[safeIdx])
    }

    fun togglePlayPause() {
        val player = ensurePlayerReady()
        if (player.mediaItemCount == 0 && _library.value.isNotEmpty()) {
            playQueue(sortedTracks(_library.value), 0)
            return
        }
        val fadeSec = _dsp.value.crossfadeSec
        if (player.isPlaying) {
            if (fadeSec > 0) {
                rampVolume(player.volume, 0f, (fadeSec * 250L).coerceAtMost(1200L)) {
                    player.pause(); player.volume = 1f
                }
            } else {
                player.pause()
            }
        } else {
            _miniPlayerDismissed.value = false
            if (fadeSec > 0) {
                player.volume = 0.05f
                player.play()
                rampVolume(0.05f, 1f, (fadeSec * 300L).coerceAtMost(1500L))
            } else {
                player.volume = 1f
                player.play()
            }
        }
    }

    fun nextTrack() {
        val player = ensurePlayerReady()
        if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.play() }
        else if (player.mediaItemCount > 0) { player.seekTo(0, 0L); player.play() }
    }

    fun prevTrack() {
        val player = ensurePlayerReady()
        if (player.currentPosition > 3500L) player.seekTo(0L)
        else if (player.hasPreviousMediaItem()) { player.seekToPreviousMediaItem(); player.play() }
        else player.seekTo(0L)
    }

    fun seekTo(positionMs: Long) {
        ensurePlayerReady().seekTo(positionMs.coerceAtLeast(0L))
        _playback.value = _playback.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun skipForward() {
        val delta = _dsp.value.skipIntervalSec * 1000L
        seekTo((_playback.value.positionMs + delta).coerceAtMost(_playback.value.durationMs.coerceAtLeast(1L)))
    }

    fun skipBackward() {
        val delta = _dsp.value.skipIntervalSec * 1000L
        seekTo((_playback.value.positionMs - delta).coerceAtLeast(0L))
    }

    fun toggleShuffle() {
        val next = !_playback.value.shuffleEnabled
        ensurePlayerReady().shuffleModeEnabled = next
        _playback.value = _playback.value.copy(shuffleEnabled = next)
    }

    fun cycleRepeatMode() {
        val player = ensurePlayerReady()
        val next = when (_playback.value.repeatMode) {
            MusicRepeatMode.OFF -> MusicRepeatMode.ALL
            MusicRepeatMode.ALL -> MusicRepeatMode.ONE
            MusicRepeatMode.ONE -> MusicRepeatMode.OFF
        }
        player.repeatMode = when (next) {
            MusicRepeatMode.OFF -> Player.REPEAT_MODE_OFF
            MusicRepeatMode.ALL -> Player.REPEAT_MODE_ALL
            MusicRepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        _playback.value = _playback.value.copy(repeatMode = next)
    }

    fun toggleABRepeat() {
        val st = _playback.value
        val pos = st.positionMs
        when {
            st.pointAMs == null -> {
                _playback.value = st.copy(pointAMs = pos, pointBMs = null)
                _toastMsg.value = "🔁 Point A set — tap again to lock Point B"
            }
            st.pointBMs == null -> {
                val a = st.pointAMs
                val b = if (pos > a + 500L) pos else (a + 3000L)
                _playback.value = st.copy(pointBMs = b)
                seekTo(a)
                _toastMsg.value = "🔁 A↔B Loop enabled"
            }
            else -> {
                _playback.value = st.copy(pointAMs = null, pointBMs = null)
                _toastMsg.value = "A↔B Loop off"
            }
        }
    }

    // Dual Sleep Timer (By Minutes up to 24h OR By N Songs)
    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _playback.value = _playback.value.copy(sleepRemainingSec = 0)
            _toastMsg.value = "Sleep timer off"
            return
        }
        val totalSec = minutes.coerceAtMost(1440) * 60
        _playback.value = _playback.value.copy(sleepRemainingSec = totalSec, sleepSongsRemaining = 0)
        _toastMsg.value = "🌙 Sleep timer set for $minutes min"
        sleepJob = viewModelScope.launch {
            var rem = totalSec
            while (rem > 0) {
                delay(1000L)
                rem--
                _playback.value = _playback.value.copy(sleepRemainingSec = rem)
                if (rem in 1..8) exoPlayer?.volume = (rem / 8f).coerceIn(0.05f, 1f)
            }
            exoPlayer?.pause()
            exoPlayer?.volume = 1f
            _toastMsg.value = "🌙 Sleep timer finished — playback stopped"
        }
    }

    fun setSleepAfterSongs(count: Int) {
        sleepJob?.cancel()
        val safe = count.coerceAtLeast(0)
        _playback.value = _playback.value.copy(sleepSongsRemaining = safe, sleepRemainingSec = 0)
        _toastMsg.value = if (safe == 0) "Stop-after-songs off" else "🌙 Stopping after $safe song(s)"
    }

    fun setKeepScreenOn(enabled: Boolean) {
        _playback.value = _playback.value.copy(keepScreenOn = enabled)
        _toastMsg.value = if (enabled) "☀️ Keep screen on enabled" else "Auto screen off restored"
    }

    fun setShakeToNext(enabled: Boolean) {
        _playback.value = _playback.value.copy(shakeToNext = enabled)
        if (enabled) {
            sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
            _toastMsg.value = "📳 Shake-to-next enabled"
        } else {
            sensorManager?.unregisterListener(this)
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!_playback.value.shakeToNext || event == null) return
        val gForce = sqrt((event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2]).toDouble()) / SensorManager.GRAVITY_EARTH
        val now = System.currentTimeMillis()
        if (gForce > 2.35 && now - lastShakeTime > 1400L) {
            lastShakeTime = now
            nextTrack()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // Audio Bookmarks (Musicolet & Poweramp)
    fun addBookmarkAtCurrentPosition(note: String) {
        val track = _playback.value.currentTrack ?: return
        val pos = _playback.value.positionMs
        val list = _bookmarks.value + AudioBookmark(positionMs = pos, note = note.ifBlank { "Bookmark" }.trim())
        _bookmarks.value = list.sortedBy { it.positionMs }
        persistBookmarks(track, _bookmarks.value)
        _toastMsg.value = "🔖 Bookmark saved"
    }

    fun deleteBookmark(bm: AudioBookmark) {
        val track = _playback.value.currentTrack ?: return
        val list = _bookmarks.value.filterNot { it.id == bm.id }
        _bookmarks.value = list
        persistBookmarks(track, list)
    }

    // Real File-Level ID3v2.3 Tag Writer + Persistent Override
    fun updateTrackTags(
        track: AudioTrackItem,
        newTitle: String,
        newArtist: String,
        newAlbum: String,
        onStatus: (TagWriteStatus) -> Unit = {}
    ) {
        val key = track.uri.toString()
        val t = newTitle.ifBlank { track.title }.trim()
        val a = newArtist.ifBlank { track.artist }.trim()
        val al = newAlbum.ifBlank { track.album }.trim()
        prefs.edit()
            .putString("tag_t_${key.hashCode()}", t)
            .putString("tag_a_${key.hashCode()}", a)
            .putString("tag_al_${key.hashCode()}", al)
            .apply()
        val updated = track.copy(title = t, artist = a, album = al)
        _library.value = _library.value.map { if (it.uri == track.uri) updated else it }
        _queue.value = _queue.value.map { if (it.uri == track.uri) updated else it }
        if (_playback.value.currentTrack?.uri == track.uri) {
            _playback.value = _playback.value.copy(currentTrack = updated)
            refreshMusicWidget()
        }
        viewModelScope.launch(Dispatchers.IO) {
            MusicLibraryScanner.saveCache(getApplication(), _library.value)
            val status = AudioTagWriter.writeTagsToFile(getApplication(), track, t, a, al)
            withContext(Dispatchers.Main) {
                _toastMsg.value = when (status) {
                    TagWriteStatus.WRITTEN_TO_FILE -> "🏷️ Tags written directly to audio file"
                    TagWriteStatus.NEEDS_WRITE_PERMISSION -> "🔐 Grant file edit permission to write ID3 tag"
                    TagWriteStatus.SAVED_APP_ONLY -> "🏷️ Track tags saved in Zurvan"
                }
                onStatus(status)
            }
        }
    }

    private fun applyTagOverrides(list: List<AudioTrackItem>): List<AudioTrackItem> = list.map { t ->
        val h = t.uri.toString().hashCode()
        val ot = prefs.getString("tag_t_$h", null)
        val oa = prefs.getString("tag_a_$h", null)
        val oal = prefs.getString("tag_al_$h", null)
        if (ot == null && oa == null && oal == null) t
        else t.copy(title = ot ?: t.title, artist = oa ?: t.artist, album = oal ?: t.album)
    }

    // DSP Controls (jetAudio + Poweramp)
    fun setMasterDspEnabled(enabled: Boolean) { _dsp.value = _dsp.value.copy(masterEnabled = enabled); dspEngine.setMasterEnabled(enabled); saveDsp() }
    fun setPreampDb(db: Float) { val v = db.coerceIn(-12f, 12f); _dsp.value = _dsp.value.copy(preampDb = v); dspEngine.setPreampDb(v); saveDsp() }
    fun setToneBass(db: Float) { val v = db.coerceIn(-10f, 10f); _dsp.value = _dsp.value.copy(toneBassDb = v); dspEngine.setToneBass(v); saveDsp() }
    fun setToneTreble(db: Float) { val v = db.coerceIn(-10f, 10f); _dsp.value = _dsp.value.copy(toneTrebleDb = v); dspEngine.setToneTreble(v); saveDsp() }

    fun applyEqPreset(index: Int, silent: Boolean = false) {
        val safe = index.coerceIn(0, JetAudioPresets.all32.lastIndex)
        val preset = JetAudioPresets.all32[safe]
        _dsp.value = _dsp.value.copy(presetIndex = safe, bandGainsDb = preset.gainsDb)
        dspEngine.setAllBandGains(preset.gainsDb)
        saveDsp()
        if (!silent) _toastMsg.value = "🎛️ Preset \"${preset.name}\" applied"
    }

    fun saveCustomPreset(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val copy = _customPresets.value.toMutableMap()
        copy[clean] = _dsp.value.bandGainsDb
        _customPresets.value = copy
        val obj = JSONObject()
        copy.forEach { (k, v) -> obj.put(k, v.joinToString(",")) }
        prefs.edit().putString("custom_presets_json", obj.toString()).apply()
        _toastMsg.value = "💾 Custom preset \"$clean\" saved"
    }

    fun applyCustomPreset(name: String) {
        val gains = _customPresets.value[name] ?: return
        _dsp.value = _dsp.value.copy(bandGainsDb = gains)
        dspEngine.setAllBandGains(gains)
        saveDsp()
        _toastMsg.value = "🎛️ Custom preset \"$name\" applied"
    }

    fun lockCurrentPresetForCurrentSong() {
        val track = _playback.value.currentTrack ?: return
        val copy = _perSongEqMap.value.toMutableMap()
        copy[track.uri.toString()] = _dsp.value.presetIndex
        _perSongEqMap.value = copy
        val obj = JSONObject()
        copy.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("per_song_eq", obj.toString()).apply()
        _toastMsg.value = "🔒 Locked \"${JetAudioPresets.all32[_dsp.value.presetIndex].name}\" for this song"
    }

    fun setBandGain(bandIdx: Int, gainDb: Float) {
        val gains = _dsp.value.bandGainsDb.toMutableList()
        if (bandIdx !in gains.indices) return
        gains[bandIdx] = gainDb.coerceIn(-12f, 12f)
        _dsp.value = _dsp.value.copy(bandGainsDb = gains)
        dspEngine.setBandGain(bandIdx, gains[bandIdx])
        saveDsp()
    }

    fun setXBass(strength: Int) { val v = strength.coerceIn(0, 1000); _dsp.value = _dsp.value.copy(xBass = v); dspEngine.setXBass(v); saveDsp() }
    fun setXWide(strength: Int) { val v = strength.coerceIn(0, 1000); _dsp.value = _dsp.value.copy(xWide = v); dspEngine.setXWide(v); saveDsp() }
    fun setCrystalizer(percent: Int) { val v = percent.coerceIn(0, 100); _dsp.value = _dsp.value.copy(crystalizer = v); dspEngine.setCrystalizer(v); saveDsp() }
    fun setAgcEnabled(enabled: Boolean) { _dsp.value = _dsp.value.copy(agcEnabled = enabled); dspEngine.setAgcEnabled(enabled); saveDsp() }
    fun setLoudnessBoost(mb: Int) { val v = mb.coerceIn(0, 1200); _dsp.value = _dsp.value.copy(loudnessMb = v); dspEngine.setLoudnessBoost(v); saveDsp() }
    fun setReverb(room: ReverbRoom) { _dsp.value = _dsp.value.copy(reverb = room); dspEngine.setReverb(room); saveDsp() }
    fun setStereoBalance(balance: Float) { val v = balance.coerceIn(-1f, 1f); _dsp.value = _dsp.value.copy(stereoBalance = v); dspEngine.setStereoBalance(v); saveDsp() }
    fun setPlaybackSpeed(speed: Float) { _dsp.value = _dsp.value.copy(speed = speed.coerceIn(0.5f, 2.0f)); applyPlaybackSpeedAndPitch(); saveDsp() }
    fun setPitchSemitones(semitones: Int) { _dsp.value = _dsp.value.copy(pitchSemitones = semitones.coerceIn(-12, 12)); applyPlaybackSpeedAndPitch(); saveDsp() }
    fun setCrossfadeSec(sec: Int) { _dsp.value = _dsp.value.copy(crossfadeSec = sec.coerceIn(0, 10)); saveDsp() }
    fun setSkipIntervalSec(sec: Int) { _dsp.value = _dsp.value.copy(skipIntervalSec = sec.coerceIn(5, 60)); saveDsp() }

    private fun applyPlaybackSpeedAndPitch() {
        val d = _dsp.value
        val pitchFactor = 2.0.pow(d.pitchSemitones / 12.0).toFloat().coerceIn(0.5f, 2.0f)
        exoPlayer?.playbackParameters = PlaybackParameters(d.speed, pitchFactor)
    }

    // Favorites & Playlists
    fun toggleFavorite(track: AudioTrackItem) {
        val key = track.uri.toString()
        val copy = _favorites.value.toMutableSet()
        if (copy.contains(key)) copy.remove(key) else copy.add(key)
        _favorites.value = copy
        prefs.edit().putStringSet("favs", copy).apply()
    }

    fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val copy = _playlists.value.toMutableMap()
        if (!copy.containsKey(clean)) {
            copy[clean] = emptyList()
            _playlists.value = copy
            persistPlaylists(copy)
            _toastMsg.value = "📂 Playlist \"$clean\" created"
        }
    }

    fun addTracksToPlaylist(playlistName: String, tracks: List<AudioTrackItem>) {
        if (tracks.isEmpty()) return
        val copy = _playlists.value.toMutableMap()
        val list = copy[playlistName]?.toMutableList() ?: mutableListOf()
        tracks.forEach { t -> if (!list.contains(t.uri.toString())) list.add(t.uri.toString()) }
        copy[playlistName] = list
        _playlists.value = copy
        persistPlaylists(copy)
        _toastMsg.value = "✅ Added ${tracks.size} track(s) to \"$playlistName\""
    }

    fun deletePlaylist(name: String) {
        val copy = _playlists.value.toMutableMap()
        copy.remove(name)
        _playlists.value = copy
        persistPlaylists(copy)
    }

    fun saveLyricsForCurrentTrack(rawText: String) {
        val track = _playback.value.currentTrack ?: return
        prefs.edit().putString("lrc_${track.uri.toString().hashCode()}", rawText).apply()
        _lyrics.value = LrcParser.parse(rawText)
        _toastMsg.value = "📝 Lyrics saved"
    }

    private fun loadSavedLyricsFor(track: AudioTrackItem) {
        val saved = prefs.getString("lrc_${track.uri.toString().hashCode()}", "") ?: ""
        if (saved.isNotBlank()) {
            _lyrics.value = LrcParser.parse(saved)
            return
        }
        viewModelScope.launch {
            val autoLrc = withContext(Dispatchers.IO) {
                try {
                    if (track.folderPath.isNotBlank()) {
                        val dir = File(track.folderPath)
                        if (dir.exists() && dir.isDirectory) {
                            val cleanTitle = track.title.substringBeforeLast('.')
                            val candidates = listOf(
                                File(dir, "$cleanTitle.lrc"),
                                File(dir, "${track.title}.lrc"),
                                File(dir, "${track.artist} - $cleanTitle.lrc")
                            )
                            candidates.firstOrNull { it.exists() && it.canRead() }?.readText(Charsets.UTF_8)
                        } else null
                    } else null
                } catch (_: Exception) { null }
            }
            val finalLyrics = if (!autoLrc.isNullOrBlank()) {
                autoLrc
            } else {
                withContext(Dispatchers.IO) {
                    MusicLibraryScanner.extractEmbeddedLyrics(getApplication(), track.uri)
                }
            }
            _lyrics.value = if (!finalLyrics.isNullOrBlank()) LrcParser.parse(finalLyrics) else emptyList()
        }
    }

    private fun loadBookmarksFor(track: AudioTrackItem) {
        val raw = prefs.getString("bm_${track.uri.toString().hashCode()}", null)
        if (raw == null) { _bookmarks.value = emptyList(); return }
        _bookmarks.value = try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                AudioBookmark(o.getLong("id"), o.getLong("pos"), o.getString("note"))
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun persistBookmarks(track: AudioTrackItem, list: List<AudioBookmark>) {
        val arr = JSONArray()
        list.forEach { bm -> arr.put(JSONObject().put("id", bm.id).put("pos", bm.positionMs).put("note", bm.note)) }
        prefs.edit().putString("bm_${track.uri.toString().hashCode()}", arr.toString()).apply()
    }

    private fun recordPlayStats(uriKey: String) {
        val counts = _playCounts.value.toMutableMap()
        counts[uriKey] = (counts[uriKey] ?: 0) + 1
        _playCounts.value = counts
        val obj = JSONObject(); counts.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("play_counts", obj.toString()).apply()

        val recent = (listOf(uriKey) + _recentlyPlayed.value.filterNot { it == uriKey }).take(40)
        _recentlyPlayed.value = recent
        val arr = JSONArray(); recent.forEach { arr.put(it) }
        prefs.edit().putString("recently_played", arr.toString()).apply()
    }

    fun clearToast() { _toastMsg.value = null }

    private fun rampVolume(from: Float, to: Float, durationMs: Long, onDone: (() -> Unit)? = null) {
        fadeJob?.cancel()
        fadeJob = viewModelScope.launch {
            val steps = 16
            val stepDelay = (durationMs / steps).coerceAtLeast(15L)
            for (i in 1..steps) {
                exoPlayer?.volume = (from + (to - from) * (i / steps.toFloat())).coerceIn(0f, 1f)
                delay(stepDelay)
            }
            onDone?.invoke()
        }
    }

    private fun startPositionAndVisualizerLoop() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            var phase = 0.0
            while (true) {
                delay(140L)
                val p = exoPlayer
                if (p != null) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.coerceAtLeast(_playback.value.durationMs).coerceAtLeast(0L)
                    val st = _playback.value
                    if (st.pointAMs != null && st.pointBMs != null && p.isPlaying && pos >= st.pointBMs) {
                        p.seekTo(st.pointAMs)
                    }
                    _playback.value = st.copy(positionMs = pos, durationMs = dur, isPlaying = p.isPlaying)
                    val xfSec = _dsp.value.crossfadeSec
                    if (p.isPlaying && xfSec > 0 && !crossfadeActive && st.pointAMs == null &&
                        st.repeatMode != MusicRepeatMode.ONE && dur > (xfSec * 1000L + 4000L)
                    ) {
                        val remaining = dur - pos
                        if (remaining in 400L..(xfSec * 1000L) && p.hasNextMediaItem()) {
                            val nextIdx = p.nextMediaItemIndex
                            val q = _queue.value
                            if (nextIdx in q.indices) {
                                triggerDualDeckCrossfade(p, q[nextIdx], nextIdx, remaining.coerceAtLeast(800L))
                            }
                        }
                    }

                    if (p.isPlaying) {
                        val fft = liveFftBars
                        if (fft != null && fft.size == 24) {
                            _visualizerBars.value = fft
                        } else {
                            phase += 0.42
                            val d = _dsp.value
                            val bassBoostFactor = 1f + (d.xBass / 1500f)
                            _visualizerBars.value = List(24) { i ->
                                val eqIdx = (i * 19) / 23
                                val eqFactor = ((d.bandGainsDb[eqIdx] + 12f) / 24f).coerceIn(0.25f, 1.35f)
                                val wave = abs(sin(phase + i * 0.55) * 0.55 + sin(phase * 1.7 - i * 0.35) * 0.35)
                                (0.14f + (wave.toFloat() * 0.78f * eqFactor * (if (i < 6) bassBoostFactor else 1f))).coerceIn(0.1f, 1f)
                            }
                        }
                        if ((pos / 1000L) % 4L == 0L) {
                            savePlaybackSession()
                        }
                    } else {
                        _visualizerBars.value = _visualizerBars.value.map { (it * 0.82f).coerceAtLeast(0.08f) }
                    }
                }
            }
        }
    }

    private fun loadSortOrder(): MusicSortOrder {
        val ord = prefs.getInt("sort_order", 0).coerceIn(0, MusicSortOrder.entries.lastIndex)
        return MusicSortOrder.entries[ord]
    }

    private fun loadFavorites(): Set<String> = prefs.getStringSet("favs", emptySet())?.toSet() ?: emptySet()

    private fun loadPlaylists(): Map<String, List<String>> {
        val raw = prefs.getString("playlists_json", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, List<String>>()
            obj.keys().forEach { k ->
                val arr = obj.getJSONArray(k)
                map[k] = List(arr.length()) { arr.getString(it) }
            }
            map
        } catch (_: Exception) { emptyMap() }
    }

    private fun persistPlaylists(map: Map<String, List<String>>) {
        val obj = JSONObject()
        map.forEach { (k, list) ->
            val arr = JSONArray(); list.forEach { arr.put(it) }
            obj.put(k, arr)
        }
        prefs.edit().putString("playlists_json", obj.toString()).apply()
    }

    private fun loadCustomPresets(): Map<String, List<Float>> {
        val raw = prefs.getString("custom_presets_json", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, List<Float>>()
            obj.keys().forEach { k ->
                val list = obj.getString(k).split(",").mapNotNull { it.toFloatOrNull() }
                if (list.size == 20) map[k] = list
            }
            map
        } catch (_: Exception) { emptyMap() }
    }

    private fun loadPerSongEq(): Map<String, Int> {
        val raw = prefs.getString("per_song_eq", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, Int>()
            obj.keys().forEach { k -> map[k] = obj.getInt(k) }
            map
        } catch (_: Exception) { emptyMap() }
    }

    private fun loadPlayCounts(): Map<String, Int> {
        val raw = prefs.getString("play_counts", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, Int>()
            obj.keys().forEach { k -> map[k] = obj.getInt(k) }
            map
        } catch (_: Exception) { emptyMap() }
    }

    private fun loadRecentlyPlayed(): List<String> {
        val raw = prefs.getString("recently_played", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (_: Exception) { emptyList() }
    }

    private fun saveDsp() {
        val d = _dsp.value
        prefs.edit()
            .putBoolean("dsp_master", d.masterEnabled)
            .putInt("dsp_preset", d.presetIndex)
            .putFloat("dsp_preamp", d.preampDb)
            .putFloat("dsp_tbass", d.toneBassDb)
            .putFloat("dsp_ttreble", d.toneTrebleDb)
            .putString("dsp_bands", d.bandGainsDb.joinToString(","))
            .putInt("dsp_xbass", d.xBass)
            .putInt("dsp_xwide", d.xWide)
            .putInt("dsp_cryst", d.crystalizer)
            .putBoolean("dsp_agc", d.agcEnabled)
            .putInt("dsp_loud", d.loudnessMb)
            .putInt("dsp_reverb", d.reverb.ordinal)
            .putFloat("dsp_bal", d.stereoBalance)
            .putFloat("dsp_speed", d.speed)
            .putInt("dsp_pitch", d.pitchSemitones)
            .putInt("dsp_xfade", d.crossfadeSec)
            .putInt("dsp_skip", d.skipIntervalSec)
            .putBoolean("dsp_skip_silence", d.skipSilence)
            .putBoolean("dsp_replay_gain", d.replayGainEnabled)
            .apply()
    }

    private fun restoreSavedDsp() {
        val bands = prefs.getString("dsp_bands", null)?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 20 }
            ?: List(20) { 0f }
        val reverbOrd = prefs.getInt("dsp_reverb", 0).coerceIn(0, ReverbRoom.entries.lastIndex)
        val r = MusicDspState(
            masterEnabled = prefs.getBoolean("dsp_master", true),
            presetIndex = prefs.getInt("dsp_preset", 0).coerceIn(0, JetAudioPresets.all32.lastIndex),
            preampDb = prefs.getFloat("dsp_preamp", 0f),
            toneBassDb = prefs.getFloat("dsp_tbass", 0f),
            toneTrebleDb = prefs.getFloat("dsp_ttreble", 0f),
            bandGainsDb = bands,
            xBass = prefs.getInt("dsp_xbass", 0),
            xWide = prefs.getInt("dsp_xwide", 0),
            crystalizer = prefs.getInt("dsp_cryst", 0),
            agcEnabled = prefs.getBoolean("dsp_agc", false),
            loudnessMb = prefs.getInt("dsp_loud", 0),
            reverb = ReverbRoom.entries[reverbOrd],
            stereoBalance = prefs.getFloat("dsp_bal", 0f),
            speed = prefs.getFloat("dsp_speed", 1.0f),
            pitchSemitones = prefs.getInt("dsp_pitch", 0),
            crossfadeSec = prefs.getInt("dsp_xfade", 0),
            skipIntervalSec = prefs.getInt("dsp_skip", 10),
            skipSilence = prefs.getBoolean("dsp_skip_silence", false),
            replayGainEnabled = prefs.getBoolean("dsp_replay_gain", true)
        )
        _dsp.value = r
        dspEngine.setMasterEnabled(r.masterEnabled)
        dspEngine.setPreampDb(r.preampDb)
        dspEngine.setToneBass(r.toneBassDb)
        dspEngine.setToneTreble(r.toneTrebleDb)
        dspEngine.setAllBandGains(r.bandGainsDb)
        dspEngine.setXBass(r.xBass)
        dspEngine.setXWide(r.xWide)
        dspEngine.setCrystalizer(r.crystalizer)
        dspEngine.setAgcEnabled(r.agcEnabled)
        dspEngine.setLoudnessBoost(r.loudnessMb)
        dspEngine.setReverb(r.reverb)
        dspEngine.setStereoBalance(r.stereoBalance)
        applyPlaybackSpeedAndPitch()
    }

    // ═══ Sonic Ultra v2 Methods: Blacklist, Min Duration, Auto-EQ by Route, M3U, Resume, Real FFT ═══
    fun filteredLibrary(raw: List<AudioTrackItem>): List<AudioTrackItem> {
        val blocked = _blacklistedFolders.value
        val minMs = _minDurationSec.value * 1000L
        return raw.filter { t ->
            !blocked.contains(t.folderName) && (minMs <= 0L || t.durationMs >= minMs || t.folderName == "Direct Files")
        }
    }

    fun allLibraryFolders(): List<String> = _library.value.map { it.folderName }.distinct().sorted()

    fun toggleFolderBlacklist(folderName: String) {
        val next = _blacklistedFolders.value.toMutableSet()
        if (next.contains(folderName)) next.remove(folderName) else next.add(folderName)
        _blacklistedFolders.value = next
        prefs.edit().putStringSet("blacklisted_folders", next).apply()
    }

    fun setMinDurationSec(sec: Int) {
        val safe = sec.coerceIn(0, 300)
        _minDurationSec.value = safe
        prefs.edit().putInt("min_duration_sec", safe).apply()
    }

    fun setAutoEqByRoute(enabled: Boolean) {
        _autoEqByRoute.value = enabled
        prefs.edit().putBoolean("auto_eq_by_route", enabled).apply()
        if (enabled) applyRouteEqPresetIfConfigured(_activeOutputRoute.value)
    }

    fun bindCurrentPresetToActiveRoute() {
        val route = _activeOutputRoute.value
        val presetIdx = _dsp.value.presetIndex
        val map = _routeEqPresets.value.toMutableMap()
        map[route.code] = presetIdx
        _routeEqPresets.value = map
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("route_eq_presets", obj.toString()).apply()
        _toastMsg.value = "🎛️ Bound '${JetAudioPresets.all32[presetIdx].name}' to ${route.label}"
    }

    private fun loadRouteEqPresets(): Map<String, Int> {
        val raw = prefs.getString("route_eq_presets", null) ?: return mapOf(
            AudioOutputRoute.SPEAKER.code to 24,
            AudioOutputRoute.WIRED.code to 23,
            AudioOutputRoute.BLUETOOTH.code to 6
        )
        return try {
            val obj = JSONObject(raw)
            val res = mutableMapOf<String, Int>()
            obj.keys().forEach { k -> res[k] = obj.getInt(k) }
            res
        } catch (_: Exception) { emptyMap() }
    }

    private fun detectCurrentOutputRoute(): AudioOutputRoute {
        val devices = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: return AudioOutputRoute.SPEAKER
        if (devices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }) return AudioOutputRoute.BLUETOOTH
        if (devices.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE
            }) return AudioOutputRoute.WIRED
        return AudioOutputRoute.SPEAKER
    }

    private fun applyRouteEqPresetIfConfigured(route: AudioOutputRoute) {
        if (!_autoEqByRoute.value) return
        val presetIdx = _routeEqPresets.value[route.code] ?: return
        if (presetIdx in JetAudioPresets.all32.indices) {
            applyEqPreset(presetIdx, silent = true)
        }
    }

    private fun registerAudioOutputObserver() {
        _activeOutputRoute.value = detectCurrentOutputRoute()
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                val prev = _activeOutputRoute.value
                val next = detectCurrentOutputRoute()
                if (next != prev) {
                    _activeOutputRoute.value = next
                    applyRouteEqPresetIfConfigured(next)
                }
                if (_autoPlayOnConnect.value &&
                    (next == AudioOutputRoute.BLUETOOTH || next == AudioOutputRoute.WIRED) &&
                    prev == AudioOutputRoute.SPEAKER &&
                    !_playback.value.isPlaying
                ) {
                    val p = exoPlayer
                    if (p != null && p.mediaItemCount > 0) {
                        p.play()
                        rampVolume(0.05f, currentTargetVolume(), 600L)
                        _toastMsg.value = "🎧 Auto-resumed on ${next.label}"
                    }
                }
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val next = detectCurrentOutputRoute()
                if (next != _activeOutputRoute.value) {
                    _activeOutputRoute.value = next
                    applyRouteEqPresetIfConfigured(next)
                }
            }
        }
        audioDeviceCallback = cb
        runCatching { audioManager?.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) }
    }

    private fun attachHardwareVisualizer(audioSessionId: Int) {
        runCatching { hardwareVisualizer?.release() }
        crossfadeJob?.cancel()
        runCatching { crossfadeDeck?.release() }
        crossfadeDeck = null
        hardwareVisualizer = null
        liveFftBars = null
        if (audioSessionId <= 0) return
        runCatching {
            val vis = Visualizer(audioSessionId).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft == null || fft.size < 48) return
                        val bins = List(24) { i ->
                            val idx = (i + 1) * 2
                            if (idx + 1 < fft.size) {
                                val r = fft[idx].toFloat()
                                val im = fft[idx + 1].toFloat()
                                val mag = sqrt(r * r + im * im) / 48f
                                (0.10f + mag).coerceIn(0.10f, 1.0f)
                            } else 0.10f
                        }
                        liveFftBars = bins
                    }
                }, Visualizer.getMaxCaptureRate() / 2, false, true)
                enabled = true
            }
            hardwareVisualizer = vis
        }
    }

    fun exportPlaylistToM3u(playlistName: String): String {
        val uris = _playlists.value[playlistName].orEmpty()
        val libMap = _library.value.associateBy { it.uri.toString() }
        val sb = StringBuilder()
        sb.appendLine("#EXTM3U")
        uris.forEach { u ->
            val t = libMap[u]
            if (t != null) {
                val sec = (t.durationMs / 1000L).coerceAtLeast(0L)
                sb.appendLine("#EXTINF:$sec,${t.artist} - ${t.title}")
                sb.appendLine("${t.uri}")
            } else {
                sb.appendLine(u)
            }
        }
        return sb.toString()
    }

    fun importM3uPlaylist(playlistName: String, rawM3u: String) {
        val cleanName = playlistName.trim().removeSuffix(".m3u").removeSuffix(".m3u8").ifBlank { "Imported Playlist" }
        val lib = _library.value
        val matched = mutableListOf<String>()
        rawM3u.lines().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val byUri = lib.find { it.uri.toString() == line }
            val byName = byUri ?: lib.find { line.endsWith(it.title, ignoreCase = true) || line.contains(it.title, ignoreCase = true) }
            if (byName != null) matched.add(byName.uri.toString())
        }
        if (matched.isEmpty()) {
            _toastMsg.value = "No matching tracks from library found in M3U"
            return
        }
        val copy = _playlists.value.toMutableMap()
        copy[cleanName] = matched.distinct()
        _playlists.value = copy
        persistPlaylists(copy)
        _toastMsg.value = "📥 Imported '$cleanName' (${matched.distinct().size} tracks)"
    }

    private fun savePlaybackSession() {
        val st = _playback.value
        val cur = st.currentTrack ?: return
        val q = _queue.value
        val curIdx = q.indexOfFirst { it.uri == cur.uri }.coerceAtLeast(0)
        val arr = JSONArray()
        q.take(200).forEach { arr.put(it.uri.toString()) }
        val ed = prefs.edit()
            .putString("last_queue_uris", arr.toString())
            .putInt("last_queue_index", curIdx)
            .putLong("last_position_ms", st.positionMs)
        if (cur.durationMs >= 15L * 60_000L) {
            ed.putLong("podcast_pos_${cur.uri.toString().hashCode()}", st.positionMs)
        }
        ed.apply()
    }

    private fun restorePlaybackSessionIfNeeded(libraryList: List<AudioTrackItem>) {
        if (sessionRestored || _playback.value.currentTrack != null || libraryList.isEmpty()) return
        sessionRestored = true
        val rawArr = prefs.getString("last_queue_uris", null) ?: return
        val savedIdx = prefs.getInt("last_queue_index", 0)
        val savedPos = prefs.getLong("last_position_ms", 0L)
        try {
            val arr = JSONArray(rawArr)
            val libMap = libraryList.associateBy { it.uri.toString() }
            val restoredQueue = mutableListOf<AudioTrackItem>()
            for (i in 0 until arr.length()) {
                libMap[arr.getString(i)]?.let { restoredQueue.add(it) }
            }
            if (restoredQueue.isEmpty()) return
            val safeIdx = savedIdx.coerceIn(0, restoredQueue.lastIndex)
            val slot = _playback.value.activeQueueSlot
            multiQueues[slot] = restoredQueue.toMutableList()
            multiQueueIndices[slot] = safeIdx
            _queue.value = restoredQueue

            val p = ensurePlayerReady()
            if (p.mediaItemCount == 0) {
                p.setMediaItems(restoredQueue.map { toMediaItem(it) }, safeIdx, savedPos.coerceAtLeast(0L))
                p.prepare()
                p.playWhenReady = false
            }
            val track = restoredQueue[safeIdx]
            _playback.value = _playback.value.copy(
                currentTrack = track,
                positionMs = savedPos.coerceAtLeast(0L),
                durationMs = track.durationMs,
                isPlaying = p.isPlaying
            )
            loadSavedLyricsFor(track)
            loadBookmarksFor(track)
            viewModelScope.launch {
                val bmp = withContext(Dispatchers.IO) { MusicLibraryScanner.loadAlbumArt(getApplication(), track.uri) }
                _playback.value = _playback.value.copy(currentAlbumArt = bmp)
            }
        } catch (_: Exception) {
        }
    }

    // ═══ Sonic Ultra v3 (Audiophile): Skip Silence, ReplayGain, Auto-Play on Connect, Widget Sync & Safe Delete ═══
    @OptIn(UnstableApi::class)
    private fun applySkipSilenceToPlayer(player: ExoPlayer?, enabled: Boolean) {
        try {
            player?.skipSilenceEnabled = enabled
        } catch (_: Exception) {
        }
    }

    fun setSkipSilence(enabled: Boolean) {
        _dsp.value = _dsp.value.copy(skipSilence = enabled)
        applySkipSilenceToPlayer(exoPlayer, enabled)
        saveDsp()
        _toastMsg.value = if (enabled) "⏩ Skip Silence enabled" else "Skip Silence off"
    }

    fun setReplayGainEnabled(enabled: Boolean) {
        _dsp.value = _dsp.value.copy(replayGainEnabled = enabled)
        saveDsp()
        applyReplayGainVolume()
        _toastMsg.value = if (enabled) "⚖️ ReplayGain normalization enabled" else "ReplayGain off"
    }

    private fun currentTargetVolume(): Float {
        if (!_dsp.value.replayGainEnabled) return 1f
        val rgDb = _activeReplayGainDb.value ?: return 1f
        val linear = Math.pow(10.0, (rgDb.coerceIn(-12f, 0f) / 20.0)).toFloat()
        return linear.coerceIn(0.25f, 1f)
    }

    private fun applyReplayGainVolume() {
        try {
            exoPlayer?.volume = currentTargetVolume()
        } catch (_: Exception) {
        }
    }

    fun setAutoPlayOnConnect(enabled: Boolean) {
        _autoPlayOnConnect.value = enabled
        prefs.edit().putBoolean("auto_play_connect", enabled).apply()
        _toastMsg.value = if (enabled) "🎧 Auto-Play on Bluetooth/Headset enabled" else "Auto-Play on connect off"
    }

    private fun refreshMusicWidget() {
        val st = _playback.value
        val t = st.currentTrack
        viewModelScope.launch(Dispatchers.IO) {
            ZurvanMusicWidget.saveAndRefresh(
                context = getApplication(),
                title = t?.title ?: "Zurvan Sonic Ultra",
                artist = t?.artist ?: "Tap to open Music Player",
                isPlaying = st.isPlaying,
                formatBadge = t?.formatBadge ?: ""
            )
        }
    }

    fun removeDeletedTrack(track: AudioTrackItem) {
        val uriStr = track.uri.toString()
        val updatedLib = _library.value.filterNot { it.uri.toString() == uriStr }
        _library.value = updatedLib
        viewModelScope.launch(Dispatchers.IO) {
            MusicLibraryScanner.saveCache(getApplication(), updatedLib)
        }
        val curQueue = _queue.value.toMutableList()
        val removedIdx = curQueue.indexOfFirst { it.uri.toString() == uriStr }
        if (removedIdx >= 0) {
            curQueue.removeAt(removedIdx)
            _queue.value = curQueue
            multiQueues[_playback.value.activeQueueSlot] = curQueue
            try {
                exoPlayer?.removeMediaItem(removedIdx)
            } catch (_: Exception) {
            }
            if (curQueue.isEmpty()) {
                _playback.value = _playback.value.copy(currentTrack = null, currentAlbumArt = null, isPlaying = false)
            }
        }
        for (slot in multiQueues.indices) {
            multiQueues[slot].removeAll { it.uri.toString() == uriStr }
        }
        refreshMusicWidget()
        _toastMsg.value = "🗑 Deleted: ${track.title}"
    }

    // ═══ Sonic Ultra v4 (Master): True Dual-Deck Overlapping Crossfade & Dedicated Random Play ═══
    private fun triggerDualDeckCrossfade(
        primary: ExoPlayer,
        nextTrack: AudioTrackItem,
        nextIndex: Int,
        durationMs: Long
    ) {
        if (crossfadeActive) return
        crossfadeActive = true
        crossfadeJob?.cancel()
        crossfadeJob = viewModelScope.launch {
            try {
                val deck = crossfadeDeck ?: ExoPlayer.Builder(getApplication()).build().also { crossfadeDeck = it }
                deck.setMediaItem(MediaItem.fromUri(nextTrack.uri))
                deck.volume = 0f
                deck.prepare()
                deck.play()

                val targetVol = currentTargetVolume()
                val steps = 20
                val stepMs = (durationMs / steps).coerceAtLeast(30L)
                for (i in 1..steps) {
                    if (!primary.isPlaying) break
                    val frac = i / steps.toFloat()
                    primary.volume = (targetVol * (1f - frac)).coerceIn(0f, 1f)
                    deck.volume = (targetVol * frac).coerceIn(0f, 1f)
                    delay(stepMs)
                }

                val handoffPos = deck.currentPosition.coerceAtLeast(0L)
                deck.pause()
                deck.clearMediaItems()
                primary.seekTo(nextIndex, handoffPos)
                primary.volume = currentTargetVolume()
            } catch (_: Exception) {
                try { primary.volume = currentTargetVolume() } catch (_: Exception) {}
            } finally {
                crossfadeActive = false
            }
        }
    }

    fun playShuffledMix(tracks: List<AudioTrackItem>, label: String = "All Music") {
        val pool = tracks.ifEmpty { filteredLibrary(_library.value) }
        if (pool.isEmpty()) {
            _toastMsg.value = "No tracks available to shuffle"
            return
        }
        val randomized = pool.shuffled()
        val p = ensurePlayerReady()
        p.shuffleModeEnabled = true
        _playback.value = _playback.value.copy(shuffleEnabled = true)
        playQueue(randomized, 0)
        _toastMsg.value = "🔀 Random Play: ${randomized.size} tracks ($label)"
    }

    fun reshuffleActiveQueue() {
        val cur = _playback.value.currentTrack
        val q = _queue.value
        if (q.size < 2) {
            playShuffledMix(filteredLibrary(_library.value), "All Music")
            return
        }
        val others = q.filterNot { it.uri == cur?.uri }.shuffled()
        val newList = if (cur != null) listOf(cur) + others else others
        _queue.value = newList
        multiQueues[_playback.value.activeQueueSlot] = newList.toMutableList()
        val p = exoPlayer ?: return
        val curPos = p.currentPosition
        val wasPlaying = p.isPlaying
        p.setMediaItems(newList.map { toMediaItem(it) }, 0, curPos)
        p.prepare()
        if (wasPlaying) p.play()
        _toastMsg.value = "🎲 Queue re-shuffled (${newList.size} tracks)"
    }

    override fun onCleared() {
        savePlaybackSession()
        super.onCleared()
        tickerJob?.cancel(); sleepJob?.cancel(); fadeJob?.cancel()
        sensorManager?.unregisterListener(this)
        audioDeviceCallback?.let { runCatching { audioManager?.unregisterAudioDeviceCallback(it) } }
        runCatching { hardwareVisualizer?.release() }
        mediaStoreObserver?.let {
            try { getApplication<Application>().contentResolver.unregisterContentObserver(it) } catch (_: Exception) {}
        }
        dspEngine.release()
    }
}
