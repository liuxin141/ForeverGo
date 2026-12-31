package app.gamenative.wow.debug

import com.winlator.renderer.VulkanRenderer
import com.winlator.xserver.extensions.PresentExtension
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Dev builds with Debug Log on when the game starts: how many refreshes the game's frames stayed on screen, by the display's own
 * times, and how many of them not for as many as the limit asks. Only without frame generation, which has its own such line.
 */
object PlainFrames {
    @Volatile private var renderer: WeakReference<VulkanRenderer>? = null

    /** Whether the renderer has to count. */
    @JvmStatic
    fun start(started: VulkanRenderer) = DebugTimeline.on.also { renderer = if (it) WeakReference(started) else null }

    /** Sampler thread. */
    fun collect() {
        val renderer = renderer?.get() ?: return
        val counts = renderer.takePlainCounts() ?: return
        val limit = renderer.xServerView.getxServer().getExtension<PresentExtension>(PresentExtension.MAJOR_OPCODE.toInt())?.frameRateLimit ?: 0
        line(counts, limit, PresentExtension.isRefreshSteps())?.let { DebugParts.frames.line(it) }
    }

    /** [counts] as VulkanRendererContext::takePlainCounts gives them. */
    internal fun line(counts: LongArray, limit: Int, steps: Boolean): String? {
        val (refreshNs, fifo) = counts
        val gaps = counts.drop(2)
        val frames = gaps.sum()
        if (frames == 0L || refreshNs <= 0) return null

        val expected = PresentExtension.refreshesPerFrame(limit, refreshNs)
        val uneven = frames - (gaps.getOrNull(expected.toInt() - 1) ?: 0)
        val verdict = if (expected == 0L) "the limit fits no whole number" else "uneven %d of %d (%.1f%%), expected %d".format(Locale.US, uneven, frames, uneven * 100.0 / frames, expected)
        val list = gaps.withIndex().filter { it.value > 0 }.joinToString(" ") { (index, count) -> "${index + 1}:$count" }

        val refresh = "%.3f".format(Locale.US, refreshNs / 1e6)
        return "plain frames, refreshes on screen \"$list\": $verdict, limit $limit, refresh $refresh ms, " +
            "limit_spacing=${if (steps) "refresh" else "off"}${if (fifo == 1L) "" else ", not fifo"}"
    }
}
