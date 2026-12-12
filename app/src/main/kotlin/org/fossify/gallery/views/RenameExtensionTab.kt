package org.fossify.gallery.views

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.RelativeLayout
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.*
import org.fossify.commons.interfaces.RenameTab
import org.fossify.commons.models.Android30RenameFormat
import org.fossify.commons.models.FileDirItem
import org.fossify.gallery.databinding.TabRenameExtensionBinding
import java.io.File

class RenameExtensionTab(context: Context, attrs: AttributeSet) : RelativeLayout(context, attrs), RenameTab {
    var ignoreClicks = false
    var stopLooping = false
    var activity: BaseSimpleActivity? = null
    var paths = ArrayList<String>()

    private var wasCleared = false
    private lateinit var binding: TabRenameExtensionBinding

    @SuppressLint("ClickableViewAccessibility")
    override fun onFinishInflate() {
        super.onFinishInflate()
        binding = TabRenameExtensionBinding.bind(this)
        context.updateTextColors(binding.renameExtensionHolder)
        binding.renameExtensionValue.setOnTouchListener { _, event ->
            if (!wasCleared && event.action == MotionEvent.ACTION_DOWN) {
                wasCleared = true
                binding.renameExtensionValue.setText("")
            }
            false
        }
    }

    override fun initTab(activity: BaseSimpleActivity, paths: ArrayList<String>) {
        this.activity = activity
        this.paths = paths
    }

    override fun dialogConfirmed(useMediaFileExtension: Boolean, callback: (success: Boolean) -> Unit) {
        stopLooping = false
        if (ignoreClicks) {
            return
        }

        val extension = binding.renameExtensionValue.text.toString().trim().trimStart('.')
        if (extension.isEmpty()) {
            callback(false)
            return
        }

        if (!extension.isAValidFilename()) {
            activity?.toast(org.fossify.commons.R.string.invalid_name)
            return
        }

        val validPaths = paths.filter { activity?.getDoesFilePathExist(it) == true }
        val firstPath = validPaths.firstOrNull()
        val sdFilePath = validPaths.firstOrNull { activity?.isPathOnSD(it) == true } ?: firstPath
        if (firstPath == null || sdFilePath == null) {
            activity?.toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        activity?.handleSAFDialog(sdFilePath) {
            if (!it) {
                return@handleSAFDialog
            }

            activity?.checkManageMediaOrHandleSAFDialogSdk30(firstPath) {
                if (!it) {
                    return@checkManageMediaOrHandleSAFDialogSdk30
                }

                ignoreClicks = true
                val toRename = validPaths.mapNotNull { path -> getNewPath(path, extension)?.let { path to it } }
                if (toRename.isEmpty()) {
                    callback(true)
                    return@checkManageMediaOrHandleSAFDialogSdk30
                }

                var pathsCnt = toRename.size
                for ((path, newPath) in toRename) {
                    if (stopLooping) {
                        return@checkManageMediaOrHandleSAFDialogSdk30
                    }

                    activity?.renameFile(path, newPath, true) { success, android30Format ->
                        if (success) {
                            pathsCnt--
                            if (pathsCnt == 0) {
                                callback(true)
                            }
                        } else {
                            ignoreClicks = false
                            if (android30Format != Android30RenameFormat.NONE) {
                                stopLooping = true
                                renameAllFiles(toRename.map { it.first }, extension, android30Format, callback)
                            }
                        }
                    }
                }
                stopLooping = false
            }
        }
    }

    // returns null if the file already has this exact extension
    private fun getNewPath(path: String, extension: String): String? {
        val fullName = path.getFilenameFromPath()
        val name = if (fullName.contains(".")) fullName.substringBeforeLast(".") else fullName
        val newName = "$name.$extension"
        if (newName == fullName) {
            return null
        }

        val parent = path.getParentPath()
        var newPath = "$parent/$newName"
        var index = 0
        while (!newPath.equals(path, true) && activity?.getDoesFilePathExist(newPath) == true) {
            index++
            newPath = "$parent/$name~$index.$extension"
        }
        return newPath
    }

    private fun renameAllFiles(
        paths: List<String>,
        extension: String,
        android30Format: Android30RenameFormat,
        callback: (success: Boolean) -> Unit
    ) {
        val fileDirItems = paths.map { File(it).toFileDirItem(context) }
        val uriPairs = context.getUrisPathsFromFileDirItems(fileDirItems)
        val validPaths = uriPairs.first
        val uris = uriPairs.second
        val activity = activity
        activity?.updateSDK30Uris(uris) { success ->
            if (success) {
                try {
                    uris.forEachIndexed { index, uri ->
                        val path = validPaths[index]
                        val newPath = getNewPath(path, extension) ?: return@forEachIndexed
                        val newName = newPath.getFilenameFromPath()
                        when (android30Format) {
                            Android30RenameFormat.SAF -> {
                                val sourceFile = File(path).toFileDirItem(activity)
                                val destinationFile = FileDirItem(
                                    newPath,
                                    newName,
                                    sourceFile.isDirectory,
                                    sourceFile.children,
                                    sourceFile.size,
                                    sourceFile.modified
                                )
                                if (activity.copySingleFileSdk30(sourceFile, destinationFile)) {
                                    if (!activity.baseConfig.keepLastModified) {
                                        File(newPath).setLastModified(System.currentTimeMillis())
                                    }
                                    activity.contentResolver.delete(uri, null)
                                    activity.updateInMediaStore(path, newPath)
                                    activity.scanPathsRecursively(arrayListOf(newPath))
                                }
                            }

                            Android30RenameFormat.CONTENT_RESOLVER -> {
                                val values = ContentValues().apply {
                                    put(MediaStore.Images.Media.DISPLAY_NAME, newName)
                                }
                                context.contentResolver.update(uri, values, null, null)
                            }

                            Android30RenameFormat.NONE -> {
                                activity.runOnUiThread {
                                    callback(true)
                                }
                                return@forEachIndexed
                            }
                        }
                    }
                    activity.runOnUiThread {
                        callback(true)
                    }
                } catch (e: Exception) {
                    activity.runOnUiThread {
                        activity.showErrorToast(e)
                        callback(false)
                    }
                }
            }
        }
    }
}
