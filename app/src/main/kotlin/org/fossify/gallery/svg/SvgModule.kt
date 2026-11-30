package org.fossify.gallery.svg

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.PictureDrawable

import com.bumptech.glide.Glide
import com.bumptech.glide.Registry
import com.bumptech.glide.annotation.GlideModule
import com.bumptech.glide.module.AppGlideModule
import com.caverock.androidsvg.SVG

import org.fossify.gallery.helpers.TiffByteBufferDecoder
import org.fossify.gallery.helpers.TiffStreamDecoder
import java.io.InputStream
import java.nio.ByteBuffer

@GlideModule
class SvgModule : AppGlideModule() {
    override fun registerComponents(context: Context, glide: Glide, registry: Registry) {
        registry.register(SVG::class.java, PictureDrawable::class.java, SvgDrawableTranscoder()).append(InputStream::class.java, SVG::class.java, SvgDecoder())
        registry.prepend(InputStream::class.java, Bitmap::class.java, TiffStreamDecoder(glide.bitmapPool))
        registry.prepend(ByteBuffer::class.java, Bitmap::class.java, TiffByteBufferDecoder(glide.bitmapPool))
    }

    override fun isManifestParsingEnabled() = false
}
