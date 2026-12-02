package org.fossify.gallery.extensions

import android.annotation.SuppressLint
import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.ButtonBarLayout

/**
 * Keeps the dialog buttons side by side. With large font sizes Android stacks them vertically
 * as soon as they get tight, even when a row would still fit, which makes the dialog scroll.
 */
@SuppressLint("RestrictedApi")
fun AlertDialog.keepButtonsInOneRow() {
    val buttons = listOf(DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE).mapNotNull { getButton(it) }
    val tightPadding = (8 * context.resources.displayMetrics.density).toInt()
    buttons.forEach { button ->
        button.minWidth = 0
        button.minimumWidth = 0
        button.setPaddingRelative(tightPadding, button.paddingTop, tightPadding, button.paddingBottom)
    }

    (buttons.firstOrNull()?.parent as? ButtonBarLayout)?.apply {
        setAllowStacking(false)
        requestLayout()
    }
}
