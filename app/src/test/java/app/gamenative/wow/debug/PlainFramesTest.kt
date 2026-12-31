package app.gamenative.wow.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlainFramesTest {
    private fun counts(refreshNs: Long, fifo: Long, vararg gaps: Pair<Int, Long>) =
        LongArray(18).also { it[0] = refreshNs; it[1] = fifo; gaps.forEach { (refreshes, count) -> it[1 + refreshes] = count } }

    @Test
    fun framesNotOnScreenForTheExpectedRefreshesAreUneven() {
        assertEquals(
            "plain frames, refreshes on screen \"2:3 3:392 4:5\": uneven 8 of 400 (2.0%), expected 3, limit 40, refresh 8.333 ms, limit_spacing=refresh",
            PlainFrames.line(counts(8_333_333, 1, 2 to 3, 3 to 392, 4 to 5), 40, true),
        )
        assertEquals(
            "plain frames, refreshes on screen \"3:200 4:150\": the limit fits no whole number, limit 35, refresh 8.333 ms, limit_spacing=off, not fifo",
            PlainFrames.line(counts(8_333_333, 0, 3 to 200, 4 to 150), 35, false),
        )
        assertNull(PlainFrames.line(counts(8_333_333, 1), 40, true))
    }
}
