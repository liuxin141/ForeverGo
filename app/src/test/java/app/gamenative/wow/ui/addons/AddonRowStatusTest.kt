package app.gamenative.wow.ui.addons

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.gamenative.wow.addons.AddonAutoUpdate
import app.gamenative.wow.addons.AddonFlavor
import app.gamenative.wow.addons.AddonListing
import app.gamenative.wow.addons.AddonDb
import app.gamenative.wow.addons.InstalledAddon
import app.gamenative.wow.addons.SourceRef
import app.gamenative.wow.addons.TestZips
import app.gamenative.wow.addons.provider.AddonProvider
import app.gamenative.wow.addons.provider.Fixtures
import app.gamenative.wow.addons.provider.Fixtures.base
import app.gamenative.wow.addons.provider.RemoteAddon
import app.gamenative.wow.addons.provider.RemoteFile
import app.gamenative.wow.product.GameVersion
import app.gamenative.wow.ui.theme.ForeverGoTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** An addon's own row says how its update goes: available, running, updated or failed and why. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xhdpi")
class AddonRowStatusTest {
    @get:Rule(order = 0)
    val temp = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Dispatchers.Main)
    private val server = MockWebServer()
    private val names = listOf("Alpha", "Beta")

    /** Downloads that wait until the test lets them go, and ones the server refuses. */
    private val held = mutableMapOf<String, CountDownLatch>()
    private val refused = mutableSetOf<String>()
    private var gameRunning = false
    private lateinit var addonsDir: File
    private lateinit var controller: AddonsController

    private inner class Site : AddonProvider {
        override val id = "github"
        override val enabled = true
        private val all get() = names.map { remote(it, mapOf(AddonFlavor.MAIN to RemoteFile("2", "v2", "${server.base()}/$it.zip", emptyList()))) }

        override suspend fun search(query: String, page: Int) = all
        override suspend fun popular(page: Int) = all
        override suspend fun get(projectId: String) = all.firstOrNull { it.projectId == projectId }
        override suspend fun getMany(ids: List<String>) = all.filter { it.projectId in ids }
    }

    @Before
    fun setUp() {
        server.dispatcher = Fixtures.dispatcher { request ->
            val name = request.url.encodedPath.removePrefix("/").removeSuffix(".zip")
            held[name]?.await(10, TimeUnit.SECONDS)
            if (name in refused) MockResponse(code = 500) else MockResponse.Builder().body(Buffer().write(TestZips.addon(name))).build()
        }
        server.start()
        addonsDir = temp.newFolder("Interface", "AddOns")
        names.forEach { name -> File(addonsDir, name).apply { mkdirs() }.resolve("$name.toc").writeText("## Interface: 16001\n## Title: $name\n") }
        AddonDb.forAddonsDir(addonsDir).save(names.map(::record))
        val context: Context = ApplicationProvider.getApplicationContext()
        controller = AddonsController(addonsDir, GameVersion.FOREVER, scope, context, listOf(Site())) { gameRunning }
        AddonAutoUpdate.set(context, true)
        controller.refreshInstalled()
        waitFor { controller.updates == 2 && !controller.reading }
    }

    @After
    fun tearDown() {
        held.values.forEach { it.countDown() }
        scope.cancel()
        server.close()
    }

    private fun waitFor(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun listing(name: String) = controller.listings.first { it.remote.name == name }
    private fun status(name: String) = listing(name).let { rowStatus(it, controller.jobFor(it)) }
    private fun settled() = controller.jobs.values.none { it.active } && !controller.reading

    @Test
    fun theRowSaysWhatItsAddonNeeds() {
        val linked = record("Alpha")
        fun of(installed: InstalledAddon?, update: Boolean = false, job: AddonJob? = null) =
            rowStatus(AddonListing(remote("Alpha", emptyMap()), AddonFlavor.MAIN, installed, update, emptyList()), job)

        assertEquals(RowStatus.GET, of(null))
        assertEquals(RowStatus.INSTALLED, of(linked))
        assertEquals(RowStatus.UPDATE, of(linked, update = true))
        assertEquals(RowStatus.NOT_LINKED, of(linked.copy(source = null)))
        assertEquals(RowStatus.BUILT_IN, of(linked.copy(bundled = true)))
        listOf(AddonJob.State.QUEUED, AddonJob.State.DOWNLOADING, AddonJob.State.UNPACKING).forEach { state ->
            assertEquals(RowStatus.RUNNING, of(linked, update = true, job = AddonJob("Alpha", true, state)))
        }

        val done = AddonJob("Alpha", true, AddonJob.State.DONE)
        assertEquals(RowStatus.UPDATED, of(linked, job = done))
        assertEquals("a newer one came out since", RowStatus.UPDATE, of(linked, update = true, job = done))
        assertEquals(RowStatus.INSTALLED, of(linked, job = done.copy(update = false)))

        val failed = AddonJob("Alpha", true, AddonJob.State.FAILED)
        assertEquals("also offline, when no update is known", RowStatus.FAILED, of(linked, job = failed))
        assertEquals("deleted since", RowStatus.GET, of(null, job = failed))
        assertEquals(RowStatus.FAILED, of(null, job = failed.copy(update = false)))
    }

    @Test
    fun reloadWhileAnUpdateRunsKeepsItsProgressAndItsResult() {
        held["Alpha"] = CountDownLatch(1)
        controller.update(listing("Alpha"))
        waitFor { status("Alpha") == RowStatus.RUNNING }
        controller.refreshInstalled()
        waitFor { !controller.reading }
        assertEquals(RowStatus.RUNNING, status("Alpha"))
        assertEquals(RowStatus.UPDATE, status("Beta"))

        held.getValue("Alpha").countDown()
        waitFor { settled() }
        assertEquals(RowStatus.UPDATED, status("Alpha"))
        assertEquals(RowStatus.UPDATE, status("Beta"))
    }

    @Test
    fun ofSeveralUpdatesOnlyTheFailedOneSaysSoAndCanBeTriedAgain() {
        refused += "Beta"
        rule.setContent { ForeverGoTheme { AddonsScreen(controller, onBack = {}) } }
        waitFor { settled() }
        rule.onNodeWithText("Update all (2)").performClick()
        waitFor { settled() && status("Alpha") == RowStatus.UPDATED }
        assertEquals(RowStatus.FAILED, status("Beta"))
        rule.onNodeWithText("Updated").assertExists()
        rule.onAllNodesWithText("HTTP 500", substring = true).onFirst().assertExists()
        rule.onAllNodesWithText("Close").assertCountEquals(0)

        rule.onNodeWithContentDescription("Reload").performClick()
        waitFor { settled() }
        assertEquals("a reload doesn't hide it", RowStatus.FAILED, status("Beta"))

        refused.clear()
        rule.onNodeWithText("Retry").performClick()
        waitFor { settled() && status("Beta") == RowStatus.UPDATED }
    }

    @Test
    fun leavingTheScreenAndComingBackKeepsARunningUpdate() {
        var open by mutableStateOf(true)
        held["Alpha"] = CountDownLatch(1)
        rule.setContent { ForeverGoTheme { if (open) AddonsScreen(controller, onBack = {}) } }
        controller.update(listing("Alpha"))
        waitFor { status("Alpha") == RowStatus.RUNNING }
        open = false
        rule.waitForIdle()
        open = true
        waitFor { !controller.reading }
        assertEquals(RowStatus.RUNNING, status("Alpha"))
        held.getValue("Alpha").countDown()
        waitFor { settled() && status("Alpha") == RowStatus.UPDATED }
    }

    private fun toc(name: String) = File(addonsDir, "$name/$name.toc").readText()

    @Test
    fun openingTheAppUpdatesAddonsAndTheirRowsSaySo() {
        val saved = File(addonsDir.parentFile!!.parentFile, "WTF/Account/A/SavedVariables/Alpha.lua").apply { parentFile!!.mkdirs() }
        saved.writeText("AlphaDB = {}")
        controller.updateOnOpen()
        waitFor { settled() && status("Alpha") == RowStatus.UPDATED && status("Beta") == RowStatus.UPDATED }
        assertEquals(listOf("2", "2"), AddonDb.forAddonsDir(addonsDir).load().map { it.source?.fileId })
        assertEquals("AlphaDB = {}", saved.readText())
    }

    @Test
    fun aFailedUpdateOnOpeningKeepsTheOldVersionAndSaysSo() {
        refused += "Beta"
        val before = toc("Beta")
        controller.updateOnOpen()
        waitFor { settled() && status("Alpha") == RowStatus.UPDATED }
        assertEquals(RowStatus.FAILED, status("Beta"))
        assertEquals(before, toc("Beta"))
        assertEquals("v1", listing("Beta").installed?.version)
    }

    @Test
    fun openingTheAppUpdatesNothingWhileTheGameRunsOrWithTheSettingOff() {
        gameRunning = true
        controller.updateOnOpen()
        assertFalse(controller.reading)
        gameRunning = false
        AddonAutoUpdate.set(ApplicationProvider.getApplicationContext(), false)
        controller.updateOnOpen()
        assertFalse(controller.reading)
        assertTrue(controller.jobs.isEmpty())
    }

    @Test
    fun untilTheSettingIsTurnedOnOnlyATapReplacesABuildPutInByHand() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("wow_settings", Context.MODE_PRIVATE).edit().clear().commit()
        val build = "## Interface: 16001\n## Title: Alpha\n## Version: 9-dev\n"
        File(addonsDir, "Alpha/Alpha.toc").writeText(build)
        controller.updateOnOpen()
        controller.refreshInstalled()
        waitFor { settled() }
        assertTrue(controller.jobs.isEmpty())
        assertEquals(build, toc("Alpha"))
        assertEquals(RowStatus.UPDATE, status("Alpha"))

        controller.update(listing("Alpha"))
        waitFor { settled() && status("Alpha") == RowStatus.UPDATED }
        assertFalse(toc("Alpha") == build)
    }

    @Test
    fun turningTheSettingOffWhileTheListIsReadStopsTheUpdate() {
        controller.updateOnOpen()
        AddonAutoUpdate.set(ApplicationProvider.getApplicationContext(), false)
        waitFor { settled() }
        assertTrue(controller.jobs.isEmpty())
    }

    @Test
    fun anUpdateTheGameOvertakesLeavesTheOldVersion() {
        names.forEach { held[it] = CountDownLatch(1) }
        val before = toc("Alpha")
        controller.updateOnOpen()
        waitFor { status("Alpha") == RowStatus.RUNNING }
        gameRunning = true
        held.values.forEach { it.countDown() }
        waitFor { settled() }
        assertEquals(RowStatus.UPDATE, status("Alpha"))
        assertEquals(before, toc("Alpha"))
        assertEquals("v1", listing("Alpha").installed?.version)
    }

    @Test
    fun addonsTheAppDidNotDownloadAreNotUpdatedOnOpening() {
        val found = record("Alpha").copy(source = SourceRef("github", "Alpha"))
        assertFalse("copied in by hand", found.updatesByItself)
        assertFalse(record("Alpha").copy(source = null).updatesByItself)
        assertFalse(record("Alpha").copy(bundled = true).updatesByItself)
        AddonDb.forAddonsDir(addonsDir).save(listOf(found, record("Beta")))
        controller.updateOnOpen()
        waitFor { settled() && status("Beta") == RowStatus.UPDATED }
        assertEquals(RowStatus.UPDATE, status("Alpha"))
    }

    @Test
    fun theStarPutsAnAddonFirstAndIsSaved() {
        rule.setContent { ForeverGoTheme { AddonsScreen(controller, onBack = {}) } }
        waitFor { settled() }
        assertEquals(listOf("Alpha", "Beta"), controller.listings.map { it.remote.name })
        rule.onAllNodesWithContentDescription("Favorite")[1].assertIsOff().performClick()
        assertEquals(listOf("Beta", "Alpha"), controller.listings.map { it.remote.name })
        rule.onAllNodesWithContentDescription("Favorite")[0].assertIsOn()

        val db = AddonDb.forAddonsDir(addonsDir)
        waitFor { db.load().any { it.favorite } }
        controller.refreshInstalled()
        waitFor { settled() }
        assertEquals("Beta", controller.listings.first().remote.name)

        controller.update(listing("Beta"))
        waitFor { settled() && status("Beta") == RowStatus.UPDATED }
        assertEquals("kept by an update", listOf("Beta"), db.load().filter { it.favorite }.map { it.name })
        rule.onAllNodesWithContentDescription("Favorite")[0].performClick()
        waitFor { db.load().none { it.favorite } }
    }

    @Test
    fun anAddonDeletedWhileItHadAnUpdateLeavesTheListAndTheCount() {
        File(addonsDir, "Alpha").deleteRecursively()
        controller.refreshInstalled()
        waitFor { !controller.reading }
        assertEquals(listOf("Beta"), controller.listings.map { it.remote.name })
        assertEquals(1, controller.updates)
        assertFalse(File(addonsDir, "Alpha").exists())
    }

    @Test
    fun aFailedLinkHasARowOfItsOwnUntilItIsDismissed() {
        rule.setContent { ForeverGoTheme { AddonsScreen(controller, onBack = {}) } }
        controller.installFromUrl("not a link")
        waitFor { settled() }
        assertEquals(1, controller.looseJobs.size)
        rule.onNodeWithText("Installing from link").assertExists()
        rule.onNodeWithText("Last try failed", substring = true).assertExists()
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onAllNodesWithText("Installing from link").assertCountEquals(0)
        assertTrue(controller.jobs.isEmpty())
    }
}

private fun record(name: String) = InstalledAddon("github:$name", name, listOf(name), "v1", AddonFlavor.MAIN, SourceRef("github", name, "1"), 1)

private fun remote(name: String, latest: Map<AddonFlavor, RemoteFile>) = RemoteAddon("github", name, name, "", "", null, 0, latest, null)
