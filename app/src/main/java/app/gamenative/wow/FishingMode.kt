package app.gamenative.wow

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.gamenative.PluviaApp
import app.gamenative.PrefManager
import app.gamenative.events.AndroidEvent
import app.gamenative.wow.touch.BeaconState
import app.gamenative.wow.touch.TouchSettings
import app.gamenative.wow.touch.UiMode

/**
 * The game upright, with Fishing on the wheel's main button. The setting makes room for that screen when the game starts
 * ([GameScreen]); the Quick Menu's tile and the gear menu's entry then turn the mode on and off while it runs. It is never saved:
 * each game starts without it, or with [startsGame] turns upright by itself once, in the world.
 * Main thread, but for [ready].
 */
object FishingMode {
    private const val PREFS = "wow_settings"
    private const val KEY = "fishingMode"
    private const val BITE_KEY = "fishingBite"
    private const val START_KEY = "fishingStart"

    /** The running game was started with room for the upright screen. */
    @Volatile var ready = false
        private set
    var on by mutableStateOf(false)
        private set
    // This game still has to turn upright by itself.
    @Volatile private var waits = false

    fun wanted(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setWanted(context: Context, wanted: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, wanted).apply { if (!wanted) remove(START_KEY) }.apply()
        if (!wanted) set(false)
    }

    /** Play ends in the fishing mode. */
    fun startsGame(context: Context) = wanted(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(START_KEY, false)

    fun setStartsGame(context: Context, value: Boolean) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(START_KEY, value).apply()

    /** On a bite the addon noticed. The addon hears of a change at the next start of the game. */
    fun vibrates(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(BITE_KEY, true)

    fun setVibrates(context: Context, value: Boolean) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(BITE_KEY, value).apply()

    fun gameStarts(context: Context) {
        ready = wanted(context) && GameScreen.canResize(context)
        waits = ready && startsGame(context) && TouchSettings.uiMode(context) != UiMode.VIRTUAL_PAD
    }

    /**
     * The touch session's beacon. Addons run in the world only, so the first one is where [startsGame] turns the phone: whether
     * the login and character screens work upright is not known. A UI load the addon still asks for comes first, and Edit Mode as for the tile.
     */
    fun inWorld(beacon: BeaconState) { if (waits && beacon.session && !beacon.reload && !beacon.edit) set(true) }

    /** MainActivity turns the screen by the event; the game's window follows the new surface. Whoever sets it first, the start has had its turn. */
    fun set(value: Boolean) {
        waits = false
        if (on == value || (value && (!ready || VirtualPadMode.on))) return
        on = value
        PluviaApp.events.emit(AndroidEvent.SetAllowedOrientation(PrefManager.allowedOrientation))
        GameScreen.check()
    }
}
