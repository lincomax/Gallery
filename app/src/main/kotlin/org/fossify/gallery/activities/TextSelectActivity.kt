package org.fossify.gallery.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivityTextSelectBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.hideSystemUI
import org.fossify.gallery.views.TextSelectionView
import java.text.Normalizer
import kotlin.concurrent.thread

/** Finds the text in a photo with ML Kit, all on the device and offline, and lets you select, copy and share it. */
class TextSelectActivity : SimpleActivity() {
    companion object {
        const val PATH = "path"

        // big enough for small print, small enough to keep recognition quick
        private const val MAX_SIDE = 2560
        private val ACCENTS = Regex("\\p{Mn}+")

        private const val MENU_COPY = 1
        private const val MENU_SHARE = 2
        private const val MENU_SELECT_ALL = 3
    }

    private val binding by viewBinding(ActivityTextSelectBinding::inflate)

    @Volatile
    private var isClosing = false

    private var actionMode: ActionMode? = null
    private val selectionBounds = Rect()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        // open in place over the photo, with the viewer's background and no bars, so it feels like the same screen
        overridePendingTransition(0, 0)
        binding.root.setBackgroundColor(if (config.blackBackground) Color.BLACK else getProperBackgroundColor())

        val path = intent.getStringExtra(PATH)
        if (path == null) {
            finish()
            return
        }

        binding.textSelectionView.onSelectionChanged = { updateActionMode() }

        findText(path)
    }

    override fun onResume() {
        super.onResume()
        hideSystemUI()
    }

    // back clears a selection first, then returns to the photo
    override fun onBackPressedCompat(): Boolean {
        if (binding.textSelectionView.hasSelection) {
            binding.textSelectionView.clearSelection()
        } else {
            finish()
        }
        return true
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        isClosing = true
        super.onDestroy()
    }

    // Android's own floating text bar, shown above the selection and hidden while a selection is being dragged
    private fun updateActionMode() {
        val view = binding.textSelectionView
        if (!view.hasSelection || view.isDragging) {
            actionMode?.finish()
            return
        }

        val mode = actionMode
        if (mode == null) {
            actionMode = view.startActionMode(actionModeCallback, ActionMode.TYPE_FLOATING)
        } else {
            mode.invalidateContentRect()
        }
    }

    private val actionModeCallback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.add(Menu.NONE, MENU_COPY, 0, android.R.string.copy)
            menu.add(Menu.NONE, MENU_SHARE, 1, org.fossify.commons.R.string.share)
            menu.add(Menu.NONE, MENU_SELECT_ALL, 2, android.R.string.selectAll)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                MENU_COPY -> {
                    copySelection()
                    binding.textSelectionView.clearSelection()
                }

                MENU_SHARE -> shareSelection()
                MENU_SELECT_ALL -> binding.textSelectionView.selectAll()
                else -> return false
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            if (actionMode == mode) {
                actionMode = null
            }
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            binding.textSelectionView.getSelectionBounds(selectionBounds)
            outRect.set(selectionBounds)
        }
    }

    private fun findText(path: String) {
        thread {
            // load and read separately, so the photo still shows if reading the text fails
            var bitmap: Bitmap? = null
            var words: List<TextSelectionView.Word> = emptyList()
            var error: Throwable? = null
            try {
                bitmap = loadBitmap(path)
                words = recognize(bitmap)
            } catch (e: Throwable) {
                error = (e as? java.util.concurrent.ExecutionException)?.cause ?: e
            }

            val loaded = bitmap
            val found = words
            val failure = error

            runOnUiThread {
                if (isClosing || isDestroyed) {
                    return@runOnUiThread
                }

                binding.textSelectProgress.beGone()
                loaded?.let { binding.textSelectionView.setContent(it, found) }
                when {
                    failure != null -> {
                        // debug builds show what went wrong, to make failures easy to track down
                        val reason = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
                        binding.textSelectStatus.text = getString(R.string.text_reading_failed, reason)
                        binding.textSelectStatusHolder.beVisible()
                    }

                    found.isEmpty() -> {
                        binding.textSelectStatus.setText(R.string.no_text_found)
                        binding.textSelectStatusHolder.beVisible()
                    }

                    else -> {
                        binding.textSelectStatusHolder.beGone()
                        toast(R.string.select_text_hint)
                    }
                }
            }
        }
    }

    // Glide applies the EXIF rotation and handles the same formats as the viewer, TIFF included
    private fun loadBitmap(path: String): Bitmap {
        return Glide.with(applicationContext)
            .asBitmap()
            .load(path)
            .format(DecodeFormat.PREFER_ARGB_8888)
            .disallowHardwareConfig()
            .downsample(DownsampleStrategy.CENTER_INSIDE)
            .override(MAX_SIDE, MAX_SIDE)
            .submit()
            .get()
    }

    private fun recognize(bitmap: Bitmap): List<TextSelectionView.Word> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
            // ML Kit gives blocks of lines of words, but its block order jumps around on tables and lists,
            // so collect the lines and put them back in reading order, top to bottom and left to right
            val lines = ArrayList<OcrLine>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val lineWords = line.elements.mapNotNull { element ->
                        val box = element.boundingBox ?: return@mapNotNull null
                        val text = stripAccents(element.text).trim()
                        if (text.isEmpty() || box.isEmpty) null else TextSelectionView.Word(text, box, " ")
                    }

                    if (lineWords.isNotEmpty()) {
                        val box = Rect(lineWords.first().box)
                        lineWords.forEach { box.union(it.box) }
                        lines.add(OcrLine(box, lineWords))
                    }
                }
            }

            val words = ArrayList<TextSelectionView.Word>()
            for (row in groupIntoRows(lines)) {
                for (line in row) {
                    words.addAll(line.words)
                }
                words.lastOrNull()?.separator = "\n"
            }
            return words
        } finally {
            recognizer.close()
        }
    }

    private class OcrLine(val box: Rect, val words: List<TextSelectionView.Word>)

    // lines that sit side by side, like a number next to its description, form one row
    private fun groupIntoRows(lines: List<OcrLine>): List<List<OcrLine>> {
        val rows = ArrayList<MutableList<OcrLine>>()
        for (line in lines.sortedBy { it.box.centerY() }) {
            val row = rows.lastOrNull()
            if (row != null && row.any { isSameRow(it.box, line.box) }) {
                row.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }
        return rows.map { orderRow(it) }
    }

    // two lines are on the same row when they overlap by at least half the height of the shorter one
    private fun isSameRow(a: Rect, b: Rect): Boolean {
        val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return overlap > minOf(a.height(), b.height()) / 2
    }

    // within a row, go column by column from the left, and top to bottom inside a column (a cell can have two lines)
    private fun orderRow(row: List<OcrLine>): List<OcrLine> {
        val columns = ArrayList<MutableList<OcrLine>>()
        var columnRight = Int.MIN_VALUE
        for (line in row.sortedBy { it.box.left }) {
            if (columns.isNotEmpty() && line.box.left < columnRight) {
                columns.last().add(line)
                columnRight = maxOf(columnRight, line.box.right)
            } else {
                columns.add(mutableListOf(line))
                columnRight = line.box.right
            }
        }
        return columns.flatMap { column -> column.sortedBy { it.box.top } }
    }

    // the Latin model sometimes misreads plain letters as accented ones, like ó or Ü, so read everything as plain letters
    private fun stripAccents(text: String): String {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "")
    }

    private fun copySelection() {
        val text = binding.textSelectionView.getSelectedText()
        if (text.isEmpty()) {
            return
        }

        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.select_text), text))
        // Android 13 and newer show their own note when something is copied
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            toast(R.string.text_copied)
        }
    }

    private fun shareSelection() {
        val text = binding.textSelectionView.getSelectedText()
        if (text.isEmpty()) {
            return
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, null))
    }
}
