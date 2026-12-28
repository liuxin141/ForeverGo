package app.gamenative.wow.product

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WowProductTest {

    @Test
    fun fromCodeKnownProducts() {
        assertEquals(WowProduct.FOREVER, WowProduct.fromCode("wowf"))
        assertEquals(WowProduct.BETA, WowProduct.fromCode("wow_classic_beta"))
    }

    @Test
    fun fromCodeUnknownOrNull() {
        assertNull(WowProduct.fromCode("nope"))
        assertNull(WowProduct.fromCode(null))
    }

    @Test
    fun flavorDirsAndExes() {
        assertEquals("_forever_", WowProduct.FOREVER.flavorDir)
        assertEquals("Wow-arm64.exe", WowProduct.FOREVER.armExe)
        assertEquals("_classic_beta_", WowProduct.BETA.flavorDir)
        assertEquals("WowB-ARM64.exe", WowProduct.BETA.armExe)
    }

    @Test
    fun exeNameFollowsTheInstalledRegion() {
        val root = Files.createTempDirectory("product").toFile()
        val dir = File(root, WowProduct.FOREVER.flavorDir).apply { mkdirs() }
        File(dir, "Wow-arm64.exe").writeText("arm")
        File(dir, "Wow.exe").writeText("x64")
        // No .build.info yet: the ARM64 client wins as before.
        assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        // A folder switched from the US to China holds both clients; the region decides which one launches.
        File(root, ".build.info").writeText(
            "Branch!STRING:0|Active!DEC:1|Tags!STRING:0|Product!STRING:0\n" +
                "us|1|Windows arm64 US? acct-USA? geoip-US? enUS|wowf\n",
        )
        assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        File(root, ".build.info").writeText(
            "Branch!STRING:0|Active!DEC:1|Tags!STRING:0|Product!STRING:0\n" +
                "cn|1|Windows x86_64 CN? acct-CHN? geoip-CN? zhCN|wowf\n",
        )
        assertEquals("Wow.exe", WowProduct.FOREVER.exeName(root))
        // China's install normally has only the x64 client.
        File(dir, "Wow-arm64.exe").delete()
        assertEquals("Wow.exe", WowProduct.FOREVER.exeName(root))
        File(dir, "Wow.exe").delete()
        assertNull(WowProduct.FOREVER.exeName(root))
    }

    /**
     * A folder installed for the US and then switched to China still says `us` in `.build.info`: the install's Branch
     * is not rewritten by a region change. Launching its ARM64 client made China's servers drop the realm join with
     * wow51900243, so the player's own choice has to win, and a leftover ARM64 binary must not be picked at all.
     */
    @Test
    fun aFolderSwitchedToChinaNeverLaunchesItsLeftoverArmClient() {
        val root = Files.createTempDirectory("product").toFile()
        val dir = File(root, WowProduct.FOREVER.flavorDir).apply { mkdirs() }
        File(dir, "Wow-arm64.exe").writeText("arm")
        File(root, ".build.info").writeText(
            "Branch!STRING:0|Active!DEC:1|Tags!STRING:0|Product!STRING:0\n" +
                "us|1|Windows arm64 US? acct-USA? geoip-US? enUS|wowf\n",
        )
        try {
            GameRegions.chosen = GameRegion.CN
            GameRegions.chosenByPlayer = true
            // Only the ARM64 client is there: China has nothing to run, so the caller downloads the x64 one.
            assertNull(WowProduct.FOREVER.exeName(root))
            File(dir, "Wow.exe").writeText("x64")
            assertEquals("Wow.exe", WowProduct.FOREVER.exeName(root))

            // A player who really picked the US keeps its ARM64 client.
            GameRegions.chosen = GameRegion.US
            assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        } finally {
            GameRegions.chosen = null
            GameRegions.chosenByPlayer = false
        }
    }
}
