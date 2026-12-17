package org.fossify.gallery.dialogs

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beInvisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getDialogBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogManageViewerActionsBinding
import org.fossify.gallery.databinding.ItemViewerActionBinding
import org.fossify.gallery.databinding.ItemViewerActionHeaderBinding
import org.fossify.gallery.databinding.ItemViewerActionResetBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.ViewerAction
import org.fossify.gallery.helpers.ViewerActionsLayout
import org.fossify.commons.R as CommonsR

/**
 * One list of all viewer actions: checked ones are shown, the order decides where they go.
 * Actions under "Top bar" go in the top bar (max 2), then "Bottom bar", everything below "Menu" goes in the 3 dot menu.
 */
class ManageViewerActionsDialog(val activity: BaseSimpleActivity, val callback: () -> Unit = {}) {
    private sealed class Row {
        class Header(val title: Int) : Row()
        class Action(val action: ViewerAction, var isShown: Boolean) : Row()
        object Reset : Row()
    }

    private val rows = ArrayList<Row>()
    private val textColor = activity.getProperTextColor()
    private val primaryColor = activity.getProperPrimaryColor()
    private val backgroundColor = activity.getDialogBackgroundColor()
    private val adapter = ActionsAdapter()
    private val touchHelper = ItemTouchHelper(DragCallback())
    private val binding = DialogManageViewerActionsBinding.inflate(activity.layoutInflater)

    init {
        fillRows(activity.config.viewerActions)
        binding.manageViewerActionsList.adapter = adapter
        touchHelper.attachToRecyclerView(binding.manageViewerActionsList)

        activity.getAlertDialogBuilder()
            .setPositiveButton(CommonsR.string.ok) { _, _ -> save() }
            .setNegativeButton(CommonsR.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this) { alertDialog ->
                    // a shorter footer leaves more room for the list
                    (alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)?.parent as? View)?.apply {
                        setPadding(paddingLeft, 0, paddingRight, resources.getDimensionPixelSize(CommonsR.dimen.small_margin))
                    }
                }
            }
    }

    private fun fillRows(layout: ViewerActionsLayout) {
        rows.clear()
        rows.add(Row.Header(R.string.actions_top_bar))
        layout.top.forEach { rows.add(Row.Action(it, it !in layout.hidden)) }
        rows.add(Row.Header(R.string.actions_bottom_bar))
        layout.bottom.forEach { rows.add(Row.Action(it, it !in layout.hidden)) }
        rows.add(Row.Header(R.string.actions_menu))
        layout.menu.forEach { rows.add(Row.Action(it, it !in layout.hidden)) }
        rows.add(Row.Reset)
    }

    private fun save() {
        val sections = listOf(ArrayList<ViewerAction>(), ArrayList(), ArrayList())
        var section = -1
        for (row in rows) {
            when (row) {
                is Row.Header -> section++
                is Row.Action -> sections[section].add(row.action)
                else -> {}
            }
        }

        val hidden = rows.filterIsInstance<Row.Action>().filter { !it.isShown && it.action.canHide }.map { it.action }.toSet()
        activity.config.viewerActions = ViewerActionsLayout(sections[0], sections[1], sections[2], hidden)
        callback()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun resetToDefault() {
        ConfirmationDialog(activity, activity.getString(R.string.reset_actions_confirmation)) {
            fillRows(ViewerActionsLayout.DEFAULT)
            adapter.notifyDataSetChanged()
        }
    }

    private fun bottomHeaderIndex() = rows.indexOfFirst { it is Row.Header && it.title == R.string.actions_bottom_bar }

    private fun menuHeaderIndex() = rows.indexOfFirst { it is Row.Header && it.title == R.string.actions_menu }

    // the top bar holds at most 2 shown actions, the lowest ones get pushed down into the bottom bar
    private fun limitTopBar() {
        while (true) {
            val bottomHeader = bottomHeaderIndex()
            val shownInTop = rows.subList(1, bottomHeader).count { it is Row.Action && it.isShown }
            if (shownInTop <= ViewerActionsLayout.MAX_TOP) {
                return
            }

            val row = rows.removeAt(bottomHeader - 1)
            rows.add(bottomHeader, row)
            adapter.notifyItemMoved(bottomHeader - 1, bottomHeader)
        }
    }

    private inner class ActionsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) = when (rows[position]) {
            is Row.Header -> TYPE_HEADER
            is Row.Action -> TYPE_ACTION
            else -> TYPE_RESET
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_HEADER -> HeaderHolder(ItemViewerActionHeaderBinding.inflate(inflater, parent, false))
                TYPE_ACTION -> ActionHolder(ItemViewerActionBinding.inflate(inflater, parent, false))
                else -> ResetHolder(ItemViewerActionResetBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder) {
                is HeaderHolder -> holder.bind(rows[position] as Row.Header)
                is ActionHolder -> holder.bind(rows[position] as Row.Action)
                is ResetHolder -> holder.bind()
            }
        }
    }

    private inner class HeaderHolder(val binding: ItemViewerActionHeaderBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: Row.Header) {
            binding.viewerActionHeader.apply {
                setText(row.title)
                setTextColor(primaryColor)
            }
        }
    }

    private inner class ActionHolder(val binding: ItemViewerActionBinding) : RecyclerView.ViewHolder(binding.root) {
        @SuppressLint("ClickableViewAccessibility")
        fun bind(row: Row.Action) {
            binding.apply {
                viewerActionCheckbox.setColors(textColor, primaryColor, backgroundColor)
                viewerActionCheckbox.setOnCheckedChangeListener(null)
                viewerActionCheckbox.isChecked = row.isShown || !row.action.canHide
                viewerActionCheckbox.beInvisibleIf(!row.action.canHide)
                viewerActionCheckbox.setOnCheckedChangeListener { _, isChecked ->
                    row.isShown = isChecked
                    if (isChecked) {
                        binding.root.post { limitTopBar() }
                    }
                }

                viewerActionLabel.setText(row.action.title)
                viewerActionLabel.setTextColor(textColor)
                viewerActionHolder.setOnClickListener {
                    if (row.action.canHide) {
                        viewerActionCheckbox.toggle()
                    }
                }

                viewerActionDragHandle.applyColorFilter(textColor)
                viewerActionDragHandle.setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        touchHelper.startDrag(this@ActionHolder)
                    }
                    false
                }
            }
        }
    }

    private inner class ResetHolder(val binding: ItemViewerActionResetBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind() {
            binding.viewerActionReset.apply {
                setTextColor(primaryColor)
                setOnClickListener { resetToDefault() }
            }
        }
    }

    private inner class DragCallback : ItemTouchHelper.Callback() {
        // drag only starts from the handle, so scrolling the list can't pick up an item
        override fun isLongPressDragEnabled() = false

        override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
            return if (viewHolder is ActionHolder) makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) else 0
        }

        override fun onMove(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            // the "Top bar" label stays first and the reset button last
            if (from == RecyclerView.NO_POSITION || to <= 0 || to >= rows.lastIndex) {
                return false
            }

            // menu only actions can't leave the menu section
            val row = rows[from]
            if (row is Row.Action && row.action.menuOnly && to <= menuHeaderIndex()) {
                return false
            }

            rows.removeAt(from)
            rows.add(to, row)
            adapter.notifyItemMoved(from, to)
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                viewHolder?.itemView?.setBackgroundColor(backgroundColor)
            }
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            viewHolder.itemView.background = null
            recyclerView.post { limitTopBar() }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ACTION = 1
        private const val TYPE_RESET = 2
    }
}
