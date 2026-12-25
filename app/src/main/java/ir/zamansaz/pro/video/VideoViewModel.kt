package ir.zamansaz.pro.video

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VideoViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("zamansaz_cinema_video", Context.MODE_PRIVATE)

    private val _videos = MutableStateFlow<List<VideoItem>>(emptyList())
    val videos: StateFlow<List<VideoItem>> = _videos.asStateFlow()

    private val _sortOrder = MutableStateFlow(loadSortOrder())
    val sortOrder: StateFlow<VideoSortOrder> = _sortOrder.asStateFlow()

    private val _sortAscending = MutableStateFlow(prefs.getBoolean("v_sort_asc", false))
    val sortAscending: StateFlow<Boolean> = _sortAscending.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _resumePositions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val resumePositions: StateFlow<Map<String, Long>> = _resumePositions.asStateFlow()

    private val _blacklistedFolders = MutableStateFlow<Set<String>>(
        prefs.getStringSet("v_blacklist_folders", emptySet())?.toSet() ?: emptySet()
    )
    val blacklistedFolders: StateFlow<Set<String>> = _blacklistedFolders.asStateFlow()

    private var videoObserver: ContentObserver? = null

    init {
        loadCacheAndAutoSync()
        registerAutoObserver()
        refreshResumePositions()
    }

    private fun hasVideoPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(getApplication(), perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun loadCacheAndAutoSync() {
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { VideoLibraryScanner.loadCache(getApplication()) }
            if (cached.isNotEmpty()) _videos.value = cached
            if (hasVideoPermission()) scanVideos(silent = cached.isNotEmpty())
        }
    }

    private fun registerAutoObserver() {
        try {
            val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    if (hasVideoPermission()) scanVideos(silent = true)
                }
            }
            getApplication<Application>().contentResolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, obs
            )
            videoObserver = obs
        } catch (_: Exception) {}
    }

    fun scanVideos(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _isScanning.value = true
            val scanned = withContext(Dispatchers.IO) { VideoLibraryScanner.scanDeviceVideos(getApplication()) }
            val direct = _videos.value.filter { it.folderName == "Direct Files" }
            val merged = (scanned + direct).distinctBy { it.uri.toString() }
            _videos.value = merged
            withContext(Dispatchers.IO) { VideoLibraryScanner.saveCache(getApplication(), merged) }
            _isScanning.value = false
            refreshResumePositions()
        }
    }

    fun importDirectVideoUri(uri: Uri): VideoItem {
        val app = getApplication<Application>()
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        val item = VideoLibraryScanner.inspectSingleVideoUri(app, uri)
        val merged = (listOf(item) + _videos.value).distinctBy { it.uri.toString() }
        _videos.value = merged
        viewModelScope.launch(Dispatchers.IO) { VideoLibraryScanner.saveCache(app, merged) }
        return item
    }

    fun refreshResumePositions() {
        val map = mutableMapOf<String, Long>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith("pos_") && v is Long && v > 2000L) {
                map[k.removePrefix("pos_")] = v
            }
        }
        _resumePositions.value = map
    }

    fun setSortOrder(order: VideoSortOrder) {
        _sortOrder.value = order
        prefs.edit().putInt("v_sort_order", order.ordinal).apply()
    }

    fun toggleSortDirection() {
        val next = !_sortAscending.value
        _sortAscending.value = next
        prefs.edit().putBoolean("v_sort_asc", next).apply()
    }

    fun sortedVideos(input: List<VideoItem>): List<VideoItem> {
        val sorted = when (_sortOrder.value) {
            VideoSortOrder.DATE_ADDED -> input.sortedBy { it.dateAddedSec }
            VideoSortOrder.TITLE -> input.sortedBy { it.title.lowercase() }
            VideoSortOrder.DURATION -> input.sortedBy { it.durationMs }
            VideoSortOrder.SIZE -> input.sortedBy { it.sizeBytes }
            VideoSortOrder.FOLDER -> input.sortedBy { it.folderName.lowercase() }
            VideoSortOrder.RESOLUTION -> input.sortedBy { it.height * it.width }
        }
        return if (_sortAscending.value) sorted else sorted.reversed()
    }

    private fun loadSortOrder(): VideoSortOrder {
        val ord = prefs.getInt("v_sort_order", 0).coerceIn(0, VideoSortOrder.entries.lastIndex)
        return VideoSortOrder.entries[ord]
    }

    fun allVideoFolders(): List<String> = _videos.value.map { it.folderName }.distinct().sorted()

    fun toggleFolderBlacklist(folderName: String) {
        val next = _blacklistedFolders.value.toMutableSet()
        if (!next.add(folderName)) next.remove(folderName)
        _blacklistedFolders.value = next
        prefs.edit().putStringSet("v_blacklist_folders", next).apply()
    }

    fun filteredVideos(raw: List<VideoItem>): List<VideoItem> {
        val blocked = _blacklistedFolders.value
        if (blocked.isEmpty()) return raw
        return raw.filterNot { blocked.contains(it.folderName) }
    }

    fun removeDeletedVideo(video: VideoItem) {
        val uriStr = video.uri.toString()
        val updated = _videos.value.filterNot { it.uri.toString() == uriStr }
        _videos.value = updated
        prefs.edit().remove("pos_${uriStr.hashCode()}").apply()
        refreshResumePositions()
        viewModelScope.launch(Dispatchers.IO) {
            VideoLibraryScanner.saveCache(getApplication(), updated)
        }
    }

    override fun onCleared() {
        super.onCleared()
        videoObserver?.let {
            try { getApplication<Application>().contentResolver.unregisterContentObserver(it) } catch (_: Exception) {}
        }
    }
}
