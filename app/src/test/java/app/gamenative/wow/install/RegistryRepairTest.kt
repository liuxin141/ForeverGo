package app.gamenative.wow.install

import com.winlator.core.WineRegistryEditor
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RegistryRepairTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var wine: File
    private lateinit var fresh: File
    private val names = listOf("system.reg", "user.reg", "userdef.reg")

    private fun registry(value: String) =
        "WINE REGISTRY Version 2\n;; All keys relative to \\\\User\\\\S-1-5-21\n\n#arch=win64\n\n[Software\\\\Wine] 1733000000\n#time=1db\n\"Mine\"=\"$value\"\n"

    @Before
    fun setUp() {
        wine = tmp.newFolder("wine")
        fresh = tmp.newFolder("fresh")
        names.forEach {
            File(wine, it).writeText(registry("player"))
            File(fresh, it).writeText(registry("fresh"))
        }
    }

    private fun repair(template: () -> File? = { fresh }) = RegistryRepair.plan(wine, template).also { RegistryRepair.replace(wine, it) }

    @Test
    fun aHealthyRegistryIsLeftAlone() {
        assertTrue(repair { error("Not needed") }.isEmpty())
        assertEquals(names, wine.list()!!.sorted())
    }

    @Test
    fun everyKindOfDamageIsRepairedFromTheCopyAndTheBrokenFileStays() {
        val whole = registry("player").toByteArray()
        listOf(ByteArray(0), ByteArray(4096), whole.copyOf(whole.size - 9), whole.copyOf(whole.size + 100)).forEachIndexed { i, broken ->
            RegistryRepair.keep(wine)
            File(wine, "user.reg").writeBytes(broken)

            assertEquals(listOf("user.reg"), repair { error("Not needed") }.map { it.name })

            assertArrayEquals(whole, File(wine, "user.reg").readBytes())
            assertArrayEquals(broken, File(wine, "user.reg.damaged" + if (i == 0) "" else "-${i + 1}").readBytes())
        }
    }

    @Test
    fun theSameDamageIsSetAsideOnce() {
        RegistryRepair.keep(wine)
        repeat(2) {
            File(wine, "system.reg").writeBytes(ByteArray(64))
            repair()
        }
        assertEquals(1, wine.list()!!.count { RegistryRepair.DAMAGED in it })
    }

    @Test
    fun withoutACopyOnlyAFileWithoutAHeaderIsReplaced() {
        File(wine, "system.reg").writeBytes(ByteArray(64))
        val cut = registry("player").dropLast(5)
        File(wine, "user.reg").writeText(cut)

        assertEquals(listOf("system.reg" to false), repair().map { it.name to it.fromCopy })

        assertEquals(registry("fresh"), File(wine, "system.reg").readText())
        assertEquals(cut, File(wine, "user.reg").readText())
    }

    @Test
    fun withNothingToRepairFromNothingChanges() {
        File(wine, "system.reg").writeBytes(ByteArray(64))
        File(fresh, "system.reg").writeText("")

        assertTrue(repair().isEmpty())
        assertTrue(repair { null }.isEmpty())
        assertArrayEquals(ByteArray(64), File(wine, "system.reg").readBytes())
        assertEquals(names, wine.list()!!.sorted())
    }

    @Test
    fun aDamagedRegistryNeverReplacesTheCopy() {
        assertTrue(RegistryRepair.keep(wine))
        assertFalse(RegistryRepair.keep(wine))
        val copy = File(wine, RegistryRepair.COPY).readBytes()

        File(wine, "user.reg").writeText("")
        assertFalse(RegistryRepair.keep(wine))
        assertArrayEquals(copy, File(wine, RegistryRepair.COPY).readBytes())
    }

    @Test
    fun aDamagedCopyIsNotUsed() {
        RegistryRepair.keep(wine)
        val copy = File(wine, RegistryRepair.COPY)
        copy.writeBytes(copy.readBytes().also { it[60] = (it[60] + 1).toByte() })
        File(wine, "user.reg").writeText("")

        assertEquals(listOf(false), repair().map { it.fromCopy })
    }

    @Test
    fun theOneTimeSignInIsNotInTheCopy() {
        val signIn = "\n[Software\\\\Blizzard Entertainment\\\\Battle.net\\\\Launch Options\\\\WoW] 1\n\"WEB_TOKEN\"=hex:01,\\\n  02\n"
        val identity = "\n[Software\\\\Blizzard Entertainment\\\\Battle.net\\\\Identity] 1\n\"Identity\"=hex:03\n"
        listOf(signIn + identity, identity + signIn).forEach {
            File(wine, "user.reg").writeText(registry("player") + it)
            RegistryRepair.keep(wine)
            File(wine, "user.reg").writeText("")
            repair()

            val back = File(wine, "user.reg").readText()
            assertFalse("WEB_TOKEN" in back)
            assertTrue("\"Identity\"=hex:03" in back && back.startsWith(registry("player")))
        }
    }

    /** Otherwise a file the app has just edited would count as damaged at the next start. */
    @Test
    fun aFileTheAppEditedIsStillWhole() {
        val file = File(wine, "user.reg")
        WineRegistryEditor(file).use {
            it.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse")
            it.setStringValue("Software\\Wine", "Mine", "x")
            it.setStringValues("Software\\New\\Fonts", arrayOf("Arial", "arial.ttf"), arrayOf("Impact", "impact.ttf"))
            it.setHexValue("Control Panel\\Desktop\\WindowMetrics", "CaptionFont", ByteArray(92))
            it.removeValue("Software\\Wine", "Mine")
            it.removeKey("Software\\New\\Fonts")
        }
        assertTrue(RegistryRepair.isWhole(file.readBytes()))

        WineRegistryEditor(file).use { it.removeKey("Control Panel\\Desktop\\WindowMetrics") }
        assertTrue(RegistryRepair.isWhole(file.readBytes()))
    }
}
