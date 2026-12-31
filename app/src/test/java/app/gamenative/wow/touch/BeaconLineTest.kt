package app.gamenative.wow.touch

import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeaconLineTest {
    private fun read(picture: LinePicture): BeaconLine.Message? {
        val row = picture.row() ?: return null
        val cells = IntArray(BeaconLine.CELLS) { row.cell(picture.data, BeaconLine.FIRST + it) }
        return BeaconLine.decode(cells) ?: BeaconLine.decode(cells, swapped = true)
    }

    private fun state(bits: Int) = BeaconState(read(LinePicture(LinePicture.message(bits)))!!.bits!!)

    @Test fun readsTheFixtureAtEveryWidthAndByteOrder() {
        assertEquals(6, LinePicture.cases.size)
        val log = IntArray(320) { it % 8 }
        for (case in LinePicture.cases) for (width in listOf(378, 596, 652, 816, 1414, 1766, 3120)) for (blueFirst in listOf(false, true)) {
            for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) for (logged in listOf(null, log)) {
                val got = read(LinePicture(case.cells, logged, width, stride = width + 32, blueFirst = blueFirst, order = order))
                assertEquals("$width $blueFirst $order", case.bits.takeIf { case.shown }, got?.bits)
                assertArrayEquals(case.payload, got!!.ui)
            }
        }
    }

    @Test fun theTestsPainterIsTheAddons() {
        for (case in LinePicture.cases.filter { it.payload.all { byte -> byte == 0.toByte() } }) assertArrayEquals(case.cells, LinePicture.message(case.bits))
    }

    @Test fun oneWrongPixelIsNoMessage() {
        for (case in LinePicture.cases) for (i in case.cells.indices) for (wrong in 1..7) {
            val bad = case.cells.copyOf().also { it[i] = it[i] xor wrong }
            assertNull("pixel $i", BeaconLine.decode(bad) ?: BeaconLine.decode(bad, swapped = true))
        }
        assertNull(BeaconLine.decode(IntArray(10)))
    }

    @Test fun aCoveredRowIsNoMessage() {
        val cells = LinePicture.message(5)
        assertNull("the levels are covered", read(LinePicture(cells).cover(0, 1)))
        assertEquals("only the log's part", 5, read(LinePicture(cells).cover(60, 300))?.bits)
        assertNull("a frame without the line", read(LinePicture(cells).cover(0, 1413)))
    }

    /** Another window over any stretch of it: the message as it is, where the cover happens to match, or none. Never another one. */
    @Test fun aCoverNeverMakesAnotherMessage() {
        val colours = listOf(0, 7, 4, 2, 1, 6, 3, 5)
        for (case in LinePicture.cases) for (colour in colours) for (from in 0 until 56) for (to in from until 56) {
            val covered = case.cells.copyOf().also { it.fill(colour, from, to + 1) }
            if (covered.contentEquals(case.cells)) continue
            assertNull("$colour from $from to $to", BeaconLine.decode(covered) ?: BeaconLine.decode(covered, swapped = true))
        }
    }

    /** Up to version 2: cells of 4 x 4 pixels, black and white, then full colours. */
    @Test fun theOldStripIsNoMessage() {
        val picture = LinePicture(LinePicture.message(1))
        val white = intArrayOf(255, 255, 255)
        val black = intArrayOf(0, 0, 0)
        for (i in 0 until 160) picture.cover(4 * i, 4 * i + 3, rows = 4, colour = if (i % 3 == 1) black else white)
        assertNull(picture.row())
        for (i in 0 until 160) picture.cover(4 * i, 4 * i + 3, rows = 4, colour = black)
        assertNull("all black", picture.row())
        val old = LinePicture.message(1).copyOf().also { it[5] = 2 }
        assertNull("version 2 in the same place", read(LinePicture(old)))
    }

    @Test fun colourSettingsMayMoveBothLevels() {
        for (levels in listOf(0 to 16, 0 to 12, 0 to 4, 3 to 9, 12 to 40)) assertEquals("$levels", 5, read(LinePicture(LinePicture.message(5), levels = levels))?.bits)
        assertNull("too close to tell apart", read(LinePicture(LinePicture.message(5), levels = 0 to 3)))
    }

    @Test fun badSizes() {
        assertNull("narrower than the line", LinePicture(width = 377).row())
        val picture = LinePicture(LinePicture.message())
        assertFalse(LineRow().open(picture.data, picture.stride, picture.width, picture.height + 1))
        assertFalse(LineRow().open(picture.data, picture.stride, picture.width, 0))
        assertTrue("no stride: the width", LineRow().open(picture.data, 0, picture.width, picture.height))
    }

    @Test fun stateBits() {
        val state = state(1 or (1 shl 2) or (63 shl 10) or (1 shl 17))
        assertTrue(state.session && state.uiHover)
        assertFalse(state.window)
        assertEquals(1f, state.dockRight, 0.001f)
        assertEquals(2, state.kind)
    }

    @Test fun flagTruthTable() {
        val flags = listOf<(BeaconState) -> Boolean>(
            { it.session }, { it.window }, { it.uiHover }, { it.typing }, { it.edit },
            { it.padUi }, { it.combat }, { it.lowHp }, { it.noPad }, { it.cursorItem },
        )
        for (bit in flags.indices) {
            val state = state(1 shl bit)
            flags.forEachIndexed { i, flag -> assertEquals("bit $bit flag $i", i == bit, flag(state)) }
            assertFalse(state.alert)
            assertEquals(0f, state.dockRight, 0f)
        }
        assertTrue(state(1 shl 16).alert)
        assertEquals(1, state(1 shl 18).kind)
        assertEquals(3, state(3 shl 17).kind)
        assertEquals(32 / 63f, state(1 shl 10).dockRight, 0.001f)
    }

    @Test fun hubDirtyPressErrorAndReloadBits() {
        val hub = state(1 shl 20)
        assertTrue(hub.hub && hub.window)
        assertFalse(hub.dirty)
        val dirty = state(1 shl 21)
        assertTrue(dirty.dirty)
        assertFalse(dirty.hub || dirty.window)
        assertTrue(state(1 shl 22).press && state(1 shl 23).error)
        val reload = state(1 shl 24)
        assertTrue(reload.reload)
        assertFalse(reload.dirty || reload.error || reload.session)
        assertFalse(state(1 shl 23).reload)
    }

    @Test fun uiPayload() {
        val movie = BeaconUi.of(LinePicture.cases[4].payload)
        assertTrue(movie.movie)
        assertNull(movie.edit)
        // Flags 0x3f, left 0x1234, top 0xabcd, right 0xffff, bottom 0x0001.
        val all = BeaconUi.of(LinePicture.cases[2].payload)
        assertTrue(all.movie && all.fishing && all.chat && all.strong)
        val box = all.edit!!
        assertEquals(0x1234 / 65535f, box.left, 1e-6f)
        assertEquals(0xabcd / 65535f, box.top, 1e-6f)
        assertEquals(1f, box.right, 1e-6f)
        assertEquals(1 / 65535f, box.bottom, 1e-6f)
        assertEquals(BeaconUi(false, null), BeaconUi.of(ByteArray(11)))
    }
}
