package ir.zamansaz.pro.music

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

enum class TagWriteStatus {
    WRITTEN_TO_FILE,
    NEEDS_WRITE_PERMISSION,
    SAVED_APP_ONLY
}

/**
 * Real File-Level ID3v2.3 Tag Writer for MP3 files + MediaStore Metadata Sync.
 * Preserves existing embedded frames (APIC cover art, USLT lyrics, TXXX ReplayGain)
 * while updating TIT2 (Title), TPE1 (Artist), and TALB (Album) in UTF-16 with BOM
 * so both English and Persian tags are preserved across all devices and players.
 */
object AudioTagWriter {

    fun writeTagsToFile(
        context: Context,
        track: AudioTrackItem,
        newTitle: String,
        newArtist: String,
        newAlbum: String
    ): TagWriteStatus {
        val cleanTitle = newTitle.trim().ifBlank { track.title }
        val cleanArtist = newArtist.trim().ifBlank { track.artist }
        val cleanAlbum = newAlbum.trim().ifBlank { track.album }

        // 1) Update MediaStore metadata columns if permitted
        try {
            val cv = ContentValues().apply {
                put(MediaStore.Audio.Media.TITLE, cleanTitle)
                put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                put(MediaStore.Audio.Media.ALBUM, cleanAlbum)
            }
            context.contentResolver.update(track.uri, cv, null, null)
        } catch (_: SecurityException) {
            return TagWriteStatus.NEEDS_WRITE_PERMISSION
        } catch (_: Exception) {
        }

        // 2) For MP3 files, rewrite ID3v2.3 header directly into the audio file
        val isMp3 = track.mimeType.contains("mpeg", true) ||
            track.mimeType.contains("mp3", true) ||
            track.title.endsWith(".mp3", true)
        if (!isMp3) {
            return TagWriteStatus.SAVED_APP_ONLY
        }

        return try {
            val rawBytes = context.contentResolver.openInputStream(track.uri)?.use { it.readBytes() }
                ?: return TagWriteStatus.SAVED_APP_ONLY
            if (rawBytes.size < 128 || rawBytes.size > 64 * 1024 * 1024) {
                return TagWriteStatus.SAVED_APP_ONLY
            }

            val updatedBytes = rebuildMp3WithId3v23(rawBytes, cleanTitle, cleanArtist, cleanAlbum)
            context.contentResolver.openOutputStream(track.uri, "wt")?.use { out ->
                out.write(updatedBytes)
                out.flush()
            } ?: return TagWriteStatus.SAVED_APP_ONLY

            TagWriteStatus.WRITTEN_TO_FILE
        } catch (_: SecurityException) {
            TagWriteStatus.NEEDS_WRITE_PERMISSION
        } catch (_: Exception) {
            TagWriteStatus.SAVED_APP_ONLY
        }
    }

    private fun rebuildMp3WithId3v23(
        original: ByteArray,
        title: String,
        artist: String,
        album: String
    ): ByteArray {
        val preservedFrames = ByteArrayOutputStream()
        var audioOffset = 0

        if (original.size >= 10 &&
            original[0] == 'I'.code.toByte() &&
            original[1] == 'D'.code.toByte() &&
            original[2] == '3'.code.toByte()
        ) {
            val majorVer = original[3].toInt() and 0xFF
            val tagSize = ((original[6].toInt() and 0x7F) shl 21) or
                ((original[7].toInt() and 0x7F) shl 14) or
                ((original[8].toInt() and 0x7F) shl 7) or
                (original[9].toInt() and 0x7F)
            val tagEnd = minOf(original.size, 10 + tagSize)
            audioOffset = tagEnd

            if (majorVer == 3 || majorVer == 4) {
                var pos = 10
                while (pos + 10 <= tagEnd) {
                    val frameId = String(original, pos, 4, StandardCharsets.ISO_8859_1)
                    if (frameId.all { it == '\u0000' }) break
                    val frameSize = if (majorVer == 4) {
                        ((original[pos + 4].toInt() and 0x7F) shl 21) or
                            ((original[pos + 5].toInt() and 0x7F) shl 14) or
                            ((original[pos + 6].toInt() and 0x7F) shl 7) or
                            (original[pos + 7].toInt() and 0x7F)
                    } else {
                        ((original[pos + 4].toInt() and 0xFF) shl 24) or
                            ((original[pos + 5].toInt() and 0xFF) shl 16) or
                            ((original[pos + 6].toInt() and 0xFF) shl 8) or
                            (original[pos + 7].toInt() and 0xFF)
                    }
                    if (frameSize <= 0 || pos + 10 + frameSize > tagEnd) break
                    if (frameId != "TIT2" && frameId != "TPE1" && frameId != "TALB") {
                        // Rewrite frame header using ID3v2.3 big-endian 32-bit size
                        preservedFrames.write(frameId.toByteArray(StandardCharsets.ISO_8859_1))
                        preservedFrames.write(intToBigEndian(frameSize))
                        preservedFrames.write(original[pos + 8].toInt() and 0xFF)
                        preservedFrames.write(original[pos + 9].toInt() and 0xFF)
                        preservedFrames.write(original, pos + 10, frameSize)
                    }
                    pos += 10 + frameSize
                }
            }
        }

        val allFrames = ByteArrayOutputStream()
        allFrames.write(buildTextFrame("TIT2", title))
        allFrames.write(buildTextFrame("TPE1", artist))
        allFrames.write(buildTextFrame("TALB", album))
        allFrames.write(preservedFrames.toByteArray())
        val framePayload = allFrames.toByteArray()

        val result = ByteArrayOutputStream(10 + framePayload.size + (original.size - audioOffset))
        // ID3v2.3 Header
        result.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
        result.write(intToSynchsafe(framePayload.size))
        result.write(framePayload)
        result.write(original, audioOffset, original.size - audioOffset)
        return result.toByteArray()
    }

    private fun buildTextFrame(frameId: String, value: String): ByteArray {
        val utf16Bytes = value.toByteArray(StandardCharsets.UTF_16) // Includes BOM
        val bodySize = 1 + utf16Bytes.size
        val out = ByteArrayOutputStream(10 + bodySize)
        out.write(frameId.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(intToBigEndian(bodySize))
        out.write(0)
        out.write(0)
        out.write(1) // Encoding: UTF-16 with BOM
        out.write(utf16Bytes)
        return out.toByteArray()
    }

    private fun intToBigEndian(v: Int): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun intToSynchsafe(v: Int): ByteArray = byteArrayOf(
        ((v shr 21) and 0x7F).toByte(),
        ((v shr 14) and 0x7F).toByte(),
        ((v shr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte()
    )
}
