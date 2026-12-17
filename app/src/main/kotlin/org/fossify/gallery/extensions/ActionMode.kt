package org.fossify.gallery.extensions

import android.graphics.drawable.ColorDrawable
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.shape.MaterialShapeDrawable
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor

// gives the selection bar the same color as the screen's top bar instead of the theme's blue
fun BaseSimpleActivity.matchActionModeToTopBar(getMenu: () -> Menu?, getCustomView: () -> View?) {
    val recolor = {
        val menu = getMenu()
        val customView = getCustomView()
        val bar = findViewById<View>(androidx.appcompat.R.id.action_mode_bar)
        if (bar != null) {
            val color = getTopBarColor()
            val contrast = color.getContrastColor()
            bar.setBackgroundColor(color)
            menu?.let { updateMenuItemColors(it, baseColor = color) }
            customView?.let { tintTexts(it, contrast) }
            bar.findViewById<ImageView>(androidx.appcompat.R.id.action_mode_close_button)?.applyColorFilter(contrast)
        }
    }

    recolor()
    window.decorView.post { recolor() }
}

private fun BaseSimpleActivity.getTopBarColor(): Int {
    val appBar = findAppBar(findViewById(android.R.id.content))
    val views = listOfNotNull(appBar, (appBar as? ViewGroup)?.getChildAt(0))
    for (view in views) {
        val color = when (val background = view.background) {
            is ColorDrawable -> background.color
            is MaterialShapeDrawable -> background.fillColor?.defaultColor
            else -> null
        }

        if (color != null && color ushr 24 != 0) {
            return color
        }
    }
    return getProperBackgroundColor()
}

private fun findAppBar(view: View?): View? {
    if (view is AppBarLayout) {
        return view
    }

    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findAppBar(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

private fun tintTexts(view: View, color: Int) {
    when (view) {
        is TextView -> view.setTextColor(color)
        is ViewGroup -> for (i in 0 until view.childCount) tintTexts(view.getChildAt(i), color)
    }
}
