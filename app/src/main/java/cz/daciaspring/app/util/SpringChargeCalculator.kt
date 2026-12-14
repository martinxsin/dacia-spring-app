package cz.daciaspring.app.util

import cz.daciaspring.app.data.local.VehicleHistoryPointEntity
import kotlin.math.roundToInt

enum class ChargerPreset(
    val id: String,
    val label: String,
    val shortLabel: String,
    val powerKw: Double
) {
    WALLBOX_16A("wallbox_16a", "Wallbox 16 A (3,7 kW)", "Wallbox 16 A", 3.7),
    AC_10A("ac_10a", "230 V zásuvka (10 A · 2,3 kW)", "230 V 10 A", 2.3),
    WALLBOX_32A("wallbox_32a", "Wallbox 32 A (6,6 kW)", "Wallbox 32 A", 6.6),
    DC_30KW("dc_30kw", "DC rychlonabíječka (30 kW)", "DC 30 kW", 30.0);

    companion object {
        val DEFAULT: ChargerPreset = WALLBOX_16A

        fun fromId(id: String?): ChargerPreset =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

data class ChargerEstimate(
    val preset: ChargerPreset,
    val label: String,
    val powerKw: Double,
    val estimatedMinutes: Int
)

data class ChargingCalculation(
    val currentSoc: Int,
    val targetSoc: Int,
    val neededBatteryKwh: Double,
    val estimates: List<ChargerEstimate>
) {
    fun estimateFor(preset: ChargerPreset = ChargerPreset.DEFAULT): ChargerEstimate? =
        estimates.firstOrNull { it.preset == preset }
}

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
                    preset = ChargerPreset.WALLBOX_16A,
                    label = ChargerPreset.WALLBOX_16A.label,
                    powerKw = ChargerPreset.WALLBOX_16A.powerKw,
                    estimatedMinutes = ((acGridKwh / ChargerPreset.WALLBOX_16A.powerKw) * 60.0).roundToInt().coerceAtLeast(1)
                ),
                ChargerEstimate(
                    preset = ChargerPreset.AC_10A,
                    label = ChargerPreset.AC_10A.label,
                    powerKw = ChargerPreset.AC_10A.powerKw,
                    estimatedMinutes = ((acGridKwh / ChargerPreset.AC_10A.powerKw) * 60.0).roundToInt().coerceAtLeast(1)
                ),
                ChargerEstimate(
                    preset = ChargerPreset.WALLBOX_32A,
                    label = ChargerPreset.WALLBOX_32A.label,
                    powerKw = ChargerPreset.WALLBOX_32A.powerKw,
                    estimatedMinutes = ((acGridKwh / ChargerPreset.WALLBOX_32A.powerKw) * 60.0).roundToInt().coerceAtLeast(1)
                ),
                ChargerEstimate(
                    preset = ChargerPreset.DC_30KW,
                    label = ChargerPreset.DC_30KW.label,
                    powerKw = ChargerPreset.DC_30KW.powerKw,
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

    fun formatEstimatedFinishClock(
        estimatedMinutes: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault()
    ): String {
        val nowZoned = java.time.Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val finishZoned = nowZoned.plusMinutes(estimatedMinutes.toLong())
        val timeText = finishZoned.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        return if (finishZoned.toLocalDate() != nowZoned.toLocalDate()) {
            "zítra $timeText"
        } else {
            timeText
        }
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
