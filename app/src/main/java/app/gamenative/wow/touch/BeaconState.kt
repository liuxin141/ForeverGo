package app.gamenative.wow.touch

/** The addon's state, bits 0 to 24 (Beacon.lua, encode). */
@JvmInline
value class BeaconState(val bits: Int) {
    private fun bit(i: Int) = bits shr i and 1 == 1

    val session get() = bit(0)
    /** A docked window, or the ForeverGo settings hub: the stick hides under it and a finger in it is UI. */
    val window get() = bit(1) || hub
    val uiHover get() = bit(2)
    val typing get() = bit(3)
    val edit get() = bit(4)
    val padUi get() = bit(5)
    val combat get() = bit(6)
    val lowHp get() = bit(7)
    /** UI state: the game lists no gamepad (bit 8, once spell targeting, never sent). */
    val noPad get() = bit(8)
    val cursorItem get() = bit(9)
    val dockRight get() = (10..15).fold(0) { acc, i -> acc shl 1 or (bits shr i and 1) } / 63f
    val alert get() = bit(16)
    val interact get() = bit(19)
    val kind get() = (bits shr 17 and 1 shl 1) or (bits shr 18 and 1)
    val hub get() = bit(20)
    val dirty get() = bit(21)
    val press get() = bit(22)
    val error get() = bit(23)
    /** The addon's mode changed since its UI load (ForeverGo_Touch vs ForeverGo_Controller), or its voice button Edit Mode saved: reload. */
    val reload get() = bit(24)
}

/** The rest of the message. One rect: keyboard focus takes precedence over the live Use button. */
data class BeaconUi(val movie: Boolean, val edit: Box?, val use: Box? = null, val fishing: Boolean = false, val chat: Boolean = false, val strong: Boolean = false) {
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

    companion object {
        fun of(bytes: ByteArray): BeaconUi {
            fun u16(at: Int) = ((bytes[at].toInt() and 255) shl 8 or (bytes[at + 1].toInt() and 255)) / 65535f
            val flags = bytes[0].toInt()
            val rect = if (flags and 6 != 0) Box(u16(1), u16(3), u16(5), u16(7)) else null
            val use = rect?.takeIf { flags and 6 == 4 && it.left < it.right && it.top < it.bottom }
            return BeaconUi(flags and 1 != 0, if (flags and 2 != 0) rect else null, use, flags and 8 != 0, flags and 16 != 0, flags and 32 != 0)
        }
    }
}

/**
 * The addon's message (Beacon.lua) on its line in the picture: 'G', version 3, four bytes of state (bit n in byte n / 8, lowest first,
 * bit 25 says that the interface is on screen), 11 bytes for [BeaconUi] and the tap counts, and [sums] of those 17: a window over part of the line changes them.
 */
object BeaconLine {
    const val FIRST = 2
    const val CELLS = 56

    /** Bytes of [Message.ui] with the count of taps on the hub's Quick Options (BeaconReader), and on its Fishing mode. */
    const val MENU_TAPS = 9
    const val FISHING_TAPS = 10
    private const val BYTES = CELLS * 3 / 8
    private const val MAGIC = 0x47
    private const val VERSION = 3
    private const val STATE = 2
    private const val UI = 6
    private const val UI_BYTES = 11
    private const val SUMMED = UI + UI_BYTES
    private const val SHOWN = 1 shl 25

    /** [bits] is null while the game's interface is hidden, as in a movie. */
    class Message(val bits: Int?, val ui: ByteArray)

    // 'G' and the first bit of the version, red and blue first.
    private val STARTS = listOf(intArrayOf(2, 1, 6), intArrayOf(2, 4, 3))

    /** Whether [cells] can be a message, though its checksum may fail. */
    fun starts(cells: IntArray) = STARTS.any { start -> start.indices.all { cells[it] == start[it] } }

    /** Pixel values (red * 4 + green * 2 + blue) -> message, or null on a bad magic, version or checksum. [swapped] reads blue first. */
    fun decode(cells: IntArray, swapped: Boolean = false): Message? {
        if (cells.size != CELLS) return null
        val bytes = IntArray(BYTES).also { LineRow.unpack(cells, BYTES, swapped, it) }
        val sums = (SUMMED until BYTES).fold(0) { acc, n -> acc shl 8 or bytes[n] }
        if (bytes[0] != MAGIC || bytes[1] != VERSION || sums != sums(bytes)) return null

        val state = (3 downTo 0).fold(0) { acc, n -> acc shl 8 or bytes[STATE + n] }
        return Message((state and SHOWN - 1).takeIf { state and SHOWN != 0 }, ByteArray(UI_BYTES) { bytes[UI + it].toByte() })
    }

    /** The sum of the running sums, then the sum, two bytes each. */
    internal fun sums(bytes: IntArray): Int {
        var (a, b) = 0 to 0
        for (n in 0 until SUMMED) {
            a += bytes[n]
            b += a
        }
        return b shl 16 or a
    }
}
