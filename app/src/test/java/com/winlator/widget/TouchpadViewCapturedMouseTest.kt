package com.winlator.widget

import android.app.Application
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import app.gamenative.wow.touch.isMouseMovement
import com.winlator.renderer.GLRenderer
import com.winlator.xserver.InputDeviceManagerButtonReleaseTest.HeadlessDrawable
import com.winlator.xserver.Pointer
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.XServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.InputDeviceBuilder

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [HeadlessDrawable::class])
class TouchpadViewCapturedMouseTest {
    private val server = spyk(XServer(ScreenInfo(640, 480), false).apply { renderer = mockk<GLRenderer>(relaxed = true) })
    private val pad = TouchpadView(ApplicationProvider.getApplicationContext(), server, true)

    private fun event(action: Int, tool: Int = MotionEvent.TOOL_TYPE_MOUSE, source: Int = InputDevice.SOURCE_MOUSE, deviceSource: Int = source, id: Int = 5): MotionEvent {
        val pointers = arrayOf(MotionEvent.PointerProperties().apply { toolType = tool })
        val values = arrayOf(MotionEvent.PointerCoords())
        val device = InputDeviceBuilder.newBuilder().setId(id).setSources(deviceSource).build()
        return MotionEvent.obtain(0, 0, action, 1, pointers, values, 0, 0, 1f, 1f, id, 0, source, 0).also { shadowOf(it).setDevice(device) }
    }

    // Android sets the button through a hidden method.
    private fun button(action: Int, button: Int) = event(action).also { MotionEvent::class.java.getMethod("setActionButton", Int::class.java).invoke(it, button) }

    @Test
    fun `movement goes on after the pointer reached the edge`() {
        // A stub: Robolectric's events lose the relative axes.
        val move = mockk<MotionEvent>(relaxed = true) {
            every { action } returns MotionEvent.ACTION_MOVE
            every { getAxisValue(MotionEvent.AXIS_RELATIVE_X) } returns 500f
        }
        repeat(3) { pad.onCapturedPointer(pad, move) }
        verify(exactly = 3) { server.injectPointerMoveDelta(500, 0) }
    }

    @Test
    fun `a button held when the capture ends is let go, one already up is not`() {
        pad.onCapturedPointer(pad, button(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_SECONDARY))
        pad.onCapturedPointer(pad, button(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_PRIMARY))
        pad.onCapturedPointer(pad, button(MotionEvent.ACTION_BUTTON_RELEASE, MotionEvent.BUTTON_PRIMARY))

        repeat(2) { pad.onPointerCaptureChange(false) }

        verify(exactly = 1) { server.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT) }
        verify(exactly = 1) { server.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT) }
    }

    @Test
    fun `only a real mouse that moves counts`() {
        val hover = MotionEvent.ACTION_HOVER_MOVE
        assertEquals(true, isMouseMovement(event(hover)))
        assertEquals("a click", false, isMouseMovement(event(MotionEvent.ACTION_DOWN)))
        assertEquals("a pen", false, isMouseMovement(event(hover, tool = MotionEvent.TOOL_TYPE_STYLUS, source = InputDevice.SOURCE_STYLUS)))
        assertEquals("a touchpad", false, isMouseMovement(event(hover, deviceSource = InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHPAD)))
        assertEquals("an injected pointer", false, isMouseMovement(event(hover, id = -1)))
    }
}
