package org.fossify.gallery.helpers

import android.content.Context
import android.net.Uri
import android.provider.MediaStore.Files
import android.provider.MediaStore.Files.FileColumns
import org.fossify.commons.extensions.getSizeFromContentUri
import org.fossify.commons.extensions.getStringValue
import java.io.DataInputStream
import java.io.FileInputStream

/** Other apps can share their own copy of a photo or video that is saved on the device too, this finds the saved file. */
object SavedCopyFinder {
    private const val MAX_FILE_SIZE = 100L * 1024 * 1024
    private const val BUFFER_SIZE = 64 * 1024

    /** Returns the path of the newest saved file with exactly the same content, or null if there isn't any. */
    fun getPath(context: Context, uri: Uri): String? {
        return try {
            val size = getSize(context, uri)
            if (size in 1..MAX_FILE_SIZE) findFile(context, uri, size) else null
        } catch (e: Exception) {
            null
        }
    }

    // not every app reports the size, the opened file knows it too
    private fun getSize(context: Context, uri: Uri): Long {
        val size = context.getSizeFromContentUri(uri)
        return if (size > 0) size else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
    }

    private fun findFile(context: Context, uri: Uri, size: Long): String? {
        // files in hidden folders have no media type, so this skips them
        val mediaTypes = "${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO}"
        val selection = "${FileColumns.SIZE} = ? AND ${FileColumns.MEDIA_TYPE} IN ($mediaTypes)"
        val cursor = context.contentResolver.query(
            Files.getContentUri("external"),
            arrayOf(FileColumns.DATA),
            selection,
            arrayOf(size.toString()),
            "${FileColumns.DATE_ADDED} DESC"
        )

        cursor?.use {
            while (cursor.moveToNext()) {
                val path = cursor.getStringValue(FileColumns.DATA)
                if (hasSameContent(context, uri, path, size)) {
                    return path
                }
            }
        }
        return null
    }

    private fun hasSameContent(context: Context, uri: Uri, path: String, size: Long): Boolean {
        return try {
            val sharedStream = context.contentResolver.openInputStream(uri) ?: return false
            DataInputStream(sharedStream).use { shared ->
                DataInputStream(FileInputStream(path)).use { saved ->
                    val sharedBytes = ByteArray(BUFFER_SIZE)
                    val savedBytes = ByteArray(BUFFER_SIZE)
                    var remaining = size
                    while (remaining > 0) {
                        val count = minOf(remaining, BUFFER_SIZE.toLong()).toInt()
                        shared.readFully(sharedBytes, 0, count)
                        saved.readFully(savedBytes, 0, count)
                        if (!sharedBytes.contentEquals(savedBytes)) {
                            return false
                        }
                        remaining -= count
                    }
                    shared.read() == -1 && saved.read() == -1
                }
            }
        } catch (e: Exception) {
            false
        }
    }
}
