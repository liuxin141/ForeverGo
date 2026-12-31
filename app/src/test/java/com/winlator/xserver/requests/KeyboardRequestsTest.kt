package com.winlator.xserver.requests

import com.winlator.xconnector.XInputStream
import com.winlator.xconnector.XOutputStream
import com.winlator.xserver.Keyboard
import com.winlator.xserver.XClient
import com.winlator.xserver.XKeycode
import com.winlator.xserver.XServer
import com.winlator.xserver.errors.BadValue
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.ByteBuffer

/** Reply layouts are those of the X protocol's appendix B, GetKeyboardMapping and GetModifierMapping. */
@RunWith(RobolectricTestRunner::class)
class KeyboardRequestsTest {
    private val xServer = mockk<XServer>(relaxed = true)
    private val keyboard = Keyboard.createKeyboard(xServer)
    private val client = mockk<XClient>(relaxed = true) { every { sequenceNumber } returns SEQUENCE }

    init {
        // mockk skips constructors, so the final fields the requests read are still null
        XServer::class.java.getField("keyboard").apply { isAccessible = true }.set(xServer, keyboard)
        XClient::class.java.getField("xServer").apply { isAccessible = true }.set(client, xServer)
    }

    /** The bytes a request sends. The real stream only gives them to a native socket. */
    private fun reply(request: (XOutputStream) -> Unit): ByteBuffer {
        val sent = ByteBuffer.allocate(4096)
        val output = mockk<XOutputStream>(relaxed = true) {
            every { writeByte(any()) } answers { sent.put(firstArg<Byte>()) }
            every { writeShort(any()) } answers { sent.putShort(firstArg<Short>()) }
            every { writeInt(any()) } answers { sent.putInt(firstArg<Int>()) }
            every { writePad(any()) } answers { sent.put(ByteArray(firstArg<Int>())) }
        }
        request(output)
        return sent.flip() as ByteBuffer
    }

    private fun keyboardMapping(first: Int, count: Int) = reply { output ->
        val input = mockk<XInputStream>(relaxed = true) { every { readUnsignedByte() } returnsMany listOf(first, count) }
        KeyboardRequests.getKeyboardMapping(client, input, output)
    }

    /** Checks the header, and that as many bytes follow it as it says. Returns the per-key count from byte 1. */
    private fun checkHeader(reply: ByteBuffer): Int {
        assertEquals("a reply", 1, reply.get(0).toInt())
        assertEquals(SEQUENCE, reply.getShort(2))
        assertEquals("bytes sent", HEADER + 4 * reply.getInt(4), reply.limit())
        return reply.get(1).toInt()
    }

    private fun keysym(reply: ByteBuffer, index: Int) = reply.getInt(HEADER + 4 * index)

    @Test
    fun theWholeKeyTableHasTwoSymbolsForEachKey() {
        keyboard.setKeysyms(255.toByte(), 0x0100043F, 0x0100041F)

        val reply = keyboardMapping(8, 248)

        assertEquals(2, checkHeader(reply))
        assertEquals("reply length", 248 * 2, reply.getInt(4))
        val a = (XKeycode.KEY_A.id - 8) * 2
        assertEquals('a'.code, keysym(reply, a))
        assertEquals('A'.code, keysym(reply, a + 1))
        assertEquals("last key", 0x0100043F, keysym(reply, 247 * 2))
        assertEquals("last key with Shift", 0x0100041F, keysym(reply, 247 * 2 + 1))
    }

    @Test
    fun aPartOfTheKeyTableStartsAtTheKeyAskedFor() {
        val reply = keyboardMapping(XKeycode.KEY_1.id.toInt(), 2)

        assertEquals(2, checkHeader(reply))
        assertEquals(listOf('1', '!', '2', '@').map { it.code }, List(reply.getInt(4)) { keysym(reply, it) })
    }

    @Test
    fun keysOutsideTheTableAreAValueError() {
        assertThrows(BadValue::class.java) { keyboardMapping(7, 1) }
        assertThrows(BadValue::class.java) { keyboardMapping(9, 248) }
        assertThrows(BadValue::class.java) { keyboardMapping(255, 2) }
    }

    @Test
    fun theModifierTableNamesTheKeysBehindEachStateBit() {
        val reply = reply { KeyboardRequests.getModifierMapping(client, mockk(), it) }

        val perModifier = checkHeader(reply)
        assertEquals("reply length", 2 * perModifier, reply.getInt(4))
        val rows = List(8) { row -> List(perModifier) { reply.get(HEADER + row * perModifier + it) }.filter { it != 0.toByte() } }
        assertEquals(listOf(XKeycode.KEY_CAPS_LOCK.id), rows[1])
        assertEquals(listOf(XKeycode.KEY_NUM_LOCK.id), rows[4])
        rows.forEachIndexed { row, keys -> keys.forEach { assertEquals("key $it", 1 shl row, Keyboard.getModifierFlag(it)) } }
        val modifiers = (8..127).map { it.toByte() }.filter { Keyboard.isModifier(it) }
        assertEquals(modifiers.toSet(), rows.flatten().toSet())
    }

    /** With Num Lock on, X takes the second symbol of a number pad key, so it has to be the digit too. */
    @Test
    fun theNumberPadGivesDigitsWithNumLockOnAndOff() {
        val pad = listOf("KEY_KP_0", "KEY_KP_1", "KEY_KP_2", "KEY_KP_3", "KEY_KP_4", "KEY_KP_5", "KEY_KP_6", "KEY_KP_7", "KEY_KP_8", "KEY_KP_9")
        pad.forEachIndexed { digit, name ->
            val reply = keyboardMapping(XKeycode.valueOf(name).id.toInt(), 1)
            assertEquals(name, listOf(XK_KP_0 + digit, XK_KP_0 + digit), listOf(keysym(reply, 0), keysym(reply, 1)))
        }
    }

    private companion object {
        const val HEADER = 32
        const val XK_KP_0 = 0xFFB0
        const val SEQUENCE: Short = 0x1234
    }
}
