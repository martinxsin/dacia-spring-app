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

data class TargetFinishPlan(
    val currentSoc: Int,
    val targetSoc: Int,
    val chargerPreset: ChargerPreset,
    val neededBatteryKwh: Double,
    val chargingMinutes: Int,
    val reserveMinutes: Int,
    val totalWindowMinutes: Int,
    val recommendedStartHhMm: String,
    val windowEndHhMm: String,
    val targetFinishHhMm: String,
    val alreadyAtTarget: Boolean,
    val startsImmediatelyWarning: Boolean,
    val shortfallMinutes: Int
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
    const val DEFAULT_TARGET_RESERVE_MINUTES = 40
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

    /**
     * Backward-calculates the charging window start time and duration from a desired finish time,
     * adding [reserveMinutes] (40 min by default) and rounding up to clean 5-minute increments.
     */
    fun planForTargetFinishTime(
        currentSoc: Int,
        targetSoc: Int,
        targetFinishHour: Int,
        targetFinishMinute: Int,
        chargerPreset: ChargerPreset = ChargerPreset.DEFAULT,
        reserveMinutes: Int = DEFAULT_TARGET_RESERVE_MINUTES,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault()
    ): TargetFinishPlan {
        val safeCurrent = currentSoc.coerceIn(0, 100)
        val safeTarget = targetSoc.coerceIn(0, 100)
        val safeHour = targetFinishHour.coerceIn(0, 23)
        val safeMinute = targetFinishMinute.coerceIn(0, 59)
        val safeReserve = reserveMinutes.coerceIn(0, 180)
        val hhMmFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        val targetFinishHhMm = String.format(java.util.Locale.US, "%02d:%02d", safeHour, safeMinute)

        if (safeCurrent >= safeTarget) {
            return TargetFinishPlan(
                currentSoc = safeCurrent,
                targetSoc = safeTarget,
                chargerPreset = chargerPreset,
                neededBatteryKwh = 0.0,
                chargingMinutes = 0,
                reserveMinutes = safeReserve,
                totalWindowMinutes = 0,
                recommendedStartHhMm = targetFinishHhMm,
                windowEndHhMm = targetFinishHhMm,
                targetFinishHhMm = targetFinishHhMm,
                alreadyAtTarget = true,
                startsImmediatelyWarning = false,
                shortfallMinutes = 0
            )
        }

        val calc = calculate(safeCurrent, safeTarget)
        val chargingMinutes = calc.estimateFor(chargerPreset)?.estimatedMinutes ?: 1
        val rawTotal = chargingMinutes + safeReserve
        // Round up to next 5 minutes so we never undercut the buffer, clamped to valid KCM window [15..1440]
        val roundedTotalMinutes = (((rawTotal + 4) / 5) * 5).coerceIn(15, 1440)

        val nowZoned = java.time.Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).withSecond(0).withNano(0)
        val todayTarget = nowZoned.withHour(safeHour).withMinute(safeMinute)
        val nextTarget = if (todayTarget.isAfter(nowZoned)) todayTarget else todayTarget.plusDays(1)
        val idealStart = nextTarget.minusMinutes(roundedTotalMinutes.toLong())

        return if (idealStart.isBefore(nowZoned)) {
            val shortfall = java.time.Duration.between(idealStart, nowZoned).toMinutes().toInt().coerceAtLeast(1)
            val startNowMinutes = (nowZoned.minute / 5) * 5
            val startNow = nowZoned.withMinute(startNowMinutes)
            val endAfterStart = startNow.plusMinutes(roundedTotalMinutes.toLong())
            TargetFinishPlan(
                currentSoc = safeCurrent,
                targetSoc = safeTarget,
                chargerPreset = chargerPreset,
                neededBatteryKwh = calc.neededBatteryKwh,
                chargingMinutes = chargingMinutes,
                reserveMinutes = safeReserve,
                totalWindowMinutes = roundedTotalMinutes,
                recommendedStartHhMm = startNow.format(hhMmFmt),
                windowEndHhMm = endAfterStart.format(hhMmFmt),
                targetFinishHhMm = targetFinishHhMm,
                alreadyAtTarget = false,
                startsImmediatelyWarning = true,
                shortfallMinutes = shortfall
            )
        } else {
            TargetFinishPlan(
                currentSoc = safeCurrent,
                targetSoc = safeTarget,
                chargerPreset = chargerPreset,
                neededBatteryKwh = calc.neededBatteryKwh,
                chargingMinutes = chargingMinutes,
                reserveMinutes = safeReserve,
                totalWindowMinutes = roundedTotalMinutes,
                recommendedStartHhMm = idealStart.format(hhMmFmt),
                windowEndHhMm = nextTarget.format(hhMmFmt),
                targetFinishHhMm = targetFinishHhMm,
                alreadyAtTarget = false,
                startsImmediatelyWarning = false,
                shortfallMinutes = 0
            )
        }
    }

    /** Formats the end clock time (HH:mm) of a charging window given [startHhMm] and [durationMinutes]. */
    fun formatWindowEndHhMm(startHhMm: String, durationMinutes: Int): String? {
        if (durationMinutes !in 1..1440) return null
        val parts = startHhMm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val m = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val total = (h * 60 + m + durationMinutes) % (24 * 60)
        return String.format(java.util.Locale.US, "%02d:%02d", total / 60, total % 60)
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
