package com.winlator.xserver

import android.app.Application
import app.gamenative.wow.debug.DebugTimeline
import com.winlator.xconnector.XInputStream
import com.winlator.xconnector.XOutputStream
import com.winlator.xconnector.XStreamLock
import com.winlator.xserver.events.Event
import io.mockk.every
import io.mockk.mockk
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PRESS = 4
private const val RELEASE = 5
private const val MOTION = 6
private const val CONFIGURE = 22
private const val EVENT_BYTES = 32
private const val MOUSE = Event.BUTTON_PRESS or Event.BUTTON_RELEASE or Event.POINTER_MOTION
private val TAP = listOf(MOTION, PRESS, RELEASE)
private val LEFT = Pointer.Button.BUTTON_LEFT
private val RIGHT = Pointer.Button.BUTTON_RIGHT

/**
 * The screen changes with the game's window, and Wine's desktop around it gets its new size only with the next input. Sizes and places are
 * those of the phone in the log of a lost first tap (Dev 261, 06:16:19).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [InputDeviceManagerButtonReleaseTest.HeadlessDrawable::class])
class InputDeviceManagerLateDesktopTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = XServer(ScreenInfo(1898, 1898), false)
    private val manager = server.windowManager.apply { setScreenFollowsGame(true) }
    private val desktop = Client(9001, manager.rootWindow, 1898, 1898, MOUSE or Event.STRUCTURE_NOTIFY)
    private val game = Client(9002, desktop.window, 1898, 1898, MOUSE)

    private inner class Client(id: Int, parent: Window, width: Int, height: Int, events: Int, x: Int = 0, y: Int = 0) {
        private val output = object : XOutputStream(65536) {
            init { setByteOrder(ByteOrder.LITTLE_ENDIAN) }
            override fun lock() = XStreamLock {}
        }
        private val client = XClient(server, null, output)
        private var read = 0
        val window: Window = manager.createWindow(id, parent, x.toShort(), y.toShort(), width.toShort(), height.toShort(), WindowAttributes.WindowClass.INPUT_ONLY, null, 0, client)

        init {
            client.setEventListenerForWindow(window, Bitmask(events.toLong()))
            manager.mapWindow(window)
            got()
        }

        /** The kinds of event this program was sent since the last call. */
        fun got(): List<Int> {
            val end = output.buffer.position() / EVENT_BYTES
            return (read until end).map { output.buffer.get(it * EVENT_BYTES).toInt() }.also { read = end }
        }

        /** The place in the window of the last event, x and y. */
        fun place() = (read - 1).let { output.buffer.getShort(it * EVENT_BYTES + 24).toInt() to output.buffer.getShort(it * EVENT_BYTES + 26).toInt() }

        /** Wine's own request. */
        fun size(width: Int, height: Int) {
            val stream = mockk<XInputStream> { every { readInt() } returnsMany listOf(width, height) }
            manager.configureWindow(window, Bitmask((Window.FLAG_WIDTH or Window.FLAG_HEIGHT).toLong()), stream)
        }
    }

    init {
        settle(1766, 816)
    }

    private fun settle(width: Int, height: Int) {
        game.size(width, height)
        desktop.size(width, height)
        assertEquals("${width}x$height", server.screenInfo.toString())
        game.got()
        desktop.got()
    }

    @After fun stopLog() = DebugTimeline.stop()

    private fun move(x: Int, y: Int) = server.pointer.setPosition(x, y)

    private fun button(button: Pointer.Button, down: Boolean) = server.pointer.setButton(button, down)

    private fun tap(x: Int, y: Int) {
        move(x, y)
        button(LEFT, true)
        button(LEFT, false)
    }

    private fun tapArrives(x: Int, y: Int, what: String) {
        tap(x, y)
        assertEquals(what, TAP, game.got())
        assertEquals("$what: its place", x to y, game.place())
        assertEquals("$what: nothing for the desktop", emptyList<Int>(), desktop.got())
        assertNull(server.grabManager.window)
    }

    @Test
    fun `the lost first tap of the log arrives`() {
        game.size(816, 1766)
        val dir = folder.newFolder()
        DebugTimeline.start(dir) { { it } }
        move(746, 1708)
        button(LEFT, true)
        // The press woke Wine.
        desktop.size(816, 1766)
        button(LEFT, false)
        DebugTimeline.flushNow()
        DebugTimeline.stop()

        assertEquals(TAP, game.got())
        assertEquals(746 to 1708, game.place())
        assertNull(server.grabManager.window)
        val lines = dir.walkTopDown().filter { it.isFile }.flatMap { it.readLines() }.filter { " input I X " in it }.toList()
        assertTrue(lines[0], "down to window 9002 (816x1766)" in lines[0])
        assertTrue("the log still shows the late desktop: ${lines[1]}", "9002 (816x1766 at 0,0" in lines[1] && "in 9001 (1766x816 at 0,0" in lines[1])
    }

    @Test
    fun `upright and back, high and low, before the desktop follows`() {
        game.size(816, 1766)
        for ((x, y) in listOf(746 to 1708, 10 to 816, 815 to 1765, 746 to 40, 0 to 0)) tapArrives(x, y, "upright $x,$y")
        desktop.size(816, 1766)
        desktop.got()
        tapArrives(746, 1708, "upright, the desktop too")

        game.size(1766, 816)
        for ((x, y) in listOf(1702 to 763, 816 to 10, 1765 to 815, 40 to 40)) tapArrives(x, y, "landscape $x,$y")
    }

    @Test
    fun `the Virtual pad and back, before the desktop follows`() {
        game.size(1342, 1074)
        tapArrives(1300, 1050, "pad")
        desktop.size(1342, 1074)
        desktop.got()
        game.size(1766, 816)
        tapArrives(1700, 60, "back")
    }

    @Test
    fun `a phone that opens and closes, before the desktop follows`() {
        settle(1466, 628)
        game.size(1010, 910)
        tapArrives(900, 900, "open")
        desktop.size(1010, 910)
        desktop.got()
        game.size(1466, 628)
        tapArrives(1400, 600, "closed")
    }

    @Test
    fun `Wine alone sizes its desktop, and hears of nothing it did not ask for`() {
        game.size(816, 1766)
        tap(746, 1708)
        assertEquals(1766 to 816, desktop.window.width.toInt() to desktop.window.height.toInt())
        assertEquals(emptyList<Int>(), desktop.got())
        desktop.size(816, 1766)
        assertEquals(listOf(CONFIGURE), desktop.got())
    }

    @Test
    fun `a camera drag from below the late desktop stays with the game while the desktop follows`() {
        game.size(816, 1766)
        move(400, 1500)
        button(RIGHT, true)
        move(400, 1300)
        desktop.size(816, 1766)
        move(400, 300)
        button(RIGHT, false)
        assertEquals(listOf(MOTION, PRESS, MOTION, MOTION, RELEASE), game.got())
        assertEquals(listOf(CONFIGURE), desktop.got())
        assertNull(server.grabManager.window)
    }

    @Test
    fun `a right click, and both buttons, below the late desktop`() {
        game.size(816, 1766)
        move(400, 1500)
        button(RIGHT, true)
        button(LEFT, true)
        button(RIGHT, false)
        assertEquals(game.window, server.grabManager.window)
        button(LEFT, false)
        assertEquals(listOf(MOTION, PRESS, PRESS, RELEASE, RELEASE), game.got())
        assertNull(server.grabManager.window)
    }

    @Test
    fun `a small window over the game keeps its taps, below the late desktop and across its edge`() {
        val signIn = Client(9003, desktop.window, 400, 900, MOUSE, 200, 700)
        game.size(816, 1766)
        for ((x, y) in listOf(300 to 1500, 300 to 750)) {
            tap(x, y)
            assertEquals("$x,$y", TAP, signIn.got())
            assertEquals(x - 200 to y - 700, signIn.place())
            assertEquals(emptyList<Int>(), game.got())
        }
        tapArrives(700, 1500, "beside it")
        manager.unmapWindow(signIn.window)
        tapArrives(300, 1500, "after it closed")
    }

    @Test
    fun `a window beside Wine's desktop that lies there still comes first`() {
        val other = Client(9004, manager.rootWindow, 816, 200, MOUSE, 0, 1500)
        game.size(816, 1766)
        tap(400, 1600)
        assertEquals(TAP, other.got())
        assertEquals(emptyList<Int>(), game.got())
    }

    @Test
    fun `a press outside every window still goes nowhere`() {
        // Nothing fills the screen, so nothing says that the desktop is late.
        game.size(816, 1766)
        manager.unmapWindow(game.window)
        game.got()
        tap(746, 1708)
        assertEquals(emptyList<Int>(), game.got() + desktop.got())
        assertEquals(manager.rootWindow, manager.findPointWindow(746, 1708))

        manager.mapWindow(game.window)
        manager.unmapWindow(desktop.window)
        game.got()
        desktop.got()
        tap(746, 1708)
        assertEquals("a hidden desktop hides the game", emptyList<Int>(), game.got() + desktop.got())
    }

    @Test
    fun `without a screen that follows the game a window ends at its desktop`() {
        manager.setScreenFollowsGame(false)
        desktop.size(1766, 400)
        desktop.got()
        tap(700, 700)
        assertEquals(emptyList<Int>(), game.got() + desktop.got())
    }
}
