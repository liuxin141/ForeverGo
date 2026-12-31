package app.gamenative

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import androidx.test.core.app.ApplicationProvider
import app.gamenative.ui.screen.xserver.GameLaunch
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SessionCleanupJobTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scheduler = app.getSystemService(JobScheduler::class.java)
    private val killed = mutableListOf<String>()

    private fun pending(): JobInfo = scheduler.allPendingJobs.single()

    @Before
    fun setUp() = GameLaunch.end()

    @After
    fun tearDown() = GameLaunch.end()

    @Test
    fun theEndOfASessionReplacesTheJobOfItsStart() {
        SessionCleanupJob.onSessionStarted(app)
        assertEquals(SessionCleanupJob.DURING_SESSION_MS, pending().minLatencyMillis)

        SessionCleanupJob.onSessionEnded(app)
        assertEquals(SessionCleanupJob.AFTER_SESSION_MS, pending().minLatencyMillis)
        assertEquals(SessionCleanupJob::class.java.name, pending().service.className)
    }

    @Test
    fun leftoversAreEndedAndLookedAtAgain() {
        assertTrue(SessionCleanupJob.cleanUp({ listOf("201", "202") }, { false }, killed::addAll))
        assertEquals(listOf("201", "202"), killed)

        assertFalse("nothing left, so the job is over", SessionCleanupJob.cleanUp({ emptyList() }, { false }, killed::addAll))
    }

    @Test
    fun aLiveGameOrAnOpenAppIsLeftAlone() {
        assertTrue("the leftovers wait for a later run", SessionCleanupJob.cleanUp({ listOf("201") }, { true }, killed::addAll))
        assertEquals(emptyList<String>(), killed)
    }

    @Test
    fun aGameThatStartsDuringTheRunIsNeverInTheList() {
        val steps = mutableListOf<String>()
        SessionCleanupJob.cleanUp({ steps += "list"; listOf("201") }, { steps += "check"; false }, { steps += "kill" })
        assertEquals(listOf("list", "check", "kill"), steps)
    }

    @Test
    fun aRunDuringAGameOnlyRenewsTheJob() {
        GameLaunch.begin()
        val job = Robolectric.buildService(SessionCleanupJob::class.java).create().get()
        assertTrue(job.onStartJob(mockk<JobParameters>(relaxed = true)))

        val end = System.currentTimeMillis() + 5_000
        while (scheduler.allPendingJobs.isEmpty() && System.currentTimeMillis() < end) {
            Thread.sleep(10)
            ShadowLooper.idleMainLooper()
        }
        assertFalse("no retry: the renewed job is the next look", shadowOf(job).isRescheduleNeeded)
        assertEquals(SessionCleanupJob.DURING_SESSION_MS, pending().minLatencyMillis)
    }
}
