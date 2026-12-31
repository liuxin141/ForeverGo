package app.gamenative.wow.touch

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A game frame with a grey world and the addon's line (Line.lua) as its last row. Colours in [levels] are the dark and the lit one. */
internal class LinePicture(
    private val beacon: IntArray? = null,
    private val log: IntArray? = null,
    val width: Int = 1414,
    val height: Int = 40,
    val stride: Int = width,
    private val blueFirst: Boolean = false,
    order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
    private val levels: Pair<Int, Int> = 0 to 16,
    /** The rows the game's client left out of the height it told the addon. */
    short: Int = 0,
) {
    val data: ByteBuffer = ByteBuffer.allocateDirect(stride * height * 4).order(order)

    init {
        for (y in 0 until height) for (x in 0 until width) put(x, y, intArrayOf(128, 120, 90))
        // A cell colours the pixels whose middle it covers.
        for (x in 0 until width) cell(x, at((2 * x + 1) * (height - short) / (2 * height)))
    }

    private fun at(x: Int) = when (x) {
        1 -> 7
        in 2..57 -> beacon?.get(x - 2) ?: 0
        in 58..377 -> log?.get(x - 58) ?: 0
        else -> 0
    }

    fun cell(x: Int, value: Int) = put(x, height - 1, IntArray(3) { if (value shr 2 - it and 1 == 1) levels.second else levels.first })

    /** Another window's pixels from [from] to [to] in the last [rows] rows. */
    fun cover(from: Int, to: Int, rows: Int = 1, colour: IntArray = intArrayOf(40, 30, 20)) = apply {
        for (y in height - rows until height) for (x in from..to) put(x, y, colour)
    }

    private fun put(x: Int, y: Int, colour: IntArray) {
        val at = (y * stride + x) * 4
        for (n in 0..2) data.put(at + n, colour[if (blueFirst) 2 - n else n].toByte())
        data.put(at + 3, 255.toByte())
    }

    /** The row, or null when it isn't the addon's. */
    fun row() = LineRow().takeIf { it.open(data, stride, width, height) }

    companion object {
        /** state, interface on screen, payload, pixels: beacon_spec.lua checks the addon against the same ones. */
        class Case(val bits: Int, val shown: Boolean, val payload: ByteArray, val cells: IntArray)

        val cases by lazy {
            listOf("src/test/lua/beacon_line_fixture.txt", "app/src/test/lua/beacon_line_fixture.txt").map(::File).first { it.exists() }
                .readLines().filter { !it.startsWith("#") }.map { line ->
                    val (bits, shown, payload, cells) = line.split(' ')
                    val bytes = if (payload == "-") ByteArray(0) else payload.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    Case(bits.toInt(16), shown == "1", bytes.copyOf(11), IntArray(cells.length) { cells[it] - '0' })
                }
        }

        /** What Beacon.lua paints. */
        fun message(bits: Int = 0, shown: Boolean = true, flags: Int = 0, menu: Int = 0, fishing: Int = 0): IntArray {
            val bytes = IntArray(21)
            bytes[0] = 0x47
            bytes[1] = 3
            val state = if (shown) bits or (1 shl 25) else bits
            for (n in 0..3) bytes[2 + n] = state shr 8 * n and 255
            bytes[6] = flags
            bytes[6 + 9] = menu
            bytes[6 + 10] = fishing
            val sums = BeaconLine.sums(bytes)
            for (n in 0..3) bytes[17 + n] = sums ushr 24 - 8 * n and 255

            return IntArray(56) { i -> (0..2).fold(0) { acc, k -> acc shl 1 or (bytes[(3 * i + k) / 8] shr 7 - (3 * i + k) % 8 and 1) } }
        }
    }
}
