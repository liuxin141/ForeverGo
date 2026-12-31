package app.gamenative.wow.touch

import app.gamenative.wow.touch.BeaconReader.STATE
import app.gamenative.wow.touch.BeaconReader.UI
import app.gamenative.wow.touch.LinePicture.Companion.message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BeaconReaderTest {
    @Before fun clear() = BeaconReader.reset()

    /** One frame the game presents, as onFrame reads it. */
    private fun frame(cells: IntArray?, now: Long, picture: LinePicture = LinePicture(cells)): Int {
        val row = picture.row() ?: return 0
        return BeaconReader.step(BeaconReader.read(picture.data, row, picture.width), now)
    }

    /**
     * Dev 254, to the Virtual pad and back: the client told the addon a height 22 pixels too small, so each cell was a bit wider than a pixel
     * and the message ran out of its place. The picture saved on the phone (1766x816) has a valid checksum with 22 and no other number.
     */
    @Test fun aLineDrawnForASmallerPictureIsRead() {
        val row = LineRow()
        fun shown(bits: Int, now: Long, width: Int, height: Int, short: Int, blueFirst: Boolean = false): Int {
            val picture = LinePicture(message(bits), IntArray(320) { it % 8 }, width, height, blueFirst = blueFirst, short = short)
            assertTrue(row.open(picture.data, picture.stride, width, height))
            return BeaconReader.step(BeaconReader.read(picture.data, row, width), now)
        }
        assertEquals("as the game started", STATE or UI, shown(1, 0, 1766, 816, 0))
        assertEquals("the pad", STATE, shown(32, 100, 1342, 1074, 22))
        assertTrue("about 22: ${row.short}", row.short in 15..29)
        assertEquals("a steady line", 0, shown(32, 116, 1342, 1074, 22))
        assertEquals(116, BeaconReader.sampleAt)
        assertEquals("back to touch", STATE, shown(1, 200, 1766, 816, 22, blueFirst = true))
        assertEquals("the right height again", STATE, shown(5, 300, 1766, 816, 0))
        assertEquals(0, row.short)
        var bits = 1000
        for (short in 1..LineRow.MAX_SHORT) for ((width, height) in listOf(1766 to 816, 816 to 1766, 1342 to 1074, 1414 to 652)) {
            assertEquals("$short in ${width}x$height", STATE, shown(++bits, 1000, width, height, short))
        }
    }

    @Test fun aTornFrameKeepsTheWidthOfTheCells() {
        val row = LineRow()
        fun shown(cells: IntArray, now: Long): Int {
            val picture = LinePicture(cells, width = 1766, height = 816, short = 22)
            row.open(picture.data, picture.stride, picture.width, picture.height)
            return BeaconReader.step(BeaconReader.read(picture.data, row, picture.width), now)
        }
        shown(message(1), 0)
        val short = row.short
        assertEquals(0, shown(message(5).also { it[20] = it[20] xor 3 }, 16))
        assertEquals(short, row.short)
        assertEquals(STATE, shown(message(5), 32))
    }

    private val noLine get() = LinePicture().cover(0, 1413)

    /** The old strip needed the same state in two frames: at 30 FPS a press tap waited 33 ms more. */
    @Test fun oneFrameIsEnough() {
        assertEquals(STATE or UI, frame(message(1), 10))
        assertEquals("a press", STATE, frame(message(1 or (1 shl 22)), 43))
        assertEquals("an error", STATE, frame(message(1 or (3 shl 22)), 76))
        assertEquals("the strong one", UI, frame(message(1 or (3 shl 22), flags = 32), 109))
        assertEquals("nothing new", 0, frame(message(1 or (3 shl 22), flags = 32), 142))
        assertEquals("a press right after a press", STATE, frame(message(1 or (1 shl 23), flags = 32), 175))
        assertEquals(175, BeaconReader.sampleAt)
    }

    @Test fun aTornFrameIsDroppedAndTheNextOneCounts() {
        frame(message(1), 10)
        assertEquals(0, frame(message(5).also { it[20] = it[20] xor 3 }, 40))
        assertEquals("no good frame at 40", 10, BeaconReader.sampleAt)
        assertEquals(STATE, frame(message(5), 70))
    }

    @Test fun withoutTheLineTheBeaconGoesStale() {
        assertFalse(BeaconReader.expire(5000) || BeaconReader.expireUi(5000))
        frame(message(1), 100)
        frame(message(1), 116)
        assertEquals(0, frame(null, 1000, noLine))
        assertFalse(BeaconReader.expire(1615) || BeaconReader.expireUi(1615))
        assertTrue(BeaconReader.expire(1616) && BeaconReader.expireUi(1616))
        assertFalse("once", BeaconReader.expire(3000) || BeaconReader.expireUi(3000))
        assertEquals("the same message again after it went stale", STATE or UI, frame(message(1), 3016))
    }

    /** In a movie the game hides its interface: the state goes stale as before, the movie flag stays. */
    @Test fun aHiddenInterfaceHasNoState() {
        frame(message(1), 0)
        assertEquals(UI, frame(message(1, shown = false, flags = 1), 100))
        for (now in 200L..1600L step 100) assertEquals(0, frame(message(1, shown = false, flags = 1), now))
        assertTrue(BeaconReader.expire(1600))
        assertFalse(BeaconReader.expireUi(1600))
        assertEquals(STATE or UI, frame(message(1), 1700))
    }

    /** True when the frame opens the Quick Menu. */
    private fun opens(cells: IntArray, now: Long): Boolean {
        frame(cells, now)
        return BeaconReader.takeMenuTap()
    }

    private fun taps(menu: Int, flags: Int = 0, fishing: Int = 0) = message(1, flags = flags, menu = menu, fishing = fishing)

    @Test fun oneTapOpensOnceAndTheNextTapOpensAgain() {
        assertFalse(opens(taps(0), 0))
        assertTrue(opens(taps(1), 16))
        for (n in 2..20) assertFalse("the same frame again", opens(taps(1), n * 16L))
        assertFalse("another part of the message changed", opens(taps(1, flags = 1), 400))
        assertTrue(opens(taps(2, flags = 1), 500))
        assertFalse(opens(taps(2, flags = 1), 516))
    }

    @Test fun theGearsFishingModeIsCountedOnItsOwn() {
        assertFalse(opens(taps(3), 0) || BeaconReader.takeFishingTap())
        assertFalse("not the Quick Menu", opens(taps(3, fishing = 1), 16))
        assertTrue(BeaconReader.takeFishingTap())
        assertFalse(opens(taps(3, fishing = 1), 32) || BeaconReader.takeFishingTap())
    }

    @Test fun aTornFrameNeitherOpensNorLosesATap() {
        assertFalse(opens(taps(4), 0))
        val torn = taps(5).also { it[20] = 7 - it[20] }
        assertFalse(opens(torn, 16))
        assertTrue(opens(taps(5), 32))
        assertFalse(opens(torn, 48))
        assertFalse(opens(taps(5), 64))
    }

    @Test fun theFirstReadAfterAStartOpensNothing() {
        assertFalse(opens(taps(1), 0))
        BeaconReader.reset()
        assertFalse(opens(taps(2), 16))
        assertTrue(opens(taps(3), 32))
    }

    @Test fun aLostBeaconStartsCountingAnew() {
        assertFalse(opens(taps(1), 0))
        assertFalse("back with a count one higher", opens(taps(2), 1500))
        assertFalse("back unchanged", opens(taps(2), 4000))
        assertTrue("the next tap opens", opens(taps(3), 4016))
        assertTrue(BeaconReader.expireUi(4016 + 1500))
        assertFalse(opens(taps(4), 6000))
        assertTrue(opens(taps(5), 6016))
    }

    @Test fun aUiLoadOpensNothing() {
        assertFalse(opens(taps(7), 0))
        assertFalse(opens(taps(0), 16))
        assertTrue(opens(taps(1), 32))
        assertFalse(opens(taps(0), 48))
    }

    @Test fun onlyOneMoreIsATap() {
        assertFalse(opens(taps(3), 0))
        assertFalse(opens(taps(9), 16))
        assertFalse(opens(taps(3), 32))
        assertFalse(opens(taps(255), 48))
        assertTrue("255 goes round to 1", opens(taps(1), 64))
    }
}
