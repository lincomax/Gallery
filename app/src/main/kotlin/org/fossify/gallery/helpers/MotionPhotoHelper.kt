package org.fossify.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.RandomAccessFile

/**
 * Finds and extracts the short video embedded in motion photos.
 * Supports Google motion photos (GCamera:MotionPhoto with a Container directory),
 * the older Google format (GCamera:MicroVideo) and Samsung motion photos (MotionPhoto_Data marker).
 */
object MotionPhotoHelper {
    private const val XMP_SCAN_BYTES = 256 * 1024
    private const val SAMSUNG_SCAN_BYTES = 16 * 1024 * 1024
    private const val MAX_CACHE_BYTES = 100L * 1024 * 1024
    private const val MIN_CACHED_VIDEOS = 10
    private val SAMSUNG_MARKER = "MotionPhoto_Data".toByteArray(Charsets.ISO_8859_1)

    fun isPossibleMotionPhoto(path: String): Boolean {
        val lower = path.lowercase()
        return !path.startsWith("content://") && (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".heic"))
    }

    /** Returns the byte offset of the embedded video, or -1 if the file isn't a motion photo. */
    fun getVideoOffset(path: String): Long {
        if (!isPossibleMotionPhoto(path)) {
            return -1L
        }

        return try {
            RandomAccessFile(File(path), "r").use { file ->
                val fileSize = file.length()
                val headSize = minOf(fileSize, XMP_SCAN_BYTES.toLong()).toInt()
                val head = ByteArray(headSize)
                file.readFully(head)
                val xmp = String(head, Charsets.ISO_8859_1)

                val offset = getGoogleOffset(xmp, fileSize)
                    ?: (if (isFromSamsung(xmp)) getSamsungOffset(file, fileSize) else null)
                    ?: return -1L
                if (offset > 0 && offset < fileSize && isMp4At(file, offset)) offset else -1L
            }
        } catch (e: Exception) {
            -1L
        } catch (e: OutOfMemoryError) {
            -1L
        }
    }

    /** Returns the moment in the embedded video when the photo was taken, or 0 if the file doesn't say. */
    fun getPhotoTimestampUs(path: String): Long {
        return try {
            RandomAccessFile(File(path), "r").use { file ->
                val head = ByteArray(minOf(file.length(), XMP_SCAN_BYTES.toLong()).toInt())
                file.readFully(head)
                parsePhotoTimestampUs(String(head, Charsets.ISO_8859_1))
            }
        } catch (e: Exception) {
            0L
        }
    }

    private fun parsePhotoTimestampUs(xmp: String): Long {
        val name = "G?Camera:(?:MotionPhoto|MicroVideo)PresentationTimestampUs"
        val match = Regex("""$name\s*=\s*["'](-?\d+)["']|<$name>\s*(-?\d+)\s*<""").find(xmp) ?: return 0L
        return match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    }

    fun getVideoFrame(video: File, timeUs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(video.path)
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } finally {
            try {
                retriever.release()
            } catch (ignored: Exception) {
            }
        }
    }

    /** Copies the embedded video into the app cache and returns it, reusing an earlier copy when possible. */
    fun extractVideo(context: Context, path: String): File? {
        val source = File(path)
        val offset = getVideoOffset(path)
        if (offset <= 0L) {
            return null
        }

        return getCachedVideo(File(context.cacheDir, "motion_photos"), source, offset)
    }

    @Synchronized
    private fun getCachedVideo(folder: File, source: File, offset: Long): File? {
        val path = source.path
        folder.mkdirs()
        val target = File(folder, "${path.hashCode()}_${source.lastModified()}_${source.length()}.mp4")
        if (target.exists() && target.length() == source.length() - offset) {
            target.setLastModified(System.currentTimeMillis())
            return target
        }

        folder.listFiles()?.filter { it.name.startsWith("${path.hashCode()}_") }?.forEach { it.delete() }
        return try {
            RandomAccessFile(source, "r").use { input ->
                input.seek(offset)
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            deleteOldVideos(folder)
            target
        } catch (e: Exception) {
            target.delete()
            null
        }
    }

    // keeps the most recently used videos, always enough for the open photo and the ones next to it
    private fun deleteOldVideos(folder: File) {
        var totalSize = 0L
        val videos = folder.listFiles()?.map { it to it.lastModified() }?.sortedByDescending { it.second } ?: return
        videos.forEachIndexed { index, (video, _) ->
            totalSize += video.length()
            if (index >= MIN_CACHED_VIDEOS && totalSize > MAX_CACHE_BYTES) {
                video.delete()
            }
        }
    }

    private fun getGoogleOffset(xmp: String, fileSize: Long): Long? {
        val isMotionPhoto = Regex("""GCamera:MotionPhoto\s*=\s*"1"|<GCamera:MotionPhoto>\s*1\s*<""").containsMatchIn(xmp)
        if (isMotionPhoto) {
            // the items are stored one after another at the end of the file, in the order they are listed
            val items = Regex("""<Container:Item\b[^>]*>""").findAll(xmp).map { it.value }.toList()
            val videoIndex = items.indexOfFirst { attribute(it, "Item:Semantic") == "MotionPhoto" }
            if (videoIndex != -1) {
                var lengthFromEnd = 0L
                for (i in videoIndex until items.size) {
                    val length = attribute(items[i], "Item:Length")?.toLongOrNull() ?: return null
                    lengthFromEnd += length
                }
                return fileSize - lengthFromEnd
            }
        }

        val isMicroVideo = Regex("""GCamera:MicroVideo\s*=\s*"1"|<GCamera:MicroVideo>\s*1\s*<""").containsMatchIn(xmp)
        if (isMicroVideo) {
            val microOffset = Regex("""GCamera:MicroVideoOffset\s*=\s*"(\d+)"|<GCamera:MicroVideoOffset>\s*(\d+)\s*<""").find(xmp)
            val value = microOffset?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toLongOrNull() ?: return null
            return fileSize - value
        }

        return null
    }

    private fun attribute(tag: String, name: String): String? {
        return Regex("""$name\s*=\s*"([^"]*)"""").find(tag)?.groupValues?.get(1)
    }

    // finding the Samsung marker means reading a big part of the file, so only do it for photos made by a Samsung device
    private fun isFromSamsung(head: String) = head.contains("samsung") || head.contains("SAMSUNG") || head.contains("Samsung")

    private fun getSamsungOffset(file: RandomAccessFile, fileSize: Long): Long? {
        // the marker sits right before the video, near the end of the file
        val scanSize = minOf(fileSize, SAMSUNG_SCAN_BYTES.toLong()).toInt()
        val start = fileSize - scanSize
        val bytes = ByteArray(scanSize)
        file.seek(start)
        file.readFully(bytes)

        var i = 0
        val last = scanSize - SAMSUNG_MARKER.size
        while (i <= last) {
            if (bytes[i] == SAMSUNG_MARKER[0]) {
                var matches = true
                for (j in 1 until SAMSUNG_MARKER.size) {
                    if (bytes[i + j] != SAMSUNG_MARKER[j]) {
                        matches = false
                        break
                    }
                }

                if (matches) {
                    return start + i + SAMSUNG_MARKER.size
                }
            }
            i++
        }
        return null
    }

    private fun isMp4At(file: RandomAccessFile, offset: Long): Boolean {
        if (offset + 8 > file.length()) {
            return false
        }

        val header = ByteArray(8)
        file.seek(offset)
        file.readFully(header)
        return String(header, 4, 4, Charsets.ISO_8859_1) == "ftyp"
    }
}
