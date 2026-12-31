package app.gamenative.wow.debug

import app.gamenative.wow.touch.LinePicture
import app.gamenative.wow.touch.LineRow
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugStripTest {
    private class Frame(val number: Int, val start: Int, val text: String, val cells: IntArray)

    /** debug_spec.lua checks the addon against the same frames. */
    private val fixture = listOf("src/test/lua/debug_strip_fixture.txt", "app/src/test/lua/debug_strip_fixture.txt").map(::File).first { it.exists() }
        .readLines().filter { !it.startsWith("#") }.map { line ->
            val (number, start, hex, cells) = line.split(' ')
            Frame(number.toInt(), start.toInt(), hex.chunked(2).map { it.toInt(16).toChar() }.joinToString(""), IntArray(cells.length) { cells[it] - '0' })
        }

    private fun bytes(frame: Frame) = IntArray(DebugStrip.BYTES).also { LineRow.unpack(frame.cells, DebugStrip.BYTES, false, it) }

    private fun read(picture: LinePicture) = picture.row()?.let { DebugStrip.read(picture.data, it) }

    @Test fun readsTheFixtureFromAPicture() {
        DebugStrip.reset()
        for (beacon in listOf(null, LinePicture.message(5))) for (blueFirst in listOf(false, true)) for (frame in fixture) for (width in listOf(378, 596, 1766)) {
            assertEquals(bytes(frame).toList(), read(LinePicture(beacon, frame.cells, width, stride = width + 64, blueFirst = blueFirst))?.toList())
            assertEquals(blueFirst, DebugStrip.swapped)
        }
    }

    @Test fun aDamagedFrameOrNoLogIsNothing() {
        val cells = fixture[0].cells
        assertNull(read(LinePicture(log = cells.copyOf().also { it[200] = it[200] xor 2 })))
        assertNull("partly covered", read(LinePicture(log = cells).cover(100, 140)))
        assertNull("only the beacon", read(LinePicture(LinePicture.message(5))))
        assertNull("a picture narrower than the line", read(LinePicture(log = cells, width = 300)))
    }

    /** The beacon's cells end at 57 and leave some numbers open; the log's end at 377. */
    @Test fun aLineDrawnForASmallerPictureIsRead() {
        val row = LineRow()
        for (short in listOf(1, 5, 22, 40)) for ((width, height) in listOf(1766 to 816, 1342 to 1074)) for (about in short - 3..short + 3) {
            DebugStrip.reset()
            val picture = LinePicture(LinePicture.message(5), fixture[0].cells, width, height, short = short)
            assertTrue(row.open(picture.data, picture.stride, width, height))
            row.short = about.coerceIn(1, LineRow.MAX_SHORT)
            assertEquals("$short in ${width}x$height from $about", bytes(fixture[0]).toList(), DebugStrip.find(picture.data, row, width)?.toList())
            assertTrue("$short found ${row.short}", row.short in short - 1..short + 1)
        }
    }

    @Test fun framesBecomeLinesOnTheAppsClock() {
        val lines = ArrayList<DebugStrip.Line>()
        val stream = DebugStrip.Stream(lines::add)
        fixture.dropLast(1).forEachIndexed { i, frame -> stream.add(bytes(frame), 90_000L + i) }
        assertEquals(3, lines.size)
        assertEquals("state: world entered (login), zone Sample, map 1, instance none , difficulty 0", lines[0].text)
        // The game's clock said 1500 when the app's said 90000.
        assertEquals(listOf(90_000L, 90_010L, 90_020L), lines.map { it.boot })
        assertEquals(DebugLevel.ERROR, lines[1].level)
        assertTrue(lines[2].text.startsWith("input: LeftButton"))
    }

    @Test fun aPhoneOnForWeeksKeepsItsClock() {
        val lines = ArrayList<DebugStrip.Line>()
        val frame = IntArray(DebugStrip.BYTES).also { it[3] = 1 }
        "~2195256758\n2195256768 state I late\n? log E no clock\n".forEachIndexed { i, c -> frame[DebugStrip.HEADER + i] = c.code }
        DebugStrip.Stream(lines::add).add(frame, 2_195_256_800)
        assertEquals(listOf(2_195_256_810L, null), lines.map { it.boot })
        assertEquals(listOf("state: late", "log: no clock"), lines.map { it.text })
    }

    @Test fun aMissedFrameIsWrittenDownAndReadingGoesOn() {
        val lines = ArrayList<DebugStrip.Line>()
        val stream = DebugStrip.Stream(lines::add)
        val (first, second) = fixture
        stream.add(bytes(first), 90_000)
        stream.add(bytes(second).also { it[3] = 3 }, 90_010)
        assertTrue(lines.toString(), lines.any { it.text.startsWith("gap: 1 frames") })
        assertTrue("no half line is read as a whole one", lines.filter { !it.text.startsWith("gap") }.map { it.text.substringBefore(":") } == listOf("state", "input"))
    }
}
