package ir.zamansaz.pro.video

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
import java.io.File

object VideoLibraryScanner {
    private val thumbCache = object : LruCache<String, Bitmap>(64) {}
    private const val CACHE_FILE = "sonic_video_cache_v10.json"

    fun loadCache(context: Context): List<VideoItem> {
        val f = File(context.filesDir, CACHE_FILE)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                VideoItem(
                    id = o.optLong("id", i.toLong()),
                    uri = Uri.parse(o.getString("uri")),
                    title = o.optString("title", "Untitled Video"),
                    folderName = o.optString("folderName", "Videos"),
                    folderPath = o.optString("folderPath", "Internal Storage"),
                    durationMs = o.optLong("durationMs", 0L),
                    sizeBytes = o.optLong("sizeBytes", 0L),
                    width = o.optInt("width", 0),
                    height = o.optInt("height", 0),
                    mimeType = o.optString("mimeType", "video/mp4"),
                    dateAddedSec = o.optLong("dateAddedSec", 0L)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCache(context: Context, videos: List<VideoItem>) {
        try {
            val arr = JSONArray()
            videos.forEach { v ->
                arr.put(
                    JSONObject().apply {
                        put("id", v.id)
                        put("uri", v.uri.toString())
                        put("title", v.title)
                        put("folderName", v.folderName)
                        put("folderPath", v.folderPath)
                        put("durationMs", v.durationMs)
                        put("sizeBytes", v.sizeBytes)
                        put("width", v.width)
                        put("height", v.height)
                        put("mimeType", v.mimeType)
                        put("dateAddedSec", v.dateAddedSec)
                    }
                )
            }
            File(context.filesDir, CACHE_FILE).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun scanDeviceVideos(context: Context): List<VideoItem> {
        val result = mutableListOf<VideoItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATE_ADDED
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Video.Media.DATA)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val wCol = c.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val hCol = c.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val mimeCol = c.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val dateCol = c.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    c.getColumnIndex(MediaStore.Video.Media.DATA)
                }

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val title = c.getString(nameCol)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Untitled Video"
                    val dur = c.getLong(durCol)
                    val size = c.getLong(sizeCol)
                    val w = if (wCol >= 0) c.getInt(wCol) else 0
                    val h = if (hCol >= 0) c.getInt(hCol) else 0
                    val mime = if (mimeCol >= 0) c.getString(mimeCol) ?: "video/mp4" else "video/mp4"
                    val dateAdded = if (dateCol >= 0) c.getLong(dateCol) else 0L
                    val rawPath = if (pathCol >= 0) c.getString(pathCol) ?: "" else ""
                    val folderPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        rawPath.trimEnd('/')
                    } else {
                        File(rawPath).parent ?: "Videos"
                    }.ifBlank { "Videos" }
                    val folderName = folderPath.substringAfterLast('/').ifBlank { "Videos" }

                    result.add(
                        VideoItem(
                            id = id,
                            uri = uri,
                            title = title,
                            folderName = folderName,
                            folderPath = folderPath,
                            durationMs = dur,
                            sizeBytes = size,
                            width = w,
                            height = h,
                            mimeType = mime,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun inspectSingleVideoUri(context: Context, uri: Uri): VideoItem {
        var displayName = "Selected Video"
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

        var dur = 0L
        var w = 0
        var h = 0
        val mime = context.contentResolver.getType(uri) ?: "video/*"
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        } catch (_: Exception) {
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }

        return VideoItem(
            id = uri.toString().hashCode().toLong(),
            uri = uri,
            title = displayName,
            folderName = "Direct Files",
            folderPath = uri.path ?: "Selected File",
            durationMs = dur,
            sizeBytes = sizeBytes,
            width = w,
            height = h,
            mimeType = mime,
            dateAddedSec = System.currentTimeMillis() / 1000L
        )
    }

    /**
     * Extracts a real mid-movie scene frame (~40% into the video duration) instead of a black intro frame,
     * center-cropped cleanly to 16:9 and cached in memory for smooth scrolling.
     */
    fun loadThumbnail(context: Context, uri: Uri, durationMs: Long = 0L): Bitmap? {
        val key = "${uri}_mid"
        thumbCache.get(key)?.let { return it }

        // Persistent Disk Thumbnail Cache (instant library scrolling after cold restarts)
        val cacheDir = File(context.cacheDir, "zurvan_video_thumbs")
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

        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val effectiveDurMs = if (durationMs > 0L) durationMs
            else mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L

            val midUs = when {
                effectiveDurMs > 10_000L -> (effectiveDurMs * 40L / 100L) * 1000L
                effectiveDurMs > 2_000L -> (effectiveDurMs * 50L / 100L) * 1000L
                else -> 1_500_000L
            }

            val frame = mmr.getFrameAtTime(midUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime((effectiveDurMs * 25L / 100L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime(2_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime(0L)

            if (frame != null) {
                val cropped = centerCrop16x9(frame, 280, 158)
                thumbCache.put(key, cropped)
                try {
                    if (!cacheDir.exists()) cacheDir.mkdirs()
                    diskFile.outputStream().use { out ->
                        cropped.compress(Bitmap.CompressFormat.JPEG, 78, out)
                    }
                } catch (_: Exception) {
                }
                cropped
            } else null
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    private fun centerCrop16x9(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val srcRatio = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
        val dstRatio = targetW.toFloat() / targetH.toFloat()
        val (cropW, cropH) = if (srcRatio > dstRatio) {
            (src.height * dstRatio).toInt().coerceIn(1, src.width) to src.height
        } else {
            src.width to (src.width / dstRatio).toInt().coerceIn(1, src.height)
        }
        val x = ((src.width - cropW) / 2).coerceAtLeast(0)
        val y = ((src.height - cropH) / 2).coerceAtLeast(0)
        val sub = Bitmap.createBitmap(src, x, y, cropW, cropH)
        val scaled = Bitmap.createScaledBitmap(sub, targetW, targetH, true)
        if (sub != src && sub != scaled) sub.recycle()
        return scaled
    }
}
