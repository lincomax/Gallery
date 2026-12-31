package org.fossify.gallery.extensions

import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isJpg
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.isPng
import org.fossify.commons.extensions.isWebP
import org.fossify.commons.helpers.photoExtensions
import java.io.File
import java.io.RandomAccessFile

// image formats this app shows on top of the ones listed in Fossify Commons
val tiffExtensions = arrayOf(".tif", ".tiff")

val galleryPhotoExtensions: Array<String>
    get() = photoExtensions + tiffExtensions

fun String.isTiff() = tiffExtensions.any { endsWith(it, true) }

fun String.isGalleryImage() = isImageFast() || isTiff()

fun String.isGalleryMediaFile() = isMediaFile() || isTiff()

fun File.isGalleryImage() = absolutePath.isGalleryImage()

fun File.isGalleryMediaFile() = absolutePath.isGalleryMediaFile()

// the only formats a rotated image can be written in, anything else would become JPG data with a wrong extension
fun String.canStoreRotatedImage() = isJpg() || isPng() || isWebP()

// rotating animated images would leave just their first frame
fun String.canOverwriteWithRotatedImage() = isJpg() || (canStoreRotatedImage() && !isAnimatedPngOrWebP(File(this)))

private fun isAnimatedPngOrWebP(file: File): Boolean {
    return try {
        RandomAccessFile(file, "r").use { input ->
            val header = ByteArray(21)
            input.readFully(header)
            if (String(header, 8, 8, Charsets.ISO_8859_1) == "WEBPVP8X") {
                return header[20].toInt() and 0x02 != 0
            }

            if (String(header, 1, 3, Charsets.ISO_8859_1) != "PNG") {
                return false
            }

            // an animated PNG has an acTL chunk before the image data
            var position = 8L
            var type = ""
            while (type != "acTL" && type != "IDAT" && type != "IEND") {
                input.seek(position)
                position += (input.readInt().toLong() and 0xFFFFFFFFL) + 12
                val typeBytes = ByteArray(4)
                input.readFully(typeBytes)
                type = String(typeBytes, Charsets.ISO_8859_1)
            }
            type == "acTL"
        }
    } catch (_: Exception) {
        false
    }
}
