package dev.contour.terrain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/** One line of constant elevation; [points] is x0,y0,x1,y1... in 0..1 view coordinates. */
class ContourLine(val elevation: Int, val points: FloatArray)

/** Traces every multiple of [interval] metres above sea level. */
fun traceContours(grid: HeightGrid, interval: Int): List<ContourLine> {
    val lowest = grid.values.min()
    val highest = grid.values.max()
    // Levels at or below 0 are skipped: the source mixes in sea-floor depths and noisy flat sea.
    val first = maxOf(1, ceil(lowest / interval).toInt())
    val last = floor(highest / interval).toInt()
    return (first..last).flatMap { traceLevel(grid, it * interval) }
}

/**
 * Marching squares. Each crossing is identified by the grid edge it lies on, so segments from
 * neighbouring cells share exact keys and join into continuous lines.
 */
private fun traceLevel(grid: HeightGrid, level: Int): List<ContourLine> {
    val n = grid.size
    val links = LinkedHashMap<Int, IntArray>() // edge -> its one or two neighbouring edges

    fun link(a: Int, b: Int) {
        for ((from, to) in listOf(a to b, b to a)) {
            val slots = links.getOrPut(from) { intArrayOf(-1, -1) }
            if (slots[0] == -1) slots[0] = to else slots[1] = to
        }
    }

    fun horizontal(x: Int, y: Int) = (y * n + x) * 2
    fun vertical(x: Int, y: Int) = (y * n + x) * 2 + 1

    for (y in 0 until n - 1) for (x in 0 until n - 1) {
        val a = grid[x, y]; val b = grid[x + 1, y]; val c = grid[x + 1, y + 1]; val d = grid[x, y + 1]
        val mask = (if (a >= level) 1 else 0) or (if (b >= level) 2 else 0) or
            (if (c >= level) 4 else 0) or (if (d >= level) 8 else 0)
        if (mask == 0 || mask == 15) continue
        val top = horizontal(x, y); val bottom = horizontal(x, y + 1)
        val left = vertical(x, y); val right = vertical(x + 1, y)
        when (mask) {
            1, 14 -> link(left, top)
            2, 13 -> link(top, right)
            4, 11 -> link(right, bottom)
            8, 7 -> link(bottom, left)
            3, 12 -> link(left, right)
            6, 9 -> link(top, bottom)
            else -> { // saddle: the centre decides which corners connect
                val centreHigh = (a + b + c + d) / 4 >= level
                if ((mask == 5) == centreHigh) { link(top, right); link(bottom, left) }
                else { link(left, top); link(right, bottom) }
            }
        }
    }

    fun put(edge: Int, out: MutableList<Float>) {
        val x = edge / 2 % n; val y = edge / 2 / n
        val isVertical = edge % 2 == 1
        val from = grid[x, y]
        val to = if (isVertical) grid[x, y + 1] else grid[x + 1, y]
        val t = (level - from) / (to - from)
        out += (if (isVertical) x.toFloat() else x + t) / (n - 1)
        out += (if (isVertical) y + t else y.toFloat()) / (n - 1)
    }

    val used = HashSet<Int>()
    val lines = ArrayList<ContourLine>()
    fun walk(start: Int) {
        val points = ArrayList<Float>()
        var previous = -1
        var current = start
        while (current != -1 && used.add(current)) {
            put(current, points)
            val (p, q) = links.getValue(current)
            val next = if (p != previous) p else q
            previous = current
            current = next
        }
        if (current == start) put(start, points) // closed loop
        if (points.size >= 4) lines += ContourLine(level, points.toFloatArray())
    }
    links.filterValues { it[1] == -1 }.keys.forEach { if (it !in used) walk(it) } // open lines first
    links.keys.forEach { if (it !in used) walk(it) }
    return lines
}

/** Mean gap between neighbouring lines, as a fraction of the view width. */
fun meanLineGap(lines: List<ContourLine>): Double {
    var length = 0.0
    for (line in lines) for (i in 2 until line.points.size step 2) {
        length += hypot(line.points[i] - line.points[i - 2], line.points[i + 1] - line.points[i - 1])
    }
    return if (length == 0.0) Double.POSITIVE_INFINITY else 1.0 / length
}
