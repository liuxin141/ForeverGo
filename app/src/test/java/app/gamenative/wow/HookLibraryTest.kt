package app.gamenative.wow

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HookLibraryTest {
    private val library = File("src/modern/jniLibs/arm64-v8a/libhook_impl.so").readBytes()

    // The third one looked up linker functions as the library loaded, which crashes Android 17 phones with BTI.
    @Test fun onlyTheTwoRuntimeConstructorsRunWhenItLoads() {
        assertEquals(2 * Long.SIZE_BYTES.toLong(), dynamicValue(DT_INIT_ARRAYSZ))
    }

    @Test fun bothHooksAreThereAndCheckTheLinkerFunctionsFirst() {
        val text = library.toString(Charsets.ISO_8859_1)
        listOf("hook_android_dlopen_ext", "hook_android_load_sphal_library", "hook_android_dlopen_ext: hook failed: linkernsbypass failed to load!").forEach {
            assertTrue(it, text.contains("\u0000$it\u0000"))
        }
    }

    private fun dynamicValue(tag: Long): Long? {
        val elf = ByteBuffer.wrap(library).order(ByteOrder.LITTLE_ENDIAN)
        val headers = elf.getLong(0x20).toInt()
        val dynamic = (0 until elf.getShort(0x38)).map { headers + it * 0x38 }.first { elf.getInt(it) == PT_DYNAMIC }
        val start = elf.getLong(dynamic + 0x08).toInt()
        val end = start + elf.getLong(dynamic + 0x20).toInt()
        return (start until end step 16).firstOrNull { elf.getLong(it) == tag }?.let { elf.getLong(it + 8) }
    }

    private companion object {
        const val PT_DYNAMIC = 2
        const val DT_INIT_ARRAYSZ = 27L
    }
}
