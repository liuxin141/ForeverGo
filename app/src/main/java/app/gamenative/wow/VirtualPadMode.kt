package app.gamenative.wow

import android.content.Context
import app.gamenative.PluviaApp
import app.gamenative.PrefManager
import app.gamenative.events.AndroidEvent
import app.gamenative.wow.touch.TouchSettings
import app.gamenative.wow.touch.UiMode
import app.gamenative.wow.touch.VirtualPadOrientation
import app.gamenative.wow.touch.VirtualPadPrefs

/**
 * The game in the top part of the screen over an on-screen controller, for "Play with" Virtual pad. Like [FishingMode] its switch in
 * the settings makes room for that when the game starts ([GameScreen]); the Quick Menu then turns it on and off while the game runs.
 * Main thread, but for [ready].
 */
object VirtualPadMode {
    /** The running game was started with room for the smaller picture. */
    @Volatile var ready = false
        private set

    /** How the screen may turn while the controller is up. Null: it isn't, and the screen is not this mode's. */
    var orientation: VirtualPadOrientation? = null
        private set
    val on get() = orientation != null

    fun gameStarts(context: Context) { ready = TouchSettings.virtualPad(context) && GameScreen.canResize(context) }

    /** The Quick Menu offers it for a game that can take the smaller size. */
    fun offered(context: Context) = TouchSettings.virtualPad(context) && GameScreen.follows(context)

    /** A game is on the screen: takes over what is chosen now. MainActivity turns the screen by the event. */
    fun follow(context: Context) = turn(if (TouchSettings.uiMode(context) == UiMode.VIRTUAL_PAD) VirtualPadPrefs.load(context).orientation else null)

    fun end() { if (on) turn(null) }

    private fun turn(next: VirtualPadOrientation?) {
        orientation = next
        if (on) FishingMode.set(false)
        PluviaApp.events.emit(AndroidEvent.SetAllowedOrientation(PrefManager.allowedOrientation))
    }
}
