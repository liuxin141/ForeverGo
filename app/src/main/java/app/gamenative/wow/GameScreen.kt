package app.gamenative.wow

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceHolder
import app.gamenative.BuildConfig
import app.gamenative.PluviaApp
import app.gamenative.R
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.ui.screen.wow.fitScreenSize
import app.gamenative.ui.screen.wow.largestScreenSize
import app.gamenative.wow.debug.DevLog
import app.gamenative.wow.touch.TouchAddonInstaller
import app.gamenative.wow.touch.TouchSession
import app.gamenative.wow.touch.VirtualPadLayout
import com.winlator.core.WineRegistryEditor
import com.winlator.xenvironment.components.BionicProgramLauncherComponent
import com.winlator.xserver.Window
import com.winlator.xserver.WindowManager
import com.winlator.xserver.XServer
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import timber.log.Timber

/** What to do next with the game's screen size, pure. Every call is on the main thread. */
class ScreenPlan(private val fitted: String, private val split: () -> Boolean = { false }, private val upright: () -> Boolean = { false }) {
    private var surface: Pair<Int, Int>? = null
    private var started = false
    private var failed: String? = null

    fun onSurface(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || surface == width to height) return
        surface = width to height
        failed = null
    }

    /** The game's window is there. True the first time. */
    fun onGameWindow(): Boolean = !started.also { started = true }

    /** The size for the surface so far, for a game that is about to start. */
    fun first(): String {
        val (width, h) = surface ?: return fitted
        // Over the Virtual pad the picture can be wider than the room the game started with: it gets the widest there is, with bars.
        val w = if (split()) minOf(width, (h * VirtualPadLayout.MAX_GAME_ASPECT).toInt()) else width
        val size = fitScreenSize(fitted, w, h)
        return if (h > w && upright()) size.split("x").reversed().joinToString("x") else size
    }

    fun onFailed(size: String) { failed = size }

    /** The player asks again, by the fishing mode's switch. */
    fun retry() { failed = null }

    /** The size to ask for, or null when [current] is right, the game isn't up yet, or that size was refused for this surface. */
    fun next(current: String): String? {
        if (!started) return null
        return first().takeIf { it != current && it != failed }
    }
}

/**
 * Keeps the game's screen in the shape of the phone's while it runs, on phones that fold, for [FishingMode] and [VirtualPadMode]. The client reads
 * the monitor's size once, at its start, and never draws past it; so Wine starts with room for every shape ([largestScreenSize]),
 * and a small Windows program gives the game's window the size that fits: at the start it waits for that window, later it runs after each fold. The picture,
 * touch and beacon follow the game's window (WindowManager.onScreenResized). When a size is refused the game keeps its last one,
 * with bars; an upright one also ends the fishing mode.
 */
class GameScreen internal constructor(
    private val context: Context,
    private val xServer: XServer,
    fitted: String,
    private val worker: Executor = background,
    // Tests put their own in place of the Windows program: the size and the seconds it may wait for the game, and its report.
    private val program: ((String, Int) -> String)? = null,
) : WindowManager.OnWindowModificationListener {
    private val main = Handler(Looper.getMainLooper())
    private val plan = ScreenPlan(fitted, { VirtualPadMode.on }) { FishingMode.on }
    // The size the addon knows: Settings.lua was written for the one of the launch.
    private var told = fitted
    private var running = false
    // The size asked for before the game is up, until its report is logged.
    private var early: String? = null
    private val step = Runnable { step() }
    // What the tests' program said.
    private var said: String? = null

    override fun onMapWindow(window: Window) = look(window)

    override fun onUpdateWindowGeometry(window: Window, resized: Boolean) = look(window)

    override fun onScreenResized(width: Int, height: Int) = gameUp()

    /** X thread. The game's window is a child of Wine's desktop, which is the root's, and fills it at first. */
    private fun look(window: Window) {
        val root = xServer.windowManager.rootWindow
        val desktop = window.parent ?: return
        if (!window.attributes.isMapped) return
        if (desktop === root) main.post { beforeGame() }
        if (desktop.parent === root && window.width >= root.width && window.height >= root.height) gameUp()
    }

    private fun gameUp() {
        main.post { if (plan.onGameWindow()) schedule(START_MS) }
    }

    internal fun onSurface(width: Int, height: Int) {
        plan.onSurface(width, height)
        schedule(SETTLE_MS)
    }

    private fun schedule(delay: Long) {
        main.removeCallbacks(step)
        main.postDelayed(step, delay)
    }

    /**
     * Wine's desktop is up, the game is not: the program is started now, as that takes seconds, and waits for the window by itself.
     * [step] looks at the result once the game is up, and asks again if it came to nothing.
     */
    private fun beforeGame() {
        if (early != null) return
        val size = plan.first()
        early = size
        worker.execute { runCatching { start(size, WAIT_S) }.onFailure { Timber.w(it, "Screen size $size not prepared") } }
    }

    private fun step() {
        if (running) return
        early?.takeIf { it.isNotEmpty() }?.let { size ->
            early = ""
            worker.execute { log("screen program $size at the start: ${report(size)}") }
        }
        val current = xServer.screenInfo.toString()
        val size = plan.next(current) ?: return tell(current)
        running = true
        worker.execute {
            val done = runCatching { ask(size) }.onFailure { Timber.w(it, "Screen size $size failed") }.getOrDefault(false)
            main.post {
                running = false
                log("screen $size ${if (done) "set" else "refused, stays ${xServer.screenInfo}"}")
                if (done) tell(size) else refused(size)
                // The phone may have been folded again meanwhile.
                schedule(SETTLE_MS)
            }
        }
    }

    /** An upright phone with a game that isn't is no use: back to landscape, where the game still is. */
    private fun refused(size: String) {
        plan.onFailed(size)
        if (!FishingMode.on || !upright(size)) return
        FishingMode.set(false)
        SnackbarManager.show(context.getString(R.string.fw_fishing_mode_refused))
    }

    /** The addon takes [size] over, with that screen's measures. */
    private fun tell(size: String) {
        if (size == told || size != plan.first()) return
        told = size
        val pad = if (VirtualPadMode.on) size else ""
        worker.execute {
            TouchAddonInstaller.screenChanged(context, pad)
            main.post { TouchSession.screenChanged() }
        }
    }

    private fun ask(size: String): Boolean {
        val output = start(size)
        val until = SystemClock.uptimeMillis() + FOLLOW_MS
        var said = report(size)
        while (xServer.screenInfo.toString() != size && !failed(said) && SystemClock.uptimeMillis() < until) {
            Thread.sleep(100)
            said = report(size)
        }
        log("screen program $size: $said${if (said == NO_REPORT) ", Wine said: ${output.trim().takeLast(300)}" else ""}")
        val current = xServer.screenInfo.toString()
        // Wine may have taken it and only the game not: its monitor goes back to what the game shows.
        if (current != size) start(current)

        return current == size
    }

    /** What the program wrote about [size] so far, on one line. */
    private fun report(size: String) = said ?: runCatching { File(folder(), "$size.txt").readText().trim().replace("\n", "; ") }.getOrDefault("").ifEmpty { NO_REPORT }

    private fun failed(report: String) = report.substringAfterLast("exit ", "0") != "0"

    private fun folder() = launcher()?.container?.rootDir?.let { File(it, ".wine/drive_c/$FOLDER") }

    private fun launcher() = PluviaApp.xEnvironment?.getComponent(BionicProgramLauncherComponent::class.java)

    /** Runs the program on the game's own desktop, like taskkill in GameCloser. Wine's explorer doesn't wait for it to end. */
    private fun start(size: String, wait: Int = 0): String {
        program?.let { said = it(size, wait); return "" }
        val launcher = launcher() ?: return ""
        val folder = folder()?.apply { mkdirs() } ?: return ""
        // The last one's.
        File(folder, "$size.txt").delete()
        context.assets.open(ASSET).use { input -> File(folder, ASSET).outputStream().use { input.copyTo(it) } }
        val sizes = size.replace('x', ' ') + if (wait > 0) " $wait" else ""

        return launcher.execShellCommand("wine explorer.exe /desktop=shell C:/$FOLDER/$ASSET $sizes", true, null, null, TIMEOUT_S)
    }

    private fun log(text: String) {
        Timber.i(text)
        if (BuildConfig.DEV) DevLog.session(text)
    }

    companion object {
        private const val ASSET = "wow-screen-size.exe"
        private const val FOLDER = "wow-session"
        private const val NO_REPORT = "no report"
        private const val START_MS = 4000L
        private const val SETTLE_MS = 700L
        private const val TIMEOUT_S = 15
        private const val WAIT_S = 120
        private const val FOLLOW_MS = 5000L
        private val background by lazy { Executors.newSingleThreadExecutor { Thread(it, "GameScreen").apply { isDaemon = true } } }
        private var current: GameScreen? = null

        fun canResize(context: Context) = runCatching { context.assets.open(ASSET).use { it.read() >= 0 } }.getOrDefault(false)

        /** Phones with a hinge, and a game with room for the fishing mode or the Virtual pad. Everything else keeps the size of its launch, as before. */
        fun follows(context: Context) = FishingMode.ready || VirtualPadMode.ready || Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE) && canResize(context)

        /** The size Wine and the X server start with. Upright needs the height a landscape screen has as its width. */
        fun startSize(context: Context, fitted: String): String {
            if (!follows(context)) return fitted
            val largest = largestScreenSize(fitted)
            return if (FishingMode.ready) largest.substringBefore('x').let { "${it}x$it" } else largest
        }

        /** The game draws an upright screen now. */
        val upright get() = current?.xServer?.screenInfo?.let { upright(it.toString()) } == true

        private fun upright(size: String) = size.split("x").let { (width, height) -> height.toInt() > width.toInt() }

        /** The fishing mode changed. A phone held upright already brings no new surface for it. */
        fun check() {
            current?.run {
                plan.retry()
                schedule(SETTLE_MS)
            }
        }

        /** Before Wine starts: the size asked for in the last run must not be this one's. */
        fun forget(context: Context, userReg: File) {
            if (follows(context) && userReg.isFile) WineRegistryEditor(userReg).use { it.removeValue("Software\\Wine\\Explorer\\Desktops", "Default") }
        }

        /** Main thread. [holder] is the view the game is drawn in; the activity can bring a new one for a game that runs already. */
        fun attach(context: Context, xServer: XServer, fitted: String, holder: SurfaceHolder) {
            if (!follows(context)) return
            xServer.windowManager.setScreenFollowsGame(true)
            val screen = current?.takeIf { it.xServer === xServer }
                ?: GameScreen(context.applicationContext, xServer, fitted).also { xServer.windowManager.addOnWindowModificationListener(it) }
            current = screen
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = Unit
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = screen.onSurface(width, height)
                override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
            })
        }
    }
}
