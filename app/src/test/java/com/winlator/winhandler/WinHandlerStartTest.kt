package com.winlator.winhandler

import androidx.test.core.app.ApplicationProvider
import app.gamenative.ui.screen.xserver.WinHandlerReleaseTest
import com.winlator.inputcontrols.ControllerManager
import com.winlator.widget.XServerRendererView
import java.net.InetAddress
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(instrumentedPackages = ["com.winlator.winhandler"], shadows = [WinHandlerReleaseTest.NoNativeLibrary::class])
class WinHandlerStartTest {
    private fun WinHandler.field(name: String) = WinHandler::class.java.getDeclaredField(name).apply { isAccessible = true }.get(this)

    @Test
    fun `a phone that cannot look up its own name still gets its controller files`() {
        val view = mock<XServerRendererView> { on { context } doReturn ApplicationProvider.getApplicationContext() }
        ControllerManager.getInstance().init(ApplicationProvider.getApplicationContext())
        val handler = WinHandler(mock(), view)

        try {
            mockStatic(InetAddress::class.java, CALLS_REAL_METHODS).use { net ->
                net.`when`<InetAddress> { InetAddress.getLocalHost() }.thenThrow(UnknownHostException("no such name"))
                handler.start()
            }

            assertNotNull(handler.field("gamepadBuffer"))
            (handler.field("extraGamepadBuffers") as Array<*>).forEach { assertNotNull(it) }
            assertEquals("127.0.0.1", (handler.field("localhost") as InetAddress).hostAddress)
        } finally {
            handler.stop()
        }
    }
}
