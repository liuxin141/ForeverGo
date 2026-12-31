package com.winlator.xserver

import android.app.Application
import android.os.Looper
import app.gamenative.wow.debug.DebugTimeline
import app.gamenative.wow.touch.Chord
import app.gamenative.wow.touch.Control
import app.gamenative.wow.touch.FISH_CHORD
import app.gamenative.wow.touch.LatchMode
import app.gamenative.wow.touch.TouchSpec
import app.gamenative.wow.touch.XServerTouchSink
import com.winlator.xconnector.XOutputStream
import com.winlator.xconnector.XStreamLock
import com.winlator.xserver.events.Event
import io.mockk.mockk
import java.nio.ByteOrder
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val EVENT_BYTES = 32
private const val KEYS = Event.KEY_PRESS or Event.KEY_RELEASE
private val CTRL = XKeycode.KEY_CTRL_L
private val SHIFT = XKeycode.KEY_SHIFT_L

/**
 * What each program thinks is held, by the key events it was sent. After a turn Wine hides the game's window and shows it again within
 * 10 ms. On the phone (Dev 262, 06:33:01.340) that was 58 to 65 ms after the turn key, which is let go after 60 ms.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [InputDeviceManagerButtonReleaseTest.HeadlessDrawable::class])
class KeyReleaseWindowTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = XServer(ScreenInfo(640, 480), false)
    private val manager = server.windowManager
    private val desktop = Client(9001, manager.rootWindow)
    private val game = Client(9002, desktop.window)
    private val sink = XServerTouchSink(server, mockk(relaxed = true), {}, {})

    private inner class Client(id: Int, parent: Window) {
        private val output = object : XOutputStream(65536) {
            init { setByteOrder(ByteOrder.LITTLE_ENDIAN) }
            override fun lock() = XStreamLock {}
        }
        private val client = XClient(server, null, output)
        val window: Window = manager.createWindow(id, parent, 0, 0, 640, 480, WindowAttributes.WindowClass.INPUT_ONLY, null, 0, client)

        init {
            client.setEventListenerForWindow(window, Bitmask(KEYS.toLong()))
            manager.mapWindow(window)
        }

        /** Presses and releases in order, as "+KEY" and "-KEY". */
        fun got(): List<String> {
            settle()
            return (0 until output.buffer.position() / EVENT_BYTES).map { i ->
                val (type, code) = output.buffer.get(i * EVENT_BYTES).toInt() to output.buffer.get(i * EVENT_BYTES + 1)
                (if (type == 2) "+" else "-") + XKeycode.entries.first { it.id == code }.name.removePrefix("KEY_")
            }
        }

        fun held() = got().fold(emptySet<String>()) { held, event -> if (event[0] == '+') held + event.drop(1) else held - event.drop(1) }
    }

    init {
        focusGame()
    }

    @After fun stopLog() = DebugTimeline.stop()

    /** Wine's own request, after each map of the game's window too. */
    private fun focusGame() = manager.setFocus(game.window, WindowManager.FocusRevertTo.PARENT)

    /** Everything injected so far has reached the programs. */
    private fun settle() = CountDownLatch(1).let { done ->
        server.runOnInputThread { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun hide() { settle(); manager.unmapWindow(game.window) }

    private fun show() { settle(); manager.mapWindow(game.window); focusGame() }

    /** One turn whose key is let go while the game's window is hidden. */
    private fun turn(control: Control) {
        sink.control(control)
        pass(TouchSpec.TAP_HOLD_MS - 2)
        hide()
        pass(5)
        show()
    }

    @Test
    fun `the turn of the log leaves no key held`() {
        turn(Control.FISH_OFF)
        assertEquals(listOf("+CTRL_L", "+SHIFT_L", "+F7", "-F7", "-SHIFT_L", "-CTRL_L"), game.got())
        assertEquals("Wine's desktop never saw the press", emptyList<String>(), desktop.got())
        assertEquals(0L, server.keyboard.modifiersMask.bits)
    }

    @Test
    fun `every control key lets go the same way`() {
        for (control in Control.entries) {
            turn(control)
            assertEquals(control.name, emptySet<String>(), game.held())
        }
    }

    @Test
    fun `letters after the turn arrive without modifiers`() {
        turn(Control.FISH_ON)
        sink.tap(Chord(emptyList(), XKeycode.KEY_R))
        assertEquals(setOf("R"), game.held())
        pass(100)
        assertEquals(emptySet<String>(), game.held())
    }

    @Test
    fun `a turn while a letter is held`() {
        server.injectKeyPress(XKeycode.KEY_R, 'r'.code, false)
        turn(Control.FISH_ON)
        assertEquals(setOf("R"), game.held())
        hide()
        server.injectKeyRelease(XKeycode.KEY_R)
        show()
        assertEquals(emptySet<String>(), game.held())
    }

    @Test
    fun `two turns in quick succession`() {
        sink.control(Control.FISH_ON)
        pass(20)
        hide()
        sink.control(Control.FISH_OFF)
        settle()
        show()
        pass(100)
        assertEquals(emptySet<String>(), game.held())
        assertEquals("keys pressed while the game was hidden", emptySet<String>(), desktop.held())
    }

    @Test
    fun `our own modifier buttons stay down across turns until they are let go`() {
        for (key in listOf(CTRL, SHIFT, XKeycode.KEY_ALT_L)) {
            val name = key.name.removePrefix("KEY_")
            sink.latch(key, LatchMode.LOCK)
            turn(Control.FISH_ON)
            turn(Control.FISH_OFF)
            assertEquals("held on purpose", setOf(name), game.held())
            assertEquals(LatchMode.LOCK, sink.latchOf(key))
            sink.latch(key, LatchMode.OFF)
            assertEquals(emptySet<String>(), game.held())

            val before = game.got().size
            turn(Control.FISH_ON)
            assertEquals("$name: the next turn has both modifiers again", listOf("+CTRL_L", "+SHIFT_L", "+F6"), game.got().drop(before).take(3))
        }
    }

    @Test
    fun `a modifier button pressed during the turn key stays down`() {
        sink.control(Control.FISH_ON)
        pass(20)
        sink.latch(CTRL, LatchMode.LOCK)
        pass(100)
        assertEquals(setOf("CTRL_L"), game.held())
        sink.latch(CTRL, LatchMode.OFF)
        assertEquals(emptySet<String>(), game.held())
    }

    @Test
    fun `a real keyboard's modifier stays down across a turn and a tap`() {
        server.injectKeyPress(SHIFT, 0, false)
        turn(Control.FISH_ON)
        assertEquals(setOf("SHIFT_L"), game.held())
        sink.tap(FISH_CHORD)
        pass(100)
        assertEquals(setOf("SHIFT_L"), game.held())
        server.injectKeyRelease(SHIFT)
        assertEquals(emptySet<String>(), game.held())
    }

    @Test
    fun `into the background and back in the middle of a turn`() {
        sink.latch(CTRL, LatchMode.LOCK)
        sink.control(Control.FISH_ON)
        hide()
        sink.enabled = false
        show()
        sink.enabled = true
        pass(100)
        assertEquals(emptySet<String>(), game.held())
        assertEquals(LatchMode.OFF, sink.latchOf(CTRL))
    }

    @Test
    fun `without any focus the release still arrives`() {
        sink.control(Control.SCREEN)
        settle()
        manager.setFocus(null, WindowManager.FocusRevertTo.NONE)
        pass(100)
        assertEquals(emptySet<String>(), game.held())
    }

    @Test
    fun `a key that repeated into another window is let go in both`() {
        server.injectKeyPress(XKeycode.KEY_W, 0, false)
        hide()
        server.injectKeyPress(XKeycode.KEY_W, 0, false)
        assertEquals(setOf("W"), desktop.held())
        show()
        server.injectKeyRelease(XKeycode.KEY_W)
        assertEquals(emptySet<String>(), game.held() + desktop.held())
    }

    @Test
    fun `when the pressed window is gone the release goes where keys go now`() {
        sink.control(Control.FISH_ON)
        settle()
        manager.destroyWindow(game.window.id)
        val next = Client(9003, desktop.window)
        manager.setFocus(next.window, WindowManager.FocusRevertTo.PARENT)
        pass(100)
        assertEquals(listOf("-F6", "-SHIFT_L", "-CTRL_L"), next.got())
    }

    @Test
    fun `the log follows control keys and modifiers, and never a typed key`() {
        val dir = folder.newFolder()
        DebugTimeline.start(dir) { { it } }
        turn(Control.FISH_OFF)
        turn(Control.SESSION_TOUCH)
        server.injectKeyPress(XKeycode.KEY_R, 'r'.code, false)
        server.injectKeyRelease(XKeycode.KEY_R)
        settle()
        DebugTimeline.flushNow()
        DebugTimeline.stop()
        val lines = dir.walkTopDown().filter { it.isFile }.flatMap { it.readLines() }.filter { " input I X key " in it }.map { it.substringAfter(" I X key ") }.toList()

        assertEquals(6 + 4, lines.size)
        assertEquals("CTRL_L down to window 9002, focus 9002, other modifiers 0", lines[0])
        assertEquals("F7 down to window 9002, focus 9002, other modifiers 5", lines[2])
        assertEquals("the lost release of the log", "SHIFT_L up to window 9002 (hidden), focus 9001, other modifiers 4", lines[4])
        assertFalse(lines.any { it.startsWith("R ") || it.startsWith("SEMICOLON") })
    }
}
