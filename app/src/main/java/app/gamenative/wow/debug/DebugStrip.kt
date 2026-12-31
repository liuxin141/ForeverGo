package app.gamenative.wow.debug

import android.os.SystemClock
import app.gamenative.wow.touch.BeaconLine
import app.gamenative.wow.touch.LineRow
import java.nio.ByteBuffer

/**
 * The addon's log as it comes out of the game: ForeverGo/Debug.lua paints it on its line at the bottom of the picture ([LineRow]), right
 * after the beacon, and this reads it from each frame the game presents. [CELLS] pixels with 3 bits each, most significant bit first, so
 * one frame carries [BYTES] bytes:
 *
 * 'D', version 3, the frame's number (two bytes), where the first whole line starts in the text (255: none does),
 * [TEXT] bytes of text filled up with zeros, Fletcher-16 modulo 256 over all of it (sum2, sum1).
 *
 * The text is one stream cut into frames. Lines are `<GetTime in ms> <part> <level> <text>`, and `~<GetTime in ms>` sets the clock.
 * A frame with a number twice is read once; a missing number is a gap, written down, and reading goes on at the next whole line.
 */
internal object DebugStrip {
    const val FIRST = BeaconLine.FIRST + BeaconLine.CELLS
    const val CELLS = 320
    const val BYTES = CELLS * 3 / 8
    const val HEADER = 5
    const val TEXT = BYTES - HEADER - 2
    const val MAGIC = 0x44
    const val VERSION = 3
    private const val NO_START = 255
    private const val NEAR = 12
    private const val FRAMES = 65_536

    private val cells = IntArray(CELLS)
    private val bytes = IntArray(BYTES)
    private val stream = Stream(::write)

    /** The game's colour order, once a frame showed it: true for blue first. */
    @Volatile var swapped: Boolean? = null
        private set

    @Synchronized
    fun reset() = stream.reset()

    /** X thread. Returns after two cells when there is no log, and after eight when the frame was already read. */
    @Synchronized
    fun onFrame(data: ByteBuffer, row: LineRow, width: Int) {
        val frame = find(data, row, width) ?: return
        stream.add(frame, SystemClock.elapsedRealtime())
    }

    /** [read], when the beacon only told about how wide the cells are ([LineRow.short]): this far out one number fits, and it is kept. */
    internal fun find(data: ByteBuffer, row: LineRow, width: Int): IntArray? {
        read(data, row)?.let { return it }
        val about = row.short
        if (about == 0) return null
        for (short in about - NEAR..about + NEAR) {
            if (short < 0 || !row.fits(short, width)) continue
            row.short = short
            read(data, row)?.let { return it }
        }
        row.short = about
        return null
    }

    /** The frame's bytes, or null without a log, with a broken one or with the one read last. */
    internal fun read(data: ByteBuffer, row: LineRow): IntArray? {
        fun cell(i: Int) = row.cell(data, FIRST + i)
        // 'D' is 010 001 00.: the same green-and-blue cells read 2, 1 or, blue first, 2, 4.
        cells[0] = cell(0)
        cells[1] = cell(1)
        if (cells[0] != 2 || cells[1] != 1 && cells[1] != 4) return null
        val blueFirst = cells[1] == 4
        for (i in 2 until 11) cells[i] = cell(i)
        LineRow.unpack(cells, 4, blueFirst, bytes)
        if (bytes[0] != MAGIC || bytes[1] != VERSION || bytes[2] * 256 + bytes[3] == stream.number) return null
        for (i in 11 until CELLS) cells[i] = cell(i)
        LineRow.unpack(cells, BYTES, blueFirst, bytes)
        val (b, a) = fletcher(bytes, BYTES - 2)
        if (bytes[BYTES - 2] != b || bytes[BYTES - 1] != a) return null

        swapped = blueFirst
        return bytes
    }

    /** Modulo 256, not 255: there a dark byte and a lit one count the same. */
    private fun fletcher(bytes: IntArray, count: Int): Pair<Int, Int> {
        var (a, b) = 0 to 0
        for (n in 0 until count) {
            a = (a + bytes[n]) % 256
            b = (b + a) % 256
        }
        return b to a
    }

    private fun write(line: Line) {
        val now = DebugTime.now()
        val boot = line.boot ?: now.boot
        DebugTimeline.write(DebugStream.TIMELINE, DebugParts.addon, line.level, line.text, DebugTime(boot, now.wall - now.boot + boot))
    }

    internal data class Line(val boot: Long?, val level: DebugLevel, val text: String)

    /** Puts the frames together to lines and gives them the app's time. */
    internal class Stream(private val write: (Line) -> Unit) {
        var number = -1
            private set
        private var part = ByteArray(0)
        private var offset: Long? = null

        fun reset() {
            number = -1
            part = ByteArray(0)
            offset = null
        }

        fun add(frame: IntArray, now: Long) {
            val next = frame[2] * 256 + frame[3]
            val missing = if (number < 0) 0 else (next - number - 1 + FRAMES) % FRAMES
            val whole = number >= 0 && missing == 0
            // The addon starts again at 1 with each UI load.
            val restarted = next == 1 && number > 1
            number = next
            val start = frame[4]
            var end = TEXT
            while (end > 0 && frame[HEADER + end - 1] == 0) end--
            if (!whole) {
                if (missing > 0 && !restarted) write(Line(null, DebugLevel.WARN, "gap: $missing frames of the addon's log were not seen"))
                part = ByteArray(0)
                if (start == NO_START) return
            }
            val text = part + ByteArray(end) { frame[HEADER + it].toByte() }.let { if (whole || start == 0) it else it.copyOfRange(start.coerceAtMost(end), end) }
            var from = 0
            for (i in text.indices) {
                if (text[i] != '\n'.code.toByte()) continue
                line(String(text, from, i - from, Charsets.UTF_8), now)
                from = i + 1
            }
            part = text.copyOfRange(from, text.size)
        }

        private fun line(text: String, now: Long) {
            if (text.startsWith("~")) {
                text.drop(1).toLongOrNull()?.let { offset = now - it }
                return
            }
            val (time, part, level, rest) = text.split(' ', limit = 4).takeIf { it.size == 4 } ?: return
            val at = offset?.let { time.toLongOrNull()?.plus(it) }
            write(Line(at, LEVELS[level] ?: DebugLevel.INFO, "$part: ${rest.replace('\u0001', '\n')}"))
        }

        private companion object {
            val LEVELS = DebugLevel.entries.associateBy { it.name.take(1) }
        }
    }
}
