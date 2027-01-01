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
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

object MusicLibraryScanner {
    private val artCache = object : LruCache<String, Bitmap>(32) {}
    private val thumbCache = object : LruCache<String, Bitmap>(240) {}
    private val imageBitmapCache = object : LruCache<String, ImageBitmap>(360) {}
    private val noArtCache = java.util.Collections.synchronizedSet(HashSet<String>())

    @OptIn(ExperimentalCoroutinesApi::class)
    val thumbDispatcher = Dispatchers.IO.limitedParallelism(3)

    fun peekTrackThumbnail(uri: Uri): Bitmap? = thumbCache.get(uri.toString())
    fun peekTrackImageBitmap(uri: Uri): ImageBitmap? = imageBitmapCache.get(uri.toString())
    fun hasNoArtCached(uri: Uri): Boolean = noArtCache.contains(uri.toString())

    fun loadTrackImageBitmap(context: Context, uri: Uri): ImageBitmap? {
        val key = uri.toString()
        imageBitmapCache.get(key)?.let { return it }
        if (noArtCache.contains(key)) return null
        thumbCache.get(key)?.let { cachedBmp ->
            val ib = cachedBmp.asImageBitmap()
            imageBitmapCache.put(key, ib)
            return ib
        }
        // Fast OS-level MediaStore thumbnail cache on Android 10+ (jetAudio-class instant loading)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val osThumb = context.contentResolver.loadThumbnail(uri, Size(128, 128), null)
                thumbCache.put(key, osThumb)
                val ib = osThumb.asImageBitmap()
                imageBitmapCache.put(key, ib)
                return ib
            } catch (_: Exception) {
                // Fall through to disk cache / MediaMetadataRetriever
            }
        }
        val bmp = loadTrackThumbnail(context, uri) ?: return null
        val ib = bmp.asImageBitmap()
        imageBitmapCache.put(key, ib)
        return ib
    }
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
            val bytes = mmr.embeddedPicture ?: run { noArtCache.add(key); return null }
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
        if (noArtCache.contains(key)) return null

        // Persistent Disk Thumbnail Cache (survives cold restarts for instant 1,000+ track scrolling)
        val cacheDir = File(context.cacheDir, "zurvan_art_thumbs")
        val diskFile = File(cacheDir, "${key.hashCode()}.jpg")
        if (diskFile.exists() && diskFile.length() > 64L) {
            try {
                val fromDisk = BitmapFactory.decodeFile(diskFile.absolutePath)
                if (fromDisk != null) {
                    thumbCache.put(key, fromDisk)
                    return fromDisk
                }
            } catch (_: Exception) {
            }
        }

        artCache.get(key)?.let { full ->
            val scaled = Bitmap.createScaledBitmap(full, 128, 128, true)
            thumbCache.put(key, scaled)
            saveThumbToDisk(cacheDir, diskFile, scaled)
            return scaled
        }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val bytes = mmr.embeddedPicture ?: run { noArtCache.add(key); return null }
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
            saveThumbToDisk(cacheDir, diskFile, scaled)
            scaled
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    private fun saveThumbToDisk(cacheDir: File, diskFile: File, bmp: Bitmap) {
        try {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            diskFile.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
            }
        } catch (_: Exception) {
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

    /**
     * Reads ReplayGain Track Gain (in dB) from ID3v2 TXXX or Vorbis/FLAC comments.
     * Supports both REPLAYGAIN_TRACK_GAIN (dB) and Opus/Vorbis R128_TRACK_GAIN (Q7.8).
     */
    fun readReplayGainDb(context: Context, uri: Uri): Float? {
        return try {
            val buf = ByteArray(131072)
            val n = context.contentResolver.openInputStream(uri)?.use { inp ->
                var total = 0
                while (total < buf.size) {
                    val r = inp.read(buf, total, buf.size - total)
                    if (r <= 0) break
                    total += r
                }
                total
            } ?: return null
            if (n < 16) return null

            // Normalize printable ASCII (stripping UTF-16 null bytes) for fast header tag search
            val sb = StringBuilder(n)
            for (i in 0 until n) {
                val b = buf[i].toInt() and 0xFF
                if (b in 32..126) sb.append(b.toChar())
                else if (b == 10 || b == 13 || b == 9) sb.append(' ')
            }
            val ascii = sb.toString()

            val rgMatch = Regex(
                "REPLAYGAIN_TRACK_GAIN[=:\\s]*([+-]?\\d+(?:\\.\\d+)?)\\s*(?:dB)?",
                RegexOption.IGNORE_CASE
            ).find(ascii)
            if (rgMatch != null) {
                val db = rgMatch.groupValues[1].toFloatOrNull()
                if (db != null && db.isFinite()) return db.coerceIn(-18f, 12f)
            }

            val r128Match = Regex(
                "R128_TRACK_GAIN[=:\\s]*([+-]?\\d+)",
                RegexOption.IGNORE_CASE
            ).find(ascii)
            if (r128Match != null) {
                val q78 = r128Match.groupValues[1].toFloatOrNull()
                if (q78 != null && q78.isFinite()) return (q78 / 256f).coerceIn(-18f, 12f)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts embedded lyrics from ID3v2 USLT frames (MP3) or Vorbis/FLAC LYRICS / UNSYNCEDLYRICS tags.
     */
    fun extractEmbeddedLyrics(context: Context, uri: Uri): String? {
        return try {
            val buf = ByteArray(262144)
            val n = context.contentResolver.openInputStream(uri)?.use { inp ->
                var total = 0
                while (total < buf.size) {
                    val r = inp.read(buf, total, buf.size - total)
                    if (r <= 0) break
                    total += r
                }
                total
            } ?: return null
            if (n < 16) return null

            // 1) ID3v2 USLT parser
            if (buf[0] == 'I'.code.toByte() && buf[1] == 'D'.code.toByte() && buf[2] == '3'.code.toByte()) {
                val majorVer = buf[3].toInt() and 0xFF
                val tagSize = ((buf[6].toInt() and 0x7F) shl 21) or
                    ((buf[7].toInt() and 0x7F) shl 14) or
                    ((buf[8].toInt() and 0x7F) shl 7) or
                    (buf[9].toInt() and 0x7F)
                val limit = minOf(n, 10 + tagSize)
                var pos = 10
                while (pos + 10 <= limit) {
                    val frameId = String(buf, pos, 4, Charsets.ISO_8859_1)
                    if (frameId.all { it == '\u0000' }) break
                    val frameSize = if (majorVer >= 4) {
                        ((buf[pos + 4].toInt() and 0x7F) shl 21) or
                            ((buf[pos + 5].toInt() and 0x7F) shl 14) or
                            ((buf[pos + 6].toInt() and 0x7F) shl 7) or
                            (buf[pos + 7].toInt() and 0x7F)
                    } else {
                        ((buf[pos + 4].toInt() and 0xFF) shl 24) or
                            ((buf[pos + 5].toInt() and 0xFF) shl 16) or
                            ((buf[pos + 6].toInt() and 0xFF) shl 8) or
                            (buf[pos + 7].toInt() and 0xFF)
                    }
                    if (frameSize <= 0 || pos + 10 + frameSize > limit) break
                    if (frameId == "USLT" && frameSize > 5) {
                        val start = pos + 10
                        val end = start + frameSize
                        val enc = buf[start].toInt() and 0xFF
                        // Skip 1 byte encoding + 3 bytes language
                        var idx = start + 4
                        // Skip null-terminated content descriptor
                        if (enc == 1 || enc == 2) {
                            while (idx + 1 < end && !(buf[idx] == 0.toByte() && buf[idx + 1] == 0.toByte())) {
                                idx += 2
                            }
                            idx += 2
                        } else {
                            while (idx < end && buf[idx] != 0.toByte()) idx++
                            idx += 1
                        }
                        if (idx < end) {
                            val charset = when (enc) {
                                1 -> Charsets.UTF_16
                                2 -> Charsets.UTF_16BE
                                3 -> Charsets.UTF_8
                                else -> Charsets.ISO_8859_1
                            }
                            val raw = String(buf, idx, end - idx, charset).trim('\u0000', ' ', '\r', '\n')
                            if (raw.length >= 6) return raw
                        }
                    }
                    pos += 10 + frameSize
                }
            }

            // 2) Vorbis / FLAC length-prefixed LYRICS= or UNSYNCEDLYRICS= comment parser
            val prefixes = listOf("LYRICS=", "UNSYNCEDLYRICS=", "lyrics=", "unsyncedlyrics=")
            for (pfx in prefixes) {
                val pBytes = pfx.toByteArray(Charsets.ISO_8859_1)
                var i = 4
                while (i <= n - pBytes.size) {
                    var match = true
                    for (k in pBytes.indices) {
                        if (buf[i + k] != pBytes[k]) {
                            match = false
                            break
                        }
                    }
                    if (match) {
                        val len = (buf[i - 4].toInt() and 0xFF) or
                            ((buf[i - 3].toInt() and 0xFF) shl 8) or
                            ((buf[i - 2].toInt() and 0xFF) shl 16) or
                            ((buf[i - 1].toInt() and 0xFF) shl 24)
                        if (len in (pBytes.size + 4)..65536 && i + len <= n) {
                            val raw = String(buf, i + pBytes.size, len - pBytes.size, Charsets.UTF_8).trim()
                            if (raw.length >= 6) return raw
                        }
                    }
                    i++
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
