package org.fossify.gallery.dialogs

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogHiddenPathPrefixesBinding
import org.fossify.gallery.extensions.config

class HiddenPathPrefixesDialog(val activity: BaseSimpleActivity, val callback: () -> Unit) {
    private val binding = DialogHiddenPathPrefixesBinding.inflate(activity.layoutInflater)

    init {
        binding.hiddenPathPrefixesValue.setText(activity.config.getHiddenPathPrefixList().joinToString("\n"))

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ -> dialogConfirmed() }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.hide_from_folder_paths)
            }
    }

    private fun dialogConfirmed() {
        activity.config.hiddenPathPrefixes = binding.hiddenPathPrefixesValue.text.toString()
            .lines()
            .map { it.trim().trim('/') }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("|||") { "/$it" }
        callback()
    }
}
