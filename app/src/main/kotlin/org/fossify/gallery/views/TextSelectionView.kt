package org.fossify.gallery.views

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.fossify.commons.extensions.getProperPrimaryColor
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Shows a photo fitted to the screen with the words found in it. Tap a word to select it, drag across words to select a range,
 * and drag the handles to change where the selection starts and ends.
 */
class TextSelectionView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    /** One recognized word, its box in bitmap pixels and the text that follows it (space or line break). */
    class Word(val text: String, val box: Rect, var separator: String)

    var onSelectionChanged: (() -> Unit)? = null

    private var bitmap: Bitmap? = null
    private var words: List<Word> = emptyList()
    private var selStart = -1
    private var selEnd = -1

    private val density = resources.displayMetrics.density
    private val accent = context.getProperPrimaryColor()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.WHITE, 0.18f) }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(accent, 0.45f) }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }

    private val matrix = Matrix()
    private val inverse = Matrix()
    private val tmpRect = RectF()
    private val handleRadius = 11 * density
    private val handleTouchRadius = 32 * density
    private val tapSlop = 12 * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private fun withAlpha(color: Int, alpha: Float) = Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private enum class Drag { NONE, PENDING, RANGE, START, END }

    private var drag = Drag.NONE
    private var downX = 0f
    private var downY = 0f
    private var anchor = -1

    val hasWords get() = words.isNotEmpty()
    val hasSelection get() = selStart >= 0
    val isDragging get() = drag == Drag.RANGE || drag == Drag.START || drag == Drag.END

    /** The selected words and handles in view pixels, so the floating Copy/Share bar can sit above them. */
    fun getSelectionBounds(out: Rect) {
        if (selStart < 0) {
            out.setEmpty()
            return
        }

        val bounds = RectF(screenBox(words[selStart]))
        for (i in selStart + 1..selEnd) {
            bounds.union(screenBox(words[i]))
        }
        bounds.bottom += handleRadius * 2
        bounds.roundOut(out)
    }

    fun setContent(bitmap: Bitmap, words: List<Word>) {
        this.bitmap = bitmap
        this.words = words
        clearSelection()
        updateMatrix()
        invalidate()
    }

    fun selectAll() {
        if (words.isNotEmpty()) {
            setSelection(0, words.lastIndex)
        }
    }

    fun clearSelection() {
        setSelection(-1, -1)
    }

    fun getSelectedText(): String {
        if (selStart < 0) {
            return ""
        }

        val sb = StringBuilder()
        for (i in selStart..selEnd) {
            sb.append(words[i].text)
            if (i < selEnd) {
                sb.append(words[i].separator)
            }
        }
        return sb.toString()
    }

    private fun setSelection(start: Int, end: Int) {
        val newStart = min(start, end)
        val newEnd = max(start, end)
        if (newStart != selStart || newEnd != selEnd) {
            selStart = newStart
            selEnd = newEnd
            invalidate()
            onSelectionChanged?.invoke()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMatrix()
    }

    // fit the photo inside the view, centered, like the viewer does
    private fun updateMatrix() {
        val bmp = bitmap ?: return
        if (width == 0 || height == 0) {
            return
        }

        val scale = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        matrix.setScale(scale, scale)
        matrix.postTranslate((width - bmp.width * scale) / 2f, (height - bmp.height * scale) / 2f)
        matrix.invert(inverse)
    }

    private fun screenBox(word: Word): RectF {
        tmpRect.set(word.box)
        matrix.mapRect(tmpRect)
        return tmpRect
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        canvas.drawBitmap(bmp, matrix, bitmapPaint)

        val corner = 3 * density
        words.forEachIndexed { index, word ->
            val box = screenBox(word)
            val paint = if (selStart >= 0 && index in selStart..selEnd) selectedPaint else wordPaint
            canvas.drawRoundRect(box, corner, corner, paint)
        }

        if (selStart >= 0) {
            val start = startHandle()
            val end = endHandle()
            drawHandle(canvas, start[0], start[1], true)
            drawHandle(canvas, end[0], end[1], false)
        }
    }

    // a round handle hanging below the corner of the selection, with a pointed side toward the text
    private fun drawHandle(canvas: Canvas, x: Float, y: Float, isStart: Boolean) {
        val cx = if (isStart) x - handleRadius else x + handleRadius
        val cy = y + handleRadius
        canvas.drawCircle(cx, cy, handleRadius, handlePaint)
        val left = if (isStart) cx else x
        canvas.drawRect(left, y, left + handleRadius, y + handleRadius, handlePaint)
    }

    private fun startHandle(): FloatArray {
        val box = screenBox(words[selStart])
        return floatArrayOf(box.left, box.bottom)
    }

    private fun endHandle(): FloatArray {
        val box = screenBox(words[selEnd])
        return floatArrayOf(box.right, box.bottom)
    }

    private fun isNearHandle(handle: FloatArray, isStart: Boolean, x: Float, y: Float): Boolean {
        val cx = if (isStart) handle[0] - handleRadius else handle[0] + handleRadius
        val cy = handle[1] + handleRadius
        return hypot(x - cx, y - cy) <= handleTouchRadius
    }

    // the word under the finger, with a little room around each word so small text is easier to hit
    private fun wordAt(x: Float, y: Float): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        words.forEachIndexed { index, word ->
            val distance = distanceToBox(screenBox(word), x, y)
            if (distance <= tapSlop && distance < bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }

    // while dragging, the selection follows the closest word, preferring words on the same line as the finger
    private fun nearestWord(x: Float, y: Float): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        words.forEachIndexed { index, word ->
            val box = screenBox(word)
            val dx = if (x < box.left) box.left - x else if (x > box.right) x - box.right else 0f
            val dy = if (y < box.top) box.top - y else if (y > box.bottom) y - box.bottom else 0f
            val distance = dx + dy * 3
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }

    private fun distanceToBox(box: RectF, x: Float, y: Float): Float {
        val dx = max(0f, max(box.left - x, x - box.right))
        val dy = max(0f, max(box.top - y, y - box.bottom))
        return hypot(dx, dy)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (words.isEmpty()) {
            return false
        }

        // handles sit a bit below the text, so they are checked in screen space before mapping to words
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                drag = when {
                    selStart >= 0 && isNearHandle(endHandle(), false, x, y) -> Drag.END
                    selStart >= 0 && isNearHandle(startHandle(), true, x, y) -> Drag.START
                    else -> Drag.PENDING
                }
                anchor = if (drag == Drag.START) selEnd else if (drag == Drag.END) selStart else wordAt(x, y)
                parent?.requestDisallowInterceptTouchEvent(true)
                if (isDragging) {
                    onSelectionChanged?.invoke()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (drag == Drag.PENDING && (abs(x - downX) > touchSlop || abs(y - downY) > touchSlop)) {
                    drag = if (anchor >= 0) Drag.RANGE else Drag.NONE
                    if (isDragging) {
                        onSelectionChanged?.invoke()
                    }
                }

                if (drag == Drag.RANGE || drag == Drag.START || drag == Drag.END) {
                    // the finger hides the text under it, so follow a point a little above the finger when moving a handle
                    val targetY = if (drag == Drag.RANGE) y else y - handleRadius * 2
                    val word = nearestWord(x, targetY)
                    if (word >= 0) {
                        setSelection(anchor, word)
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                val wasDragging = isDragging
                if (drag == Drag.PENDING) {
                    if (anchor >= 0) setSelection(anchor, anchor) else clearSelection()
                }
                drag = Drag.NONE
                if (wasDragging || hasSelection) {
                    onSelectionChanged?.invoke()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                drag = Drag.NONE
                onSelectionChanged?.invoke()
            }
        }
        return true
    }
}
