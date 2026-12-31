package com.winlator.xserver

import android.app.Application
import app.gamenative.wow.debug.DebugTimeline
import com.winlator.xconnector.XOutputStream
import com.winlator.xconnector.XStreamLock
import com.winlator.xserver.events.Event
import java.io.File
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
private const val EVENT_BYTES = 32
private const val BUTTONS = Event.BUTTON_PRESS or Event.BUTTON_RELEASE
private const val MOUSE = BUTTONS or Event.POINTER_MOTION

// Window ids far above IDGenerator, which gives each new root the next number.
/** Where a press goes with Wine's windows: its desktop in the root, the programs' windows in the desktop. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [InputDeviceManagerButtonReleaseTest.HeadlessDrawable::class])
class InputDeviceManagerPressTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = XServer(ScreenInfo(640, 480), false)
    private val manager = server.windowManager
    private val desktop = Client(9001, manager.rootWindow, 640, 480, MOUSE)
    private val game = Client(9002, desktop.window, 640, 480, MOUSE)

    private inner class Client(id: Int, parent: Window, width: Int, height: Int, events: Int) {
        private val output = object : XOutputStream(4096) {
            init { setByteOrder(ByteOrder.LITTLE_ENDIAN) }
            override fun lock() = XStreamLock {}
        }
        private val client = XClient(server, null, output)
        val window: Window = manager.createWindow(id, parent, 0, 0, width.toShort(), height.toShort(), WindowAttributes.WindowClass.INPUT_ONLY, null, 0, client)

        init {
            client.setEventListenerForWindow(window, Bitmask(events.toLong()))
            manager.mapWindow(window)
        }

        /** The kinds of event this program was sent. */
        fun got() = (0 until output.buffer.position() / EVENT_BYTES).map { output.buffer.get(it * EVENT_BYTES).toInt() }

        fun height(value: Int) {
            window.height = value.toShort()
            manager.triggerOnUpdateWindowGeometry(window, true)
        }
    }

    @After fun stopLog() = DebugTimeline.stop()

    private fun move(x: Int, y: Int) = server.pointer.setPosition(x, y)

    private fun button(button: Pointer.Button, down: Boolean) = server.pointer.setButton(button, down)

    private fun tap(x: Int, y: Int) {
        move(x, y)
        button(Pointer.Button.BUTTON_LEFT, true)
        button(Pointer.Button.BUTTON_LEFT, false)
    }

    private fun logged(steps: () -> Unit): List<String> {
        val dir: File = folder.newFolder()
        DebugTimeline.start(dir) { { it } }
        steps()
        DebugTimeline.flushNow()
        DebugTimeline.stop()
        return dir.walkTopDown().filter { it.isFile }.flatMap { it.readLines() }.filter { " input " in it }.map { it.substringAfter(" I ") }.toList()
    }

    /** Only where the screen does not follow the game's window. Where it does: InputDeviceManagerLateDesktopTest. */
    @Test
    fun `a press below a desktop that is too low is lost, and the log says where it went`() {
        desktop.height(200)
        val lines = logged {
            move(10, 300)
            button(Pointer.Button.BUTTON_LEFT, true)
            desktop.height(480)
            button(Pointer.Button.BUTTON_LEFT, false)
        }

        assertEquals("the release finds the game, the press did not", listOf(RELEASE), game.got())
        assertTrue(lines[0], lines[0].startsWith("X BUTTON_LEFT down to no window"))
        val root = manager.rootWindow.id
        assertTrue(lines[1], lines[1].startsWith("X windows at 10,300 of 640x480: $root (640x480 at 0,0, mapped, events 0, held back 0); not hit: 9001 (640x200 at 0,0, mapped, events 4c, held back 0)"))
        assertTrue(lines[2], lines[2].startsWith("X BUTTON_LEFT up to window 9002 (640x480)"))
        assertTrue(lines[3], ": 9002 (640x480 at 0,0, mapped, events 4c, held back 0) in 9001 (640x480 at 0,0" in lines[3])
        assertTrue(lines[3], "; last change 9001 moved or resized " in lines[3])
    }

    @Test
    fun `a tap that arrives logs its windows once`() {
        val lines = logged { tap(10, 300) }

        assertEquals(lines.toString(), 3, lines.size)
        assertTrue(lines[1], ": 9002 (640x480 at 0,0, mapped, events 4c, held back 0) in 9001 (" in lines[1])
        assertTrue(lines[1], "not hit" !in lines[1])
    }

    /** So a window lying over the game would have shown as the desktop's press, not as "no window". */
    @Test
    fun `a window over the game that takes no buttons passes the press to the desktop`() {
        Client(9003, desktop.window, 640, 480, Event.STRUCTURE_NOTIFY)
        val lines = logged { tap(10, 300) }

        assertTrue(lines[0], lines[0].startsWith("X BUTTON_LEFT down to window 9001"))
        assertEquals(emptyList<Int>(), game.got())
    }

    @Test
    fun `the log changes nothing about what the programs are sent`() {
        val quiet = { tap(10, 300); game.got().also { check(it.isNotEmpty()) }.size }()
        logged { tap(20, 310) }

        assertEquals(game.got().take(quiet), game.got().drop(quiet))
    }

    @Test
    fun `a right button drag for the camera stays with the game past its edge`() {
        val small = Client(9003, desktop.window, 100, 100, BUTTONS or Event.BUTTON_MOTION)
        move(50, 50)
        button(Pointer.Button.BUTTON_RIGHT, true)
        move(300, 300)
        button(Pointer.Button.BUTTON_RIGHT, false)

        assertEquals(listOf(PRESS, MOTION, RELEASE), small.got())
        assertEquals("the window it was dragged over gets nothing", emptyList<Int>(), game.got())
        assertNull(server.grabManager.window)
    }

    @Test
    fun `both buttons held keep the grab until the last one is up`() {
        move(50, 50)
        button(Pointer.Button.BUTTON_RIGHT, true)
        button(Pointer.Button.BUTTON_LEFT, true)
        button(Pointer.Button.BUTTON_RIGHT, false)
        assertEquals(game.window, server.grabManager.window)
        button(Pointer.Button.BUTTON_LEFT, false)

        assertEquals(listOf(MOTION, PRESS, PRESS, RELEASE, RELEASE), game.got())
        assertNull(server.grabManager.window)
    }

    /** Battle.net's window over the game's, and gone again. */
    @Test
    fun `another program's window takes the tap while it is there`() {
        val signIn = Client(9003, desktop.window, 640, 480, MOUSE)
        tap(10, 300)
        assertEquals(listOf(MOTION, PRESS, RELEASE), signIn.got())
        assertEquals(emptyList<Int>(), game.got())

        manager.unmapWindow(signIn.window)
        tap(20, 300)
        assertEquals(listOf(MOTION, PRESS, RELEASE), game.got())
        assertEquals("nothing more for the closed one", 3, signIn.got().size)
    }
}
