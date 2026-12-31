package app.gamenative.wow

import android.os.PowerManager
import app.gamenative.wow.HeatReader.Reading
import app.gamenative.wow.touch.BatterySaver
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HeatReaderTest {
    @get:Rule val temp = TemporaryFolder()

    private var now = 0L
    private val reader by lazy { HeatReader(temp.root) { now } }

    private fun device(number: Int, type: String, state: Int, max: Int) = File(temp.root, "cooling_device$number").apply {
        mkdirs()
        File(this, "type").writeText("$type\n")
        File(this, "cur_state").writeText("$state\n")
        File(this, "max_state").writeText("$max\n")
    }

    private fun silent(status: Int? = 0): Reading? {
        reader.choose(status) { Float.NaN }
        now += 20_000
        return reader.choose(status) { Float.NaN }
    }

    /** A phone whose Android knows its heat works as before, whatever the kernel does. */
    @Test
    fun androidIsBelievedWhereItWorks() {
        device(0, "cpufreq-cpu0", 20, 20)
        assertEquals("a headroom is enough", Reading(0, false), reader.choose(0) { 0.4f })
        for (status in PowerManager.THERMAL_STATUS_NONE..PowerManager.THERMAL_STATUS_SHUTDOWN) {
            now += 20_000
            assertEquals(Reading(status, false), reader.choose(status) { Float.NaN })
        }
    }

    @Test
    fun aStatusAloneProvesAndroidWorksToo() {
        device(0, "gpu", 8, 8)
        assertEquals(Reading(2, false), reader.choose(2) { Float.NaN })
        now += 20_000
        assertEquals("cool again, not the kernel's turn", Reading(0, false), reader.choose(0) { Float.NaN })
    }

    @Test
    fun aHeadroomThatComesLateStillKeepsTheKernelOut() {
        device(0, "gpu", 8, 8)
        assertEquals(Reading(0, false), reader.choose(0) { Float.NaN })
        now += 5_000
        assertEquals(Reading(0, false), reader.choose(0) { 0.3f })
        now += 60_000
        assertEquals(Reading(0, false), reader.choose(0) { Float.NaN })
    }

    @Test
    fun theKernelSpeaksWhereAndroidIsSilent() {
        val cpu = device(0, "cpufreq-cpu7", 0, 20)
        device(1, "panel0-backlight", 255, 255)
        device(2, "battery", 3, 13)
        device(3, "thermal-pause-8", 0, 1)
        device(4, "devfreq-3d00000.qcom,kgsl-3d0", 0, 8)
        assertEquals("NONE (kernel)", silent().toString())

        fun at(state: Int): Int {
            File(cpu, "cur_state").writeText("$state")
            now += 2_000
            return reader.choose(0) { Float.NaN }!!.status
        }
        assertEquals(0, BatterySaver.thermalCapForStatus(at(3)))
        assertEquals(PowerManager.THERMAL_STATUS_LIGHT, at(3))
        assertEquals(BatterySaver.THERMAL_MODERATE_FPS, BatterySaver.thermalCapForStatus(at(4)))
        assertEquals(BatterySaver.THERMAL_SEVERE_FPS, BatterySaver.thermalCapForStatus(at(10)))
        assertEquals(PowerManager.THERMAL_STATUS_NONE, at(0))

        device(3, "thermal-pause-8", 1, 1)
        assertEquals("a core is off", PowerManager.THERMAL_STATUS_SEVERE, at(0))
    }

    @Test
    fun withoutCoolingDevicesNothingChanges() {
        device(0, "panel0-backlight", 255, 255)
        assertEquals(Reading(0, false), silent())
        assertNull(HeatReader(File(temp.root, "missing")) { now }.choose(null) { Float.NaN })
    }
}
