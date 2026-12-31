package app.gamenative.wow.touch

import android.content.Context
import android.content.res.Configuration
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import app.gamenative.wow.FishingMode
import app.gamenative.wow.VirtualPadMode
import com.winlator.widget.TouchpadView
import com.winlator.xserver.WindowManager
import com.winlator.xserver.XServer
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Thin touch overlay over the game surface. XServerScreen routes every touch by hand instead of through the view tree,
 * so it hands them to [root]; the layer's split dispatch gives each finger to the control under it, and every finger no
 * control claims reaches the cursor view at the bottom (finger = mouse). Action buttons are addon frames, not views here.
 */
object WowTouchLayer {
    // Bottom → top above the cursor view.
    private val ORDER = listOf("stick", "key:JUMP", "key:USE", "key:CHAT", "latch", "mic")
    private const val PAN_POLL_MS = 100L
    private const val PAN_MARGIN_DP = 8f

    var root: View? = null
        private set

    fun attach(
        host: FrameLayout,
        xServer: XServer,
        touchpadView: TouchpadView,
        showKeyboard: () -> Unit,
        hideKeyboard: () -> Unit,
        typeText: (String) -> Unit,
        openQuickMenu: () -> Unit,
        gameHost: View? = null,
    ) {
        val context = host.context
        val sink = XServerTouchSink(xServer, touchpadView, showKeyboard, hideKeyboard)
        val haptics = TouchHaptics(context)
        val layer = Layer(context).apply {
            isMotionEventSplittingEnabled = true
            clipChildren = false   // the voice transcript bubble draws outside its button
            this.gameHost = gameHost
            this.touchpadView = touchpadView
        }
        val cursor = CursorGestureView(context, sink)
        haptics.view = cursor
        layer.cursorView = cursor
        layer.addView(cursor)
        layer.xWidth = xServer.screenInfo.width.toInt()
        layer.xHeight = xServer.screenInfo.height.toInt()
        layer.fullscreen = { xServer.renderer.isFullscreen }
        layer.letterboxed = { xServer.renderer.isLetterboxed }
        layer.shield = View(context).apply { visibility = View.INVISIBLE; setOnTouchListener { _, _ -> true } }
        layer.addView(layer.shield)
        val deck = VirtualGamepadDeckView(
            context,
            onState = { if (layer.virtualPadActive) xServer.winHandler?.sendVirtualDeckState(it) },
            onQuickMenu = { quickOptions() },
            onToggleKeyboard = { layer.toggleKeyboard(sink) },
        ).apply {
            visibility = View.GONE
            config = VirtualPadPrefs.load(context)
        }
        layer.virtualDeck = deck
        layer.vpadConfig = deck.config
        layer.addView(deck)
        val controls = TouchLayoutStore.load(context, TouchLayoutStore.profile()).elements
            // The voice button is always built, so its switch in the Quick Menu works at once: Sync hides it while it is off.
            .map { fishingKey(context, it) }
            .filter { it.visible && (it.id == "mic" || TouchLayoutStore.enabled(context, it.id)) || FishingMode.ready && it.id == "key:USE" }
            .sortedBy { ORDER.indexOf(it.id) }
            .mapNotNull { p -> viewFor(context, p, sink, typeText)?.let { p.id to it.apply { tag = p } } }
        controls.forEach { (_, view) -> layer.addView(view) }
        // The upright chat's typing line: Enter, the game's own way to start typing, so nothing typed there is the addon's.
        layer.typing = View(context).apply { visibility = View.GONE; setOnClickListener { if (TouchSession.beacon?.typing == true) sink.showKeyboard() else sink.tap(KeyButton.CHAT.chord) } }
        layer.addView(layer.typing)
        layer.micView = controls.firstOrNull { (id, _) -> id == "mic" }?.second
        layer.addView(OpenerButton(context, menu = false) { it.toggleKeyboard(sink) })
        layer.addView(OpenerButton(context, menu = true) { quickOptions() })
        // The wheel already partitions the space around Use. A second shield here swallows neighbouring taps.
        layer.shielded = controls.filter { (id) -> id != "mic" && id != "key:USE" }.map { (_, view) -> view }

        TouchSession.attach(context, sink)
        BeaconReader.arm(xServer.screenInfo.width.toInt())
        haptics.start()
        val sync = Sync(context, sink, xServer, deck, listOf("cursor" to cursor) + controls, layer, host)
        layer.onConfig = sync::run
        val unlisten = TouchSession.listen(sync::run)
        TouchSession.onQuickMenu = openQuickMenu
        // A key moved in the addon's Edit Mode lands here after its reload; the views take the new place at once.
        TouchKeySync.onApplied = {
            val placed = TouchLayoutStore.load(context, TouchLayoutStore.profile()).elements.map { fishingKey(context, it) }.associateBy { it.id }
            controls.forEach { (id, view) -> placed[id]?.let { view.tag = it } }
            layer.requestLayout()
            sync.run()
        }
        sync.run()

        host.addView(layer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root = layer
        val onResize = object : WindowManager.OnWindowModificationListener {
            override fun onScreenResized(width: Int, height: Int) {
                layer.post {
                    layer.xWidth = width
                    layer.xHeight = height
                    BeaconReader.resized(width)
                    layer.requestLayout()
                }
            }
        }
        xServer.windowManager?.addOnWindowModificationListener(onResize)
        layer.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                unlisten()
                xServer.windowManager?.removeOnWindowModificationListener(onResize)
                sync.release()
                haptics.stop()
                sink.releaseAll()
                // A newer layer may already own the session.
                if (root !== layer) return
                root = null
                TouchKeySync.onApplied = null
                BeaconReader.disarm()
                TouchSession.onQuickMenu = null
                TouchSession.detach()
            }
        })
    }

    /** Quick Options in the gear's column and the Quick Menu's own button. Fingers still down are cancelled first: unlike a four-finger tap, one may hold a control or the camera. */
    fun quickOptions() {
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        root?.dispatchTouchEvent(cancel)
        cancel.recycle()
        TouchSession.onQuickMenu?.invoke()
    }

    // The opener a captured mouse pressed and has not let go of yet.
    private var clicked: View? = null

    /**
     * A captured mouse, with the game's pointer at ([x], [y]): a left click on an opener button that shows is the button's, and
     * the game sees neither half of it. Everything else is the game's, the other touch controls too, and so is a left click
     * while another button is held: that is a camera turn, which can cross a button.
     */
    fun takesClick(event: MotionEvent, x: Int, y: Int): Boolean {
        if (event.actionButton != MotionEvent.BUTTON_PRIMARY || event.isFromSource(InputDevice.SOURCE_TOUCHPAD)) return false
        if (event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS) {
            clicked = if (event.buttonState and MotionEvent.BUTTON_PRIMARY.inv() == 0) openerAt(x, y) else null
            return clicked != null
        }
        if (event.actionMasked != MotionEvent.ACTION_BUTTON_RELEASE) return false

        val button = clicked ?: return false
        clicked = null
        if (openerAt(x, y) === button) button.performClick()
        return true
    }

    private fun openerAt(x: Int, y: Int): View? {
        val layer = root as? Layer ?: return null
        val (left, top) = layer.fromGame(x, y)
        return layer.children.lastOrNull { it is OpenerButton && it.visibility == View.VISIBLE && left >= it.left && left < it.right && top >= it.top && top < it.bottom }
    }

    /** The Use key also lies over the wheel's main button while that is Fishing, so it is built for that when the player has it off: hidden everywhere else. */
    private fun fishingKey(context: Context, p: Placed) =
        if (FishingMode.ready && p.id == "key:USE" && !TouchLayoutStore.enabled(context, p.id)) p.copy(visible = false) else p

    private fun viewFor(context: Context, p: Placed, sink: TouchSink, typeText: (String) -> Unit): View? = when (p.id) {
        "stick" -> MoveStickView(context, sink, TouchSettings.bool(context, TouchOption.STICK_AUTORUN), deadzone = TouchSettings.stickDeadzone(context)) { TouchSettings.bool(context, TouchOption.STICK_LOCK) }
        "mic" -> VoiceTalkButton(context, sink, typeText, p.scale)
        "latch" -> ModifierLatchView(context, sink)
        else -> KeyButton.entries.firstOrNull { "key:${it.id}" == p.id }?.let { KeyButtonsView(context, sink, it, p.scale) }
    }

    /**
     * Which control owns a finger landing at (x, y), given each control's bounds as (l, t, r, b): the nearest one whose bounds,
     * widened by [shield], hold the point; a tie goes to the later (upper) control. Null: the finger is the cursor's. Pure, unit tested.
     */
    fun owner(x: Float, y: Float, rects: List<FloatArray>, shield: Float) = rects.indices.reversed().filter { gap(x, y, rects[it]) <= shield }.minByOrNull { gap(x, y, rects[it]) }

    /** Whether a finger landing at (x, y) falls in a shield: near a control but outside every control. Pure, unit tested. */
    fun inShield(x: Float, y: Float, rects: List<FloatArray>, shield: Float) = owner(x, y, rects, shield)?.let { gap(x, y, rects[it]) > 0f } == true

    private fun gap(x: Float, y: Float, r: FloatArray) = hypot(maxOf(r[0] - x, 0f, x - r[2]), maxOf(r[1] - y, 0f, y - r[3]))

    /** Whether the IME follows the addon's edit-box focus. Pure, unit tested. Desktop and a hardware keyboard never lift the screen. */
    fun followsTyping(mode: SessionMode, padKeyboard: Boolean, hardwareKeyboard: Boolean = false) =
        !hardwareKeyboard && mode != SessionMode.DESKTOP && (mode != SessionMode.PAD || padKeyboard)

    /** A QWERTY keyboard that is attached and not hidden. Pure, unit tested. */
    fun hardwareKeyboardConnected(keyboard: Int, hidden: Int) =
        keyboard == Configuration.KEYBOARD_QWERTY && hidden == Configuration.HARDKEYBOARDHIDDEN_NO

    data class AddonChord(
        val keyboard: Boolean,
        val deviceId: Int,
        val virtual: Boolean,
        val ctrl: Boolean,
        val shift: Boolean,
        val keyCode: Int,
    )

    private val ADDON_CHORD_KEYS = intArrayOf(
        KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE, KeyEvent.KEYCODE_COMMA,
        KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH,
    )

    /** Physical Ctrl+Shift and an addon control key. Injected chords are not KeyEvents (virtual or deviceId -1). */
    fun swallowsAddonChord(key: AddonChord) =
        key.keyboard && key.deviceId != -1 && !key.virtual && key.ctrl && key.shift && key.keyCode in ADDON_CHORD_KEYS

    /**
     * Which Android control shows. Pure, unit tested. No beacon = loading screen, login or character select (addons aren't
     * running there): only the cursor stays. Outside the touch session only the voice button may stay (Controller: its switch).
     * The cursor gesture layer stays in every mode: with a controller, taps still click the game UI (its drags never turn the camera).
     * [fishing]: the fishing mode's upright screen, where windows end above the controls. The voice button is part of its [chat].
     */
    fun shown(id: String, mode: SessionMode, beacon: BeaconState?, padVoice: Boolean, fishing: Boolean = false, chat: Boolean = false) = when {
        id == "cursor" -> true
        beacon == null -> false
        mode != SessionMode.TOUCH && id != "mic" -> false
        mode == SessionMode.PAD && !padVoice -> false
        id == "mic" && fishing -> chat
        // Panels and bags dock on the left, where the stick and the voice button sit.
        id == "stick" || id == "mic" || id == "key:CHAT" -> (fishing || !beacon.window) && !beacon.edit
        // In Edit Mode the addon's box for the latch takes the drag.
        id == "latch" -> !beacon.edit
        id == "key:USE" -> beacon.interact && (fishing || !beacon.window) && !beacon.edit
        // The app's Jump rect lies over the addon's Jump box: in Edit Mode the tap must reach the game.
        id == "key:JUMP" -> !beacon.edit
        else -> true
    }

    internal fun useBounds(box: BeaconUi.Box, w: Int, h: Int, gameW: Int, gameH: Int, fullscreen: Boolean): IntArray {
        val fit = !fullscreen && gameW > 0 && gameH > 0
        val scale = if (fit) minOf(w.toFloat() / gameW, h.toFloat() / gameH) else 1f
        val width = if (fit) gameW * scale else w.toFloat()
        val height = if (fit) gameH * scale else h.toFloat()
        val x = (w - width) / 2
        val y = (h - height) / 2
        return intArrayOf((x + width * box.left).roundToInt(), (y + height * box.top).roundToInt(),
            (x + width * box.right).roundToInt(), (y + height * box.bottom).roundToInt())
    }

    /** Session and beacon → which Android controls show, plus the IME following the addon's edit-box focus. */
    private class Sync(
        private val context: Context,
        private val sink: TouchSink,
        private val xServer: XServer,
        private val deck: VirtualGamepadDeckView,
        private val controls: List<Pair<String, View>>,
        private val layer: Layer,
        private val host: View,
    ) {
        private var following = true
        private var virtualPadOn = false
        private var lastVpadConfig: VirtualPadConfig? = null
        private val handler = Handler(Looper.getMainLooper())
        private val hingeTracker = VirtualPadHingeTracker(context) { hinge ->
            layer.hinge = hinge
            layer.requestLayout()
        }
        private val keyboard = KeyboardFollower(sink::showKeyboard, sink::hideKeyboard) { delay, task ->
            val run = Runnable(task)
            handler.postDelayed(run, delay)
            val cancel: () -> Unit = { handler.removeCallbacks(run) }
            cancel
        }

        // The keyboard's height arrives through window insets as it animates in, with no callback this view is sure to get:
        // poll it while an edit box is focused.
        private val panPoll = object : Runnable {
            override fun run() {
                pan()
                if (following && TouchSession.ui?.edit != null) handler.postDelayed(this, PAN_POLL_MS)
            }
        }

        fun release() {
            keyboard.forceHide()
            handler.removeCallbacks(panPoll)
            hingeTracker.stop()
            deck.releaseAll()
            if (virtualPadOn) {
                virtualPadOn = false
                layer.virtualPadActive = false
                xServer.winHandler?.setVirtualDeckActive(false)
                VirtualPadMode.end()
                layer.restoreGameViewport()
            }
            lift(0f)
        }

        private fun pan() {
            val ime = ViewCompat.getRootWindowInsets(layer)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
            val at = IntArray(2).also(layer::getLocationInWindow)
            val viewH = if (layer.virtualPadActive && layer.gameBottom > 0) layer.gameBottom else layer.height
            val covered = at[1] + layer.pan + viewH - (layer.rootView.height - ime)
            val box = TouchSession.ui?.edit.takeIf { following }
            // With the keyboard up a tap on the line is for the game.
            layer.typing?.visibility = if (ime == 0 && TouchSession.ui?.fishing == true && TouchSession.mode == SessionMode.TOUCH && TouchSession.ui?.chat == true && TouchSession.beacon?.window == false) View.VISIBLE else View.GONE
            lift(KeyboardPan.shift(box, viewH.toFloat(), covered.coerceAtLeast(0f), PAN_MARGIN_DP * layer.resources.displayMetrics.density))
        }

        private fun lift(shift: Float) {
            if (shift == layer.pan) return
            layer.pan = shift
            host.translationY = -shift
        }

        fun run() {
            val (beacon, mode) = TouchSession.beacon to TouchSession.mode
            val vpad = TouchSettings.uiMode(context) == UiMode.VIRTUAL_PAD
            val vpadConfig = if (vpad) VirtualPadPrefs.load(context) else VirtualPadConfig()
            val configChanged = vpad && vpadConfig != lastVpadConfig

            if (vpad != virtualPadOn || configChanged) {
                // First: the game's size and the screen's turn below depend on it.
                VirtualPadMode.follow(context)
                virtualPadOn = vpad
                lastVpadConfig = if (vpad) vpadConfig else null
                layer.virtualPadActive = vpad
                layer.vpadConfig = vpadConfig
                deck.config = vpadConfig
                deck.visibility = if (vpad) View.VISIBLE else View.GONE
                if (vpad) {
                    hingeTracker.start()
                    xServer.winHandler?.setVirtualDeckActive(true)
                } else {
                    hingeTracker.stop()
                    layer.hinge = null
                    deck.releaseAll()
                    xServer.winHandler?.setVirtualDeckActive(false)
                    layer.restoreGameViewport()
                }
                layer.requestLayout()
            }
            val config = context.resources.configuration
            val hardware = hardwareKeyboardConnected(config.keyboard, config.hardKeyboardHidden)
            val follow = followsTyping(mode, TouchSettings.bool(context, TouchOption.PAD_KEYBOARD), hardware)
            if (!follow && following) keyboard.forceHide()
            keyboard.update(follow && beacon?.typing == true)
            following = follow
            handler.removeCallbacks(panPoll)
            panPoll.run()
            val padVoice = TouchSettings.bool(context, TouchOption.PAD_VOICE)
            val fishing = TouchSession.ui?.fishing == true
            layer.use = TouchSession.ui?.use
            layer.followScaling()
            controls.forEach { (id, view) ->
                val visible = (fishing && id == "key:USE" || (view.tag as? Placed)?.visible != false) && shown(id, mode, beacon, padVoice, fishing, TouchSession.ui?.chat == true) && (id != "mic" || TouchLayoutStore.enabled(context, id))
                view.visibility = if (visible && (id != "key:USE" || layer.use != null)) View.VISIBLE else View.GONE
            }
        }
    }

    /** Lays each control at its saved place; untagged children (the cursor view) fill the layer. */
    private class Layer(context: Context) : FrameLayout(context) {
        private val density = resources.displayMetrics.density
        private val margin = TouchSpec.SHIELD_DP * density
        var typing: View? = null
        private val tmpRect = RectF()
        var cursorView: View? = null
        var virtualDeck: VirtualGamepadDeckView? = null
        var micView: View? = null
        var gameHost: View? = null
        var touchpadView: TouchpadView? = null
        var virtualPadActive = false
        var vpadConfig = VirtualPadConfig()
        var hinge: HingeBand? = null
        var gameBottom = 0
        private var pendingViewportHeight: Int? = null
        private val applyViewportTask = Runnable {
            val targetH = pendingViewportHeight ?: return@Runnable
            pendingViewportHeight = null
            applyGameViewportNow(targetH)
        }
        var fullscreen: () -> Boolean = { true }
        var letterboxed: () -> Boolean = { false }
        private var filled = false
        var use: BeaconUi.Box? = null
            set(value) {
                if (field == value) return
                field = value
                requestLayout()
            }
        var shield: View? = null
        var shielded: List<View> = emptyList()
        var xWidth = 0
        var xHeight = 0

        fun restoreGameViewport() {
            removeCallbacks(applyViewportTask)
            pendingViewportHeight = null
            applyGameViewportNow(ViewGroup.LayoutParams.MATCH_PARENT)
        }

        private fun scheduleGameViewport(split: Boolean, heightPx: Int) {
            val targetH = if (split) heightPx else ViewGroup.LayoutParams.MATCH_PARENT
            val needsChange = listOfNotNull(gameHost, touchpadView).any { (it.layoutParams?.height ?: ViewGroup.LayoutParams.MATCH_PARENT) != targetH }
            if (!needsChange) return
            if (isInLayout) {
                if (pendingViewportHeight != targetH) {
                    pendingViewportHeight = targetH
                    removeCallbacks(applyViewportTask)
                    post(applyViewportTask)
                }
            } else {
                removeCallbacks(applyViewportTask)
                pendingViewportHeight = null
                applyGameViewportNow(targetH)
            }
        }

        private fun applyGameViewportNow(targetH: Int) {
            listOfNotNull(gameHost, touchpadView).forEach { v ->
                val lp = (v.layoutParams as? FrameLayout.LayoutParams)
                    ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, targetH, Gravity.TOP)
                if (lp.height != targetH || lp.gravity != Gravity.TOP) {
                    lp.height = targetH
                    lp.gravity = Gravity.TOP
                    v.layoutParams = lp
                }
            }
        }

        /** The picture can be stretched or put back while the game runs, and the view isn't told. */
        fun followScaling() {
            if (fullscreen() != filled) requestLayout()
        }

        /** px the host is lifted over the keyboard. XServerScreen hands touches over in unlifted coordinates. */
        var pan = 0f

        /** Where the game draws the pixel ([x], [y]) of its own screen. */
        fun fromGame(x: Int, y: Int): Pair<Float, Float> {
            val (l, t, r, b) = useBounds(BeaconUi.Box(0f, 0f, 1f, 1f), width, height, xWidth, xHeight, !letterboxed())
            return l + (r - l) * x / xWidth.coerceAtLeast(1).toFloat() to t + (b - t) * y / xHeight.coerceAtLeast(1).toFloat()
        }

        /** Keyboard plug: the activity lists keyboard|keyboardHidden in configChanges, so the view must re-read it. */
        var onConfig: (() -> Unit)? = null

        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            onConfig?.invoke()
            requestLayout()
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (pan == 0f) return dispatchShielded(ev)
            ev.offsetLocation(0f, pan)
            try {
                return dispatchShielded(ev)
            } finally {
                ev.offsetLocation(0f, -pan)
            }
        }

        // The swallow view joins the hit test only for a finger landing in a shield. It stays that finger's target until lift
        // while invisible; visible, it would also take every later finger landing anywhere, being full screen.
        private fun dispatchShielded(ev: MotionEvent): Boolean {
            val (action, shield) = ev.actionMasked to shield
            if (virtualPadActive || shield == null || (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN)) return super.dispatchTouchEvent(ev)

            val i = ev.actionIndex
            val rects = shielded.filter { it.visibility == VISIBLE }.map { floatArrayOf(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
            shield.visibility = if (inShield(ev.getX(i), ev.getY(i), rects, margin)) VISIBLE else INVISIBLE

            return super.dispatchTouchEvent(ev).also { shield.visibility = INVISIBLE }
        }

        private fun placed(child: View, w: Int, h: Int) = (child.tag as? Placed)?.let { if (FishingMode.on && h > w) TouchLayoutStore.upright(it) else it }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val (w, h) = MeasureSpec.getSize(widthMeasureSpec) to MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(w, h)
            fun exactly(px: Float) = MeasureSpec.makeMeasureSpec(px.toInt().coerceAtLeast(0), MeasureSpec.EXACTLY)
            val vpadBounds = if (virtualPadActive) VirtualPadLayout.computeBounds(w, h, density, hinge, vpadConfig) else null
            gameBottom = vpadBounds?.gameBottom ?: h
            children.forEach { child ->
                if (child === virtualDeck) {
                    val dh = if (vpadBounds != null) (h - vpadBounds.deckTop).coerceAtLeast(0) else 0
                    child.measure(exactly(w.toFloat()), exactly(dh.toFloat()))
                    return@forEach
                }
                if (child === cursorView && vpadBounds != null) {
                    child.measure(exactly(w.toFloat()), exactly(vpadBounds.gameBottom.toFloat()))
                    return@forEach
                }
                val (cw, ch) = placed(child, w, h)?.let { TouchLayoutStore.sizePx(it.id, it.scale, w.toFloat(), h.toFloat(), density) } ?: (w.toFloat() to h.toFloat())
                child.measure(exactly(cw), exactly(ch))
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val (w, h) = right - left to bottom - top
            val safe = TouchLayoutStore.safeArea(context)
            filled = fullscreen()
            val vpadBounds = if (virtualPadActive) VirtualPadLayout.computeBounds(w, h, density, hinge, vpadConfig) else null
            gameBottom = vpadBounds?.gameBottom ?: h
            if (vpadBounds != null) {
                scheduleGameViewport(vpadBounds.split, vpadBounds.gameBottom)
            } else {
                scheduleGameViewport(split = false, heightPx = ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val deck = virtualDeck
            if (deck != null) {
                if (vpadBounds != null) {
                    deck.overlayMode = !vpadBounds.split
                    deck.layout(0, vpadBounds.deckTop, w, h)
                } else {
                    deck.layout(0, 0, 0, 0)
                }
            }
            val viewH = vpadBounds?.gameBottom ?: h
            children.forEach { child ->
                if (child === deck) return@forEach
                if (child === cursorView) {
                    return@forEach child.layout(0, 0, w, viewH)
                }
                if (child === micView && vpadBounds != null && deck != null) {
                    deck.micSlotRect(tmpRect)
                    if (!tmpRect.isEmpty) {
                        val ml = tmpRect.left.roundToInt()
                        val mt = (vpadBounds.deckTop + tmpRect.top).roundToInt()
                        val mr = tmpRect.right.roundToInt()
                        val mb = (vpadBounds.deckTop + tmpRect.bottom).roundToInt()
                        return@forEach child.layout(ml, mt, mr, mb)
                    }
                }
                if (child is OpenerButton) return@forEach child.place(w, viewH, safe)
                if (child === typing) return@forEach TouchLayoutStore.typingLine(w, h, density).let { (l, t, r, b) -> child.layout(l, t, r, b) }
                val p = placed(child, w, h)
                if (p == null) return@forEach child.layout(0, 0, w, viewH)
                if (p.id == "key:USE") {
                    val rect = use ?: return@forEach child.layout(0, 0, 0, 0)
                    val (l, t, r, b) = useBounds(rect, w, viewH, xWidth, xHeight, fullscreen())
                    return@forEach child.layout(l, t, r, b)
                }
                val (l, t) = TouchLayoutStore.bounds(p, w.toFloat(), h.toFloat(), density, safe)
                child.layout(l.toInt(), t.toInt(), l.toInt() + child.measuredWidth, t.toInt() + child.measuredHeight)
            }
        }
    }
}
