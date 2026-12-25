package ir.zamansaz.pro.music

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

object MusicLibraryScanner {
    private val artCache = object : LruCache<String, Bitmap>(32) {}
    private val thumbCache = object : LruCache<String, Bitmap>(120) {}
    private const val CACHE_FILE = "sonic_library_cache_v9.json"

    fun loadCache(context: Context): List<AudioTrackItem> {
        val f = File(context.filesDir, CACHE_FILE)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val out = ArrayList<AudioTrackItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    AudioTrackItem(
                        id = o.optLong("id", i.toLong()),
                        uri = Uri.parse(o.getString("uri")),
                        title = o.optString("title", "Untitled Track"),
                        artist = o.optString("artist", "Unknown Artist"),
                        album = o.optString("album", "Unknown Album"),
                        folderName = o.optString("folderName", "Internal Storage"),
                        folderPath = o.optString("folderPath", "Internal Storage"),
                        durationMs = o.optLong("durationMs", 0L),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        mimeType = o.optString("mimeType", "audio/mpeg"),
                        bitrateKbps = o.optInt("bitrateKbps", 0),
                        sampleRateHz = o.optInt("sampleRateHz", 0),
                        dateAddedSec = o.optLong("dateAddedSec", 0L)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCache(context: Context, tracks: List<AudioTrackItem>) {
        try {
            val arr = JSONArray()
            tracks.forEach { t ->
                arr.put(
                    JSONObject().apply {
                        put("id", t.id)
                        put("uri", t.uri.toString())
                        put("title", t.title)
                        put("artist", t.artist)
                        put("album", t.album)
                        put("folderName", t.folderName)
                        put("folderPath", t.folderPath)
                        put("durationMs", t.durationMs)
                        put("sizeBytes", t.sizeBytes)
                        put("mimeType", t.mimeType)
                        put("bitrateKbps", t.bitrateKbps)
                        put("sampleRateHz", t.sampleRateHz)
                        put("dateAddedSec", t.dateAddedSec)
                    }
                )
            }
            File(context.filesDir, CACHE_FILE).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun scanDeviceAudio(context: Context): List<AudioTrackItem> {
        val result = mutableListOf<AudioTrackItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_ADDED
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 10000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                }

                while (cursor.moveToNext()) {
                    val duration = cursor.getLong(durCol)
                    if (duration < 4000L) continue
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Untitled Track"
                    val artistRaw = cursor.getString(artistCol)
                    val artist = if (artistRaw.isNullOrBlank() || artistRaw == "<unknown>") "Unknown Artist" else artistRaw
                    val albumRaw = cursor.getString(albumCol)
                    val album = if (albumRaw.isNullOrBlank() || albumRaw == "<unknown>") "Unknown Album" else albumRaw
                    val size = cursor.getLong(sizeCol)
                    val mime = cursor.getString(mimeCol) ?: "audio/mpeg"
                    val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                    val rawPath = if (pathCol >= 0) cursor.getString(pathCol) ?: "" else ""

                    val folderPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        rawPath.trimEnd('/')
                    } else {
                        File(rawPath).parent ?: "Internal Storage"
                    }.ifBlank { "Internal Storage" }

                    val folderName = folderPath.substringAfterLast('/').ifBlank { "Internal Storage" }
                    val approxBitrate = if (duration > 0L) ((size * 8L) / duration).toInt() else 0

                    result.add(
                        AudioTrackItem(
                            id = id,
                            uri = contentUri,
                            title = title,
                            artist = artist,
                            album = album,
                            folderName = folderName,
                            folderPath = folderPath,
                            durationMs = duration,
                            sizeBytes = size,
                            mimeType = mime,
                            bitrateKbps = approxBitrate,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun inspectSingleUri(context: Context, uri: Uri): AudioTrackItem {
        var displayName = "Selected Audio"
        var sizeBytes = 0L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    displayName = c.getString(0)?.substringBeforeLast('.') ?: displayName
                    sizeBytes = c.getLong(1)
                }
            }
        } catch (_: Exception) {
        }

        var title = displayName
        var artist = "Unknown Artist"
        var album = "Direct File"
        var durationMs = 0L
        var bitrateKbps = 0
        var sampleRateHz = 0
        val mime = context.contentResolver.getType(uri) ?: "audio/*"

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateKbps = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                sampleRateHz = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
            }
        } catch (_: Exception) {
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }

        return AudioTrackItem(
            id = uri.toString().hashCode().toLong(),
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            folderName = "Direct Files",
            folderPath = uri.path ?: "Selected File",
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            mimeType = mime,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            dateAddedSec = System.currentTimeMillis() / 1000L
        )
    }

    fun loadAlbumArt(context: Context, uri: Uri): Bitmap? {
        val key = uri.toString()
        artCache.get(key)?.let { return it }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val bytes = mmr.embeddedPicture ?: return null
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (bmp != null) artCache.put(key, bmp)
            bmp
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    /**
     * Fast, memory-efficient 128x128 album cover loader for song rows in Library & Queue lists.
     */
    fun loadTrackThumbnail(context: Context, uri: Uri): Bitmap? {
        val key = uri.toString()
        thumbCache.get(key)?.let { return it }
        artCache.get(key)?.let { full ->
            val scaled = Bitmap.createScaledBitmap(full, 128, 128, true)
            thumbCache.put(key, scaled)
            return scaled
        }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val bytes = mmr.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while ((bounds.outWidth / sample) > 256 && (bounds.outHeight / sample) > 256) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(decoded, 128, 128, true)
            if (scaled != decoded) decoded.recycle()
            thumbCache.put(key, scaled)
            scaled
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    fun loadAlbumArtJpegBytes(context: Context, uri: Uri): ByteArray? {
        val bmp = loadAlbumArt(context, uri) ?: return null
        return try {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 75, out)
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }
}
