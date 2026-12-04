package org.fossify.gallery.helpers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.bumptech.glide.load.Option
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.ResourceDecoder
import com.bumptech.glide.load.engine.Resource
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapResource
import com.bumptech.glide.request.target.Target
import mil.nga.tiff.FieldTagType
import mil.nga.tiff.FileDirectory
import mil.nga.tiff.ImageWindow
import mil.nga.tiff.TiffReader
import java.io.File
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
    private const val COMPRESSION_JPEG = 7
    private const val COMPRESSION_CCITT_G4 = 4

    /** Which page of a multi-page TIFF to decode, counted from 0. Part of the cache key, so pages are cached separately. */
    @JvmField
    val PAGE: Option<Int> = Option.disk("org.fossify.gallery.TiffPage", 0) { keyBytes, value, messageDigest ->
        messageDigest.update(keyBytes)
        messageDigest.update(ByteBuffer.allocate(4).putInt(value).array())
    }

    // skip reduced-resolution copies of a page, which some files store as extra directories
    private fun getPages(bytes: ByteArray): List<FileDirectory> {
        return TiffReader.readTiff(bytes).fileDirectories.filter { directory ->
            val subfileType = directory.get(FieldTagType.NewSubfileType)?.values
            val value = ((subfileType as? Number) ?: ((subfileType as? List<*>)?.firstOrNull() as? Number))?.toInt() ?: 0
            (value and 1) == 0
        }
    }

    fun getPageCount(path: String): Int {
        return try {
            max(1, getPages(File(path).readBytes()).size)
        } catch (e: Exception) {
            1
        } catch (e: OutOfMemoryError) {
            1
        }
    }

    fun isTiff(header: ByteArray): Boolean {
        if (header.size < 4) {
            return false
        }

        val littleEndian = header[0] == 'I'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 42.toByte() && header[3] == 0.toByte()
        val bigEndian = header[0] == 'M'.code.toByte() && header[1] == 'M'.code.toByte() && header[2] == 0.toByte() && header[3] == 42.toByte()
        return littleEndian || bigEndian
    }

    fun decode(bytes: ByteArray, requestedWidth: Int, requestedHeight: Int, pool: BitmapPool?, page: Int = 0): Bitmap? {
        val pages = getPages(bytes)
        val directory = pages.getOrNull(page) ?: pages.firstOrNull() ?: return null
        val width = directory.imageWidth.toInt()
        val height = directory.imageHeight.toInt()
        if (width <= 0 || height <= 0) {
            return null
        }

        if (directory.compression == COMPRESSION_JPEG) {
            return decodeJpegCompressed(bytes, directory, width, height, requestedWidth, requestedHeight, pool)
        }

        if (directory.compression == COMPRESSION_CCITT_G4) {
            return decodeCcittG4(bytes, directory, width, height, requestedWidth, requestedHeight, pool)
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

    /**
     * Scanners and copiers often store each strip or tile of a TIFF as a regular JPEG.
     * Those are handed to Android's own JPEG decoder, which can also scale them down while decoding.
     */
    private fun decodeJpegCompressed(
        bytes: ByteArray, directory: FileDirectory, width: Int, height: Int, requestedWidth: Int, requestedHeight: Int, pool: BitmapPool?
    ): Bitmap? {
        // the decoder only scales by powers of 2
        var sampleSize = 1
        if (requestedWidth > 0 && requestedHeight > 0 && requestedWidth != Target.SIZE_ORIGINAL && requestedHeight != Target.SIZE_ORIGINAL) {
            while (width / (sampleSize * 2) >= requestedWidth && height / (sampleSize * 2) >= requestedHeight) {
                sampleSize *= 2
            }
        }

        while (width / sampleSize > MAX_SIDE || height / sampleSize > MAX_SIDE) {
            sampleSize *= 2
        }

        val tables = (directory.get(FieldTagType.JPEGTables)?.values as? List<*>)?.map { (it as Number).toByte() }?.toByteArray()
        val tileWidth = directory.tileWidth?.toInt() ?: 0
        val tileHeight = directory.tileHeight?.toInt() ?: 0
        val isTiled = tileWidth > 0 && tileHeight > 0 && directory.tileOffsets != null
        val offsets: List<Number> = (if (isTiled) directory.tileOffsets else directory.stripOffsets) ?: return null
        val counts: List<Number> = (if (isTiled) directory.tileByteCounts else directory.stripByteCounts) ?: return null
        val segmentWidth = if (isTiled) tileWidth else width
        val segmentHeight = if (isTiled) tileHeight else (directory.rowsPerStrip?.toInt()?.takeIf { it > 0 } ?: height)
        val columns = (width + segmentWidth - 1) / segmentWidth

        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        if (offsets.size == 1) {
            val segment = jpegSegment(bytes, offsets[0], counts.firstOrNull() ?: return null, tables) ?: return null
            return BitmapFactory.decodeByteArray(segment, 0, segment.size, options)
        }

        val outWidth = (width + sampleSize - 1) / sampleSize
        val outHeight = (height + sampleSize - 1) / sampleSize
        val bitmap = pool?.get(outWidth, outHeight, Bitmap.Config.ARGB_8888) ?: Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0)
        val canvas = Canvas(bitmap)
        for (i in offsets.indices) {
            val segment = jpegSegment(bytes, offsets[i], counts.getOrNull(i) ?: continue, tables) ?: continue
            val piece = BitmapFactory.decodeByteArray(segment, 0, segment.size, options) ?: continue
            val left = (i % columns) * segmentWidth / sampleSize.toFloat()
            val top = (i / columns) * segmentHeight / sampleSize.toFloat()
            canvas.drawBitmap(piece, left, top, null)
            piece.recycle()
        }
        return bitmap
    }

    /**
     * Black and white document scans and faxes. When scaling down, the pixels of each block are averaged into gray,
     * so thin lines and small text stay visible.
     */
    private fun decodeCcittG4(
        bytes: ByteArray, directory: FileDirectory, width: Int, height: Int, requestedWidth: Int, requestedHeight: Int, pool: BitmapPool?
    ): Bitmap? {
        if (directory.tileOffsets != null) {
            return null
        }

        var sampleSize = 1
        if (requestedWidth > 0 && requestedHeight > 0 && requestedWidth != Target.SIZE_ORIGINAL && requestedHeight != Target.SIZE_ORIGINAL) {
            sampleSize = max(1, min(width / requestedWidth, height / requestedHeight))
        }

        while (width / sampleSize > MAX_SIDE || height / sampleSize > MAX_SIDE) {
            sampleSize++
        }

        val offsets: List<Number> = directory.stripOffsets ?: return null
        val counts: List<Number> = directory.stripByteCounts ?: return null
        val rowsPerStrip = directory.rowsPerStrip?.toInt()?.takeIf { it > 0 } ?: height
        val fillOrder = directory.get(FieldTagType.FillOrder)?.values
        val reverseBits = ((fillOrder as? Number) ?: ((fillOrder as? List<*>)?.firstOrNull() as? Number))?.toInt() == 2
        // a set bit is a pixel coded as black, which shows white when the image says BlackIsZero
        val setBitIsBlack = (directory.photometricInterpretation ?: 0) == 0

        val outWidth = max(1, width / sampleSize)
        val outHeight = max(1, height / sampleSize)
        val bitmap = pool?.get(outWidth, outHeight, Bitmap.Config.ARGB_8888) ?: Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(-1)
        val rowBytes = (width + 7) / 8
        val blockCounts = IntArray(outWidth)
        val rowPixels = IntArray(outWidth)
        val blockSize = sampleSize * sampleSize
        var y = 0

        for (strip in offsets.indices) {
            val start = offsets[strip].toLong()
            val length = counts.getOrNull(strip)?.toLong() ?: break
            val rows = min(rowsPerStrip, height - y)
            if (rows <= 0 || start < 0 || start + length > bytes.size) {
                break
            }

            val packed = CcittG4Decoder.decode(bytes, start.toInt(), length.toInt(), width, rows, reverseBits)
            for (row in 0 until rows) {
                val outY = y / sampleSize
                if (outY < outHeight) {
                    val rowStart = row * rowBytes
                    for (byteIndex in 0 until rowBytes) {
                        val value = packed[rowStart + byteIndex].toInt() and 0xFF
                        if (value == 0) {
                            continue
                        }

                        for (bit in 0 until 8) {
                            if ((value and (0x80 shr bit)) != 0) {
                                val outX = (byteIndex * 8 + bit) / sampleSize
                                if (outX < outWidth) {
                                    blockCounts[outX]++
                                }
                            }
                        }
                    }

                    if (y % sampleSize == sampleSize - 1 || y == height - 1) {
                        for (x in 0 until outWidth) {
                            val setShare = blockCounts[x].toFloat() / blockSize
                            val gray = ((if (setBitIsBlack) 1f - setShare else setShare) * 255).roundToInt().coerceIn(0, 255)
                            rowPixels[x] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                            blockCounts[x] = 0
                        }
                        bitmap.setPixels(rowPixels, 0, outWidth, 0, outY, outWidth, 1)
                    }
                }
                y++
            }
        }
        return bitmap
    }

    // a strip or tile can leave out the shared JPEG tables, which are then stored once in the JPEGTables tag
    private fun jpegSegment(bytes: ByteArray, offset: Number, count: Number, tables: ByteArray?): ByteArray? {
        val start = offset.toLong()
        val end = start + count.toLong()
        if (start < 0 || end > bytes.size || end <= start) {
            return null
        }

        val segment = bytes.copyOfRange(start.toInt(), end.toInt())
        val hasTables = tables != null && tables.size > 4 &&
            tables[tables.size - 2] == 0xFF.toByte() && tables[tables.size - 1] == 0xD9.toByte()
        val segmentHasSoi = segment.size > 2 && segment[0] == 0xFF.toByte() && segment[1] == 0xD8.toByte()
        return if (hasTables && segmentHasSoi) {
            tables!!.copyOfRange(0, tables.size - 2) + segment.copyOfRange(2, segment.size)
        } else {
            segment
        }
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
        val bitmap = TiffBitmapDecoder.decode(source.readBytes(), width, height, pool, options.get(TiffBitmapDecoder.PAGE) ?: 0) ?: return null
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
        val bitmap = TiffBitmapDecoder.decode(bytes, width, height, pool, options.get(TiffBitmapDecoder.PAGE) ?: 0) ?: return null
        return BitmapResource.obtain(bitmap, pool)
    }
}
