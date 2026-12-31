package com.winlator.xserver

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeyboardLockTest {
    private val keyboard = Keyboard.createKeyboard(mockk(relaxed = true))
    private val state get() = keyboard.modifiersMask.bits

    private fun press(key: XKeycode) = keyboard.setKeyPress(key.id, 0)

    private fun release(key: XKeycode) = keyboard.setKeyRelease(key.id)

    private fun checkLock(key: XKeycode, bit: Long) {
        press(key)
        release(key)
        assertEquals("$key stays on after release", bit, state)

        press(XKeycode.KEY_F)
        release(XKeycode.KEY_F)
        assertEquals("$key stays on through other keys", bit, state)

        press(key)
        assertEquals("$key goes off at the next press", 0, state)
        release(key)
        assertEquals("$key stays off after release", 0, state)
    }

    @Test
    fun capsLockStaysOnUntilTheNextPress() = checkLock(XKeycode.KEY_CAPS_LOCK, 2)

    @Test
    fun numLockStaysOnUntilTheNextPress() = checkLock(XKeycode.KEY_NUM_LOCK, 16)

    @Test
    fun aHeldLockKeyThatRepeatsChangesOnce() {
        repeat(4) { press(XKeycode.KEY_CAPS_LOCK) }
        release(XKeycode.KEY_CAPS_LOCK)

        assertEquals(2, state)
    }

    @Test
    fun shiftCtrlAndAltStillEndOnRelease() {
        press(XKeycode.KEY_NUM_LOCK)
        release(XKeycode.KEY_NUM_LOCK)
        val held = listOf(XKeycode.KEY_SHIFT_L, XKeycode.KEY_CTRL_L, XKeycode.KEY_ALT_L)

        held.forEach { press(it) }
        assertEquals(1L or 4 or 8 or 16, state)

        held.forEach { release(it) }
        assertEquals(16, state)
    }
}
