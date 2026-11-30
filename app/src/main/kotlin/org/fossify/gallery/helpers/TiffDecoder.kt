package org.fossify.gallery.helpers

import android.graphics.Bitmap
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.ResourceDecoder
import com.bumptech.glide.load.engine.Resource
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapResource
import com.bumptech.glide.request.target.Target
import mil.nga.tiff.FileDirectory
import mil.nga.tiff.ImageWindow
import mil.nga.tiff.TiffReader
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Decodes TIFF images, which Android can't decode by itself.
 * The image is read in horizontal bands and scaled down while reading, so large scans don't run out of memory.
 */
object TiffBitmapDecoder {
    // keep decoded images at a size the screen can show sharply without using too much memory
    private const val MAX_SIDE = 4096
    private const val BAND_ROWS = 64

    fun isTiff(header: ByteArray): Boolean {
        if (header.size < 4) {
            return false
        }

        val littleEndian = header[0] == 'I'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 42.toByte() && header[3] == 0.toByte()
        val bigEndian = header[0] == 'M'.code.toByte() && header[1] == 'M'.code.toByte() && header[2] == 0.toByte() && header[3] == 42.toByte()
        return littleEndian || bigEndian
    }

    fun decode(bytes: ByteArray, requestedWidth: Int, requestedHeight: Int, pool: BitmapPool?): Bitmap? {
        val directory = TiffReader.readTiff(bytes).fileDirectory ?: return null
        val width = directory.imageWidth.toInt()
        val height = directory.imageHeight.toInt()
        if (width <= 0 || height <= 0) {
            return null
        }

        var sampleSize = 1
        if (requestedWidth > 0 && requestedHeight > 0 && requestedWidth != Target.SIZE_ORIGINAL && requestedHeight != Target.SIZE_ORIGINAL) {
            sampleSize = max(1, min(width / requestedWidth, height / requestedHeight))
        }

        while (width / sampleSize > MAX_SIDE || height / sampleSize > MAX_SIDE) {
            sampleSize++
        }

        val outWidth = max(1, width / sampleSize)
        val outHeight = max(1, height / sampleSize)
        val bitmap = pool?.get(outWidth, outHeight, Bitmap.Config.ARGB_8888) ?: Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val converter = PixelConverter(directory)
        val row = IntArray(outWidth)

        var outY = 0
        while (outY < outHeight) {
            // read a band of rows at once, so compressed strips aren't unpacked once per row
            val bandStart = outY * sampleSize
            val bandEnd = min(height, bandStart + max(BAND_ROWS, sampleSize))
            val rasters = directory.readRasters(ImageWindow(0, bandStart, width, bandEnd))

            while (outY < outHeight && outY * sampleSize < bandEnd) {
                val y = outY * sampleSize - bandStart
                for (outX in 0 until outWidth) {
                    row[outX] = converter.toColor(rasters.getPixel(outX * sampleSize, y))
                }
                bitmap.setPixels(row, 0, outWidth, 0, outY, outWidth, 1)
                outY++
            }
        }

        return bitmap
    }

    private class PixelConverter(directory: FileDirectory) {
        private val photometric = directory.photometricInterpretation ?: 1
        private val samplesPerPixel = directory.samplesPerPixel
        private val bits = directory.bitsPerSample ?: listOf(8)
        private val isFloat = (directory.maxSampleFormat ?: 1) == 3
        private val colorMap = if (photometric == 3) directory.colorMap else null
        private val maxValues = DoubleArray(max(samplesPerPixel, 1)) { index ->
            val sampleBits = bits.getOrNull(index) ?: bits.first()
            if (sampleBits >= 31) Int.MAX_VALUE.toDouble() else ((1L shl sampleBits) - 1).toDouble()
        }

        private fun channel(pixel: Array<Number>, index: Int): Int {
            val value = pixel.getOrNull(index)?.toDouble() ?: return 0
            val scaled = if (isFloat) value * 255 else value * 255 / maxValues.getOrElse(index) { 255.0 }
            return scaled.roundToInt().coerceIn(0, 255)
        }

        fun toColor(pixel: Array<Number>): Int {
            var alpha = 255
            val red: Int
            val green: Int
            val blue: Int

            when (photometric) {
                // white is zero
                0 -> {
                    val gray = 255 - channel(pixel, 0)
                    red = gray
                    green = gray
                    blue = gray
                    if (samplesPerPixel >= 2) alpha = channel(pixel, 1)
                }

                2 -> {
                    red = channel(pixel, 0)
                    green = channel(pixel, 1)
                    blue = channel(pixel, 2)
                    if (samplesPerPixel >= 4) alpha = channel(pixel, 3)
                }

                // palette
                3 -> {
                    val map = colorMap
                    val index = pixel.getOrNull(0)?.toInt() ?: 0
                    if (map != null && map.size >= 3) {
                        val count = map.size / 3
                        val i = index.coerceIn(0, count - 1)
                        red = map[i] shr 8
                        green = map[i + count] shr 8
                        blue = map[i + 2 * count] shr 8
                    } else {
                        red = index and 0xFF
                        green = red
                        blue = red
                    }
                }

                // CMYK
                5 -> {
                    val c = channel(pixel, 0) / 255.0
                    val m = channel(pixel, 1) / 255.0
                    val yellow = channel(pixel, 2) / 255.0
                    val k = if (samplesPerPixel >= 4) channel(pixel, 3) / 255.0 else 0.0
                    red = (255 * (1 - c) * (1 - k)).roundToInt()
                    green = (255 * (1 - m) * (1 - k)).roundToInt()
                    blue = (255 * (1 - yellow) * (1 - k)).roundToInt()
                }

                // black is zero, and anything else is shown as grayscale
                else -> {
                    val gray = channel(pixel, 0)
                    red = gray
                    green = gray
                    blue = gray
                    if (samplesPerPixel >= 2) alpha = channel(pixel, 1)
                }
            }

            return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
}

class TiffStreamDecoder(private val pool: BitmapPool) : ResourceDecoder<InputStream, Bitmap> {
    override fun handles(source: InputStream, options: Options): Boolean {
        val header = ByteArray(4)
        var read = 0
        while (read < 4) {
            val count = source.read(header, read, 4 - read)
            if (count <= 0) {
                return false
            }
            read += count
        }
        return TiffBitmapDecoder.isTiff(header)
    }

    override fun decode(source: InputStream, width: Int, height: Int, options: Options): Resource<Bitmap>? {
        val bitmap = TiffBitmapDecoder.decode(source.readBytes(), width, height, pool) ?: return null
        return BitmapResource.obtain(bitmap, pool)
    }
}

class TiffByteBufferDecoder(private val pool: BitmapPool) : ResourceDecoder<ByteBuffer, Bitmap> {
    override fun handles(source: ByteBuffer, options: Options): Boolean {
        if (source.remaining() < 4) {
            return false
        }

        val start = source.position()
        val header = ByteArray(4) { source.get(start + it) }
        return TiffBitmapDecoder.isTiff(header)
    }

    override fun decode(source: ByteBuffer, width: Int, height: Int, options: Options): Resource<Bitmap>? {
        val buffer = source.duplicate()
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val bitmap = TiffBitmapDecoder.decode(bytes, width, height, pool) ?: return null
        return BitmapResource.obtain(bitmap, pool)
    }
}
