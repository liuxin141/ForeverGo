package app.gamenative.wow.touch

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The bottom row of the game's own frame, where the addon writes for the app (Line.lua): one pixel a cell, three bits each, red, green and
 * blue dark or lit. Both levels look black, so pixel 0 shows the dark one and pixel 1 the lit one, and the rest is measured against them.
 * Nothing else of the picture is read. Rows run top-down, 4 bytes a pixel; absolute reads only. X thread.
 */
class LineRow {
    private var base = 0
    private var little = false
    private var middle = 0
    private var height = 0

    /**
     * How many pixels too few the client told the addon the picture is high. After some changes of its size it is about a title bar's (22 were
     * measured), and the addon sizes its cells by it: each is height / (height - short) pixels wide. BeaconReader finds the number by the checksum.
     */
    var short = 0

    /** The two levels as the frame has them, 0xRRGGBB (or blue first): for the log. */
    var levels = 0 to 0
        private set

    /** False when the row can't be the addon's: too short for [WIDTH] pixels, or its first two are not a dark and a lit one. */
    fun open(data: ByteBuffer, stride: Int, width: Int, height: Int): Boolean {
        val pitch = if (stride > 0) stride else width
        base = (height - 1) * pitch * 4
        if (height < 1 || width < WIDTH || base + WIDTH * 4 > data.capacity()) return false

        this.height = height
        little = data.order() == ByteOrder.LITTLE_ENDIAN
        val dark = pixel(data, 0)
        val lit = pixel(data, 1)
        middle = 0
        for (shift in SHIFTS) {
            val low = dark shr shift and 255
            val high = lit shr shift and 255
            if (high - low < MIN_STEP) return false
            middle = middle or ((low + high) / 2 shl shift)
        }
        if (levels.first != dark || levels.second != lit) levels = dark to lit

        return true
    }

    /** Whether cells [short] pixels off still fit in a picture [width] wide. After [open]. */
    fun fits(short: Int, width: Int) = short < height && at(WIDTH - 1, short) < width

    /** Cell [i] of the row after [open]: first colour byte * 4 + second * 2 + third. */
    fun cell(data: ByteBuffer, i: Int): Int {
        val pixel = pixel(data, at(i, short))
        var cell = 0
        for (shift in SHIFTS) cell = cell shl 1 or if (pixel shr shift and 255 > (middle shr shift and 255)) 1 else 0
        return cell
    }

    /** The pixel with the middle of cell [i]: i itself when nothing is short. */
    private fun at(i: Int, short: Int) = (2 * i + 1) * height / (2 * (height - short))

    private fun pixel(data: ByteBuffer, i: Int): Int {
        val raw = data.getInt(base + i * 4)
        return (if (little) Integer.reverseBytes(raw) else raw) ushr 8
    }

    companion object {
        /** What the addon uses: two levels, 56 pixels of beacon, 320 of log. */
        const val WIDTH = 378

        /** The most [short] looked for. */
        const val MAX_SHORT = 40
        private const val MIN_STEP = 4
        private val SHIFTS = intArrayOf(16, 8, 0)

        internal fun unpack(cells: IntArray, count: Int, swapped: Boolean, into: IntArray) {
            for (n in 0 until count) {
                var value = 0
                for (bit in n * 8 until n * 8 + 8) {
                    val at = bit % 3
                    value = value shl 1 or (cells[bit / 3] shr (if (swapped) at else 2 - at) and 1)
                }
                into[n] = value
            }
        }
    }
}
