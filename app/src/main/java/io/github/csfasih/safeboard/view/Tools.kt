package io.github.csfasih.safeboard.view

import io.github.csfasih.safeboard.R

/** Actions of the toolbar and the tool grid. */
class Tool(val id: String, val icon: Int, val title: Int)

object Tools {
    val all = listOf(
        Tool("clipboard", R.drawable.ic_content_paste, R.string.tool_clipboard),
        Tool("edit", R.drawable.ic_edit, R.string.tool_edit),
        Tool("theme", R.drawable.ic_palette, R.string.tool_theme),
        Tool("one_handed", R.drawable.ic_back_hand, R.string.tool_one_handed),
        Tool("floating", R.drawable.ic_picture_in_picture_alt, R.string.tool_floating),
        Tool("settings", R.drawable.ic_settings, R.string.tool_settings),
        Tool("resize", R.drawable.ic_height, R.string.tool_resize),
        Tool("emoji", R.drawable.ic_sentiment_satisfied_alt, R.string.tool_emoji),
        Tool("incognito", R.drawable.ic_visibility_off, R.string.tool_incognito),
        Tool("undo", R.drawable.ic_undo, R.string.tool_undo),
        Tool("redo", R.drawable.ic_redo, R.string.tool_redo),
        Tool("number_row", R.drawable.ic_looks_one, R.string.tool_number_row),
        Tool("language", R.drawable.ic_language, R.string.tool_language),
    )
    private val byId = all.associateBy { it.id }
    operator fun get(id: String) = byId[id]
}
