package app.gamenative.wow.debug

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RendererSwitchesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun everySwitchIsOffUntilItIsSet() {
        assertTrue(RendererSwitches.load(context).values.all { it == "off" })

        RendererSwitches.save(context, mapOf("renderer_game_size" to "on", "debug_log" to "on"))
        assertTrue(RendererSwitches.Choice(RendererSwitches.load(context)).isOn("renderer_game_size"))
        assertEquals("off", RendererSwitches.load(context)["refresh_vote"])
        assertFalse("debug_log" in RendererSwitches.load(context))
    }

    @Test
    fun aValueThisBuildDoesNotOfferCountsAsOff() {
        context.getSharedPreferences("renderer_switches", Context.MODE_PRIVATE).edit().putString("renderer_game_size", "maybe").commit()
        assertEquals("off", RendererSwitches.load(context)["renderer_game_size"])
    }
}
