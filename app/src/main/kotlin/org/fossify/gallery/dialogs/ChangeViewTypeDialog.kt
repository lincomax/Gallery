package org.fossify.gallery.dialogs

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.VIEW_TYPE_GRID
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.gallery.databinding.DialogChangeViewTypeBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.LIST_THUMBNAIL_LARGE
import org.fossify.gallery.helpers.LIST_THUMBNAIL_MEDIUM
import org.fossify.gallery.helpers.LIST_THUMBNAIL_SMALL
import org.fossify.gallery.helpers.SHOW_ALL

class ChangeViewTypeDialog(val activity: BaseSimpleActivity, val fromFoldersView: Boolean, val path: String = "", val callback: () -> Unit) {
    private val binding = DialogChangeViewTypeBinding.inflate(activity.layoutInflater)
    private var config = activity.config
    private var pathToUse = if (path.isEmpty()) SHOW_ALL else path

    init {
        binding.apply {
            val viewToCheck = if (fromFoldersView) {
                if (config.viewTypeFolders == VIEW_TYPE_GRID) {
                    changeViewTypeDialogRadioGrid.id
                } else {
                    changeViewTypeDialogRadioList.id
                }
            } else {
                val currViewType = config.getFolderViewType(pathToUse)
                if (currViewType == VIEW_TYPE_GRID) {
                    changeViewTypeDialogRadioGrid.id
                } else {
                    changeViewTypeDialogRadioList.id
                }
            }

            changeViewTypeDialogRadio.check(viewToCheck)
            changeViewTypeDialogSizeRadio.check(
                when (config.folderListThumbnailSize) {
                    LIST_THUMBNAIL_SMALL -> changeViewTypeDialogSizeSmall.id
                    LIST_THUMBNAIL_LARGE -> changeViewTypeDialogSizeLarge.id
                    else -> changeViewTypeDialogSizeMedium.id
                }
            )
            changeViewTypeDialogSizeHolder.beVisibleIf(fromFoldersView && viewToCheck == changeViewTypeDialogRadioList.id)
            changeViewTypeDialogRadio.setOnCheckedChangeListener { _, checkedId ->
                changeViewTypeDialogSizeHolder.beVisibleIf(fromFoldersView && checkedId == changeViewTypeDialogRadioList.id)
            }

            changeViewTypeDialogGroupDirectSubfolders.apply {
                beVisibleIf(fromFoldersView)
                isChecked = config.groupDirectSubfolders
            }

            changeViewTypeDialogUseForThisFolder.apply {
                beVisibleIf(!fromFoldersView)
                isChecked = config.hasCustomViewType(pathToUse)
            }
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { dialog, which -> dialogConfirmed() }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this)
            }
    }

    private fun dialogConfirmed() {
        val viewType = if (binding.changeViewTypeDialogRadio.checkedRadioButtonId == binding.changeViewTypeDialogRadioGrid.id) {
            VIEW_TYPE_GRID
        } else {
            VIEW_TYPE_LIST
        }

        if (fromFoldersView) {
            config.viewTypeFolders = viewType
            config.folderListThumbnailSize = when (binding.changeViewTypeDialogSizeRadio.checkedRadioButtonId) {
                binding.changeViewTypeDialogSizeSmall.id -> LIST_THUMBNAIL_SMALL
                binding.changeViewTypeDialogSizeLarge.id -> LIST_THUMBNAIL_LARGE
                else -> LIST_THUMBNAIL_MEDIUM
            }
            config.groupDirectSubfolders = binding.changeViewTypeDialogGroupDirectSubfolders.isChecked
        } else {
            if (binding.changeViewTypeDialogUseForThisFolder.isChecked) {
                config.saveFolderViewType(pathToUse, viewType)
            } else {
                config.removeFolderViewType(pathToUse)
                config.viewTypeFiles = viewType
            }
        }


        callback()
    }
}
