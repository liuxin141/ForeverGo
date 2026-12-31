package app.gamenative.wow.debug

import android.content.Context
import kotlin.math.abs
import org.json.JSONObject

/**
 * What a tester at the other end of ADB is doing on this phone. Kept across app restarts, shown by [DevStatusBox] while the test goes on:
 * red and yellow until they have not been repeated for [STALE_MINUTES], green for [GREEN_SECONDS] and then it is off.
 */
internal data class DevStatus(
    val light: Light,
    val text: String,
    val atMs: Long,
    val step: Int = 0,
    /** 0 = no progress given. */
    val steps: Int = 0,
    /** When the whole test is done, 0 = no time given. */
    val doneAtMs: Long = 0,
) {
    enum class Light { RED, YELLOW, GREEN }

    /** 0 once it is overdue, and after the clock was set back: a time that isn't true any more is not shown. */
    fun leftMs(nowMs: Long) = if (nowMs < atMs) 0 else (doneAtMs - nowMs).coerceAtLeast(0)

    /** What stands behind the text: the step and the time left, each only if it is known. */
    fun tail(nowMs: Long): String {
        val left = leftMs(nowMs)
        val time = if (left > 60_000) "${(left + 59_999) / 60_000} min left" else "under 1 min".takeIf { left > 0 }
        return listOfNotNull("$step of $steps".takeIf { steps > 0 }, time).joinToString("") { " · $it" }
    }

    val endsAtMs get() = atMs + if (light == Light.GREEN) GREEN_SECONDS * 1000 else STALE_MINUTES * 60_000

    /** A stopped test must not leave the box on the phone. The clock can be set back, so a time far ahead has ended too. */
    fun hasEnded(nowMs: Long) = abs(nowMs - atMs) >= endsAtMs - atMs

    fun json(nowMs: Long): JSONObject = JSONObject()
        .put("colour", light.name.lowercase())
        .put("text", text)
        .put("age_s", ((nowMs - atMs) / 1000).coerceAtLeast(0))
        .put("stale", hasEnded(nowMs))
        .putOpt("progress", if (steps > 0) "$step/$steps" else null)
        .putOpt("left_s", leftMs(nowMs).takeIf { it > 0 }?.let { it / 1000 })

    companion object {
        /** Scripts repeat red and yellow at least every 5 minutes. */
        const val STALE_MINUTES = 10L
        const val GREEN_SECONDS = 10L
        private const val PREFS = "dev_status"
        private const val USAGE = "use colour|text, colour|text|n/m, colour|text|n/m|seconds left (n/m may be empty there) or off"
        private val SECONDS = Regex("\\d{1,6}")
        private val PROGRESS = Regex("""(\d{1,4})/(\d{1,4})""")

        /**
         * Reads `colour|text`, `colour|text|n/m` or `colour|text|n/m|seconds`, the time the whole test still takes; null is `off`.
         * Throws [IllegalArgumentException] with the reason.
         */
        fun parse(arg: String, nowMs: Long): DevStatus? {
            if (arg.trim() == "off") return null

            val parts = arg.split('|').map { it.trim().replace(Regex("\\s+"), " ") }
            require(parts.size in 2..4) { USAGE }
            val light = requireNotNull(Light.entries.find { it.name.lowercase() == parts[0] }) { "unknown colour '${parts[0]}', use red, yellow or green" }
            val text = parts[1]
            require(text.isNotEmpty()) { "the text is empty" }
            val progress = parts.getOrNull(2)?.takeUnless { it.isEmpty() && parts.size == 4 }
            val (step, steps) = progress?.let {
                val (n, m) = requireNotNull(PROGRESS.matchEntire(it)) { "progress '$it' isn't n/m" }.destructured
                n.toInt() to m.toInt()
            } ?: (0 to 0)
            require(progress == null || steps > 0 && step <= steps) { "progress '$progress' must be n/m with n from 0 to m" }

            val seconds = parts.getOrNull(3)
            require(seconds == null || SECONDS.matches(seconds)) { "time left '$seconds' isn't a whole number of seconds" }
            return DevStatus(light, text, nowMs, step, steps, seconds?.let { nowMs + it.toLong() * 1000 } ?: 0)
        }

        /** A green that has had its time is off. */
        fun load(context: Context, nowMs: Long = System.currentTimeMillis()) = saved(context)?.takeUnless { it.light == Light.GREEN && it.hasEnded(nowMs) }

        private fun saved(context: Context): DevStatus? = with(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)) {
            val light = Light.entries.find { it.name == getString("light", null) } ?: return null
            DevStatus(light, getString("text", null).orEmpty(), getLong("at", 0), getInt("step", 0), getInt("steps", 0), getLong("done_at", 0))
        }

        fun save(context: Context, status: DevStatus?) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            clear()
            status?.run {
                putString("light", light.name).putString("text", text).putLong("at", atMs)
                putInt("step", step).putInt("steps", steps).putLong("done_at", doneAtMs)
            }
        }.apply()
    }
}
