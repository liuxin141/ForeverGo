package com.winlator.winhandler

import android.hardware.input.InputManager
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import app.gamenative.ui.screen.xserver.WinHandlerReleaseTest
import com.winlator.inputcontrols.ControllerEvents
import com.winlator.inputcontrols.ControllerEvents.PRO
import com.winlator.inputcontrols.ControllerEvents.XBOX
import com.winlator.inputcontrols.ControllerManager
import com.winlator.inputcontrols.ExternalController
import com.winlator.widget.InputControlsView
import com.winlator.widget.XServerRendererView
import java.nio.ByteBuffer
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.InputDeviceBuilder
import org.robolectric.shadows.ShadowInputDevice

/** A controller that drops or comes back while the game runs. */
@RunWith(RobolectricTestRunner::class)
@Config(
    instrumentedPackages = ["com.winlator.winhandler"],
    shadows = [WinHandlerReleaseTest.NoNativeLibrary::class, WinHandlerHotplugTest.Plugged::class],
)
class WinHandlerHotplugTest {
    /** The devices Android lists right now. */
    @Implements(InputDevice::class)
    class Plugged : ShadowInputDevice() {
        companion object {
            val devices = mutableMapOf<Int, InputDevice>()

            @JvmStatic @Implementation
            fun getDeviceIds() = devices.keys.toIntArray()

            @JvmStatic @Implementation
            fun getDevice(id: Int) = devices[id]
        }
    }

    private val manager = ControllerManager.getInstance()
    private lateinit var handler: WinHandler

    private fun field(owner: Class<*>, name: String) = owner.getDeclaredField(name).apply { isAccessible = true }
    private fun set(name: String, value: Any?) = field(WinHandler::class.java, name).set(handler, value)
    private fun plug(id: Int) {
        Plugged.devices[id] = InputDeviceBuilder.newBuilder().setId(id).setName("pad $id").setDescriptor("pad $id").setSources(JOYSTICK)
            .addMotionRange(MotionEvent.AXIS_X, JOYSTICK, -1f, 1f, 0f, 0f, 0f).build()
    }

    @Before
    fun setUp() {
        val inputs = mock<InputManager> {
            on { inputDeviceIds } doAnswer { Plugged.devices.keys.toIntArray() }
            on { getInputDevice(any()) } doAnswer { Plugged.devices[it.getArgument<Int>(0)] }
        }
        manager.init(ApplicationProvider.getApplicationContext())
        field(ControllerManager::class.java, "inputManager").set(manager, inputs)
        handler = WinHandler(mock(), mock<XServerRendererView> { on { context } doReturn ApplicationProvider.getApplicationContext() })
    }

    @After
    fun tearDown() = Plugged.devices.clear()

    /** Runs what is queued for the send thread, here, after the controller is gone. */
    private fun runQueued() {
        val actions = field(WinHandler::class.java, "actions").get(handler) as java.util.ArrayDeque<Runnable>
        assertTrue(actions.isNotEmpty())
        while (actions.isNotEmpty()) actions.poll().run()
    }

    private fun request(vararg values: Any) {
        val data = field(WinHandler::class.java, "receiveData").get(handler) as ByteBuffer
        data.clear()
        values.forEach { if (it is Int) data.putInt(it) else data.put(it as Byte) }
        data.rewind()
        val method = WinHandler::class.java.getDeclaredMethod("handleRequest", Byte::class.java, Int::class.java).apply { isAccessible = true }
        method.invoke(handler, data.get(), PORT)
    }

    private fun connectPad() {
        plug(PRO)
        set("currentController", ExternalController.getController(PRO)!!)
        set("inputControlsView", mock<InputControlsView>())
        set("initReceived", true)
    }

    @Test
    fun `a controller that drops before its state is sent does not crash the send thread`() {
        connectPad()
        @Suppress("UNCHECKED_CAST")
        (field(WinHandler::class.java, "gamepadClients").get(handler) as MutableList<Int>).add(PORT)

        handler.sendGamepadState()
        set("currentController", null)

        runQueued()
    }

    @Test
    fun `a controller that drops before the game's question is answered does not crash the send thread`() {
        connectPad()
        request(RequestCodes.GET_GAMEPAD, 1.toByte(), 1.toByte(), 0)
        set("currentController", null)

        runQueued()
    }

    @Test
    fun `the game asking for a controller id that is gone does not crash the send thread`() {
        connectPad()
        request(RequestCodes.GET_GAMEPAD_STATE, XBOX)

        assertNull(handler.currentController)
        runQueued()
    }

    @Test
    fun `a controller that comes back under a new id is player one again without another device event`() {
        val listener = ControllerManager.OnSlotsChangedListener { handler.refreshChangedControllers() }
        manager.addOnSlotsChangedListener(listener)
        try {
            plug(XBOX)
            manager.onDeviceConnected(XBOX)
            handler.refreshControllerMappingsForHotplug()
            assertNull(handler.currentController)

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))

            assertEquals(XBOX, handler.currentController.deviceId)
        } finally {
            manager.removeOnSlotsChangedListener(listener)
        }
    }

    @Test
    fun `a slot change that leaves the controllers alone lets go of nothing`() {
        plug(PRO)
        manager.assignDeviceToSlot(0, Plugged.devices.getValue(PRO))
        handler.refreshControllerMappings()
        val pad = handler.currentController
        handler.onKeyEvent(ControllerEvents.key(KeyEvent.KEYCODE_BUTTON_A, true))

        handler.refreshChangedControllers()

        assertSame(pad, handler.currentController)
        assertTrue(pad.state.isPressed(ExternalController.IDX_BUTTON_A.toInt()))
    }

    private companion object {
        const val PORT = 40000
        const val JOYSTICK = InputDevice.SOURCE_JOYSTICK
    }
}
