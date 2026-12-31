package app.gamenative.wow.touch

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.gamenative.wow.FishingMode
import app.gamenative.wow.debug.DebugMark
import app.gamenative.wow.debug.DebugStrip
import app.gamenative.wow.debug.DebugTimeline
import app.gamenative.wow.debug.FrameLog
import java.nio.ByteBuffer

/**
 * Reads the addon's line ([LineRow]) from every frame the game presents, on the X thread (VulkanRenderer hook): the game's own frame, before
 * scaling, effects and frame generation. Hands each change to [TouchSession] on main.
 */
object BeaconReader {
    private const val TAG = "BeaconReader"
    private const val STALE_MS = 1500L
    private const val STALE_POLL_MS = 500L

    // What step found new.
    internal const val STATE = 1
    internal const val UI = 2

    // Never a valid value: a state has 25 bits.
    internal const val NONE = -1

    /** uptimeMillis of the last valid sample, changed or not. TouchSession.beaconAt only moves on a change. */
    @Volatile var sampleAt = 0L
        private set

    @Volatile private var screenWidth = 0
    @Volatile private var pending = NONE
    private var emitted = NONE
    private var seen = false
    private var logged = false
    private var warned = false

    // The pixels last read, the message they hold, and what of it was handed to main.
    private val row = LineRow()
    private val cells = IntArray(BeaconLine.CELLS) { NONE }
    private var message: BeaconLine.Message? = null
    private var ui: BeaconUi? = null
    private var uiAt = 0L
    private var uiEmitted: BeaconUi? = null
    @Volatile private var pendingUi: BeaconUi? = null
    private var menuTaps = NONE
    private var menuDue = false
    private var fishingTaps = NONE
    private var fishingDue = false

    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val deliver = Runnable {
        if (screenWidth == 0) return@Runnable
        val bits = pending
        Log.d(TAG, "bits=${if (bits == NONE) "null" else Integer.toHexString(bits)}")
        TouchSession.onBeacon(if (bits == NONE) null else bits)
    }

    private val deliverUi = Runnable {
        if (screenWidth == 0) return@Runnable
        val ui = pendingUi
        Log.d(TAG, "ui=$ui")
        TouchSession.onBeaconUi(ui)
    }

    private val openMenu = Runnable { if (screenWidth != 0) WowTouchLayer.quickOptions() }

    private val turnFishing = Runnable { if (screenWidth != 0) FishingMode.set(!FishingMode.on) }

    private val staleCheck: Runnable = Runnable {
        if (screenWidth == 0) return@Runnable
        val now = SystemClock.uptimeMillis()
        if (expire(now)) deliver.run()
        if (expireUi(now)) deliverUi.run()
        main.postDelayed(staleCheck, STALE_POLL_MS)
    }

    /** Main thread. [xScreenWidth] = X screen width in px; narrower windows (popups, tooltips) are skipped. */
    fun arm(xScreenWidth: Int) {
        reset()
        screenWidth = xScreenWidth
        main.removeCallbacks(staleCheck)
        main.postDelayed(staleCheck, STALE_POLL_MS)
    }

    /** Main thread. The game's screen got another size. */
    fun resized(xScreenWidth: Int) {
        if (screenWidth != 0) screenWidth = xScreenWidth
    }

    fun disarm() {
        screenWidth = 0
        main.removeCallbacks(staleCheck)
        main.removeCallbacks(deliver)
        main.removeCallbacks(deliverUi)
        main.removeCallbacks(openMenu)
        main.removeCallbacks(turnFishing)
    }

    /** Whether a frame of this [width] is looked at. */
    @JvmStatic
    fun reads(width: Short) = screenWidth.let { it != 0 && width >= it / 2 }

    /** Rows of the picture the game does not know of, by the last line read. */
    @Volatile internal var missingRows = 0

    /** X thread, inside the pixmap render lock. Must stay cheap and must never throw. */
    @JvmStatic
    fun onFrame(data: ByteBuffer?, stride: Short, width: Short, height: Short) {
        if (!reads(width)) return
        if (DebugTimeline.on) debug(data, stride.toInt(), width.toInt(), height.toInt())
        if (data == null) return

        try {
            if (!seen) Log.i(TAG, "first frame ${width}x$height stride=$stride order=${data.order()} cap=${data.capacity()}")
            seen = true
            // Without the line nothing is sent, and the stale check says so after STALE_MS.
            if (!row.open(data, stride.toInt(), width.toInt(), height.toInt())) return
            val short = row.short
            val due = step(read(data, row, width.toInt()), SystemClock.uptimeMillis())
            if (DebugTimeline.on) runCatching { DebugStrip.onFrame(data, row, width.toInt()) }
            missingRows = row.short
            if (row.short != short) Log.i(TAG, "line in ${width}x$height, drawn for ${height - row.short} rows")
            if (!logged && message != null) {
                logged = true
                Log.i(TAG, "line in ${width}x$height, levels %06x and %06x".format(row.levels.first, row.levels.second))
            }
            if (due and STATE != 0) main.post(deliver)
            if (due and UI != 0) main.post(deliverUi)
            if (takeMenuTap()) main.post(openMenu)
            if (takeFishingTap()) main.post(turnFishing)
        } catch (e: Exception) {
            // Stale check turns a reader that keeps failing into beacon = null.
            if (!warned) Log.w(TAG, "beacon read failed", e)
            warned = true
        }
    }

    private fun debug(data: ByteBuffer?, stride: Int, width: Int, height: Int) {
        runCatching {
            FrameLog.onFrame(data, stride, width, height)
            if (data != null) DebugMark.onFrame(data, stride, width, height)
        }
    }

    /** Reads the message of an open [row] in a picture [width] wide. True when one of its cells changed. */
    internal fun read(data: ByteBuffer, row: LineRow, width: Int): Boolean {
        if (!cells(data, row)) return false
        if (decoded() != null || !BeaconLine.starts(cells)) return true

        // The line is there and can't be read: the addon may have been told another height.
        val before = row.short
        val right = (0..LineRow.MAX_SHORT).filter { short ->
            row.short = short
            row.fits(short, width) && cells(data, row).let { decoded() != null }
        }
        // Neighbours read the same pixels here, not so far out as the log is: DebugStrip finds the one.
        row.short = if (0 in right) 0 else right.getOrNull(right.size / 2) ?: before
        cells(data, row)

        return true
    }

    // The byte order of the buffer (RGBA or BGRA) is whichever one the magic fits.
    private fun decoded() = BeaconLine.decode(cells) ?: BeaconLine.decode(cells, swapped = true)

    private fun cells(data: ByteBuffer, row: LineRow): Boolean {
        var changed = false
        for (i in cells.indices) {
            val cell = row.cell(data, BeaconLine.FIRST + i)
            if (cells[i] == cell) continue
            cells[i] = cell
            changed = true
        }

        return changed
    }

    /**
     * After [read]: [STATE] when the state differs from the last one handed over and is now [pending], [UI] when the rest does and is now
     * [pendingUi]. The checksum drops a torn frame, so one good frame is enough. Decodes only when a pixel changed: a steady line costs no allocation.
     */
    @Synchronized
    internal fun step(changed: Boolean, now: Long): Int {
        if (changed) {
            message = decoded()
            ui = message?.ui?.let(BeaconUi::of)
        }
        val read = message ?: return 0

        countTaps(read.ui, lost = now - uiAt >= STALE_MS)
        uiAt = now
        var due = 0
        if (ui != uiEmitted) {
            uiEmitted = ui
            pendingUi = ui
            due = UI
        }
        val bits = read.bits ?: return due

        sampleAt = now
        if (bits == emitted) return due
        emitted = bits
        pending = bits

        return due or STATE
    }

    /**
     * The addon's counts of taps on the gear's Quick Options and Fishing mode. Only one more than the count before is a tap:
     * the first count after a start or a lost beacon is where counting begins, a UI load starts again at 0, and an addon without the count sends 0.
     */
    private fun countTaps(message: ByteArray, lost: Boolean) {
        fun count(at: Int) = message[at].toInt() and 255
        fun tapped(before: Int, now: Int) = !lost && before != NONE && now == before % 255 + 1
        val (menu, fishing) = count(BeaconLine.MENU_TAPS) to count(BeaconLine.FISHING_TAPS)
        if (tapped(menuTaps, menu)) menuDue = true
        if (tapped(fishingTaps, fishing)) fishingDue = true
        menuTaps = menu
        fishingTaps = fishing
    }

    /** True once for each tap on Quick Options. */
    @Synchronized
    internal fun takeMenuTap() = menuDue.also { menuDue = false }

    @Synchronized
    internal fun takeFishingTap() = fishingDue.also { fishingDue = false }

    /** True when the last valid message is older than [STALE_MS] and null must be delivered. */
    @Synchronized
    internal fun expireUi(now: Long): Boolean {
        if (uiEmitted == null || now - uiAt < STALE_MS) return false

        uiEmitted = null
        pendingUi = null

        return true
    }

    /** True when the last valid state is older than [STALE_MS] and null must be delivered. */
    @Synchronized
    internal fun expire(now: Long): Boolean {
        if (emitted == NONE || now - sampleAt < STALE_MS) return false

        emitted = NONE
        pending = NONE

        return true
    }

    @Synchronized
    internal fun reset() {
        emitted = NONE
        pending = NONE
        sampleAt = 0L
        cells.fill(NONE)
        row.short = 0
        missingRows = 0
        message = null
        ui = null
        uiAt = 0L
        uiEmitted = null
        pendingUi = null
        menuTaps = NONE
        menuDue = false
        fishingTaps = NONE
        fishingDue = false
        seen = false
        logged = false
        warned = false
    }
}
