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
    val skipIntervalSec: Int = 10     // 5, 10, 15, 30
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
    val activeQueueSlot: Int = 0      // 0=اصلی, 1=تمرکز, 2=مسیر/ورزش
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

    private var tickerJob: Job? = null
    private var sleepJob: Job? = null
    private var fadeJob: Job? = null
    private var mediaStoreObserver: ContentObserver? = null

    init {
        ensurePlayerReady()
        restoreSavedDsp()
        loadCachedAndAutoSyncLibrary()
        registerMediaStoreAutoObserver()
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
                _library.value = applyTagOverrides(cached)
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
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playback.value = _playback.value.copy(isPlaying = isPlaying)
                if (isPlaying) {
                    val sid = player.audioSessionId
                    if (sid > 0) dspEngine.attachToSession(sid)
                    bindMediaSessionService()
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) dspEngine.attachToSession(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val st = _playback.value
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && st.sleepSongsRemaining > 0) {
                    val nextRem = st.sleepSongsRemaining - 1
                    _playback.value = st.copy(sleepSongsRemaining = nextRem)
                    if (nextRem == 0) {
                        player.pause()
                        _toastMsg.value = "🌙 تعداد آهنگ تایمر خواب تمام شد و پخش متوقف شد"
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
            val directFiles = _library.value.filter { it.folderName == "فایل‌های مستقیم" }
            val merged = applyTagOverrides((scanned + directFiles).distinctBy { it.uri.toString() })
            _library.value = merged
            withContext(Dispatchers.IO) { MusicLibraryScanner.saveCache(getApplication(), merged) }
            _isScanning.value = false
            if (!silent) {
                _toastMsg.value = if (merged.isEmpty()) {
                    "فایل صوتی یافت نشد — از «+ انتخاب فایل» مستقیم موزیک باز کنید"
                } else {
                    "🎵 ${merged.size} فایل صوتی ذخیره شد (دیگر نیازی به اسکن مجدد نیست)"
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
            _toastMsg.value = "🎧 ${imported.size} فایل صوتی ذخیره و پخش شد"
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
        val names = listOf("اصلی", "تمرکز", "مسیر/ورزش")
        _toastMsg.value = "🎶 صف فعال: ${names[safe]}"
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
        _toastMsg.value = "⏭️ «${track.title}» بلافاصله بعد از این آهنگ پخش می‌شود"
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
        _toastMsg.value = "➕ ${tracks.size} آهنگ به انتهای صف اضافه شد"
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

    fun playQueue(tracks: List<AudioTrackItem>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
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
                _toastMsg.value = "🔁 نقطه A ثبت شد — دوباره بزنید تا نقطه B قفل شود"
            }
            st.pointBMs == null -> {
                val a = st.pointAMs
                val b = if (pos > a + 500L) pos else (a + 3000L)
                _playback.value = st.copy(pointBMs = b)
                seekTo(a)
                _toastMsg.value = "🔁 تکرار A↔B فعال شد"
            }
            else -> {
                _playback.value = st.copy(pointAMs = null, pointBMs = null)
                _toastMsg.value = "تکرار A↔B خاموش شد"
            }
        }
    }

    // Dual Sleep Timer (By Minutes up to 24h OR By N Songs)
    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _playback.value = _playback.value.copy(sleepRemainingSec = 0)
            _toastMsg.value = "تایمر خواب زمانی خاموش شد"
            return
        }
        val totalSec = minutes.coerceAtMost(1440) * 60
        _playback.value = _playback.value.copy(sleepRemainingSec = totalSec, sleepSongsRemaining = 0)
        _toastMsg.value = "🌙 تایمر خواب برای $minutes دقیقه تنظیم شد"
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
            _toastMsg.value = "🌙 تایمر خواب به پایان رسید و پخش متوقف شد"
        }
    }

    fun setSleepAfterSongs(count: Int) {
        sleepJob?.cancel()
        val safe = count.coerceAtLeast(0)
        _playback.value = _playback.value.copy(sleepSongsRemaining = safe, sleepRemainingSec = 0)
        _toastMsg.value = if (safe == 0) "توقف پس از آهنگ خاموش شد" else "🌙 پخش پس از اتمام $safe آهنگ متوقف می‌شود"
    }

    fun setKeepScreenOn(enabled: Boolean) {
        _playback.value = _playback.value.copy(keepScreenOn = enabled)
        _toastMsg.value = if (enabled) "☀️ صفحه هنگام پخش روشن می‌ماند" else "خاموش شدن خودکار صفحه فعال شد"
    }

    fun setShakeToNext(enabled: Boolean) {
        _playback.value = _playback.value.copy(shakeToNext = enabled)
        if (enabled) {
            sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
            _toastMsg.value = "📳 تکان دادن گوشی برای آهنگ بعدی فعال شد"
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
        val list = _bookmarks.value + AudioBookmark(positionMs = pos, note = note.ifBlank { "نشانک زمانی" }.trim())
        _bookmarks.value = list.sortedBy { it.positionMs }
        persistBookmarks(track, _bookmarks.value)
        _toastMsg.value = "🔖 نشانک در این لحظه ثبت شد"
    }

    fun deleteBookmark(bm: AudioBookmark) {
        val track = _playback.value.currentTrack ?: return
        val list = _bookmarks.value.filterNot { it.id == bm.id }
        _bookmarks.value = list
        persistBookmarks(track, list)
    }

    // In-App Tag Editor (Title / Artist / Album persistent override)
    fun updateTrackTags(track: AudioTrackItem, newTitle: String, newArtist: String, newAlbum: String) {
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
        }
        viewModelScope.launch(Dispatchers.IO) { MusicLibraryScanner.saveCache(getApplication(), _library.value) }
        _toastMsg.value = "🏷️ تگ‌های آهنگ ذخیره شد"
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
        if (!silent) _toastMsg.value = "🎛️ پریست «${preset.name}» فعال شد"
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
        _toastMsg.value = "💾 پریست شخصی «$clean» ذخیره شد"
    }

    fun applyCustomPreset(name: String) {
        val gains = _customPresets.value[name] ?: return
        _dsp.value = _dsp.value.copy(bandGainsDb = gains)
        dspEngine.setAllBandGains(gains)
        saveDsp()
        _toastMsg.value = "🎛️ پریست شخصی «$name» اعمال شد"
    }

    fun lockCurrentPresetForCurrentSong() {
        val track = _playback.value.currentTrack ?: return
        val copy = _perSongEqMap.value.toMutableMap()
        copy[track.uri.toString()] = _dsp.value.presetIndex
        _perSongEqMap.value = copy
        val obj = JSONObject()
        copy.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("per_song_eq", obj.toString()).apply()
        _toastMsg.value = "🔒 پریست «${JetAudioPresets.all32[_dsp.value.presetIndex].name}» برای این آهنگ قفل شد"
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
            _toastMsg.value = "📂 پلی‌لیست «$clean» ساخته شد"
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
        _toastMsg.value = "✅ ${tracks.size} آهنگ به پلی‌لیست «$playlistName» اضافه شد"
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
        _toastMsg.value = "📝 متن آهنگ ذخیره شد"
    }

    private fun loadSavedLyricsFor(track: AudioTrackItem) {
        val raw = prefs.getString("lrc_${track.uri.toString().hashCode()}", "") ?: ""
        _lyrics.value = LrcParser.parse(raw)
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

                    if (p.isPlaying) {
                        phase += 0.42
                        val d = _dsp.value
                        val bassBoostFactor = 1f + (d.xBass / 1500f)
                        _visualizerBars.value = List(24) { i ->
                            val eqIdx = (i * 19) / 23
                            val eqFactor = ((d.bandGainsDb[eqIdx] + 12f) / 24f).coerceIn(0.25f, 1.35f)
                            val wave = abs(sin(phase + i * 0.55) * 0.55 + sin(phase * 1.7 - i * 0.35) * 0.35)
                            (0.14f + (wave.toFloat() * 0.78f * eqFactor * (if (i < 6) bassBoostFactor else 1f))).coerceIn(0.1f, 1f)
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
            skipIntervalSec = prefs.getInt("dsp_skip", 10)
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

    override fun onCleared() {
        super.onCleared()
        tickerJob?.cancel(); sleepJob?.cancel(); fadeJob?.cancel()
        sensorManager?.unregisterListener(this)
        mediaStoreObserver?.let {
            try { getApplication<Application>().contentResolver.unregisterContentObserver(it) } catch (_: Exception) {}
        }
        dspEngine.release()
    }
}
