package org.fossify.gallery.dialogs

import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.viewpager.widget.PagerAdapter
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.isDynamicTheme
import org.fossify.commons.extensions.onPageChangeListener
import org.fossify.commons.extensions.onTabSelectionChanged
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.interfaces.RenameTab
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogMultiRenameBinding

// tabs left to right: Pattern, Extension, Simple
class MultiRenameDialog(
    val activity: BaseSimpleActivity,
    val paths: ArrayList<String>,
    val useMediaFileExtension: Boolean,
    val callback: () -> Unit
) {
    private var dialog: AlertDialog? = null
    private val binding = DialogMultiRenameBinding.inflate(LayoutInflater.from(activity), null, false)
    private val tabsAdapter = TabsAdapter()

    init {
        binding.apply {
            dialogTabViewPager.adapter = tabsAdapter
            dialogTabViewPager.onPageChangeListener {
                dialogTabLayout.getTabAt(it)!!.select()
            }
            dialogTabViewPager.currentItem = activity.baseConfig.lastRenameUsed.coerceIn(0, TAB_LAYOUTS.lastIndex)

            if (activity.isDynamicTheme()) {
                dialogTabLayout.setBackgroundColor(activity.resources.getColor(org.fossify.commons.R.color.you_dialog_background_color))
            } else {
                dialogTabLayout.setBackgroundColor(root.context.getProperBackgroundColor())
            }

            val textColor = root.context.getProperTextColor()
            dialogTabLayout.setTabTextColors(textColor, textColor)
            dialogTabLayout.setSelectedTabIndicatorColor(root.context.getProperPrimaryColor())
            dialogTabLayout.onTabSelectionChanged(tabSelectedAction = {
                dialogTabViewPager.currentItem = it.position
            })
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> dialog?.dismiss() }
            .apply {
                activity.setupDialogStuff(binding.root, this) { alertDialog ->
                    dialog = alertDialog
                    alertDialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val position = binding.dialogTabViewPager.currentItem
                        tabsAdapter.dialogConfirmed(position) {
                            dialog?.dismiss()
                            if (it) {
                                activity.baseConfig.lastRenameUsed = position
                                callback()
                            }
                        }
                    }
                }
            }
    }

    private inner class TabsAdapter : PagerAdapter() {
        private val tabs = SparseArray<RenameTab>()

        override fun instantiateItem(container: ViewGroup, position: Int): Any {
            val view = LayoutInflater.from(activity).inflate(TAB_LAYOUTS[position], container, false)
            container.addView(view)
            tabs.put(position, view as RenameTab)
            view.initTab(activity, paths)
            return view
        }

        override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
            tabs.remove(position)
            container.removeView(item as View)
        }

        override fun getCount() = TAB_LAYOUTS.size

        override fun isViewFromObject(view: View, item: Any) = view == item

        fun dialogConfirmed(position: Int, callback: (success: Boolean) -> Unit) {
            tabs[position]?.dialogConfirmed(useMediaFileExtension, callback)
        }
    }

    companion object {
        private val TAB_LAYOUTS = intArrayOf(
            org.fossify.commons.R.layout.tab_rename_pattern,
            R.layout.tab_rename_extension,
            org.fossify.commons.R.layout.tab_rename_simple
        )
    }
}
