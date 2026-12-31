package app.gamenative.wow.addons

import android.content.Context

/** Whether addons are updated when the app opens. Off until the player turns it on: an update also replaces a build put into the folder by hand. */
object AddonAutoUpdate {
    private const val KEY = "addon_auto_update"

    private fun prefs(context: Context) = context.getSharedPreferences("wow_settings", Context.MODE_PRIVATE)

    fun isOn(context: Context) = prefs(context).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY, on).apply()
}
