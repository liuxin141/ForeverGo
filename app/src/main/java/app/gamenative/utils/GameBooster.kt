package app.gamenative.utils

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import timber.log.Timber

/**
 * Samsung shows Game Booster's panel only over apps it counts as games. It ignores the manifest's appCategory and reads the category
 * Android stores next to it, which only the app's installer of record may set. So the app marks itself once it has installed itself
 * ([SelfInstaller]).
 */
object GameBooster {
    // Samsung may also limit clocks, resolution or frame rate of an app it counts as a game, so turning this on for players is a decision
    // of its own. Until then only a dev build turns it on, over ADB (DevControlProvider).
    private const val ON_FOR_PLAYERS = false
    private const val PREF = "game_booster"

    private fun prefs(context: Context) = context.getSharedPreferences("wow_settings", Context.MODE_PRIVATE)

    fun isOn(context: Context) = Build.MANUFACTURER.equals("samsung", ignoreCase = true) && prefs(context).getBoolean(PREF, ON_FOR_PLAYERS)

    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(PREF, on).apply()
        mark(context, on)
    }

    /** At every app start: the first one after the app installed itself is when Android starts to allow it. */
    fun onAppStart(context: Context) {
        if (isOn(context)) mark(context, true)
    }

    fun isOwnInstaller(context: Context) = runCatching {
        val manager = context.packageManager
        val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            manager.getInstallerPackageName(context.packageName)
        }
        installer == context.packageName
    }.getOrDefault(false)

    private fun mark(context: Context, game: Boolean) {
        if (!isOwnInstaller(context)) return
        val category = if (game) ApplicationInfo.CATEGORY_GAME else ApplicationInfo.CATEGORY_UNDEFINED
        runCatching { context.packageManager.setApplicationCategoryHint(context.packageName, category) }
            .onFailure { Timber.w(it, "Couldn't change the app's category") }
    }
}
