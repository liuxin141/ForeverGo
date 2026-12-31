package app.gamenative.utils

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.gamenative.PluviaApp
import app.gamenative.wow.GameCloser
import java.io.File
import timber.log.Timber

/**
 * Installs an APK of this app through a PackageInstaller session, which makes the app its own installer of record ([GameBooster]).
 * Android asks the player to confirm and takes only an APK with this app's package name and signing key.
 */
object SelfInstaller {
    internal const val EXTRA_APK = "apk"

    // A session can also end without an answer (some phones block them), so each APK gets one, and the next tap uses Android's installer.
    @Volatile
    private var tried: String? = null

    val gameOpen get() = PluviaApp.xEnvironment != null || GameCloser.closing

    /** False when the APK has to go to Android's installer instead. Copies the whole APK, so not for the main thread. */
    fun install(context: Context, apk: File): Boolean {
        cancel(context)
        if (tried == apk.path) return false
        tried = apk.path

        val installer = context.packageManager.packageInstaller
        return runCatching {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val result = Intent(context, SelfInstallReceiver::class.java).putExtra(EXTRA_APK, apk.path)
                // Mutable: Android adds the status and the confirmation screen to it.
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
            }
        }.onFailure {
            Timber.w(it, "Couldn't install through a session")
            cancel(context)
        }.isSuccess
    }

    /** Ends what is still being copied or waiting for the player's answer, so it can't replace the app under a running game. */
    fun cancel(context: Context) {
        val installer = context.packageManager.packageInstaller
        runCatching { installer.mySessions.forEach { session -> runCatching { installer.abandonSession(session.sessionId) } } }
    }
}

/** Shows Android's confirmation for a [SelfInstaller] session. If the session fails, Android's installer takes the APK and says why. */
class SelfInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Timber.i("Install session: status $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        // Aborted is the player's own no, or a game that was started: the Install update button stays.
        if (status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED) return
        if (SelfInstaller.gameOpen) return SelfInstaller.cancel(context)

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null && runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
            SelfInstaller.cancel(context)
        }
        val apk = intent.getStringExtra(SelfInstaller.EXTRA_APK) ?: return
        runCatching { AppUpdater.openInstaller(context, File(apk)) }.onFailure { Timber.e(it, "Couldn't open Android's installer") }
    }
}
