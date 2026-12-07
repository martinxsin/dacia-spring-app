package cz.daciaspring.app.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formatters {
    private val czLocale = Locale("cs", "CZ")
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", czLocale).withZone(ZoneId.systemDefault())
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("d. M. HH:mm", czLocale).withZone(ZoneId.systemDefault())
    private val intGroupingFormat = DecimalFormat("#,##0", DecimalFormatSymbols(czLocale))

    fun formatMileage(km: Double?): String {
        if (km == null) return "—"
        return "${intGroupingFormat.format(km.toLong())} km"
    }

    fun formatPowerKw(kw: Double?): String {
        if (kw == null || kw <= 0.01) return "—"
        return String.format(czLocale, "%.1f kW", kw)
    }

    fun formatRemainingMinutes(minutes: Int?): String? {
        if (minutes == null || minutes <= 0) return null
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h} h ${m} min"
            h > 0 -> "${h} h"
            else -> "${m} min"
        }
    }

    fun formatRelativeEpochMs(epochMs: Long): String {
        if (epochMs <= 0L) return "Nikdy"
        val now = Instant.now()
        val then = Instant.ofEpochMilli(epochMs)
        val diff = Duration.between(then, now)
        val sec = diff.seconds
        return when {
            sec < 15 -> "právě teď"
            sec < 60 -> "před ${sec} s"
            sec < 3600 -> "před ${sec / 60} min"
            sec < 86400 -> "dnes v ${timeFormatter.format(then)}"
            else -> dateTimeFormatter.format(then)
        }
    }

    fun formatShortTime(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        return timeFormatter.format(Instant.ofEpochMilli(epochMs))
    }

    fun formatIsoTimestamp(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        return try {
            val instant = Instant.parse(iso)
            val now = Instant.now()
            val diff = Duration.between(instant, now)
            when {
                diff.seconds in 0..86399 -> timeFormatter.format(instant)
                else -> dateTimeFormatter.format(instant)
            }
        } catch (_: Exception) {
            iso.take(16).replace('T', ' ')
        }
    }
}
