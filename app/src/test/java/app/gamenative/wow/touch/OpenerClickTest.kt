package app.gamenative.wow.touch

import android.app.Application
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.children
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.WindowManager
import com.winlator.xserver.XServer
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val LEFT = MotionEvent.BUTTON_PRIMARY
private const val RIGHT = MotionEvent.BUTTON_SECONDARY

/** The click of a mouse the game holds: the opener buttons' or the game's. The view is 2000 by 1000, the game 1000 by 1000. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class OpenerClickTest {
    private val app = RuntimeEnvironment.getApplication()
    private var menus = 0
    private var keyboards = 0
    private var bars = false

    private fun attach(openers: Openers, menuAt: Pair<Float, Float> = 0.5f to 0.5f) {
        Openers.save(app, openers)
        app.getSharedPreferences("wow_settings", 0).edit()
            .putFloat("touch_menuButtonX", menuAt.first).putFloat("touch_menuButtonY", menuAt.second)
            .putFloat("touch_keyboardButtonX", 0.3f).putFloat("touch_keyboardButtonY", 0.5f).commit()
        val xServer = mockk<XServer>(relaxed = true) { every { renderer.isLetterboxed } answers { bars } }
        XServer::class.java.getField("screenInfo").apply { isAccessible = true }.set(xServer, ScreenInfo(1000, 1000))
        XServer::class.java.getField("windowManager").apply { isAccessible = true }.set(xServer, mockk<WindowManager>(relaxed = true))
        WowTouchLayer.attach(FrameLayout(app), xServer, mockk(relaxed = true), { keyboards++ }, {}, {}, { menus++ })
        layout()
    }

    private fun layout() = WowTouchLayer.root!!.run {
        measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 2000, 1000)
    }

    @After fun detach() {
        TouchSession.detach()
        BeaconReader.disarm()
    }

    private fun mouse(action: Int, x: Int, y: Int, button: Int, held: Int, from: Int = InputDevice.SOURCE_MOUSE) = WowTouchLayer.takesClick(
        mockk {
            every { actionMasked } returns action
            every { actionButton } returns button
            every { buttonState } returns held
            every { isFromSource(any()) } answers { from and firstArg<Int>() == firstArg<Int>() }
        }, x, y,
    )

    private fun press(x: Int, y: Int, button: Int = LEFT, alsoHeld: Int = 0) = mouse(MotionEvent.ACTION_BUTTON_PRESS, x, y, button, button or alsoHeld)

    private fun release(x: Int, y: Int, button: Int = LEFT) = mouse(MotionEvent.ACTION_BUTTON_RELEASE, x, y, button, 0)

    private val buttons = Openers(keyboard = Opener.BUTTON, menu = Opener.BUTTON)

    @Test fun aLeftClickOnAnOpenerIsTheOpeners() {
        attach(buttons)
        assertTrue(press(500, 500))
        assertEquals("not before it is let go", 0, menus)
        assertTrue(release(500, 500))
        assertEquals(1, menus)

        assertTrue(press(300, 500) && release(300, 500))
        assertEquals(1, keyboards)
        assertEquals(1, menus)
    }

    @Test fun everyOtherClickIsTheGames() {
        attach(buttons)
        assertFalse("beside it", press(500, 700) || release(500, 700))
        assertFalse("right click", press(500, 500, RIGHT) || release(500, 500, RIGHT))
        assertFalse("while the right button turns the camera", press(500, 500, alsoHeld = RIGHT) || release(500, 500))
        assertFalse("pressed on the game, let go on the button", press(500, 700) || release(500, 500))
        assertFalse("a touchpad", mouse(MotionEvent.ACTION_BUTTON_PRESS, 500, 500, LEFT, LEFT, InputDevice.SOURCE_TOUCHPAD))
        assertEquals(0, menus)
    }

    @Test fun letGoBesideTheButtonNothingHappens() {
        attach(buttons)
        assertTrue(press(500, 500))
        assertTrue("the game never saw the press", release(500, 700))
        assertEquals(0, menus)
    }

    @Test fun theRuleFollowsAMovedButtonAndThePicture() {
        attach(buttons, menuAt = 0.75f to 0.2f)
        assertFalse("where it was", press(500, 500))
        assertTrue("stretched over the view", press(750, 200) && release(750, 200))

        // With bars the game's picture is the middle 1000 px: 1500 px in the view is the game's right edge.
        bars = true
        layout()
        assertFalse(press(750, 200))
        assertTrue(press(999, 200) && release(999, 200))
        assertEquals(2, menus)
    }

    @Test fun aHiddenOpenerAndTheOtherControlsTakeNoClick() {
        attach(Openers())
        TouchSession.onBeacon(1)
        val controls = (WowTouchLayer.root as ViewGroup).children.filter { it.tag is Placed && it.visibility == View.VISIBLE }.toList()
        assertTrue("the stick and Jump are up", controls.size >= 2)
        controls.forEach { assertFalse(press((it.left + it.right) / 4, (it.top + it.bottom) / 2)) }
        assertFalse(press(500, 500))
        assertFalse(press(300, 500))
    }
}
