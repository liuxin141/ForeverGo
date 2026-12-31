package app.gamenative.wow.touch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Viewport split geometry for Virtual pad mode.
 * When [split] is true, the game occupies `(0, 0, w, gameBottom)` and the OLED virtual controller sits in `(0, deckTop, w, h)`.
 * When [split] is false (wide landscape phone without a horizontal hinge), the game fills `(0, 0, w, h)` and the controller
 * draws as a translucent edge overlay on top.
 */
data class VirtualPadBounds(
    val split: Boolean,
    val gameBottom: Int,
    val deckTop: Int,
)

/** Horizontal half-open hinge coordinates in window pixels (null when flat or non-foldable). */
data class HingeBand(val top: Int, val bottom: Int)

/** Pure layout rules for Virtual pad mode, unit-tested without Android. */
object VirtualPadLayout {
    /** Landscape screens wider than this aspect (without a horizontal hinge) use translucent overlay instead of crushing the game. */
    const val WIDE_OVERLAY_ASPECT = 1.55f

    /** Top game viewport aspect cap (matches WoWForeverScreen.largestScreenSize's 2.5:1 limit with margin). */
    const val MAX_GAME_ASPECT = 2.45f

    /** In portrait, cap game height to 0.80 * width so WoW always gets a crisp landscape (>= 1.25:1) viewport. */
    private const val PORTRAIT_MAX_HEIGHT_RATIO = 0.80f
    private const val PORTRAIT_TARGET_FRACTION = 0.45f
    private const val SQUARE_TARGET_FRACTION = 0.49f
    private const val MIN_DECK_DP = 200f
    private const val MIN_GAME_DP = 140f

    fun computeBounds(
        w: Int,
        h: Int,
        density: Float,
        hinge: HingeBand? = null,
        config: VirtualPadConfig = VirtualPadConfig(),
    ): VirtualPadBounds {
        if (w <= 0 || h <= 0) return VirtualPadBounds(split = false, gameBottom = h.coerceAtLeast(0), deckTop = 0)
        val c = config.clamped()
        val safeDensity = density.coerceAtLeast(1f)
        val minDeckPx = (MIN_DECK_DP * safeDensity).roundToInt().coerceAtMost((h * 0.52f).roundToInt())
        val minGamePx = minOf((MIN_GAME_DP * safeDensity).roundToInt(), (h * 0.35f).roundToInt())

        // 1. Half-folded horizontal tabletop hinge: align game above and controller below the fold.
        if (c.followHinge && hinge != null && hinge.bottom >= hinge.top) {
            val topSpace = hinge.top
            val bottomSpace = h - hinge.bottom
            if (topSpace >= minGamePx && bottomSpace >= minDeckPx) {
                return VirtualPadBounds(split = true, gameBottom = hinge.top, deckTop = hinge.bottom)
            }
        }

        // 2. Portrait (regular phones and unfolded foldables held vertically): handheld top-screen / bottom-pad split.
        if (h > w) {
            val target = (h * c.gameHeightFraction).roundToInt()
            val maxByAspect = (w * PORTRAIT_MAX_HEIGHT_RATIO).roundToInt()
            val maxByDeck = (h - minDeckPx).coerceAtLeast(0)
            val gameBottom = target
                .coerceAtMost(maxByAspect)
                .coerceAtMost(maxByDeck)
                .coerceAtLeast(minGamePx.coerceAtMost(h / 2))
            return VirtualPadBounds(split = true, gameBottom = gameBottom, deckTop = gameBottom)
        }

        // 3. Wide landscape without a horizontal hinge: respect the player's wideMode (Split vs Overlay).
        if (w.toFloat() / h >= WIDE_OVERLAY_ASPECT && c.wideMode == VirtualPadWideMode.OVERLAY) {
            return VirtualPadBounds(split = false, gameBottom = h, deckTop = 0)
        }

        // 4. Landscape split (Fold unfolded or wide landscape in Split mode): game on top, OLED controller below.
        val maxByDeck = (h - minDeckPx).coerceAtLeast(minGamePx)
        val gameBottom = (h * c.gameHeightFraction)
            .roundToInt()
            .coerceIn(minGamePx, maxByDeck)
        return VirtualPadBounds(split = true, gameBottom = gameBottom, deckTop = gameBottom)
    }
}

/** Observes Jetpack WindowManager for a half-opened horizontal fold hinge so tabletop mode snaps cleanly to the crease. */
internal class VirtualPadHingeTracker(
    context: Context,
    private val onHingeChanged: (HingeBand?) -> Unit,
) {
    private val activity = findActivity(context)
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var last: HingeBand? = null

    fun start() {
        val act = activity ?: return
        if (job != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        job = s.launch {
            runCatching {
                WindowInfoTracker.getOrCreate(act).windowLayoutInfo(act).collect { info ->
                    val feature = info.displayFeatures
                        .filterIsInstance<FoldingFeature>()
                        .firstOrNull {
                            it.orientation == FoldingFeature.Orientation.HORIZONTAL &&
                                it.state == FoldingFeature.State.HALF_OPENED
                        }
                    val next = feature?.bounds?.let { HingeBand(it.top, it.bottom) }
                    if (next != last) {
                        last = next
                        onHingeChanged(next)
                    }
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        scope = null
        last = null
    }

    private fun findActivity(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
