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
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel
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
import java.io.File
import kotlin.concurrent.thread

/** Finds the text in a photo with Tesseract, all on the device, and lets you select, copy and share it. */
class TextSelectActivity : SimpleActivity() {
    companion object {
        const val PATH = "path"

        // big enough for small print, small enough to keep recognition quick
        private const val MAX_SIDE = 2560
        private const val MIN_CONFIDENCE = 40f
        private const val LANGUAGE = "eng"

        private const val MENU_COPY = 1
        private const val MENU_SHARE = 2
        private const val MENU_SELECT_ALL = 3
    }

    private val binding by viewBinding(ActivityTextSelectBinding::inflate)

    @Volatile
    private var tess: TessBaseAPI? = null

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
            return true
        }
        return false
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        isClosing = true
        // the recognition thread may be recycling Tesseract at the same moment
        runCatching { tess?.stop() }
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
            val result = try {
                val bitmap = loadBitmap(path)
                bitmap to recognize(bitmap)
            } catch (e: Exception) {
                null
            }

            runOnUiThread {
                if (isClosing || isDestroyed) {
                    return@runOnUiThread
                }

                binding.textSelectProgress.beGone()
                if (result == null) {
                    binding.textSelectStatus.setText(R.string.no_text_found)
                    return@runOnUiThread
                }

                val (bitmap, words) = result
                binding.textSelectionView.setContent(bitmap, words)
                if (words.isEmpty()) {
                    binding.textSelectStatus.setText(R.string.no_text_found)
                    binding.textSelectStatusHolder.beVisible()
                } else {
                    binding.textSelectStatusHolder.beGone()
                    toast(R.string.select_text_hint)
                }
            }
        }
    }

    // Glide applies the EXIF rotation and handles the same formats as the viewer, TIFF included
    private fun loadBitmap(path: String): Bitmap {
        val bitmap = Glide.with(applicationContext)
            .asBitmap()
            .load(path)
            .format(DecodeFormat.PREFER_ARGB_8888)
            .disallowHardwareConfig()
            .downsample(DownsampleStrategy.CENTER_INSIDE)
            .override(MAX_SIDE, MAX_SIDE)
            .submit()
            .get()

        // Tesseract only reads ARGB_8888 bitmaps
        return if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun recognize(bitmap: Bitmap): List<TextSelectionView.Word> {
        val api = TessBaseAPI()
        tess = api
        try {
            if (!api.init(prepareTessData(), LANGUAGE)) {
                return emptyList()
            }

            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setVariable("user_defined_dpi", "300")
            api.setImage(bitmap)
            api.getUTF8Text() ?: return emptyList()
            if (isClosing) {
                return emptyList()
            }

            val words = ArrayList<TextSelectionView.Word>()
            val iterator = api.getResultIterator() ?: return emptyList()
            try {
                iterator.begin()
                do {
                    val text = iterator.getUTF8Text(PageIteratorLevel.RIL_WORD)?.trim()
                    val box = iterator.getBoundingRect(PageIteratorLevel.RIL_WORD)
                    val isWord = !text.isNullOrEmpty() && box != null && !box.isEmpty &&
                        iterator.confidence(PageIteratorLevel.RIL_WORD) >= MIN_CONFIDENCE
                    if (isWord) {
                        words.add(TextSelectionView.Word(text!!, box!!, " "))
                    }

                    val hasNext = iterator.next(PageIteratorLevel.RIL_WORD)
                    // the text after a word depends on where the next word starts, keep the biggest break when words were skipped
                    if (hasNext && words.isNotEmpty()) {
                        val separator = when {
                            iterator.isAtBeginningOf(PageIteratorLevel.RIL_BLOCK) -> "\n\n"
                            iterator.isAtBeginningOf(PageIteratorLevel.RIL_TEXTLINE) -> "\n"
                            else -> " "
                        }
                        val last = words.last()
                        if (separatorRank(separator) > separatorRank(last.separator)) {
                            last.separator = separator
                        }
                    }
                } while (hasNext && !isClosing)
            } finally {
                iterator.delete()
            }
            return words
        } finally {
            tess = null
            api.recycle()
        }
    }

    private fun separatorRank(separator: String) = when (separator) {
        "\n\n" -> 2
        "\n" -> 1
        else -> 0
    }

    // Tesseract reads its language file from storage, so copy it out of the APK once
    private fun prepareTessData(): String {
        val dataDir = File(filesDir, "tesseract")
        val target = File(dataDir, "tessdata/$LANGUAGE.traineddata")
        val assetPath = "tessdata/$LANGUAGE.traineddata"
        val assetSize = assets.openFd(assetPath).use { it.length }
        if (!target.exists() || target.length() != assetSize) {
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "$LANGUAGE.tmp")
            assets.open(assetPath).use { input -> temp.outputStream().use { input.copyTo(it) } }
            temp.renameTo(target)
        }
        return dataDir.absolutePath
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
