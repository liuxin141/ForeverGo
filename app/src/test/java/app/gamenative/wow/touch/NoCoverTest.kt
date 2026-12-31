package app.gamenative.wow.touch

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.children
import app.gamenative.wow.debug.DebugTimeline
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.WindowManager
import com.winlator.xserver.XServer
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The addon's line is dark by itself: the app lays nothing over the game to hide it, on either way up, with or without Debug Log. */
@RunWith(RobolectricTestRunner::class)
class NoCoverTest {
    @After
    fun tearDown() {
        DebugTimeline.on = false
    }

    @Test
    fun nothingCoversTheGame() {
        for ((size, w, h) in listOf(Triple("1766x816", 3120, 1440), Triple("816x1766", 1440, 3120))) for (log in listOf(false, true)) for (fills in listOf(true, false)) {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            val host = FrameLayout(activity)
            val xServer = mockk<XServer>(relaxed = true)
            XServer::class.java.getField("screenInfo").apply { isAccessible = true }.set(xServer, ScreenInfo(size))
            XServer::class.java.getField("windowManager").apply { isAccessible = true }.set(xServer, mockk<WindowManager>(relaxed = true))
            every { xServer.renderer.isFullscreen } returns fills
            DebugTimeline.on = log
            WowTouchLayer.attach(host, xServer, mockk(relaxed = true), {}, {}, {}, {})
            shadowOf(Looper.getMainLooper()).idle()
            val layer = WowTouchLayer.root as ViewGroup
            layer.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            layer.layout(0, 0, w, h)

            assertTrue("the layer is there", layer.childCount > 1 && layer.height == h)
            assertEquals("$size log $log", emptyList<View>(), (sequenceOf(layer) + layer.children).filter { it.background != null || it.foreground != null }.toList())
            host.removeView(layer as View)
        }
    }
}
