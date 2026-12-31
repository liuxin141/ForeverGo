package app.gamenative.wow.debug

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.os.Bundle
import android.text.TextPaint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.updateLayoutParams
import app.gamenative.R
import app.gamenative.wow.debug.DevStatus.Light
import app.gamenative.wow.ui.theme.Fw
import kotlin.math.hypot

/**
 * The box with the traffic light over every screen of a Dev build while a script tests, from [DevStatus]; otherwise it is gone and takes no
 * touches. A plain view on each activity's
 * window, so the game screen needs no change. It has one line: the text, cut short if it must be, the step and the time left. Between two
 * statuses it draws once a minute, and only while a time is shown. The square on its right is [DevTest]'s play/pause. It floats: no screen makes
 * room for it, a finger drags it out of the way, and it stays there while the app runs. A touch beside the text and the square goes through to the screen below.
 */
@SuppressLint("ViewConstructor")
internal class DevStatusBox(context: Context) : View(context) {
    // Read each time: a foldable's two screens differ, and the activity stays.
    private val dp get() = resources.displayMetrics.density
    private val sp get() = resources.displayMetrics.scaledDensity
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Fw.Rule.toArgb()
    }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.fw_manrope)
        fontVariationSettings = "'wght' 600"
        fontFeatureSettings = "tnum"
    }
    private val tick = Runnable(::refresh)
    private val glyph = Path()
    private var status: DevStatus? = null
    private var test = DevTest(DevTest.State.RUNNING)
    private var safe = Insets.NONE
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var down = PointF()
    private var grip = PointF()
    private var dragging = false

    init {
        isFocusable = false
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val gap = (GAP * dp).toInt()
            safe = Insets.add(bars, Insets.of(gap, gap, gap, gap))
            updateLayoutParams<FrameLayout.LayoutParams> { setMargins(safe.left, safe.top, safe.right, 0) }
            insets
        }
    }

    fun refresh() {
        removeCallbacks(tick)
        test = DevTest.load(context)
        val now = System.currentTimeMillis()
        val script = DevStatus.load(context, now)
        status = test.shown(script, now)
        visibility = if (status == null) GONE else VISIBLE
        contentDescription = status?.let { "${it.light.name.lowercase()}: ${it.text}${it.tail(now)}" }
        val action = if (test.isRunning) "Pause tests" else "Play tests"
        ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, action) { _, _ -> performClick() }
        invalidate()
        val end = script?.takeUnless { it.hasEnded(now) }?.let { it.endsAtMs - now }
        val minute = status?.leftMs(now)?.takeIf { it > 0 }?.let { (it - 1) % 60_000 + 1 }
        listOfNotNull(end, minute).minOrNull()?.let { postDelayed(tick, it) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
        ViewCompat.requestApplyInsets(this)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        place()
    }

    /** Room for the box to move in, clear of the camera and the bars. */
    private fun room(): PointF {
        val screen = parent as? View ?: return PointF()
        return PointF((screen.width - safe.left - safe.right - width).coerceAtLeast(0).toFloat(), (screen.height - safe.top - safe.bottom - height).coerceAtLeast(0).toFloat())
    }

    /** At [spot], or top centre until the first drag. */
    private fun place() {
        val at = spot
        val room = room()
        translationX = if (at == null) 0f else safe.left + room.x * at.x - left
        translationY = if (at == null) 0f else safe.top + room.y * at.y - top
    }

    private fun dragTo(x: Float, y: Float) {
        val room = room()
        fun share(px: Float, of: Float) = if (of > 0) (px / of).coerceIn(0f, 1f) else 0f
        spot = PointF(share(x - safe.left, room.x), share(y - safe.top, room.y))
        shown.forEach { it.place() }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val inButton = event.x >= width - BUTTON * dp && event.y <= BUTTON * dp
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!inButton && (event.x > width - (GAP + BUTTON) * dp || event.y > ROW * dp)) return false
                down = PointF(event.rawX, event.rawY)
                grip = PointF(event.rawX - x, event.rawY - y)
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(event.rawX - down.x, event.rawY - down.y) > touchSlop) dragging = true
                if (dragging) dragTo(event.rawX - grip.x, event.rawY - grip.y)
            }
            MotionEvent.ACTION_UP -> if (dragging) logTouch("Status box moved by the owner") else if (inButton && grip.x >= width - BUTTON * dp) performClick()
        }
        return true
    }

    // Scripts read this to tell the owner's touch of the box from the owner taking the phone.
    private fun logTouch(line: String) {
        DevLog.session(line)
        DebugParts.session.log { line }
    }

    override fun performClick(): Boolean {
        super.performClick()
        val test = DevTest.press(context, System.currentTimeMillis())
        logTouch("Status box ${if (test.isRunning) "▶" else "⏸"} pressed by the owner, tests ${test.state.key}")
        refreshAll()
        return true
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = ((WIDTH + GAP + BUTTON) * dp).toInt().coerceAtMost(MeasureSpec.getSize(widthSpec))
        setMeasuredDimension(width, (BUTTON * dp).toInt())
    }

    /** The one line, [width] px at most. Only the text is cut, so the step and the time stay whole. */
    internal fun line(status: DevStatus, width: Float, now: Long): String {
        words.textSize = 12 * sp
        val tail = status.tail(now)
        val room = width - words.measureText(tail)
        if (words.measureText(status.text) <= room) return status.text + tail

        return status.text.take(words.breakText(status.text, true, room - words.measureText("…"), null)).trimEnd() + "…" + tail
    }

    override fun onDraw(canvas: Canvas) {
        val status = status ?: return
        val width = width - (GAP + BUTTON) * dp
        button(canvas, width + GAP * dp)
        val height = ROW * dp

        fill.color = Fw.Ground.copy(alpha = 0.8f).toArgb()
        canvas.drawRoundRect(0f, 0f, width, height, 8 * dp, 8 * dp, fill)
        edge.strokeWidth = dp
        canvas.drawRoundRect(dp / 2, dp / 2, width - dp / 2, height - dp / 2, 8 * dp, 8 * dp, edge)

        Light.entries.forEachIndexed { at, each ->
            fill.color = (if (each == status.light) each.colour else each.colour.copy(alpha = 0.22f)).toArgb()
            canvas.drawCircle((14 + at * 13) * dp, ROW / 2 * dp, 4.5f * dp, fill)
        }

        val line = line(status, width - (START + 10) * dp, System.currentTimeMillis())
        words.color = Fw.Bone.toArgb()
        canvas.drawText(line, START * dp, height / 2 - (words.ascent() + words.descent()) / 2, words)
    }

    /** ⏸ while a test runs, ▶ while it waits for the owner. */
    private fun button(canvas: Canvas, left: Float) {
        val size = BUTTON * dp
        fill.color = Fw.Ground.copy(alpha = 0.8f).toArgb()
        canvas.drawRoundRect(left, 0f, left + size, size, 8 * dp, 8 * dp, fill)
        edge.strokeWidth = dp
        canvas.drawRoundRect(left + dp / 2, dp / 2, left + size - dp / 2, size - dp / 2, 8 * dp, 8 * dp, edge)
        fill.color = (if (test.isRunning) Fw.Bone else Fw.Warn).toArgb()
        val x = left + size / 2
        val y = size / 2
        val r = 9 * dp
        glyph.reset()
        if (test.isRunning) {
            glyph.addRect(x - r * 0.8f, y - r, x - r * 0.25f, y + r, Path.Direction.CW)
            glyph.addRect(x + r * 0.25f, y - r, x + r * 0.8f, y + r, Path.Direction.CW)
        } else {
            glyph.moveTo(x - r * 0.7f, y - r)
            glyph.lineTo(x + r, y)
            glyph.lineTo(x - r * 0.7f, y + r)
            glyph.close()
        }
        canvas.drawPath(glyph, fill)
    }

    private val Light.colour get() = when (this) {
        Light.RED -> Fw.Danger
        Light.YELLOW -> Fw.Warn
        Light.GREEN -> Fw.Ok
    }

    companion object {
        private const val WIDTH = 340
        private const val GAP = 4
        private const val BUTTON = 48
        private const val ROW = 24f
        private const val START = 52

        private val shown = mutableListOf<DevStatusBox>()

        /** Where the owner dragged the box, as a share of its room, so it fits a turned or folded screen too. Main thread. */
        internal var spot: PointF? = null

        /** Main thread. */
        fun refreshAll() = shown.forEach { it.refresh() }

        fun install(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                // The tick stands still while the phone sleeps, so a box that ended meanwhile goes now.
                shown.find { it.context === activity }?.let { return it.refresh() }
                val box = DevStatusBox(activity).also(shown::add)
                (activity.window.decorView as ViewGroup).addView(
                    box,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL),
                )
            }

            override fun onActivityDestroyed(activity: Activity) {
                shown.removeAll { it.context === activity }
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
    }
}
