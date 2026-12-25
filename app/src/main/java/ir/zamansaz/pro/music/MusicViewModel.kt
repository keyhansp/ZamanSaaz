package ir.zamansaz.pro.music

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class MusicDspState(
    val masterEnabled: Boolean = true,
    val presetIndex: Int = 0,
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
    val shakeToNext: Boolean = false
)

class MusicViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {

    private val prefs = application.getSharedPreferences("zamansaz_sonic_music", Context.MODE_PRIVATE)
    private val dspEngine = JetAudioDspEngine()
    private var exoPlayer: ExoPlayer? = null
    private var mediaControllerFutureStarted = false

    private val sensorManager = application.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var lastShakeTime = 0L

    private val _library = MutableStateFlow<List<AudioTrackItem>>(emptyList())
    val library: StateFlow<List<AudioTrackItem>> = _library.asStateFlow()

    private val _queue = MutableStateFlow<List<AudioTrackItem>>(emptyList())
    val queue: StateFlow<List<AudioTrackItem>> = _queue.asStateFlow()

    private val _playback = MutableStateFlow(MusicPlaybackState())
    val playback: StateFlow<MusicPlaybackState> = _playback.asStateFlow()

    private val _dsp = MutableStateFlow(MusicDspState())
    val dsp: StateFlow<MusicDspState> = _dsp.asStateFlow()

    private val _favorites = MutableStateFlow<Set<String>>(loadFavorites())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _playlists = MutableStateFlow<Map<String, List<String>>>(loadPlaylists())
    val playlists: StateFlow<Map<String, List<String>>> = _playlists.asStateFlow()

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

    init {
        ensurePlayerReady()
        restoreSavedDsp()
        startPositionAndVisualizerLoop()
    }

    @OptIn(UnstableApi::class)
    private fun ensurePlayerReady(): ExoPlayer {
        exoPlayer?.let { return it }
        val app = getApplication<Application>()
        val existing = MusicPlaybackService.sharedPlayer
        val player = existing ?: ExoPlayer.Builder(app)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playback.value = _playback.value.copy(isPlaying = isPlaying)
                if (isPlaying) {
                    val sid = player.audioSessionId
                    if (sid > 0) dspEngine.attachToSession(sid)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) {
                    dspEngine.attachToSession(audioSessionId)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = player.currentMediaItemIndex
                val q = _queue.value
                if (idx in q.indices) {
                    onActiveTrackChanged(q[idx])
                }
            }
        })

        exoPlayer = player
        val sid = player.audioSessionId
        if (sid > 0) dspEngine.attachToSession(sid)

        // Warm up MediaSessionService for Lockscreen & Bluetooth AVRCP controls
        if (!mediaControllerFutureStarted) {
            mediaControllerFutureStarted = true
            try {
                val token = SessionToken(app, ComponentName(app, MusicPlaybackService::class.java))
                MediaController.Builder(app, token).buildAsync()
            } catch (_: Exception) {
            }
        }
        return player
    }

    private fun onActiveTrackChanged(track: AudioTrackItem) {
        _playback.value = _playback.value.copy(
            currentTrack = track,
            durationMs = track.durationMs.coerceAtLeast(exoPlayer?.duration?.coerceAtLeast(0L) ?: 0L),
            pointAMs = null,
            pointBMs = null
        )
        loadSavedLyricsFor(track)
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                MusicLibraryScanner.loadAlbumArt(getApplication(), track.uri)
            }
            _playback.value = _playback.value.copy(currentAlbumArt = bmp)
        }
    }

    fun scanLibrary() {
        viewModelScope.launch {
            _isScanning.value = true
            val found = withContext(Dispatchers.IO) {
                MusicLibraryScanner.scanDeviceAudio(getApplication())
            }
            _library.value = found
            _isScanning.value = false
            _toastMsg.value = if (found.isEmpty()) {
                "فایل صوتی یافت نشد — می‌توانید با «+ انتخاب فایل» مستقیم موزیک باز کنید"
            } else {
                "🎵 ${found.size} فایل صوتی در کتابخانه اسکن شد"
            }
        }
    }

    fun importDirectAudioUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                uris.map { MusicLibraryScanner.inspectSingleUri(getApplication(), it) }
            }
            val merged = (imported + _library.value).distinctBy { it.uri.toString() }
            _library.value = merged
            playQueue(imported, 0)
            _toastMsg.value = "🎧 ${imported.size} فایل صوتی به صف اضافه و پخش شد"
        }
    }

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
        val mediaItems = tracks.map { t ->
            MediaItem.Builder()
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
        }
        player.setMediaItems(mediaItems, safeIdx, 0L)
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
            playQueue(_library.value, 0)
            return
        }
        val fadeSec = _dsp.value.crossfadeSec
        if (player.isPlaying) {
            if (fadeSec > 0) {
                rampVolume(player.volume, 0f, (fadeSec * 250L).coerceAtMost(1200L)) {
                    player.pause()
                    player.volume = 1f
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
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
        } else if (player.mediaItemCount > 0) {
            player.seekTo(0, 0L)
            player.play()
        }
    }

    fun prevTrack() {
        val player = ensurePlayerReady()
        if (player.currentPosition > 3500L) {
            player.seekTo(0L)
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            player.play()
        } else {
            player.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        ensurePlayerReady().seekTo(positionMs.coerceAtLeast(0L))
        _playback.value = _playback.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun skipForward() {
        val delta = _dsp.value.skipIntervalSec * 1000L
        val dur = _playback.value.durationMs.coerceAtLeast(1L)
        seekTo((_playback.value.positionMs + delta).coerceAtMost(dur))
    }

    fun skipBackward() {
        val delta = _dsp.value.skipIntervalSec * 1000L
        seekTo((_playback.value.positionMs - delta).coerceAtLeast(0L))
    }

    fun toggleShuffle() {
        val player = ensurePlayerReady()
        val next = !_playback.value.shuffleEnabled
        player.shuffleModeEnabled = next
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

    // A <-> B Repeat Loop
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
                _toastMsg.value = "تکرار A↔B غیرفعال شد"
            }
        }
    }

    // Sleep Timer (up to 24 hours = 1440 minutes) with smooth fade-out
    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _playback.value = _playback.value.copy(sleepRemainingSec = 0)
            _toastMsg.value = "تایمر خواب خاموش شد"
            return
        }
        val totalSec = minutes.coerceAtMost(1440) * 60
        _playback.value = _playback.value.copy(sleepRemainingSec = totalSec)
        _toastMsg.value = "🌙 تایمر خواب برای $minutes دقیقه تنظیم شد"
        sleepJob = viewModelScope.launch {
            var rem = totalSec
            while (rem > 0) {
                delay(1000L)
                rem--
                _playback.value = _playback.value.copy(sleepRemainingSec = rem)
                if (rem in 1..8) {
                    exoPlayer?.volume = (rem / 8f).coerceIn(0.05f, 1f)
                }
            }
            exoPlayer?.pause()
            exoPlayer?.volume = 1f
            _toastMsg.value = "🌙 تایمر خواب به پایان رسید و پخش متوقف شد"
        }
    }

    // Shake-to-Next-Track (jetAudio signature gesture)
    fun setShakeToNext(enabled: Boolean) {
        _playback.value = _playback.value.copy(shakeToNext = enabled)
        if (enabled) {
            val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null) {
                sensorManager?.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
            }
            _toastMsg.value = "📳 تکان دادن گوشی برای آهنگ بعدی فعال شد"
        } else {
            sensorManager?.unregisterListener(this)
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!_playback.value.shakeToNext || event == null) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val gForce = sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
        val now = System.currentTimeMillis()
        if (gForce > 2.35 && now - lastShakeTime > 1400L) {
            lastShakeTime = now
            nextTrack()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // DSP Controls
    fun setMasterDspEnabled(enabled: Boolean) {
        _dsp.value = _dsp.value.copy(masterEnabled = enabled)
        dspEngine.setMasterEnabled(enabled)
        saveDsp()
    }

    fun applyEqPreset(index: Int) {
        val safe = index.coerceIn(0, JetAudioPresets.all32.lastIndex)
        val preset = JetAudioPresets.all32[safe]
        _dsp.value = _dsp.value.copy(presetIndex = safe, bandGainsDb = preset.gainsDb)
        dspEngine.setAllBandGains(preset.gainsDb)
        saveDsp()
    }

    fun setBandGain(bandIdx: Int, gainDb: Float) {
        val gains = _dsp.value.bandGainsDb.toMutableList()
        if (bandIdx !in gains.indices) return
        gains[bandIdx] = gainDb.coerceIn(-12f, 12f)
        _dsp.value = _dsp.value.copy(bandGainsDb = gains)
        dspEngine.setBandGain(bandIdx, gains[bandIdx])
        saveDsp()
    }

    fun setXBass(strength: Int) {
        val v = strength.coerceIn(0, 1000)
        _dsp.value = _dsp.value.copy(xBass = v)
        dspEngine.setXBass(v)
        saveDsp()
    }

    fun setXWide(strength: Int) {
        val v = strength.coerceIn(0, 1000)
        _dsp.value = _dsp.value.copy(xWide = v)
        dspEngine.setXWide(v)
        saveDsp()
    }

    fun setCrystalizer(percent: Int) {
        val v = percent.coerceIn(0, 100)
        _dsp.value = _dsp.value.copy(crystalizer = v)
        dspEngine.setCrystalizer(v)
        saveDsp()
    }

    fun setAgcEnabled(enabled: Boolean) {
        _dsp.value = _dsp.value.copy(agcEnabled = enabled)
        dspEngine.setAgcEnabled(enabled)
        saveDsp()
    }

    fun setLoudnessBoost(mb: Int) {
        val v = mb.coerceIn(0, 1200)
        _dsp.value = _dsp.value.copy(loudnessMb = v)
        dspEngine.setLoudnessBoost(v)
        saveDsp()
    }

    fun setReverb(room: ReverbRoom) {
        _dsp.value = _dsp.value.copy(reverb = room)
        dspEngine.setReverb(room)
        saveDsp()
    }

    fun setStereoBalance(balance: Float) {
        val v = balance.coerceIn(-1f, 1f)
        _dsp.value = _dsp.value.copy(stereoBalance = v)
        dspEngine.setStereoBalance(v)
        saveDsp()
    }

    fun setPlaybackSpeed(speed: Float) {
        val v = speed.coerceIn(0.5f, 2.0f)
        _dsp.value = _dsp.value.copy(speed = v)
        applyPlaybackSpeedAndPitch()
        saveDsp()
    }

    fun setPitchSemitones(semitones: Int) {
        val v = semitones.coerceIn(-12, 12)
        _dsp.value = _dsp.value.copy(pitchSemitones = v)
        applyPlaybackSpeedAndPitch()
        saveDsp()
    }

    fun setCrossfadeSec(sec: Int) {
        _dsp.value = _dsp.value.copy(crossfadeSec = sec.coerceIn(0, 10))
        saveDsp()
    }

    fun setSkipIntervalSec(sec: Int) {
        _dsp.value = _dsp.value.copy(skipIntervalSec = sec.coerceIn(5, 60))
        saveDsp()
    }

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

    fun addTrackToPlaylist(playlistName: String, track: AudioTrackItem) {
        val copy = _playlists.value.toMutableMap()
        val list = copy[playlistName]?.toMutableList() ?: mutableListOf()
        val key = track.uri.toString()
        if (!list.contains(key)) {
            list.add(key)
            copy[playlistName] = list
            _playlists.value = copy
            persistPlaylists(copy)
            _toastMsg.value = "✅ به پلی‌لیست «$playlistName» اضافه شد"
        }
    }

    fun deletePlaylist(name: String) {
        val copy = _playlists.value.toMutableMap()
        copy.remove(name)
        _playlists.value = copy
        persistPlaylists(copy)
    }

    // Synced LRC & Plain Lyrics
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

    fun clearToast() { _toastMsg.value = null }

    private fun rampVolume(from: Float, to: Float, durationMs: Long, onDone: (() -> Unit)? = null) {
        fadeJob?.cancel()
        fadeJob = viewModelScope.launch {
            val steps = 16
            val stepDelay = (durationMs / steps).coerceAtLeast(15L)
            for (i in 1..steps) {
                val t = i / steps.toFloat()
                exoPlayer?.volume = (from + (to - from) * t).coerceIn(0f, 1f)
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
                        val bars = List(24) { i ->
                            val eqIdx = (i * 19) / 23
                            val eqFactor = ((d.bandGainsDb[eqIdx] + 12f) / 24f).coerceIn(0.25f, 1.35f)
                            val wave = abs(sin(phase + i * 0.55) * 0.55 + sin(phase * 1.7 - i * 0.35) * 0.35)
                            val lowWeight = if (i < 6) bassBoostFactor else 1f
                            (0.14f + (wave.toFloat() * 0.78f * eqFactor * lowWeight)).coerceIn(0.1f, 1f)
                        }
                        _visualizerBars.value = bars
                    } else {
                        _visualizerBars.value = _visualizerBars.value.map { (it * 0.82f).coerceAtLeast(0.08f) }
                    }
                }
            }
        }
    }

    private fun loadFavorites(): Set<String> = prefs.getStringSet("favs", emptySet())?.toSet() ?: emptySet()

    private fun loadPlaylists(): Map<String, List<String>> {
        val raw = prefs.getString("playlists_json", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, List<String>>()
            obj.keys().forEach { k ->
                val arr = obj.getJSONArray(k)
                val items = List(arr.length()) { arr.getString(it) }
                map[k] = items
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun persistPlaylists(map: Map<String, List<String>>) {
        val obj = JSONObject()
        map.forEach { (k, list) ->
            val arr = JSONArray()
            list.forEach { arr.put(it) }
            obj.put(k, arr)
        }
        prefs.edit().putString("playlists_json", obj.toString()).apply()
    }

    private fun saveDsp() {
        val d = _dsp.value
        prefs.edit()
            .putBoolean("dsp_master", d.masterEnabled)
            .putInt("dsp_preset", d.presetIndex)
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
        val bandsRaw = prefs.getString("dsp_bands", null)
        val bands = bandsRaw?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 20 }
            ?: List(20) { 0f }
        val reverbOrd = prefs.getInt("dsp_reverb", 0).coerceIn(0, ReverbRoom.entries.lastIndex)
        val restored = MusicDspState(
            masterEnabled = prefs.getBoolean("dsp_master", true),
            presetIndex = prefs.getInt("dsp_preset", 0).coerceIn(0, JetAudioPresets.all32.lastIndex),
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
        _dsp.value = restored
        dspEngine.setMasterEnabled(restored.masterEnabled)
        dspEngine.setAllBandGains(restored.bandGainsDb)
        dspEngine.setXBass(restored.xBass)
        dspEngine.setXWide(restored.xWide)
        dspEngine.setCrystalizer(restored.crystalizer)
        dspEngine.setAgcEnabled(restored.agcEnabled)
        dspEngine.setLoudnessBoost(restored.loudnessMb)
        dspEngine.setReverb(restored.reverb)
        dspEngine.setStereoBalance(restored.stereoBalance)
        applyPlaybackSpeedAndPitch()
    }

    override fun onCleared() {
        super.onCleared()
        tickerJob?.cancel()
        sleepJob?.cancel()
        fadeJob?.cancel()
        sensorManager?.unregisterListener(this)
        dspEngine.release()
    }
}
