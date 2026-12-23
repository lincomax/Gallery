package org.fossify.gallery.helpers

import android.graphics.Point
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A word read from a photo. The box is where it is in the photo, the edges are where it is once the page is turned level. */
class OcrWord(val text: String, val box: Rect, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val height get() = bottom - top
    val centerY get() = (top + bottom) / 2

    fun withText(text: String) = if (text == this.text) this else OcrWord(text, box, left, top, right, bottom)

    fun joinedWith(next: OcrWord, text: String) =
        OcrWord(text, Rect(box).apply { union(next.box) }, left, min(top, next.top), next.right, max(bottom, next.bottom))
}

/** Words that ML Kit read as one line. It can be only a part of a printed line. */
class OcrLine(val block: Int, val words: List<OcrWord>) {
    val left = words.minOf { it.left }
    val right = words.maxOf { it.right }
    val height = words.maxOf { it.height }
    val centerY = words.map { it.centerY }.average().toFloat()
    val isSideways = words.sumOf { it.text.length } > 2 && words.maxOf { it.bottom } - words.minOf { it.top } > (right - left) * 1.5f
}

/**
 * Puts the lines ML Kit found back in reading order. Its own order jumps around on tables and lists, so this goes row by row, and through the
 * columns of a row from left to right. A row can have cells with several lines, like a number next to a description that takes two.
 */
object OcrLayout {
    /** How much the page is turned, in radians. Long lines count more, since the angle of a short one isn't precise. */
    fun getTilt(corners: List<Array<out Point>>): Double {
        val lines = corners.map { Pair(atan2((it[1].y - it[0].y).toDouble(), (it[1].x - it[0].x).toDouble()), hypot((it[1].x - it[0].x).toDouble(), (it[1].y - it[0].y).toDouble())) }
        val half = lines.sumOf { it.second } / 2
        var sum = 0.0
        return lines.sortedBy { it.first }.firstOrNull { sum += it.second; sum >= half }?.first ?: 0.0
    }

    fun levelWord(text: String, box: Rect, corners: Array<out Point>?, tilt: Double): OcrWord {
        val points = corners ?: arrayOf(Point(box.left, box.top), Point(box.right, box.top), Point(box.right, box.bottom), Point(box.left, box.bottom))
        val xs = points.map { (it.x * cos(tilt) + it.y * sin(tilt)).toFloat() }
        val ys = points.map { (it.y * cos(tilt) - it.x * sin(tilt)).toFloat() }
        return OcrWord(text, box, xs.min(), ys.min(), xs.max(), ys.max())
    }

    fun getRows(lines: List<OcrLine>): List<List<OcrWord>> {
        // text printed sideways along the page would tie all rows next to it together, so it goes last
        val (sideways, level) = lines.partition { it.isSideways }
        val rows = group(level) { a, b -> isNextInRow(a, b, level) || isNextInRow(b, a, level) }
        return rows.sortedBy { row -> row.map { it.centerY }.average() }.map { readRow(it) } + sideways.map { it.words }
    }

    // the text to the right at the same height with nothing in between, which is both lines of a cell when there are two
    private fun isNextInRow(line: OcrLine, next: OcrLine, all: List<OcrLine>): Boolean {
        fun isRightOf(a: OcrLine, b: OcrLine) = b !== a && b.left > a.right - a.height / 2 && isLevel(a.words.last(), b.words.first())
        return isRightOf(line, next) && all.none { it !== next && isRightOf(line, it) && isRightOf(it, next) }
    }

    private fun isLevel(a: OcrWord, b: OcrWord) = min(a.bottom, b.bottom) - max(a.top, b.top) > min(a.height, b.height) * 0.35f

    private fun readRow(row: List<OcrLine>): List<OcrWord> {
        val centered = row.filter { isBesideTwoLines(it, row) }
        val groups = group(row) { a, b ->
            val gap = max(a.left, b.left) - min(a.right, b.right)
            gap < 0 || (gap < min(a.height, b.height) * 1.5f || a.block == b.block) && a !in centered && b !in centered
        }

        // cells are centered in their row here, so one that lines up with only the first or second line next to it is a part of that line
        val columns = ArrayList<List<OcrLine>>()
        for (column in groups.sortedBy { column -> column.minOf { it.left } }) {
            val isPart = centered.isNotEmpty() && columns.isNotEmpty() && (columns.last() + column).none { it in centered } && column.all { isSameLine(it, column.first()) }
            if (isPart) columns[columns.lastIndex] = columns.last() + column else columns.add(column)
        }

        return columns.flatMap { readColumn(it) }
    }

    // a line that is halfway between two lines next to it belongs to another cell than those, however close it is
    private fun isBesideTwoLines(line: OcrLine, row: List<OcrLine>): Boolean {
        val beside = row.filter { it.left > line.right || it.right < line.left }
        return beside.any { upper ->
            beside.any { lower ->
                val isBelow = lower.centerY > upper.centerY && !isSameLine(upper, lower) && upper.left < lower.right && lower.left < upper.right
                isBelow && (line.centerY - upper.centerY) / (lower.centerY - upper.centerY) in 0.25f..0.75f
            }
        }
    }

    private fun isSameLine(a: OcrLine, b: OcrLine) = abs(a.centerY - b.centerY) < min(a.height, b.height) / 2

    private fun readColumn(column: List<OcrLine>): List<OcrWord> {
        val printedLines = group(column) { a, b -> isSameLine(a, b) }
        return printedLines.sortedBy { line -> line.map { it.centerY }.average() }.flatMap { line -> line.sortedBy { it.left } }.flatMap { it.words }
    }

    // sorts lines into groups, where every line belongs together with at least one other line of its group
    private fun group(lines: List<OcrLine>, belongTogether: (OcrLine, OcrLine) -> Boolean): List<List<OcrLine>> {
        val groups = ArrayList<List<OcrLine>>()
        for (line in lines) {
            val (same, other) = groups.partition { group -> group.any { belongTogether(it, line) } }
            groups.clear()
            groups.addAll(other)
            groups.add(same.flatten() + line)
        }
        return groups
    }
}
