package app.gamenative.wow.debug

import app.gamenative.wow.debug.DevStatus.Light
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs with -Pdev only, like the code it tests. */
class DevStatusTest {
    private fun parse(arg: String) = DevStatus.parse(arg, 1_000_000)

    @Test
    fun readsColourTextAndProgress() {
        assertEquals(DevStatus(Light.RED, "It's 2×, 3× and 4×, all of it", 1_000_000), parse("red|It's 2×, 3× and 4×, all of it"))
        assertEquals(DevStatus(Light.GREEN, "Phone is free", 1_000_000, 0, 8), parse("green| Phone  is free |0/8"))
        assertNull(parse("off"))
        listOf("blue|x", "Red|x", "red", "red|", "red|a|b|1/2", "red|a|9/8", "red|a|0/0", "red|a|-1/8", "red|a|half", "red|a|", "red|a|1/2|", "red|a|1/2|5 min", "red|a|1/2|-5", "red|a|1/2|5|6", "").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { parse(it) }
        }
    }

    @Test
    fun theTimeLeftCountsDownAndGoesWhenItIsOver() {
        fun after(seconds: Int) = parse("red|Speed test|7/9|720")!!.tail(1_000_000 + seconds * 1000L)
        assertEquals(" · 7 of 9 · 12 min left", after(0))
        assertEquals(" · 7 of 9 · 12 min left", after(59))
        assertEquals(" · 7 of 9 · 11 min left", after(60))
        assertEquals(" · 7 of 9 · 2 min left", after(659))
        assertEquals(" · 7 of 9 · under 1 min", after(660))
        assertEquals(" · 7 of 9 · under 1 min", after(719))
        assertEquals(" · 7 of 9", after(720))
        assertEquals(" · 7 of 9", after(5000))
        assertEquals("the clock was set back", " · 7 of 9", after(-3600))

        assertEquals(" · 12 min left", parse("red|Speed test||720")!!.tail(1_000_000))
        listOf("red|Speed test", "red|Speed test||0").forEach { assertEquals(it, "", parse(it)!!.tail(1_000_000)) }
        assertEquals(" · 7 of 9", parse("red|Speed test|7/9")!!.tail(1_000_000))
        assertEquals(660, parse("red|Speed test||720")!!.json(1_060_000).getInt("left_s"))
        assertFalse(parse("red|Speed test||720")!!.json(1_720_000).has("left_s"))
    }

    @Test
    fun redAndYellowEndAfterTenMinutesAndGreenAfterTenSeconds() {
        val limit = 1_000_000 + 10 * 60_000L
        listOf("red|a", "yellow|a").mapNotNull(::parse).forEach {
            assertFalse(it.hasEnded(limit - 1))
            assertTrue(it.hasEnded(limit))
        }
        assertFalse(parse("green|a")!!.hasEnded(1_009_999))
        assertTrue(parse("green|a")!!.hasEnded(1_010_000))
        // The phone's clock can be set back, a little or far.
        assertFalse(parse("red|a")!!.hasEnded(999_000))
        assertTrue(parse("red|a")!!.hasEnded(1_000_000 - 10 * 60_000L))
    }
}
