package org.fossify.gallery.dialogs

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogTextToKeepBinding
import org.fossify.gallery.extensions.config

class TextToKeepDialog(val activity: BaseSimpleActivity, val callback: () -> Unit) {
    private val binding = DialogTextToKeepBinding.inflate(activity.layoutInflater)

    init {
        binding.textToKeepValue.setText(activity.config.getTextToKeepList().joinToString("\n"))

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ -> dialogConfirmed() }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.words_to_keep)
            }
    }

    private fun dialogConfirmed() {
        activity.config.textToKeep = binding.textToKeepValue.text.toString()
            .split(Regex("[\\s,;]+"))
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
        callback()
    }
}
