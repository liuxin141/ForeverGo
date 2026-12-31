package app.gamenative.wow.touch

import android.content.Context
import android.os.Looper
import app.gamenative.PrefManager
import app.gamenative.wow.FishingMode
import app.gamenative.wow.GameScreen
import app.gamenative.wow.VirtualPadMode
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** When the app presses the key for the game's new size. What the addon does with it is in pad_size_spec.lua. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TouchScreenKeyTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val pressed = mutableListOf<Control>()
    private val keys = setOf(Control.SCREEN, Control.FISH_ON, Control.FISH_OFF)
    private val sink = mockk<TouchSink>(relaxed = true) { every { control(any()) } answers { firstArg<Control>().let { if (it in keys) pressed += it } } }

    @Before
    fun setUp() {
        PrefManager.init(context)
        TouchSession.attach(context, sink)
    }

    @After
    fun tearDown() {
        TouchSession.detach()
        BeaconReader.missingRows = 0
        ready(VirtualPadMode, false)
        ready(FishingMode, false)
        pad(null)
        unmockkObject(GameScreen.Companion)
    }

    private fun ready(mode: Any, value: Boolean) = mode.javaClass.getDeclaredField("ready").apply { isAccessible = true }.setBoolean(null, value)

    private fun pad(value: VirtualPadOrientation?) = VirtualPadMode::class.java.getDeclaredField("orientation").apply { isAccessible = true }.set(null, value)

    private fun padOn() {
        ready(VirtualPadMode, true)
        pad(VirtualPadOrientation.entries.first())
    }

    /** [line]: the signal line can be read all that time. */
    private fun pass(seconds: Int, line: Boolean) = repeat(seconds * 2) {
        if (line) TouchSession.onBeacon(BeaconState(1).bits)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    @Test
    fun overThePadTheKeyComesOnceMoreAfterTheLoad() {
        padOn()
        TouchSession.screenChanged()
        pass(5, line = false)
        assertEquals("while it loads", 2, pressed.size)
        pass(30, line = true)
        assertEquals("one more, then rest", List(3) { Control.SCREEN }, pressed)
    }

    @Test
    fun missingRowsAreAskedForThreeTimesAtMost() {
        padOn()
        TouchSession.screenChanged()
        pass(10, line = true)
        assertEquals(2, pressed.size)
        BeaconReader.missingRows = 22
        pass(3, line = true)
        assertEquals(3, pressed.size)
        BeaconReader.missingRows = 0
        pass(20, line = true)
        assertEquals("the rows are back", 3, pressed.size)
        BeaconReader.missingRows = 22
        pass(60, line = true)
        assertEquals("never without end", 5, pressed.size)
        TouchSession.screenChanged()
        pass(60, line = true)
        assertEquals("a new change counts anew", 5 + 1 + 1 + 3, pressed.size)
    }

    @Test
    fun backOnTouchTheMissingRowsAreAskedForToo() {
        ready(VirtualPadMode, true)
        TouchSession.screenChanged()
        pass(10, line = true)
        assertEquals("a right size needs no more", 1, pressed.size)
        BeaconReader.missingRows = 22
        pass(2, line = true)
        assertEquals(2, pressed.size)
    }

    @Test
    fun aGameWithoutThePadHasTheKeysOfBefore() {
        TouchSession.screenChanged()
        BeaconReader.missingRows = 22
        pass(30, line = true)
        assertEquals("the line is there", 1, pressed.size)
        TouchSession.onBeacon(null)
        TouchSession.screenChanged()
        pass(60, line = false)
        assertEquals("five without it", 1 + 5, pressed.size)
    }

    @Test
    fun theFishingModeHasTheKeysOfBefore() {
        ready(FishingMode, true)
        ready(VirtualPadMode, true)
        TouchSession.onBeaconUi(BeaconUi(false, null, null, fishing = false))
        TouchSession.screenChanged()
        pass(30, line = true)
        assertEquals(listOf(Control.FISH_OFF), pressed)
    }

    /** In a fight a second FISH_ON would shrink buttons that already lie upright (fishing_spec.lua). A lost one is still sent again. */
    @Test
    fun inTheFishingModeMissingRowsOnlyAskForTheSize() {
        var upright = false
        mockkObject(GameScreen.Companion)
        every { GameScreen.upright } answers { upright }
        ready(FishingMode, true)
        ready(VirtualPadMode, true)
        for ((up, key) in listOf(true to Control.FISH_ON, false to Control.FISH_OFF)) {
            pressed.clear()
            upright = up
            TouchSession.onBeaconUi(BeaconUi(false, null, null, fishing = !up))
            TouchSession.screenChanged()
            BeaconReader.missingRows = 22
            pass(4, line = true)
            assertEquals("the first one was lost", listOf(key, key), pressed)
            TouchSession.onBeaconUi(BeaconUi(false, null, null, fishing = up))
            pass(60, line = true)
            assertEquals(listOf(key, key) + List(3) { Control.SCREEN }, pressed)
            BeaconReader.missingRows = 0
        }
    }
}
