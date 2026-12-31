package com.winlator.xserver.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PresentExtensionPacingTest {

    @Test
    fun computeNextIdleNsAnchorsToRecentVsyncEdge() {
        val frame30Ns = 33_333_333L
        val vsync0 = 100_000_000L
        // Frame submitted 2 ms after VSync 0 on a 60 Hz display: anchoring to vsync0 keeps target at 133.33 ms
        // so it hits VSync 2 (133.33 ms) instead of slipping to VSync 3 (150 ms).
        val first = PresentExtension.computeNextIdleNs(0L, vsync0 + 2_000_000L, vsync0, frame30Ns)
        assertEquals(vsync0 + frame30Ns, first)

        // Steady-state next frame advances by exact frameNs.
        val second = PresentExtension.computeNextIdleNs(first, first + 1_000_000L, first, frame30Ns)
        assertEquals(vsync0 + 2 * frame30Ns, second)
    }

    @Test
    fun aLimitFitsWithinOnePercentOfWholeRefreshes() {
        fun at(hz: Double, fps: Int) = PresentExtension.refreshesPerFrame(fps, (1e9 / hz).toLong())
        assertEquals(listOf(4L, 3L, 2L, 1L), listOf(30, 40, 60, 120).map { at(119.88, it) })
        assertEquals(2L, at(59.84, 30))
        assertEquals("35 and 45 stay as they are", listOf(0L, 0L), listOf(35, 45).map { at(120.0, it) })
        assertEquals("faster than the screen", 0L, at(60.0, 120))
        assertEquals("not measured yet", 0L, PresentExtension.refreshesPerFrame(40, 0))
        assertEquals(0L, at(120.0, 0))
    }

    /** What the drift does: the frames released on each vsync for a minute, as the pacer does it. */
    private fun refreshesHeld(fps: Int, refreshNs: Long, steps: Boolean): Map<Long, Int> {
        val refreshes = if (steps) PresentExtension.refreshesPerFrame(fps, refreshNs) else 0
        val frameNs = if (refreshes > 0) refreshes * refreshNs else 1_000_000_000L / fps
        val held = mutableListOf<Long>()
        var next = 0L
        var vsync = 1_000L
        var released = 0L
        while (held.size < fps * 60) {
            // The game presents 2 ms after its buffer came back.
            next = PresentExtension.computeNextIdleNs(next, vsync * refreshNs + 2_000_000L, vsync * refreshNs, frameNs, if (refreshes > 0) refreshNs else 0)
            while (vsync * refreshNs < next - 700_000L) vsync++
            if (released > 0) held += vsync - released
            released = vsync
        }
        return held.groupingBy { it }.eachCount()
    }

    @Test
    fun stepsOfWholeRefreshesHoldEveryFrameEquallyLong() {
        val refreshNs = (1e9 / 59.84).toLong()
        assertTrue("1 / limit drifts", refreshesHeld(30, refreshNs, steps = false).size > 1)
        assertEquals(setOf(2L), refreshesHeld(30, refreshNs, steps = true).keys)
        assertEquals("a limit that doesn't fit", refreshesHeld(35, 8_333_333L, steps = false), refreshesHeld(35, 8_333_333L, steps = true))
    }

    /** How long each frame at 40 fps is held, in ms, on a screen that goes from 120 Hz down to 40 after a second, as a frame rate vote makes it. */
    private fun heldWhileTheScreenStepsDown(steps: Boolean): Map<Double, Int> {
        val fast = (1e9 / 119.88).toLong()
        val vsyncs = (1..120).map { it * fast }.let { it + (1..1_200).map { n -> it.last() + n * 3 * fast } }
        val meter = PresentExtension.RefreshMeter()
        val held = mutableListOf<Double>()
        var next = 0L
        var released = 0L
        vsyncs.zipWithNext { before, vsync ->
            meter.add(vsync - before)
            if (vsync < next - 700_000L) return@zipWithNext
            if (released > 0) held += Math.round((vsync - released) / 1e5) / 10.0
            released = vsync
            val refreshes = if (steps) PresentExtension.refreshesPerFrame(40, meter.refreshNs) else 0
            val frameNs = if (refreshes > 0) refreshes * meter.refreshNs else 25_000_000L
            next = PresentExtension.computeNextIdleNs(next, vsync + 2_000_000L, vsync, frameNs, if (refreshes > 0) meter.refreshNs else 0)
        }
        return held.groupingBy { it }.eachCount()
    }

    @Test
    fun refreshStepsStayEvenWhenTheScreenStepsDown() {
        val even = heldWhileTheScreenStepsDown(steps = true).filterKeys { it != 25.0 }
        assertTrue("only the first frames, before the refresh time is known: $even", even.values.sum() <= 4)
    }

    @Test
    fun theRefreshStepIsPutOnTheLastVsync() {
        val refresh = 8_341_000L
        val vsync = 1_000_000_000L
        val off = vsync + 3 * refresh + 400_000L
        assertEquals("a small error is gone", vsync + 6 * refresh, PresentExtension.computeNextIdleNs(off, vsync + 1_000_000L, vsync, 3 * refresh, refresh))
        assertEquals("an old vsync says nothing", off + 3 * refresh, PresentExtension.computeNextIdleNs(off, vsync + 1_000_000L, vsync - 2_000_000_000L, 3 * refresh, refresh))
        assertEquals("off is the plain step", off + 3 * refresh, PresentExtension.computeNextIdleNs(off, vsync + 1_000_000L, vsync, 3 * refresh, 0L))
    }

    @Test
    fun theRefreshTimeIsMeasuredAndFollowsAnotherRate() {
        val meter = PresentExtension.RefreshMeter()
        repeat(7) { meter.add(8_340_000L) }
        assertEquals("too few", 0L, meter.refreshNs)
        meter.add(8_342_000L)
        assertEquals(8_340_250L, meter.refreshNs)
        meter.add(16_680_000L)
        repeat(3) { meter.add(8_340_000L) }
        assertEquals("a missed vsync changes nothing", 8_340_250L, meter.refreshNs)
        repeat(8) { meter.add(16_700_000L) }
        assertEquals(16_700_000L, meter.refreshNs)
        repeat(1_000) { meter.add(16_700_000L) }
        assertEquals(16_700_000L, meter.refreshNs)
    }

    @Test
    fun computeNextIdleNsFallsBackToNowWhenVsyncIsStaleOrUnseen() {
        val frame30Ns = 33_333_333L
        val now = 500_000_000L
        assertEquals(now + frame30Ns, PresentExtension.computeNextIdleNs(0L, now, 0L, frame30Ns))
        assertEquals(now + frame30Ns, PresentExtension.computeNextIdleNs(0L, now, now - 100_000_000L, frame30Ns))
    }

    @Test
    fun choreographerInitializesOnDedicatedVsyncThreadAndCleansUpOnClose() {
        val ext = PresentExtension()
        val tryGet = PresentExtension::class.java.getDeclaredMethod(
            "tryGetChoreographer",
            com.winlator.renderer.VulkanRenderer::class.java,
        ).apply { isAccessible = true }

        val ch = tryGet.invoke(ext, null)
        assertNotNull("Choreographer should initialize on dedicated HandlerThread", ch)

        val threadField = PresentExtension::class.java.getDeclaredField("vsyncThread").apply { isAccessible = true }
        val vsyncThread = threadField.get(ext) as Thread
        assertEquals("PresentPacer-VSync", vsyncThread.name)
        assertTrue(vsyncThread.isAlive)

        ext.close()
        vsyncThread.join(1_000)
        assertNull(threadField.get(ext))
    }

    @Test
    fun lateFramesAreReleasedWithoutVsync() {
        val ext = PresentExtension()
        val field = { name: String -> PresentExtension::class.java.getDeclaredField(name).apply { isAccessible = true }.get(ext) }
        @Suppress("UNCHECKED_CAST")
        val queue = field("vsyncQueue") as java.util.Queue<Any>
        val ctor = Class.forName("com.winlator.xserver.extensions.PresentExtension\$PendingIdle").declaredConstructors.first { it.parameterCount == 6 }
        ctor.isAccessible = true
        val now = System.nanoTime()
        queue.offer(ctor.newInstance(null, null, 1, 0, now - 1_000_000_000L, 0))
        val next = ctor.newInstance(null, null, 2, 0, now + 60_000_000_000L, 0)
        queue.offer(next)

        (field("vsyncCheck") as Runnable).run()
        assertEquals(listOf(next), queue.toList())
    }

    @Test
    fun noPacerStartsAfterClose() {
        val ext = PresentExtension()
        ext.close()
        PresentExtension::class.java.getDeclaredMethod("tryGetChoreographer", com.winlator.renderer.VulkanRenderer::class.java)
            .apply { isAccessible = true }.invoke(ext, null)
        for (name in listOf("vsyncThread", "cpuPacerThread")) {
            assertNull(PresentExtension::class.java.getDeclaredField(name).apply { isAccessible = true }.get(ext))
        }
    }

    @Test
    fun vsyncQueueRetainsMultiplePendingIdlesForSameWindow() {
        val ext = PresentExtension()
        val queueField = PresentExtension::class.java.getDeclaredField("vsyncQueue").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val queue = queueField.get(ext) as java.util.Queue<Any>
        val pendingCls = Class.forName("com.winlator.xserver.extensions.PresentExtension\$PendingIdle")
        val ctor = pendingCls.getDeclaredConstructor(
            com.winlator.xserver.Window::class.java,
            com.winlator.xserver.Pixmap::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).apply { isAccessible = true }

        // Queue two swapchain presents for the same window before the next VSync tick:
        // neither may overwrite/drop the other, or WSI swapchain teardown hangs waiting for PresentIdleNotify.
        queue.offer(ctor.newInstance(null, null, 1, 0, 100_000_000L, 0))
        queue.offer(ctor.newInstance(null, null, 2, 0, 133_333_333L, 0))
        assertEquals(2, queue.size)

        val flush = PresentExtension::class.java.getDeclaredMethod("flushPendingIdles").apply { isAccessible = true }
        flush.invoke(ext)
        assertEquals(0, queue.size)
    }
}
