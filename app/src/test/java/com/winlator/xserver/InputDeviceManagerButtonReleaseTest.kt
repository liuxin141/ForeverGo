package com.winlator.xserver

import android.app.Application
import com.winlator.xconnector.XOutputStream
import com.winlator.xconnector.XStreamLock
import com.winlator.xserver.events.Event
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

private const val PRESS = 4
private const val RELEASE = 5
private const val EVENT_BYTES = 32

/** Follows the test of the source fix, github.com/utkarshdalal/GameNative/pull/2110. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [InputDeviceManagerButtonReleaseTest.HeadlessDrawable::class])
class InputDeviceManagerButtonReleaseTest {
    private val server = XServer(ScreenInfo(640, 480), false)

    private inner class Client(id: Int, parent: Window, size: Int, events: Int) {
        val output = RecordingOutput()
        val client = XClient(server, null, output)
        val window = server.windowManager.createWindow(id, parent, 0, 0, size.toShort(), size.toShort(), WindowAttributes.WindowClass.INPUT_ONLY, null, 0, client)

        init {
            client.setEventListenerForWindow(window, Bitmask(events.toLong()))
            server.windowManager.mapWindow(window)
        }

        fun type(event: Int) = output.buffer.get(event * EVENT_BYTES).toInt()
        fun windowOf(event: Int) = output.buffer.getInt(event * EVENT_BYTES + 12)
        fun stateOf(event: Int) = output.buffer.getShort(event * EVENT_BYTES + 28).toInt()
    }

    private fun press() {
        server.pointer.setPosition(10, 10)
        server.pointer.setButton(Pointer.Button.BUTTON_LEFT, true)
    }

    private fun release() = server.pointer.setButton(Pointer.Button.BUTTON_LEFT, false)

    @Test
    fun `a window that asked for buttons but not for motion gets the release`() {
        val game = Client(9002, server.windowManager.rootWindow, 200, Event.BUTTON_PRESS or Event.BUTTON_RELEASE)
        press()
        assertEquals(PRESS, game.type(0))

        release()

        assertEquals(RELEASE, game.type(1))
        assertEquals(9002, game.windowOf(1))
        assertEquals("the left button counts as down until the release", 0x100, game.stateOf(1))
        assertNull(server.grabManager.window)
    }

    private fun releaseOverChild(selects: Boolean, deselects: Boolean): Int {
        val game = Client(9002, server.windowManager.rootWindow, 200, Event.BUTTON_PRESS or Event.BUTTON_RELEASE or Event.OWNER_GRAB_BUTTON)
        press()
        val other = Client(9003, game.window, 100, Event.BUTTON_RELEASE)
        if (selects) game.client.setEventListenerForWindow(other.window, Bitmask(Event.BUTTON_RELEASE.toLong()))
        if (deselects) game.client.setEventListenerForWindow(other.window, Bitmask())

        release()

        assertEquals("the client that saw the press gets the release", RELEASE, game.type(1))
        assertEquals("the other client gets nothing", 0, other.output.buffer.position())
        return game.windowOf(1)
    }

    @Test
    fun `the release over another client's window goes to the window that was pressed`() = assertEquals(9002, releaseOverChild(selects = false, deselects = false))

    @Test
    fun `the release goes to the window under the pointer when the same client asked for it there`() = assertEquals(9003, releaseOverChild(selects = true, deselects = false))

    @Test
    fun `a window the client no longer listens to does not take the release`() = assertEquals(9002, releaseOverChild(selects = true, deselects = true))

    /** Wine's clip window: it selects no buttons, its grab does. Without this the first tap after a new screen size was lost. */
    @Test
    fun `a client's own grab gets the press its window did not ask for`() {
        val game = Client(9002, server.windowManager.rootWindow, 200, Event.BUTTON_PRESS or Event.BUTTON_RELEASE)
        val clip = Client(9003, server.windowManager.rootWindow, 200, Event.STRUCTURE_NOTIFY)
        val mask = Bitmask((Event.POINTER_MOTION or Event.BUTTON_PRESS or Event.BUTTON_RELEASE).toLong())
        server.grabManager.activatePointerGrab(clip.window, false, mask, clip.client, clip.window)
        val before = clip.output.buffer.position() / EVENT_BYTES
        val seen = game.output.buffer.position()

        press()
        release()

        assertEquals("the move, the press and the release", listOf(6, PRESS, RELEASE), (before until before + 3).map(clip::type))
        assertEquals(9003, clip.windowOf(before + 1))
        assertEquals("the game's own window gets nothing during the grab", seen, game.output.buffer.position())
        assertEquals("the grab stays until its client lets go", clip.window, server.grabManager.window)
    }

    private class RecordingOutput : XOutputStream(1024) {
        init { setByteOrder(ByteOrder.LITTLE_ENDIAN) }

        // The real one flushes to a native socket.
        override fun lock() = XStreamLock {}
    }

    /** Drawable loads the native library when its class is first used. */
    @Implements(value = Drawable::class, isInAndroidSdk = false)
    class HeadlessDrawable {
        companion object {
            @JvmStatic
            @Implementation
            fun __staticInitializer__() = Unit
        }
    }
}
