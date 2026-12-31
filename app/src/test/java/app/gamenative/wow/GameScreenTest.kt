package app.gamenative.wow

import android.os.Looper
import app.gamenative.PluviaApp
import app.gamenative.PrefManager
import app.gamenative.events.AndroidEvent
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.wow.touch.BeaconState
import app.gamenative.wow.touch.TouchAddonInstaller
import app.gamenative.wow.touch.TouchSettings
import app.gamenative.wow.touch.UiMode
import com.winlator.WindowResizeTest
import com.winlator.xconnector.XInputStream
import com.winlator.xserver.Bitmask
import com.winlator.xserver.DrawableManager
import com.winlator.xserver.PixmapManager
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.Window
import com.winlator.xserver.WindowAttributes
import com.winlator.xserver.WindowManager
import com.winlator.xserver.XServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A Galaxy Z Fold with real X windows and, in place of Wine, a program that sizes the game's window at once. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [WindowResizeTest.DrawableWithoutNative::class], instrumentedPackages = ["com.winlator.xserver.Drawable"])
class GameScreenTest {
    private val xServer = mockk<XServer>(relaxed = true).also { set(it, "pixmapManager", PixmapManager()) }
    private val drawables = DrawableManager(xServer)
    private val screen = ScreenInfo("1518x960")
    private val windows = WindowManager(screen, drawables)
    private val asked = mutableListOf<Pair<String, Int>>()
    private var game: Window? = null
    private var waiting: String? = null
    private val refuses = mutableSetOf<String>()

    private val gameScreen: GameScreen

    init {
        PrefManager.init(RuntimeEnvironment.getApplication())
        set(xServer, "screenInfo", screen)
        set(xServer, "windowManager", windows)
        windows.setScreenFollowsGame(true)
        gameScreen = GameScreen(RuntimeEnvironment.getApplication(), xServer, "1466x628", { it.run() }) { size, wait ->
            asked += size to wait
            when {
                size in refuses -> "ask for ${size.replace('x', ' ')}: -2\nexit 4"
                wait > 0 -> "".also { waiting = size }
                else -> "exit 0".also { resize(size) }
            }
        }
        windows.addOnWindowModificationListener(gameScreen)
    }

    private fun set(server: XServer, field: String, value: Any) = XServer::class.java.getField(field).apply { isAccessible = true }.set(server, value)

    private fun window(id: Int, parent: Window, width: Int, height: Int) =
        windows.createWindow(id, parent, 0, 0, width.toShort(), height.toShort(), WindowAttributes.WindowClass.INPUT_OUTPUT, drawables.visual, drawables.visual.depth, null)

    private fun resize(size: String) {
        val stream = mockk<XInputStream> { every { readInt() } returnsMany size.split("x").map { it.toInt() } }
        windows.configureWindow(game!!, Bitmask((Window.FLAG_WIDTH or Window.FLAG_HEIGHT).toLong()), stream)
    }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    /** The client sizes its window before it shows it, and the waiting program can come in between. */
    private fun launch() {
        gameScreen.onSurface(2520, 1080)
        val desktop = window(5, windows.rootWindow, 1518, 960).also { windows.mapWindow(it) }
        pass(10)
        assertEquals("the program is there before the game", listOf("1466x628" to 120), asked)
        game = window(7, desktop, 1518, 960)
    }

    @Test
    fun aGameThatStartedInTheRightSizeStillFollowsAFold() {
        launch()
        resize(waiting!!)
        windows.mapWindow(game!!)
        pass(10)
        assertEquals("nothing left to do after the start", 1, asked.size)
        gameScreen.onSurface(2184, 1968)
        pass(2)
        assertEquals("1010x910", screen.toString())
        gameScreen.onSurface(2520, 1080)
        pass(2)
        assertEquals("1466x628", screen.toString())
        assertEquals(listOf("1466x628" to 120, "1010x910" to 0, "1466x628" to 0), asked)
    }

    @Test
    fun aWaitingProgramThatCameToNothingIsMadeUpFor() {
        launch()
        windows.mapWindow(game!!)
        resize("1526x972")
        pass(10)
        assertEquals("asked again", "1466x628" to 0, asked[1])
    }

    private fun fishing(on: Boolean) = FishingMode::class.java.getDeclaredField("ready").apply { isAccessible = true }.setBoolean(null, on)

    @After
    fun tearDown() {
        FishingMode.set(false)
        fishing(false)
    }

    private fun play() {
        launch()
        resize(waiting!!)
        windows.mapWindow(game!!)
        pass(10)
        fishing(true)
    }

    @Test
    fun theFishingModeTurnsTheGameUpright() {
        play()
        FishingMode.set(true)
        gameScreen.onSurface(1080, 2520)
        pass(2)
        assertEquals("628x1466", screen.toString())
        FishingMode.set(false)
        gameScreen.onSurface(2520, 1080)
        pass(2)
        assertEquals("1466x628", screen.toString())
    }

    @Test
    fun aGameThatCannotTurnBringsThePhoneBack() {
        play()
        refuses += "628x1466"
        val orientations = mutableListOf<Boolean>()
        val listener: (AndroidEvent.SetAllowedOrientation) -> Unit = { orientations += FishingMode.on }
        PluviaApp.events.on<AndroidEvent.SetAllowedOrientation, Unit>(listener)
        repeat(2) { n ->
            FishingMode.set(true)
            gameScreen.onSurface(1080, 2520)
            pass(2)
            assertFalse("the tile is off again", FishingMode.on)
            assertEquals("turned upright and back", listOf(true, false), orientations.takeLast(2))
            gameScreen.onSurface(2520, 1080)
            pass(2)
            assertEquals("the game is as it was", "1466x628", screen.toString())
            assertEquals("Wine's monitor goes back too", "1466x628" to 0, asked.last())
            assertEquals("asked once for each tap", n + 1, asked.count { it.first == "628x1466" })
            assertEquals("The game couldn't turn upright", runBlocking { withTimeout(1000) { SnackbarManager.messages.first() } })
        }
        PluviaApp.events.off<AndroidEvent.SetAllowedOrientation, Unit>(listener)
    }

    @Test
    fun aStartInTheFishingModeThatIsRefusedEndsInLandscape() {
        play()
        refuses += "628x1466"
        FishingMode::class.java.getDeclaredField("waits").apply { isAccessible = true }.setBoolean(null, true)
        FishingMode.inWorld(BeaconState(1))
        assertTrue(FishingMode.on)
        gameScreen.onSurface(1080, 2520)
        pass(2)
        assertFalse(FishingMode.on)
        assertEquals("The game couldn't turn upright", runBlocking { withTimeout(1000) { SnackbarManager.messages.first() } })
        gameScreen.onSurface(2520, 1080)
        pass(2)
        FishingMode.inWorld(BeaconState(1))
        assertFalse("not again by itself", FishingMode.on)
        assertEquals("1466x628", screen.toString())
    }

    /** A phone without a hinge: only the surface changes, as WowTouchLayer makes it smaller and gives it back. */
    @Test
    fun theVirtualPadResizesARunningGameBothTimes() {
        val context = RuntimeEnvironment.getApplication()
        play()
        TouchSettings.setVirtualPad(context, true)
        val told = mutableListOf<String>()
        mockkObject(TouchAddonInstaller)
        every { TouchAddonInstaller.screenChanged(any(), capture(told)) } returns Unit
        repeat(2) {
            TouchSettings.setUiMode(context, UiMode.VIRTUAL_PAD)
            VirtualPadMode.follow(context)
            gameScreen.onSurface(1080, 864)
            pass(2)
            assertEquals("landscape, on a phone held upright", "1072x858", screen.toString())
            gameScreen.onSurface(2520, 518)
            pass(2)
            assertEquals("the widest the game has room for", 2.45f, screen.width.toFloat() / screen.height, 0.02f)

            TouchSettings.setUiMode(context, UiMode.AUTO)
            VirtualPadMode.follow(context)
            gameScreen.onSurface(2520, 1080)
            pass(2)
            assertEquals("1466x628", screen.toString())
            assertEquals("the addon hears the pad's size, and that it is off again", listOf("1072x858", ""), listOf(told.first(), told.last()))
            told.clear()
        }
        unmockkObject(TouchAddonInstaller)
        TouchSettings.setVirtualPad(context, false)
    }

    @Test
    fun foldedWhileTheGameStarts() {
        launch()
        gameScreen.onSurface(2184, 1968)
        resize(waiting!!)
        windows.mapWindow(game!!)
        pass(10)
        assertEquals("1010x910", screen.toString())
    }
}
