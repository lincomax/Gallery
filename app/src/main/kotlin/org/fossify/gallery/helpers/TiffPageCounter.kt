package org.fossify.gallery.helpers

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Counts the pages of a TIFF by following its list of directories, without reading the images. */
object TiffPageCounter {
    private const val TAG_NEW_SUBFILE_TYPE = 254
    private const val TYPE_SHORT = 3
    private const val ENTRY_SIZE = 12

    fun getPageCount(path: String): Int {
        return try {
            RandomAccessFile(path, "r").use { file -> countPages(file) }.coerceAtLeast(1)
        } catch (e: Exception) {
            1
        }
    }

    private fun countPages(file: RandomAccessFile): Int {
        val marker = ByteArray(2)
        file.readFully(marker)
        val order = if (marker[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        var offset = read(file, 4L, 4, order).int.toLong() and 0xFFFFFFFFL

        val visited = HashSet<Long>()
        var pages = 0
        while (offset != 0L && visited.add(offset)) {
            val entryCount = read(file, offset, 2, order).short.toInt() and 0xFFFF
            val directory = read(file, offset + 2, entryCount * ENTRY_SIZE + 4, order)
            if (!isReducedCopy(directory, entryCount)) {
                pages++
            }
            offset = directory.getInt(entryCount * ENTRY_SIZE).toLong() and 0xFFFFFFFFL
        }
        return pages
    }

    // some files store smaller copies of a page as extra directories
    private fun isReducedCopy(directory: ByteBuffer, entryCount: Int): Boolean {
        for (i in 0 until entryCount) {
            val start = i * ENTRY_SIZE
            if (directory.getShort(start).toInt() and 0xFFFF == TAG_NEW_SUBFILE_TYPE) {
                val isShort = directory.getShort(start + 2).toInt() == TYPE_SHORT
                val value = if (isShort) directory.getShort(start + 8).toInt() else directory.getInt(start + 8)
                return value and 1 != 0
            }
        }
        return false
    }

    private fun read(file: RandomAccessFile, offset: Long, size: Int, order: ByteOrder): ByteBuffer {
        val bytes = ByteArray(size)
        file.seek(offset)
        file.readFully(bytes)
        return ByteBuffer.wrap(bytes).order(order)
    }
}
