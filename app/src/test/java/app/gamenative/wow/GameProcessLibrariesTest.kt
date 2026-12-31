package app.gamenative.wow

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GameProcessLibrariesTest {
    private val libraries = File("src/main/jniLibs/arm64-v8a")

    // Inside the game libandroid.so does not load on some Samsung and Xiaomi phones: its dependencies bind to the Wine image's libraries.
    @Test fun librariesLoadedIntoTheGameDoNotNeedLibandroid() {
        listOf("gamenative_dns_v4mapped", "lsfg-vk-layer", "evshim", "gnoverlay", "signalrecorder", "kgslshim", "vkdump").forEach {
            assertFalse(it, read("lib$it.so").contains("libandroid.so"))
        }
    }

    // Wine's dnsapi calls these two without a check when its own libandroid.so did not load.
    @Test fun dnsLibraryOffersAndroidsResolverCalls() {
        val dns = read("libgamenative_dns_v4mapped.so")
        listOf("android_res_nquery", "android_res_nresult", "libnetd_client.so", "resNetworkQuery", "resNetworkResult").forEach {
            assertTrue(it, dns.contains("\u0000$it\u0000"))
        }
    }

    private fun read(name: String) = File(libraries, name).readText(Charsets.ISO_8859_1)
}
