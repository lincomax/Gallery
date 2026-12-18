package org.fossify.gallery.views

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/** Shows a folder path on one line. If it doesn't fit, the first folders are replaced with "/...". */
class PathTextView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatTextView(context, attrs) {
    var path = ""
        set(value) {
            field = value
            text = value
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val availableWidth = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            val shortened = shortenPath(path) { paint.measureText(it) <= availableWidth }
            if (text.toString() != shortened) {
                text = shortened
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

internal fun shortenPath(path: String, fits: (String) -> Boolean): String {
    var shortened = path
    var rest = path
    while (!fits(shortened)) {
        val nextSlash = rest.indexOf('/', 1)
        // always keep the last folder
        if (nextSlash == -1 || nextSlash == rest.lastIndex) {
            break
        }
        rest = rest.substring(nextSlash)
        shortened = "/...$rest"
    }
    return shortened
}
