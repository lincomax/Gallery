package org.fossify.gallery.svg

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.PictureDrawable
import android.widget.ImageView

import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.ImageViewTarget
import com.bumptech.glide.request.target.Target
import kotlin.math.max

class SvgSoftwareLayerSetter : RequestListener<PictureDrawable> {

    override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<PictureDrawable>, isFirstResource: Boolean): Boolean {
        val view = (target as ImageViewTarget<*>).view
        view.setLayerType(ImageView.LAYER_TYPE_NONE, null)
        return false
    }

    override fun onResourceReady(
        resource: PictureDrawable,
        model: Any,
        target: Target<PictureDrawable>,
        dataSource: DataSource,
        isFirstResource: Boolean
    ): Boolean {
        val view = (target as ImageViewTarget<*>).view
        view.setLayerType(ImageView.LAYER_TYPE_SOFTWARE, null)

        // dark drawings without their own background vanish on the black viewer, so show them on white
        if (isDark(resource)) {
            val drawable: Drawable = LayerDrawable(arrayOf(ColorDrawable(Color.WHITE), resource))
            view.setImageDrawable(drawable)
            return true
        }
        return false
    }

    private fun isDark(drawable: PictureDrawable): Boolean {
        val picture = drawable.picture ?: return false
        if (picture.width <= 0 || picture.height <= 0) {
            return false
        }

        return try {
            // a small render is enough to judge the colors
            val scale = SAMPLE_SIZE.toFloat() / max(picture.width, picture.height)
            val width = max(1, (picture.width * scale).toInt())
            val height = max(1, (picture.height * scale).toInt())
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                scale(scale, scale)
                drawPicture(picture)
            }

            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            bitmap.recycle()

            var weightedLuminance = 0.0
            var totalAlpha = 0.0
            var brightAlpha = 0.0
            for (pixel in pixels) {
                val alpha = Color.alpha(pixel) / 255.0
                if (alpha == 0.0) {
                    continue
                }

                val luminance = (0.2126 * Color.red(pixel) + 0.7152 * Color.green(pixel) + 0.0722 * Color.blue(pixel)) / 255.0
                weightedLuminance += luminance * alpha
                totalAlpha += alpha
                if (luminance >= DARK_THRESHOLD) {
                    brightAlpha += alpha
                }
            }

            // dark icons with a bright logo or text are still visible on black
            totalAlpha > 0
                && weightedLuminance / totalAlpha < DARK_THRESHOLD
                && brightAlpha / totalAlpha < MAX_BRIGHT_SHARE
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private const val SAMPLE_SIZE = 64
        private const val DARK_THRESHOLD = 0.25
        private const val MAX_BRIGHT_SHARE = 0.03
    }
}
