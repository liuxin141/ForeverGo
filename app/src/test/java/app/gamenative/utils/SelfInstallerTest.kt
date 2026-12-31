package app.gamenative.utils

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import app.gamenative.PluviaApp
import com.winlator.xenvironment.XEnvironment
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelfInstallerTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val sessions get() = app.packageManager.packageInstaller.mySessions
    private val apk = File(app.cacheDir, "updates/${System.nanoTime()}.apk").apply { parentFile!!.mkdirs(); writeText("apk") }

    @Before
    fun setUp() {
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "samsung")
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        // It keeps the previous test's folders, and Robolectric gives each test new ones.
        ReflectionHelpers.getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache").clear()
        archive(app.packageName)
        GameBooster.setOn(app, true)
    }

    @After
    fun tearDown() {
        PluviaApp.xEnvironment = null
        SelfInstaller.cancel(app)
    }

    private fun archive(name: String) = shadowOf(app.packageManager).setPackageArchiveInfo(apk.path, PackageInfo().apply { packageName = name })

    private fun install() = runBlocking { AppUpdater.install(app, apk) }

    private fun nextActivity(): Intent? = shadowOf(app).nextStartedActivity

    private fun assertAndroidsInstaller() = assertEquals("application/vnd.android.package-archive", nextActivity()?.type)

    private fun answer(status: Int, confirm: Intent? = null) = SelfInstallReceiver().onReceive(
        app,
        Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(SelfInstaller.EXTRA_APK, apk.path).putExtra(Intent.EXTRA_INTENT, confirm),
    )

    @Test
    fun offUnlessTurnedOnAndNeverOnOtherPhones() {
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "Xiaomi")
        assertFalse(GameBooster.isOn(app))
        install()
        assertTrue(sessions.isEmpty())
        assertAndroidsInstaller()

        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "samsung")
        app.getSharedPreferences("wow_settings", 0).edit().clear().commit()
        assertFalse("players keep today's updater until the owner decides", GameBooster.isOn(app))
    }

    @Test
    fun aSessionIsForThisAppOnlyAndTheNextTapUsesAndroidsInstaller() {
        install()
        assertEquals(app.packageName, sessions.single().appPackageName)
        assertNull(nextActivity())

        install()
        assertTrue("the unanswered session is gone", sessions.isEmpty())
        assertAndroidsInstaller()
    }

    @Test
    fun aFailedSessionFallsBackAndTheConfirmationIsShown() {
        answer(PackageInstaller.STATUS_FAILURE_BLOCKED)
        assertAndroidsInstaller()

        answer(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("confirm"))
        assertEquals("confirm", nextActivity()?.action)

        answer(PackageInstaller.STATUS_PENDING_USER_ACTION)
        assertAndroidsInstaller()

        answer(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertNull("the player said no", nextActivity())
    }

    @Test
    fun nothingInstallsWhileTheGameIsOpen() {
        install()
        PluviaApp.xEnvironment = mockk<XEnvironment>(relaxed = true)
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("confirm"))
        answer(PackageInstaller.STATUS_FAILURE)
        assertNull(nextActivity())
        assertTrue(sessions.isEmpty())

        assertThrows(IllegalStateException::class.java) { install() }
        assertNull(nextActivity())
    }

    @Test
    fun anotherAppIsRefusedAndDeleted() {
        archive("com.example.other")
        assertThrows(IllegalStateException::class.java) { install() }
        assertNull(nextActivity())
        assertFalse("Retry downloads it again", apk.exists())
    }
}
