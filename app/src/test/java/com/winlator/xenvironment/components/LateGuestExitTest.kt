package com.winlator.xenvironment.components

import app.gamenative.PluviaApp
import com.winlator.xenvironment.XEnvironment
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LateGuestExitTest {
    private val exits = mutableListOf<Int>()
    private val launcher = BionicProgramLauncherComponent(mockk(), null).apply {
        XEnvironment(mockk(), mockk()).addComponent(this)
        setTerminationCallback { exits += it }
    }

    private fun field(name: String) = BionicProgramLauncherComponent::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Before
    fun secondGameRuns() {
        field("launches").setInt(null, 2)
        field("pid").setInt(null, 4242)
        PluviaApp.keepAlive = true
    }

    @After
    fun tearDown() {
        field("launches").setInt(null, 0)
        field("pid").setInt(null, -1)
        PluviaApp.keepAlive = false
    }

    @Test
    fun theLastGamesLateEndLeavesTheNewGameAlone() {
        launcher.guestExited(1, 137)

        assertEquals("the new game can still be stopped", 4242, field("pid").getInt(null))
        assertTrue("and still counts as running, so its exit lets it save", PluviaApp.keepAlive)
        assertEquals(emptyList<Int>(), exits)
    }

    @Test
    fun theGamesOwnEndIsHandled() {
        launcher.guestExited(2, 0)

        assertEquals(-1, field("pid").getInt(null))
        assertFalse(PluviaApp.keepAlive)
        assertEquals(listOf(0), exits)
    }
}
