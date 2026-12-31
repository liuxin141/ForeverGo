package app.gamenative.wow

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.gamenative.MainActivity
import app.gamenative.PrefManager
import app.gamenative.ui.enums.Orientation
import app.gamenative.ui.screen.wow.largestScreenSize
import app.gamenative.wow.touch.BeaconState
import app.gamenative.wow.touch.TouchSession
import app.gamenative.wow.touch.TouchSettings
import app.gamenative.wow.touch.UiMode
import app.gamenative.wow.touch.VirtualPadConfig
import app.gamenative.wow.touch.VirtualPadOrientation
import app.gamenative.wow.touch.VirtualPadPrefs
import app.gamenative.wow.touch.WowTouchLayer
import com.winlator.widget.TouchpadView
import com.winlator.winhandler.WinHandler
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.XServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Duration
import java.util.EnumSet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Its static block loads a library of the phone's. */
@Implements(WinHandler::class)
class WinHandlerWithoutNative {
    companion object {
        @JvmStatic
        @Implementation
        fun __staticInitializer__() = Unit
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [WinHandlerWithoutNative::class], instrumentedPackages = ["com.winlator.winhandler.WinHandler"])
class VirtualPadModeTest {
    private val activity = Robolectric.buildActivity(MainActivity::class.java).get()
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() = PrefManager.init(context)

    @After
    fun tearDown() {
        VirtualPadMode.end()
        TouchSettings.setVirtualPad(context, false)
        TouchSettings.setUiMode(context, UiMode.AUTO)
        FishingMode.setWanted(context, false)
        ready(FishingMode, false)
        ready(VirtualPadMode, false)
    }

    private fun ready(mode: Any, value: Boolean) = mode::class.java.getDeclaredField("ready").apply { isAccessible = true }.setBoolean(null, value)

    private fun choose(mode: UiMode) = TouchSettings.setUiMode(context, mode)

    private fun turn(asked: EnumSet<Orientation> = PrefManager.allowedOrientation) = activity.also {
        MainActivity::class.java.getDeclaredMethod("setOrientationTo", EnumSet::class.java).apply { isAccessible = true }.invoke(it, asked)
    }.requestedOrientation

    @Test
    fun offByDefaultAndAStoredModeCountsAsAuto() {
        choose(UiMode.VIRTUAL_PAD)
        assertFalse(TouchSettings.virtualPad(context))
        assertEquals(UiMode.AUTO, TouchSettings.uiMode(context))
        assertEquals(listOf(UiMode.AUTO, UiMode.TOUCH, UiMode.PAD, UiMode.DESKTOP), TouchSettings.uiModes(context))
        VirtualPadMode.gameStarts(context)
        assertEquals("1466x628", GameScreen.startSize(context, "1466x628"))
        VirtualPadMode.follow(context)
        assertFalse(VirtualPadMode.on)
    }

    @Test
    fun theSwitchMakesRoomWhenTheGameStarts() {
        ready(VirtualPadMode, true)
        assertEquals(largestScreenSize("1466x628"), GameScreen.startSize(context, "1466x628"))
    }

    @Test
    fun nothingElseTurnsTheScreenUpright() {
        val landscape = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        listOf(Orientation.PORTRAIT, Orientation.REVERSE_PORTRAIT, Orientation.UNSPECIFIED).forEach { assertEquals("$it", landscape, turn(EnumSet.of(it))) }
        assertEquals(landscape, turn(EnumSet.allOf(Orientation::class.java)))

        TouchSettings.setVirtualPad(context, true)
        choose(UiMode.VIRTUAL_PAD)
        assertEquals("the launcher, with the mode chosen", landscape, turn())
        val expected = mapOf(VirtualPadOrientation.AUTO to ActivityInfo.SCREEN_ORIENTATION_USER, VirtualPadOrientation.PORTRAIT to ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, VirtualPadOrientation.LANDSCAPE to landscape)
        expected.forEach { (choice, value) ->
            VirtualPadPrefs.save(context, VirtualPadConfig(orientation = choice))
            VirtualPadMode.follow(context)
            assertEquals("$choice", value, turn())
        }
        VirtualPadPrefs.reset(context)
        VirtualPadMode.end()
        assertEquals("the game is gone", landscape, turn())
    }

    @Test
    fun theFishingModeEndsAndStaysOff() {
        FishingMode.setWanted(context, true)
        FishingMode.setStartsGame(context, true)
        ready(FishingMode, true)
        FishingMode.set(true)
        TouchSettings.setVirtualPad(context, true)
        choose(UiMode.VIRTUAL_PAD)
        VirtualPadMode.follow(context)
        assertFalse(FishingMode.on)
        FishingMode.set(true)
        assertFalse(FishingMode.on)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, turn())

        // The start switch, for a game that starts with the Virtual pad: also not once it goes back to Touch.
        FishingMode.gameStarts(context)
        ready(FishingMode, true)
        choose(UiMode.TOUCH)
        VirtualPadMode.follow(context)
        FishingMode.inWorld(BeaconState(1))
        assertFalse(FishingMode.on)
    }

    /** The real touch layer on a phone held upright: the game's view gets the top, and the whole screen back. */
    @Test
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi")
    fun switchingItGivesTheGameTheTopAndTheWholeScreenBack() {
        val xServer = mockk<XServer>(relaxed = true)
        XServer::class.java.getField("screenInfo").apply { isAccessible = true }.set(xServer, ScreenInfo("1466x628"))
        val handler = mockk<WinHandler>(relaxed = true)
        every { xServer.winHandler } returns handler
        val window = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(window).also(window::setContentView)
        val game = View(window).also { host.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        TouchSettings.setVirtualPad(context, true)
        WowTouchLayer.attach(host, xServer, mockk<TouchpadView>(relaxed = true), {}, {}, {}, {}, game)
        fun lay() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        try {
            lay()
            assertTrue("a phone held upright", host.height > host.width)
            assertEquals(host.height, game.height)

            choose(UiMode.VIRTUAL_PAD)
            TouchSession.refresh()
            lay()
            assertTrue("${game.height}", game.height > 0 && game.height <= host.width * 0.8f)
            verify { handler.setVirtualDeckActive(true) }

            // The switch in the settings, with the mode chosen.
            TouchSettings.setVirtualPad(context, false)
            lay()
            assertEquals(host.height, game.height)
            assertEquals(UiMode.AUTO, TouchSettings.uiMode(context))
            assertFalse(VirtualPadMode.on)
            verify { handler.setVirtualDeckActive(false) }
        } finally {
            TouchSession.detach()
        }
    }
}
