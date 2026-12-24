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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.insetsController
import org.fossify.commons.extensions.setNavigationBarAppearance
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivityTextSelectBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.OcrCorrector
import org.fossify.gallery.helpers.OcrDictionary
import org.fossify.gallery.helpers.OcrLayout
import org.fossify.gallery.helpers.OcrLine
import org.fossify.gallery.helpers.OcrWord
import org.fossify.gallery.helpers.OfflineMlKit
import org.fossify.gallery.views.TextSelectionView
import java.text.Normalizer
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import kotlin.math.max

/** Finds the text in a photo with ML Kit, all on the device and offline, and lets you select, copy and share it. */
class TextSelectActivity : SimpleActivity() {
    companion object {
        const val PATH = "path"

        // full resolution for phone photos, small print reads much better that way; only very large images get shrunk
        private const val MAX_SIDE = 4096
        private const val WORDS = "ocr/words_en.txt"

        // ML Kit is surer than this about normal print
        private const val SURE = 0.85
        private const val STRETCH = 1.14f
        private val ACCENTS = Regex("\\p{Mn}+")
        private val OTHER_LETTERS = mapOf('ø' to 'o', 'Ø' to 'O', 'đ' to 'd', 'Đ' to 'D', 'ł' to 'l', 'Ł' to 'L', 'ı' to 'i', 'ß' to 'B')

        private const val MENU_COPY = 1
        private const val MENU_SHARE = 2
        private const val MENU_SELECT_ALL = 3
    }

    private val binding by viewBinding(ActivityTextSelectBinding::inflate)

    @Volatile
    private var isClosing = false

    private var actionMode: ActionMode? = null
    private val selectionBounds = Rect()
    private val backgroundColor get() = if (config.blackBackground) Color.BLACK else getProperBackgroundColor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        // open in place over the photo, with the viewer's background and no top bar, so it feels like the same screen
        overridePendingTransition(0, 0)
        binding.root.setBackgroundColor(backgroundColor)

        val path = intent.getStringExtra(PATH)
        if (path == null) {
            finish()
            return
        }

        binding.textSelectionView.onSelectionChanged = { updateActionMode() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.textSelectionView) { _, insets ->
            // the navigation buttons, there is nothing in the way with gestures
            val covered = insets.getInsets(WindowInsetsCompat.Type.tappableElement())
            binding.textSelectionView.setCoveredEdges(covered.left, covered.right, covered.bottom)
            insets
        }

        findText(path)
    }

    // full screen, but with the navigation bar, since tapping doesn't bring it back here like it does in the viewer
    override fun onResume() {
        super.onResume()
        window.setNavigationBarAppearance(backgroundColor)
        window.insetsController().apply {
            hide(WindowInsetsCompat.Type.statusBars())
            show(WindowInsetsCompat.Type.navigationBars())
        }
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
        // loading the words takes a moment, so that happens while the photo is being read
        val corrector = FutureTask { OcrCorrector(OcrDictionary(assets.open(WORDS)), config.getTextToKeepList()) }
        thread { corrector.run() }

        thread {
            // step by step, so the photo still shows if reading the text fails, and the text if correcting it fails
            var bitmap: Bitmap? = null
            var rows = emptyList<List<OcrWord>>()
            var error: Throwable? = null
            try {
                bitmap = loadBitmap(path)
                rows = recognize(bitmap)
                rows = corrector.get().correct(rows)
            } catch (e: Throwable) {
                error = (e as? ExecutionException)?.cause ?: e
            }

            val loaded = bitmap
            val found = rows.flatMap { row ->
                row.mapIndexed { index, word -> TextSelectionView.Word(word.text, word.box, if (index == row.lastIndex) "\n" else " ") }
            }

            // debug builds show what went wrong, to make failures easy to track down
            val failure = error?.let { getString(R.string.text_reading_failed, "${it.javaClass.simpleName}: ${it.message.orEmpty()}") }

            runOnUiThread {
                if (isClosing || isDestroyed) {
                    return@runOnUiThread
                }

                loaded?.let { binding.textSelectionView.setContent(it, found) }
                binding.textSelectProgress.beGone()
                if (found.isEmpty()) {
                    binding.textSelectStatus.text = failure ?: getString(R.string.no_text_found)
                    binding.textSelectStatusHolder.beVisible()
                } else {
                    binding.textSelectStatusHolder.beGone()
                    toast(failure ?: getString(R.string.select_text_hint))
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

    private fun recognize(bitmap: Bitmap): List<List<OcrWord>> {
        OfflineMlKit.start(this)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val blocks = read(recognizer, bitmap, 1f)
            val certainty = getCertainty(blocks)
            // squashed print and lines that touch read a lot better from a stretched photo, so try that too when unsure and keep the surer one
            val stretched = if (certainty < SURE) runCatching { read(recognizer, bitmap, STRETCH) }.getOrDefault(emptyList()) else emptyList()
            return if (getCertainty(stretched) > certainty) getRows(stretched, STRETCH) else getRows(blocks, 1f)
        } finally {
            recognizer.close()
        }
    }

    // stretches the photo in height, by making it narrower as well it keeps the same number of pixels
    private fun read(recognizer: TextRecognizer, bitmap: Bitmap, stretch: Float): List<Text.TextBlock> {
        val photo = if (stretch == 1f) bitmap else Bitmap.createScaledBitmap(bitmap, (bitmap.width / stretch).toInt(), (bitmap.height * stretch).toInt(), true)
        return Tasks.await(recognizer.process(InputImage.fromBitmap(photo, 0))).textBlocks
    }

    // how sure ML Kit is about the words on average, from 0 to 1
    private fun getCertainty(blocks: List<Text.TextBlock>): Double {
        val words = blocks.flatMap { it.lines }.flatMap { it.elements }
        return words.sumOf { it.confidence.toDouble() * it.text.length } / max(1, words.sumOf { it.text.length })
    }

    private fun getRows(blocks: List<Text.TextBlock>, stretch: Float): List<List<OcrWord>> {
        val tilt = OcrLayout.getTilt(blocks.flatMap { it.lines }.mapNotNull { it.cornerPoints })
        val lines = blocks.flatMapIndexed { index, block ->
            block.lines.map { line -> line.elements.mapNotNull { getWord(it, tilt, stretch) } }.filter { it.isNotEmpty() }.map { OcrLine(index, it) }
        }
        return OcrLayout.getRows(lines)
    }

    private fun getWord(element: Text.Element, tilt: Double, stretch: Float): OcrWord? {
        val box = element.boundingBox ?: return null
        val corners = element.cornerPoints ?: return null
        val text = stripAccents(element.text).trim()
        val boxInPhoto = Rect((box.left * stretch).toInt(), (box.top / stretch).toInt(), (box.right * stretch).toInt(), (box.bottom / stretch).toInt())
        return if (text.isEmpty() || boxInPhoto.isEmpty) null else OcrLayout.levelWord(text, boxInPhoto, corners, tilt)
    }

    // the Latin model sometimes misreads plain letters as accented ones, like ó or Ü, so read everything as plain letters
    private fun stripAccents(text: String): String {
        val plain = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "")
        return plain.map { OTHER_LETTERS[it] ?: it }.joinToString("")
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
