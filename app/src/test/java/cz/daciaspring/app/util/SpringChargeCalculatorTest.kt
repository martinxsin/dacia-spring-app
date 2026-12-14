package cz.daciaspring.app.util

import cz.daciaspring.app.data.local.VehicleHistoryPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringChargeCalculatorTest {

    @Test
    fun `calculates energy and realistic charging times for Dacia Spring 26_8 kWh`() {
        val calc = SpringChargeCalculator.calculate(currentSoc = 30, targetSoc = 80)
        // 50% of 26.8 kWh = 13.4 kWh
        assertEquals(13.4, calc.neededBatteryKwh, 0.01)
        assertEquals(4, calc.estimates.size)

        assertEquals(ChargerPreset.WALLBOX_16A, ChargerPreset.DEFAULT)
        assertEquals(3.7, ChargerPreset.DEFAULT.powerKw, 0.01)

        val slow230 = calc.estimates.first { it.preset == ChargerPreset.AC_10A }
        val wallbox16 = calc.estimateFor(ChargerPreset.DEFAULT)!!
        val wallbox66 = calc.estimates.first { it.preset == ChargerPreset.WALLBOX_32A }
        val dc30 = calc.estimates.first { it.preset == ChargerPreset.DC_30KW }

        assertTrue(slow230.estimatedMinutes > wallbox16.estimatedMinutes)
        assertTrue(wallbox16.estimatedMinutes > wallbox66.estimatedMinutes)
        assertTrue(wallbox66.estimatedMinutes > dc30.estimatedMinutes)
        // ~13.4 / 0.90 / 3.7 * 60 ≈ 241 min for 16 A wallbox
        assertTrue(wallbox16.estimatedMinutes in 230..255)
        // ~13.4 / 0.90 / 6.6 * 60 ≈ 135 min
        assertTrue(wallbox66.estimatedMinutes in 125..145)
    }

    @Test
    fun `estimateFullRangeKm extrapolates cleanly and ignores very low SoC`() {
        assertEquals(200, SpringChargeCalculator.estimateFullRangeKm(50, 100))
        assertEquals(180, SpringChargeCalculator.estimateFullRangeKm(80, 144))
        assertNull(SpringChargeCalculator.estimateFullRangeKm(10, 18))
        assertNull(SpringChargeCalculator.estimateFullRangeKm(null, 120))
    }

    @Test
    fun `computeLocalStats aggregates 7d and 30d mileage and full-range average`() {
        val now = 1_800_000_000_000L
        val dayMs = 24L * 3_600_000L
        val history = listOf(
            VehicleHistoryPointEntity(
                vin = "UU1SPRING",
                recordedAtEpochMs = now - 20 * dayMs,
                batteryLevel = 80,
                batteryAutonomyKm = 160,
                totalMileageKm = 1000.0,
                estimatedFullRangeKm = 200
            ),
            VehicleHistoryPointEntity(
                vin = "UU1SPRING",
                recordedAtEpochMs = now - 5 * dayMs,
                batteryLevel = 50,
                batteryAutonomyKm = 90,
                totalMileageKm = 1200.0,
                estimatedFullRangeKm = 180
            ),
            VehicleHistoryPointEntity(
                vin = "UU1SPRING",
                recordedAtEpochMs = now - 1 * dayMs,
                batteryLevel = 60,
                batteryAutonomyKm = 114,
                totalMileageKm = 1340.0,
                estimatedFullRangeKm = 190
            )
        )

        val stats = SpringChargeCalculator.computeLocalStats(history, now)
        assertEquals(190, stats.latestFullRangeKm)
        assertEquals(190, stats.avg30dFullRangeKm)
        assertEquals(180, stats.min30dFullRangeKm)
        assertEquals(200, stats.max30dFullRangeKm)
        assertEquals(140.0, stats.kmLast7Days ?: 0.0, 0.01)
        assertEquals(340.0, stats.kmLast30Days ?: 0.0, 0.01)
        assertEquals(3, stats.sampleCount)
    }
}
