package app.gamenative.wow.debug

import android.content.Context

/**
 * Dev builds only: trial changes to the renderer, each off until ADB control turns it on. They are kept over a restart of the app
 * and read when the game starts. A normal build never calls this.
 */
object RendererSwitches {
    private const val PREFS = "renderer_switches"

    /** Each switch and its values. The first value is how a normal build works. */
    val ALLOWED = mapOf("renderer_game_size" to listOf("off", "on"), "refresh_vote" to listOf("off", "on"))

    class Choice(private val values: Map<String, String>) {
        fun isOn(name: String) = values[name] == "on"

        override fun toString() = values.entries.joinToString(" ") { (name, value) -> "$name=$value" }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** What the next game start uses. A value an older build stored and this one doesn't offer counts as off. */
    fun load(context: Context) = ALLOWED.mapValues { (name, values) -> prefs(context).getString(name, null)?.takeIf { it in values } ?: values.first() }

    /** Written at once, since a script may kill the app right after. */
    fun save(context: Context, wanted: Map<String, String>) {
        val changes = wanted.filterKeys { it in ALLOWED }
        if (changes.isEmpty()) return
        prefs(context).edit().apply { changes.forEach { (name, value) -> putString(name, value) } }.commit()
    }

    @JvmStatic
    fun start(context: Context) = Choice(load(context)).also {
        DevLog.session("renderer switches: $it")
        DebugParts.graphics.log { "renderer switches: $it" }
    }
}
