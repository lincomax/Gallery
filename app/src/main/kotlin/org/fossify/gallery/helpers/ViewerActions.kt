package org.fossify.gallery.helpers

import org.fossify.gallery.R
import org.fossify.commons.R as CommonsR

/**
 * Actions of the photo viewer. Each one can be placed in the top bar, the bottom bar or the 3 dot menu, or be hidden.
 * Listed in the order of the upstream 3 dot menu. Menu only actions always stay in the 3 dot menu.
 */
enum class ViewerAction(val key: String, val menuId: Int, val title: Int, val icon: Int, val bottomFlag: Int = 0, val menuOnly: Boolean = false) {
    DELETE("delete", R.id.menu_delete, CommonsR.string.delete, CommonsR.drawable.ic_delete_vector, BOTTOM_ACTION_DELETE),
    SHARE("share", R.id.menu_share, CommonsR.string.share, CommonsR.drawable.ic_share_vector, BOTTOM_ACTION_SHARE),
    ROTATE("rotate", R.id.menu_rotate, R.string.rotate, R.drawable.ic_rotate_right_vector, BOTTOM_ACTION_ROTATE),
    PROPERTIES("properties", R.id.menu_properties, CommonsR.string.properties, CommonsR.drawable.ic_info_vector, BOTTOM_ACTION_PROPERTIES),
    RENAME("rename", R.id.menu_rename, CommonsR.string.rename, CommonsR.drawable.ic_rename_vector, BOTTOM_ACTION_RENAME),
    TOGGLE_VISIBILITY("toggle_visibility", R.id.menu_hide, R.string.toggle_file_visibility, CommonsR.drawable.ic_hide_vector, BOTTOM_ACTION_TOGGLE_VISIBILITY),
    COPY_TO_CLIPBOARD("copy_to_clipboard", R.id.menu_copy_to_clipboard, CommonsR.string.copy_to_clipboard, 0, menuOnly = true),
    COPY_TO("copy_to", R.id.menu_copy_to, CommonsR.string.copy_to, CommonsR.drawable.ic_copy_vector, BOTTOM_ACTION_COPY),
    MOVE_TO("move_to", R.id.menu_move_to, CommonsR.string.move_to, CommonsR.drawable.ic_move_vector, BOTTOM_ACTION_MOVE),
    CREATE_SHORTCUT("create_shortcut", R.id.menu_create_shortcut, CommonsR.string.create_shortcut, 0, menuOnly = true),
    OPEN_WITH("open_with", R.id.menu_open_with, CommonsR.string.open_with, 0, menuOnly = true),
    SET_AS("set_as", R.id.menu_set_as, CommonsR.string.set_as, CommonsR.drawable.ic_set_as_vector, BOTTOM_ACTION_SET_AS),
    EDIT("edit", R.id.menu_edit, R.string.edit, CommonsR.drawable.ic_edit_vector, BOTTOM_ACTION_EDIT),
    FAVORITE("favorite", R.id.menu_add_to_favorites, R.string.toggle_favorite, CommonsR.drawable.ic_star_outline_vector, BOTTOM_ACTION_TOGGLE_FAVORITE),
    RESTORE("restore", R.id.menu_restore_file, CommonsR.string.restore_this_file, 0, menuOnly = true),
    CHANGE_ORIENTATION("change_orientation", R.id.menu_change_orientation, R.string.change_orientation, CommonsR.drawable.ic_orientation_auto_vector, BOTTOM_ACTION_CHANGE_ORIENTATION),
    PRINT("print", R.id.menu_print, CommonsR.string.print, CommonsR.drawable.ic_print_vector, menuOnly = true),
    RESIZE("resize", R.id.menu_resize, CommonsR.string.resize, R.drawable.ic_minimize_vector, BOTTOM_ACTION_RESIZE),
    EXPORT_VIDEO("export_video", R.id.menu_export_video, R.string.export_video, R.drawable.ic_export_video_vector),
    SHOW_ON_MAP("show_on_map", R.id.menu_show_on_map, R.string.show_on_map, CommonsR.drawable.ic_place_vector, BOTTOM_ACTION_SHOW_ON_MAP),
    SLIDESHOW("slideshow", R.id.menu_slideshow, R.string.slideshow, R.drawable.ic_slideshow_vector, BOTTOM_ACTION_SLIDESHOW),
    SETTINGS("settings", R.id.menu_settings, CommonsR.string.settings, CommonsR.drawable.ic_settings_cog_vector, menuOnly = true);

    /** Settings can't be hidden, so there is always a way back to them. */
    val canHide get() = this != SETTINGS

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

/** Where each viewer action goes: top bar (max 2), bottom bar, 3 dot menu, and which ones are hidden. */
data class ViewerActionsLayout(
    val top: List<ViewerAction>,
    val bottom: List<ViewerAction>,
    val menu: List<ViewerAction>,
    val hidden: Set<ViewerAction>
) {
    val visibleTop get() = top.filter { it !in hidden }
    val visibleBottom get() = bottom.filter { it !in hidden }
    val visibleMenu get() = menu.filter { it !in hidden }

    fun isInToolbar(action: ViewerAction) = action !in hidden && (action in top || action in menu)

    fun serialize(): String {
        fun List<ViewerAction>.keys() = joinToString(",") { it.key }
        return "top=${top.keys()};bottom=${bottom.keys()};menu=${menu.keys()};hidden=${hidden.toList().keys()}"
    }

    companion object {
        const val MAX_TOP = 2

        // upstream defaults: Rotate and Properties fit in the top bar, Favorite, Edit, Share and Delete are at the bottom
        val DEFAULT: ViewerActionsLayout
            get() {
                val top = listOf(ViewerAction.ROTATE, ViewerAction.PROPERTIES)
                val bottom = listOf(ViewerAction.FAVORITE, ViewerAction.EDIT, ViewerAction.SHARE, ViewerAction.DELETE)
                val menu = ViewerAction.entries.filter { it !in top && it !in bottom }
                return ViewerActionsLayout(top, bottom, menu, emptySet())
            }

        fun parse(value: String): ViewerActionsLayout {
            val sections = value.split(";").associate {
                val parts = it.split("=", limit = 2)
                parts[0] to (parts.getOrNull(1) ?: "")
            }

            val used = HashSet<ViewerAction>()
            fun section(name: String) = sections[name].orEmpty().split(",").mapNotNull { ViewerAction.fromKey(it) }.filter { used.add(it) }

            val top = section("top").filter { !it.menuOnly }
            val bottom = section("bottom").filter { !it.menuOnly }
            val savedMenu = section("menu")
            // actions added since the layout was saved go to the end of the menu, but stay above Settings if that is last
            val missing = ViewerAction.entries.filter { it !in top && it !in bottom && it !in savedMenu }
            val menu = if (savedMenu.lastOrNull() == ViewerAction.SETTINGS) {
                savedMenu.dropLast(1) + missing + ViewerAction.SETTINGS
            } else {
                savedMenu + missing
            }
            val hidden = sections["hidden"].orEmpty().split(",").mapNotNull { ViewerAction.fromKey(it) }.filter { it.canHide }.toSet()
            return ViewerActionsLayout(top, bottom, menu, hidden).limitTop()
        }

        // the previous setting only knew which actions were in the bottom bar, keep those and put Rotate and Rename at the top
        fun fromOldSettings(bottomActionsEnabled: Boolean, visibleBottomActions: Int): ViewerActionsLayout {
            val oldBottomOrder = listOf(
                ViewerAction.FAVORITE, ViewerAction.EDIT, ViewerAction.SHARE, ViewerAction.DELETE, ViewerAction.ROTATE, ViewerAction.PROPERTIES,
                ViewerAction.CHANGE_ORIENTATION, ViewerAction.SLIDESHOW, ViewerAction.SHOW_ON_MAP, ViewerAction.TOGGLE_VISIBILITY, ViewerAction.RENAME,
                ViewerAction.SET_AS, ViewerAction.COPY_TO, ViewerAction.MOVE_TO, ViewerAction.RESIZE
            )

            val bottom = if (bottomActionsEnabled) oldBottomOrder.filter { visibleBottomActions and it.bottomFlag != 0 } else emptyList()
            val top = listOf(ViewerAction.ROTATE, ViewerAction.RENAME).filter { it !in bottom }
            val menu = ViewerAction.entries.filter { it !in top && it !in bottom }
            return ViewerActionsLayout(top, bottom, menu, emptySet())
        }
    }

    // the top bar holds at most 2 shown actions, extra ones move to the start of the bottom bar
    private fun limitTop(): ViewerActionsLayout {
        var shown = 0
        val keep = ArrayList<ViewerAction>()
        val extra = ArrayList<ViewerAction>()
        for (action in top) {
            if (action in hidden || shown < MAX_TOP) {
                keep.add(action)
                if (action !in hidden) shown++
            } else {
                extra.add(action)
            }
        }

        return if (extra.isEmpty()) this else copy(top = keep, bottom = extra + bottom)
    }
}
