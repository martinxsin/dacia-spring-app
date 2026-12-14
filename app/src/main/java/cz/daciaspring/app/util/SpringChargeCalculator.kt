package cz.daciaspring.app.util

import cz.daciaspring.app.data.local.VehicleHistoryPointEntity
import kotlin.math.roundToInt

data class ChargerEstimate(
    val label: String,
    val powerKw: Double,
    val estimatedMinutes: Int
)

data class ChargingCalculation(
    val currentSoc: Int,
    val targetSoc: Int,
    val neededBatteryKwh: Double,
    val estimates: List<ChargerEstimate>
)

data class VehicleLocalStats(
    val latestFullRangeKm: Int?,
    val avg30dFullRangeKm: Int?,
    val min30dFullRangeKm: Int?,
    val max30dFullRangeKm: Int?,
    val kmLast7Days: Double?,
    val kmLast30Days: Double?,
    val sampleCount: Int
)

/**
 * Pure local calculator tailored for Dacia Spring 2024-2025 (XBG2VE, 26.8 kWh usable battery).
 * Zero API calls required.
 */
object SpringChargeCalculator {
    const val USABLE_BATTERY_KWH = 26.8
    private const val AC_EFFICIENCY = 0.90
    private const val DC_EFFICIENCY = 0.94

    fun calculate(currentSoc: Int, targetSoc: Int): ChargingCalculation {
        val safeCurrent = currentSoc.coerceIn(0, 100)
        val safeTarget = targetSoc.coerceIn(safeCurrent, 100)
        val deltaPct = (safeTarget - safeCurrent).coerceAtLeast(0)
        val neededBatteryKwh = USABLE_BATTERY_KWH * deltaPct / 100.0

        val estimates = if (deltaPct == 0) {
            emptyList()
        } else {
            val acGridKwh = neededBatteryKwh / AC_EFFICIENCY
            // Above 80% DC charging tapers down on Dacia Spring; approximate effective power cleanly
            val dcEffectivePowerKw = if (safeTarget > 80) 22.0 else 28.0
            val dcGridKwh = neededBatteryKwh / DC_EFFICIENCY

            listOf(
                ChargerEstimate(
                    label = "230 V zásuvka (10 A)",
                    powerKw = 2.3,
                    estimatedMinutes = ((acGridKwh / 2.3) * 60.0).roundToInt().coerceAtLeast(1)
                ),
                ChargerEstimate(
                    label = "Zásuvka / Wallbox (16 A)",
                    powerKw = 3.7,
                    estimatedMinutes = ((acGridKwh / 3.7) * 60.0).roundToInt().coerceAtLeast(1)
                ),
                ChargerEstimate(
                    label = "Wallbox max AC (32 A)",
                    powerKw = 6.6,
                    estimatedMinutes = ((acGridKwh / 6.6) * 60.0).roundToInt().coerceAtLeast(1)
                ),
                ChargerEstimate(
                    label = "DC rychlonabíječka (30 kW)",
                    powerKw = 30.0,
                    estimatedMinutes = ((dcGridKwh / dcEffectivePowerKw) * 60.0).roundToInt().coerceAtLeast(1)
                )
            )
        }

        return ChargingCalculation(
            currentSoc = safeCurrent,
            targetSoc = safeTarget,
            neededBatteryKwh = neededBatteryKwh,
            estimates = estimates
        )
    }

    /**
     * Estimates full 100% range from current autonomy and SoC.
     * Ignores very low SoC (< 15%) where rounding error distorts extrapolation.
     */
    fun estimateFullRangeKm(batteryLevel: Int?, autonomyKm: Int?): Int? {
        if (batteryLevel == null || autonomyKm == null) return null
        if (batteryLevel < 15 || autonomyKm <= 0) return null
        return (autonomyKm * 100.0 / batteryLevel).roundToInt()
    }

    fun computeLocalStats(
        historyAsc: List<VehicleHistoryPointEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): VehicleLocalStats {
        if (historyAsc.isEmpty()) {
            return VehicleLocalStats(
                latestFullRangeKm = null,
                avg30dFullRangeKm = null,
                min30dFullRangeKm = null,
                max30dFullRangeKm = null,
                kmLast7Days = null,
                kmLast30Days = null,
                sampleCount = 0
            )
        }

        val cutoff7d = nowMs - 7L * 24 * 3_600_000L
        val cutoff30d = nowMs - 30L * 24 * 3_600_000L

        val ranges30d = historyAsc
            .filter { it.recordedAtEpochMs >= cutoff30d }
            .mapNotNull { it.estimatedFullRangeKm }
        val latestFullRange = historyAsc.lastOrNull { it.estimatedFullRangeKm != null }?.estimatedFullRangeKm

        val km7d = computeMileageDelta(historyAsc.filter { it.recordedAtEpochMs >= cutoff7d })
        val km30d = computeMileageDelta(historyAsc.filter { it.recordedAtEpochMs >= cutoff30d })

        return VehicleLocalStats(
            latestFullRangeKm = latestFullRange,
            avg30dFullRangeKm = if (ranges30d.isNotEmpty()) ranges30d.average().roundToInt() else null,
            min30dFullRangeKm = ranges30d.minOrNull(),
            max30dFullRangeKm = ranges30d.maxOrNull(),
            kmLast7Days = km7d,
            kmLast30Days = km30d,
            sampleCount = historyAsc.size
        )
    }

    private fun computeMileageDelta(points: List<VehicleHistoryPointEntity>): Double? {
        val mileages = points.mapNotNull { it.totalMileageKm }
        if (mileages.size < 2) return null
        val delta = mileages.last() - mileages.first()
        return if (delta >= 0.0) delta else null
    }
}
