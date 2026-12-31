package app.gamenative.wow.ui.addons

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.gamenative.wow.addons.AddonDb
import app.gamenative.wow.product.GameVersion
import app.gamenative.wow.ui.theme.ForeverGoTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Addon folders changed outside the app: the Addons screen follows the folder, not the list it read at the app's start. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xhdpi")
class AddonsReloadTest {
    @get:Rule(order = 0)
    val temp = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var addonsDir: File
    private lateinit var controller: AddonsController

    @Before
    fun setUp() {
        addonsDir = temp.newFolder("Interface", "AddOns")
        addon("Stays")
        addon("Gone")
        val context: Context = ApplicationProvider.getApplicationContext()
        controller = AddonsController(addonsDir, GameVersion.FOREVER, scope, context, emptyList())
        controller.refreshInstalled()
        waitForNames("Gone", "Stays")
    }

    @After
    fun tearDown() = scope.cancel()

    private fun addon(name: String) = File(addonsDir, name).apply { mkdirs() }.resolve("$name.toc").writeText("## Interface: 16001\n## Title: $name\n")

    private fun waitForNames(vararg names: String) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        controller.installed?.map { it.remote.name }?.sorted() == names.toList() && !controller.reading
    }

    private fun open() = rule.setContent { ForeverGoTheme { AddonsScreen(controller, onBack = {}) } }

    @Test
    fun openingTheScreenDropsAnAddonWhoseFolderIsGone() {
        File(addonsDir, "Gone").deleteRecursively()
        open()
        waitForNames("Stays")
        rule.onAllNodesWithText("Gone").assertCountEquals(0)
        assertEquals(listOf("Stays"), AddonDb.forAddonsDir(addonsDir).load().map { it.name })
        assertTrue(File(addonsDir, "Stays/Stays.toc").isFile)
    }

    @Test
    fun comingBackToTheAppReadsTheFolderAgain() {
        open()
        waitForNames("Gone", "Stays")
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        File(addonsDir, "Gone").deleteRecursively()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitForNames("Stays")
    }

    @Test
    fun reloadReadsTheFolderAgainHoweverOftenItIsTapped() {
        open()
        waitForNames("Gone", "Stays")
        File(addonsDir, "Gone").deleteRecursively()
        addon("Added")
        repeat(5) { rule.onNodeWithContentDescription("Reload").performClick() }
        waitForNames("Added", "Stays")
        rule.onAllNodesWithText("Gone").assertCountEquals(0)
    }

    @Test
    fun reloadStandsBesideThePlus() = besideThePlus()

    @Test
    @Config(qualifiers = "w384dp-h832dp-port-xhdpi")
    fun reloadStandsBesideThePlusOnANarrowScreen() = besideThePlus()

    private fun besideThePlus() {
        open()
        val reload = rule.onNodeWithContentDescription("Reload", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val plus = rule.onNodeWithContentDescription("Add addon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(plus.top.value, reload.top.value, 0.5f)
        assertEquals((plus.right - plus.left).value, (reload.right - reload.left).value, 0.5f)
        assertTrue("$reload $plus", (plus.left - reload.left).value in 48f..60f)
    }
}
