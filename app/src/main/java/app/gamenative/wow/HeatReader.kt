package app.gamenative.wow

import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import app.gamenative.wow.debug.SessionTelemetry
import java.io.File

/**
 * How hot the phone is, for the heat protection and the debug log. Android's own status, but some handhelds (Retroid Pocket 6,
 * AYN Thor) have no working thermal service behind it: it always says "not hot" and its headroom is never a number, while the
 * kernel slows the CPU and GPU down. Only there the kernel's cooling devices are read. One sign of life from Android, a status or a
 * headroom, and it alone is asked until the app ends.
 *
 * After GameNative (GPL-3.0): https://github.com/utkarshdalal/GameNative/pull/2434
 */
internal class HeatReader(private val root: File = File("/sys/class/thermal"), private val clock: () -> Long = SystemClock::elapsedRealtime) {
    /** [status] is one of PowerManager.THERMAL_STATUS_*, also when it comes from the kernel. */
    data class Reading(val status: Int, val kernel: Boolean) {
        override fun toString() = SessionTelemetry.thermalName(status) + if (kernel) " (kernel)" else ""
    }

    /** One of the kernel's brakes. [pausesCores] takes CPU cores away, the others step a clock down as far as [max]. */
    private class Brake(val state: File, val max: Int, val pausesCores: Boolean)

    private var androidWorks = false
    private var firstAsked: Long? = null
    private var headroom = Float.NaN
    private var headroomAt: Long? = null
    private var kernelStatus: Int? = null
    private var kernelAt: Long? = null
    private val brakes by lazy { root.listFiles { file -> file.name.startsWith("cooling_device") }.orEmpty().mapNotNull(::brake) }

    /** Null when nobody knows. */
    fun read(power: PowerManager?): Reading? {
        val android = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching { power?.currentThermalStatus }.getOrNull() else null
        return choose(android) { headroom(power) }
    }

    /** NaN when unknown. Android refuses an answer when it is asked too often, so every reader in the app shares this one. */
    @Synchronized
    fun headroom(power: PowerManager?): Float {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || power == null) return Float.NaN
        val now = clock()
        headroomAt?.let { if (now - it < HEADROOM_MS) return headroom }
        headroomAt = now
        headroom = runCatching { power.getThermalHeadroom(FORECAST_S) }.getOrDefault(Float.NaN)
        return headroom
    }

    @Synchronized
    internal fun choose(android: Int?, headroom: () -> Float): Reading? {
        androidWorks = androidWorks || (android ?: NONE) > NONE || headroom().isFinite()
        val now = clock()
        val since = firstAsked ?: now.also { firstAsked = it }
        // Android's first headroom can be missing on a phone where it works, so it gets more than one try.
        if (!androidWorks && now - since >= PATIENCE_MS) kernel(now)?.let { return Reading(it, kernel = true) }
        return android?.let { Reading(it, kernel = false) }
    }

    /** The heat protection asks twice a second, on the main thread. */
    private fun kernel(now: Long): Int? {
        kernelAt?.let { if (now - it < KERNEL_MS) return kernelStatus }
        kernelAt = now
        kernelStatus = brakes.mapNotNull(::status).maxOrNull()
        return kernelStatus
    }

    private fun brake(dir: File): Brake? {
        val type = runCatching { File(dir, "type").readText().trim().lowercase() }.getOrNull() ?: return null
        val pausesCores = PAUSES.any(type::startsWith)
        // The rest are the screen's brightness, at its most whenever that is, the battery, storage and the modem.
        if (!pausesCores && CLOCKS.none(type::startsWith) && "kgsl" !in type && !(type.startsWith("devfreq") && "gpu" in type)) return null
        val max = number(File(dir, "max_state"))?.takeIf { it > 0 } ?: return null
        return Brake(File(dir, "cur_state"), max, pausesCores)
    }

    private fun status(brake: Brake): Int? {
        val state = number(brake.state) ?: return null
        return when {
            state <= 0 -> NONE
            brake.pausesCores || state >= brake.max * SEVERE_SHARE -> PowerManager.THERMAL_STATUS_SEVERE
            state >= brake.max * MODERATE_SHARE -> PowerManager.THERMAL_STATUS_MODERATE
            else -> PowerManager.THERMAL_STATUS_LIGHT
        }
    }

    private fun number(file: File) = runCatching { file.readText().trim().toInt() }.getOrNull()

    companion object {
        val phone = HeatReader()

        private const val NONE = PowerManager.THERMAL_STATUS_NONE
        private const val FORECAST_S = 10
        private const val HEADROOM_MS = 5_000L
        private const val KERNEL_MS = 1_000L
        private const val PATIENCE_MS = 11_000L

        // GameNative's limits: how far down its range a clock is held.
        private const val MODERATE_SHARE = 0.2f
        private const val SEVERE_SHARE = 0.5f
        private val PAUSES = listOf("thermal-pause", "pause-cpu", "cpu-hotplug", "cpu-isolate")
        private val CLOCKS = listOf("cpufreq", "cpu-cluster", "thermal-cluster", "gpu")
    }
}
