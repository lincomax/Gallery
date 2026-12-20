package org.fossify.gallery.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivityTextSelectBinding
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
    }

    private val binding by viewBinding(ActivityTextSelectBinding::inflate)

    @Volatile
    private var tess: TessBaseAPI? = null

    @Volatile
    private var isClosing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(
            padTopSystem = listOf(binding.textSelectAppbar),
            padBottomSystem = listOf(binding.textSelectContent)
        )

        val path = intent.getStringExtra(PATH)
        if (path == null) {
            finish()
            return
        }

        binding.textSelectToolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.text_select_all -> binding.textSelectionView.selectAll()
                R.id.text_copy -> copySelection()
                R.id.text_share -> shareSelection()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }

        binding.textSelectionView.onSelectionChanged = { updateMenu() }
        findText(path)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.textSelectAppbar, NavigationIcon.Arrow)
    }

    override fun onDestroy() {
        isClosing = true
        // the recognition thread may be recycling Tesseract at the same moment
        runCatching { tess?.stop() }
        super.onDestroy()
    }

    private fun updateMenu() {
        val view = binding.textSelectionView
        binding.textSelectToolbar.menu.apply {
            findItem(R.id.text_select_all).isVisible = view.hasWords
            findItem(R.id.text_copy).isVisible = view.hasSelection
            findItem(R.id.text_share).isVisible = view.hasSelection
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
                updateMenu()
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
