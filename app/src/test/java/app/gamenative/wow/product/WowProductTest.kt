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
    fun exeNamePrefersTheArm64ClientOnEveryRegion() {
        val root = Files.createTempDirectory("product").toFile()
        val dir = File(root, WowProduct.FOREVER.flavorDir).apply { mkdirs() }
        File(dir, "Wow-arm64.exe").writeText("arm")
        File(dir, "Wow.exe").writeText("x64")
        // No .build.info yet: the ARM64 client wins.
        assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        File(root, ".build.info").writeText(
            "Branch!STRING:0|Active!DEC:1|Tags!STRING:0|Product!STRING:0\n" +
                "us|1|Windows arm64 US? acct-USA? geoip-US? enUS|wowf\n",
        )
        assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        // Even an older CN install tagged x86_64 launches its ARM64 client when both are present.
        File(root, ".build.info").writeText(
            "Branch!STRING:0|Active!DEC:1|Tags!STRING:0|Product!STRING:0\n" +
                "cn|1|Windows x86_64 CN? acct-CHN? geoip-CN? zhCN|wowf\n",
        )
        assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        // Only x86_64 left: fall back to it rather than refusing to launch.
        File(dir, "Wow-arm64.exe").delete()
        assertEquals("Wow.exe", WowProduct.FOREVER.exeName(root))
        File(dir, "Wow.exe").delete()
        assertNull(WowProduct.FOREVER.exeName(root))
    }

    @Test
    fun hasArmExe_detectsMissingArmBinaryWhenOnlyX64Exists() {
        val root = Files.createTempDirectory("product").toFile()
        val dir = File(root, WowProduct.FOREVER.flavorDir).apply { mkdirs() }
        assertNull(WowProduct.FOREVER.exeName(root))
        assertEquals(false, WowProduct.FOREVER.hasArmExe(root))

        File(dir, "Wow.exe").writeText("x64")
        assertEquals("Wow.exe", WowProduct.FOREVER.exeName(root))
        assertEquals(false, WowProduct.FOREVER.hasArmExe(root))

        File(dir, "Wow-ARM64.exe").writeText("arm")
        assertEquals("Wow-ARM64.exe", WowProduct.FOREVER.exeName(root))
        assertEquals(true, WowProduct.FOREVER.hasArmExe(root))
    }

    /**
     * A folder installed for the US and then switched to China still says `us` in `.build.info`: the install's Branch
     * is not rewritten by a region change. All regions now use the ARM64 client, so a bundled ARM64 binary is always
     * preferred over a leftover x86_64 one, regardless of the saved region.
     */
    @Test
    fun aFolderSwitchedToChinaUsesItsBundledArmClient() {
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
            assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
            File(dir, "Wow.exe").writeText("x64")
            assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))

            GameRegions.chosen = GameRegion.US
            assertEquals("Wow-arm64.exe", WowProduct.FOREVER.exeName(root))
        } finally {
            GameRegions.chosen = null
            GameRegions.chosenByPlayer = false
        }
    }
}
