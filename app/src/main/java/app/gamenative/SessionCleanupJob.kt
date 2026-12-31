package app.gamenative

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.gamenative.ui.screen.xserver.GameLaunch
import app.gamenative.wow.debug.SignalLog
import com.winlator.core.ProcessHelper
import kotlin.concurrent.thread
import timber.log.Timber

/**
 * Ends Wine processes that outlive their session when the player swipes the app away. The app's own cleanup is at the end of a
 * session and before the next one, and between those nothing of the app may run again, while a leftover game can hold over 1 GB.
 * Android keeps the job and starts the app's process for it.
 */
class SessionCleanupJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "session-cleanup") {
            val left = !GameLaunch.isLive() && cleanUp(ProcessHelper::listWineProcesses, ::mustWait, ::kill)
            // Both only post to the main thread, so the job has finished before the same ID is scheduled again, which would stop it.
            jobFinished(params, left)
            Handler(Looper.getMainLooper()).post { if (GameLaunch.isLive()) onSessionStarted(this) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    /** Games only run in this process, so without a live one here there is none. An open app cleans up by itself at the next start. */
    private fun mustWait() = GameLaunch.isLive() || getSystemService(ActivityManager::class.java).appTasks.isNotEmpty()

    private fun kill(pids: List<String>) {
        Timber.i("Ending Wine processes left behind by the last session: $pids")
        SignalLog.log("the cleanup job sends SIGKILL to $pids")
        pids.forEach { ProcessHelper.killProcess(it.toInt()) }
    }

    companion object {
        internal const val JOB_ID = 0x4647
        internal const val AFTER_SESSION_MS = 10_000L

        /** How often a running game renews the job, so one is waiting whenever Android ends the app. */
        internal const val DURING_SESSION_MS = 5 * 60_000L

        fun onSessionStarted(context: Context) = schedule(context, DURING_SESSION_MS)

        fun onSessionEnded(context: Context) = schedule(context, AFTER_SESSION_MS)

        private fun schedule(context: Context, delayMs: Long) {
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, SessionCleanupJob::class.java))
                .setMinimumLatency(delayMs)
                .setBackoffCriteria(JobInfo.DEFAULT_INITIAL_BACKOFF_MILLIS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            runCatching { context.getSystemService(JobScheduler::class.java).schedule(job) }.onFailure { Timber.w(it, "Couldn't schedule the session cleanup") }
        }

        /**
         * Whether anything was left, so another look is needed. [list] comes before [mustWait]: a game that starts after the check
         * isn't in the list.
         */
        internal fun cleanUp(list: () -> List<String>, mustWait: () -> Boolean, kill: (List<String>) -> Unit): Boolean {
            val left = list()
            if (left.isEmpty()) return false

            if (!mustWait()) kill(left)
            return true
        }
    }
}
