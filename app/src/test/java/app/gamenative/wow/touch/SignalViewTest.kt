package app.gamenative.wow.touch

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalViewTest {
    @Test
    fun onlyPowerVrOpensTheViewAgain() {
        listOf("PowerVR D-Series DXT-48-1536 MC1", "PowerVR B-Series BXM-8-256").forEach { assertTrue(it, SignalView.isPowerVr(it)) }
        listOf("Adreno (TM) 840", "Mali-G715", "Immortalis-G925", "Samsung Xclipse 940", "", null).forEach { assertFalse("$it", SignalView.isPowerVr(it)) }
    }

    @Test
    fun aChangeIsSeenInTheLineOnly() {
        val (stride, width, height) = Triple(400, 390, 3)
        val data = ByteBuffer.allocate(stride * height * 4).order(ByteOrder.LITTLE_ENDIAN)
        fun line() = SignalView.line(data, stride, width, height)
        val before = line()

        data.putInt((stride + 5) * 4, 7)
        assertEquals("the picture above", before, line())
        data.putInt((2 * stride + LineRow.WIDTH - 1) * 4, 7)
        assertNotEquals("the line", before, line())
        assertEquals("no view", 0, SignalView.line(null, stride, width, height))
        assertEquals("too small", 0, SignalView.line(data, stride, 100, height))
        assertEquals("cut off", 0, SignalView.line(data, stride, width, height + 1))
    }
}
