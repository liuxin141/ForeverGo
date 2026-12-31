package app.gamenative.wow.touch

import android.content.Context
import android.os.SystemClock
import app.gamenative.wow.debug.DebugParts
import app.gamenative.wow.debug.DebugTimeline
import com.winlator.core.GPUInformation
import com.winlator.renderer.GPUImage
import java.nio.ByteBuffer
import java.util.Locale

/**
 * PowerVR only (Pixel 10 and 11): the CPU's view of a picture stays open for as long as the picture lives, and there it can keep
 * showing old pixels while the GPU draws new ones. The addon's line would be read late or torn, so its view is closed and
 * opened again for each read. Every other GPU keeps the one view.
 *
 * After GameNative (GPL-3.0), whose change saariuslystoned's #2642 led to: https://github.com/utkarshdalal/GameNative/pull/2686
 */
object SignalView {
    private const val REPORT_MS = 10_000L

    // For the debug log, X thread.
    private var opened = 0
    private var old = 0
    private var failed = 0
    private var sumNs = 0L
    private var worstNs = 0L
    private var since = 0L

    @JvmStatic
    fun needed(context: Context) = isPowerVr(runCatching { GPUInformation.getRenderer(context) }.getOrNull())

    internal fun isPowerVr(renderer: String?) = renderer.orEmpty().contains("powervr", ignoreCase = true)

    @JvmStatic
    fun fresh(image: GPUImage, width: Short, height: Short): ByteBuffer? {
        if (!DebugTimeline.on) return image.reopen()

        val before = line(image.virtualData, image.stride.toInt(), width.toInt(), height.toInt())
        val start = System.nanoTime()
        val view = image.reopen()
        note(System.nanoTime() - start, stale = view != null && before != line(view, image.stride.toInt(), width.toInt(), height.toInt()), lost = view == null)

        return view
    }

    /** The addon's pixels in the bottom row as one number, 0 without a view. */
    internal fun line(data: ByteBuffer?, stride: Int, width: Int, height: Int): Int {
        if (data == null || width < LineRow.WIDTH) return 0
        val base = (height - 1) * (if (stride > 0) stride else width) * 4
        if (base < 0 || base + LineRow.WIDTH * 4 > data.capacity()) return 0

        return (0 until LineRow.WIDTH).fold(1) { hash, i -> hash * 31 + data.getInt(base + i * 4) }
    }

    private fun note(ns: Long, stale: Boolean, lost: Boolean) {
        opened++
        if (stale) old++
        if (lost) failed++
        sumNs += ns
        worstNs = maxOf(worstNs, ns)
        val now = SystemClock.elapsedRealtime()
        if (since == 0L) since = now
        if (now - since < REPORT_MS) return

        DebugParts.frames.line("signal view opened %d times, %.2f ms each, longest %.2f ms; the view before showed another line %d times, not opened %d times"
            .format(Locale.US, opened, sumNs / 1e6 / opened, worstNs / 1e6, old, failed))
        opened = 0
        old = 0
        failed = 0
        sumNs = 0
        worstNs = 0
        since = now
    }
}
