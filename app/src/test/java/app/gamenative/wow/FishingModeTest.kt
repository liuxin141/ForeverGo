package app.gamenative.wow

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Looper
import app.gamenative.MainActivity
import app.gamenative.PrefManager
import app.gamenative.ui.screen.wow.largestScreenSize
import app.gamenative.wow.touch.BeaconState
import app.gamenative.wow.touch.TouchSession
import io.mockk.mockk
import java.time.Duration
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FishingModeTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() = PrefManager.init(context)

    @After
    fun tearDown() {
        FishingMode.setWanted(context, false)
        ready(false)
    }

    private fun ready(value: Boolean) = FishingMode::class.java.getDeclaredField("ready").apply { isAccessible = true }.setBoolean(null, value)

    @Test
    fun offByDefaultAndTheGameStartsAsBefore() {
        assertFalse(FishingMode.wanted(context))
        FishingMode.gameStarts(context)
        assertFalse(FishingMode.ready)
        assertEquals("1466x628", GameScreen.startSize(context, "1466x628"))
    }

    @Test
    fun theGameStartsWithRoomForBothWays() {
        ready(true)
        val (width, height) = GameScreen.startSize(context, "1466x628").split("x").map { it.toInt() }
        assertEquals(width, height)
        assertEquals(largestScreenSize("1466x628").substringBefore('x').toInt(), width)
    }

    private val world = BeaconState(1)

    /** What gameStarts leaves on a phone; the Windows program it looks for is not in the unit tests' assets. */
    private fun play() {
        FishingMode.gameStarts(context)
        ready(FishingMode.wanted(context))
        FishingMode::class.java.getDeclaredField("waits").apply { isAccessible = true }.setBoolean(null, FishingMode.startsGame(context))
    }

    @Test
    fun theStartSwitchIsOffByDefaultAndGoesOffWithTheMode() {
        FishingMode.setWanted(context, true)
        assertFalse(FishingMode.startsGame(context))
        play()
        FishingMode.inWorld(world)
        assertFalse("starts as before", FishingMode.on)

        FishingMode.setStartsGame(context, true)
        assertTrue(FishingMode.startsGame(context))
        FishingMode.setWanted(context, false)
        FishingMode.setWanted(context, true)
        assertFalse("off with the mode, and not back with it", FishingMode.startsGame(context))
    }

    @Test
    fun theGameTurnsUprightByItselfOnceForEachPlay() {
        FishingMode.setWanted(context, true)
        FishingMode.setStartsGame(context, true)
        repeat(2) {
            play()
            assertFalse("not before the world", FishingMode.on)
            FishingMode.inWorld(BeaconState(0))
            FishingMode.inWorld(BeaconState(1 or (1 shl 24)))
            FishingMode.inWorld(BeaconState(1 or (1 shl 4)))
            assertFalse("not while the addon wants a UI load, or in Edit Mode", FishingMode.on)
            FishingMode.inWorld(world)
            assertTrue(FishingMode.on)

            FishingMode.set(false)
            FishingMode.inWorld(world)
            assertFalse("left by hand, it stays off", FishingMode.on)
        }
    }

    @Test
    fun theTouchSessionTurnsItInTheWorldButNotWithAController() {
        FishingMode.setWanted(context, true)
        FishingMode.setStartsGame(context, true)
        try {
            listOf(0 to true, 1 to false).forEach { (pads, upright) ->
                play()
                TouchSession.onPads(pads)
                TouchSession.attach(context, mockk(relaxed = true))
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
                assertFalse("no beacon at the login", FishingMode.on)
                TouchSession.onBeacon(world.bits)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
                assertEquals("$pads controllers", upright, FishingMode.on)
                FishingMode.set(false)
            }
        } finally {
            TouchSession.onPads(0)
            TouchSession.detach()
        }
    }

    /** MainActivity's own rule, without the rest of its start. */
    @Test
    fun onlyTheModeTurnsTheScreenUpright() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        val apply = MainActivity::class.java.getDeclaredMethod("setOrientationTo", java.util.EnumSet::class.java).apply { isAccessible = true }
        fun turn() = activity.also { apply.invoke(it, PrefManager.allowedOrientation) }.requestedOrientation
        val before = turn()
        ready(true)
        assertEquals("the setting alone turns nothing", before, turn())
        FishingMode.set(true)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, turn())
        FishingMode.set(false)
        assertEquals(before, turn())
    }
}
