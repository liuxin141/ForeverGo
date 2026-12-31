package com.winlator.xserver

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresentWithoutVortekTest {
    // By source: using the Vortek class at all loads libvortekrenderer.so, which crashes Android 17 phones with BTI.
    @Test
    fun presentingAWindowDoesNotLoadVortek() {
        val source = File("src/main/java/com/winlator/xserver/extensions/PresentExtension.java").readText()
        assertFalse(source.contains("Vortek"))
        assertTrue(source.contains("queueEvent(oldTexture::destroy)"))
    }
}
