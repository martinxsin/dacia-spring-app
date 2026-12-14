package cz.daciaspring.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.data.local.AppSettings
import cz.daciaspring.app.data.local.VehicleHistoryPointEntity
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import cz.daciaspring.app.util.ChargerPreset
import cz.daciaspring.app.util.Formatters
import cz.daciaspring.app.util.SpringChargeCalculator
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    container: AppContainer,
    vin: String,
    onBack: () -> Unit
) {
    val history by container.vehicleRepository.observeHistory(vin)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by container.settingsStore.settingsFlow
        .collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    var vehicle by remember { mutableStateOf<VehicleWithSnapshot?>(null) }

    LaunchedEffect(vin) {
        vehicle = container.vehicleRepository.getVehicle(vin)
    }

    val snap = vehicle?.snapshot
    val initialFrom = (snap?.batteryLevel ?: 35).coerceIn(5, 95).toFloat()
    val initialTo = (snap?.socTarget ?: 80).coerceIn(initialFrom.roundToInt(), 100).toFloat()

    var fromSoc by remember(snap?.batteryLevel) { mutableFloatStateOf(initialFrom) }
    var toSoc by remember(snap?.socTarget, snap?.batteryLevel) {
        mutableFloatStateOf(
            if (initialTo <= initialFrom) 100f else initialTo
        )
    }

    val safeFrom = fromSoc.roundToInt().coerceIn(0, 99)
    val safeTo = toSoc.roundToInt().coerceIn(safeFrom, 100)
    val calc = remember(safeFrom, safeTo) { SpringChargeCalculator.calculate(safeFrom, safeTo) }
    val localStats = remember(history) { SpringChargeCalculator.computeLocalStats(history) }
    val currentFullRange = SpringChargeCalculator.estimateFullRangeKm(snap?.batteryLevel, snap?.batteryAutonomyKm)
    val defaultPreset = settings.defaultChargerPreset
    val czLocale = Locale("cs", "CZ")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Kalkulačka & statistiky")
                        vehicle?.vehicle?.effectiveName?.let { name ->
                            Text(
                                text = "$name · 0 dotazů na server",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Card 1: Interactive Dacia Spring (26.8 kWh) Charging Calculator
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kalkulačka nabíjení Spring (26,8 kWh)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Výchozí nabíječka pro přehled: ${defaultPreset.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Default charger selector chips
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChargerPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = preset == defaultPreset,
                                onClick = {
                                    scope.launch { container.settingsStore.setDefaultChargerPreset(preset) }
                                },
                                label = { Text(preset.shortLabel) }
                            )
                        }
                    }

                    // From SoC slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Aktuální / výchozí stav", style = MaterialTheme.typography.bodyMedium)
                        Text("$safeFrom %", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = fromSoc,
                        onValueChange = { next ->
                            fromSoc = next
                            if (toSoc < next) toSoc = next
                        },
                        valueRange = 0f..95f
                    )

                    // Target SoC slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Cílové nabití", style = MaterialTheme.typography.bodyMedium)
                        Text("$safeTo %", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = toSoc,
                        onValueChange = { next ->
                            toSoc = next.coerceAtLeast(fromSoc)
                        },
                        valueRange = 10f..100f
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        snap?.batteryLevel?.let { curr ->
                            FilterChip(
                                selected = safeFrom == curr && safeTo == (snap.socTarget ?: 80),
                                onClick = {
                                    fromSoc = curr.toFloat()
                                    toSoc = (snap.socTarget ?: 80).coerceAtLeast(curr).toFloat()
                                },
                                label = { Text("Aktuální → limit") }
                            )
                        }
                        listOf(80, 90, 100).forEach { target ->
                            FilterChip(
                                selected = safeTo == target,
                                onClick = {
                                    if (fromSoc > target) fromSoc = (target - 10).coerceAtLeast(0).toFloat()
                                    toSoc = target.toFloat()
                                },
                                label = { Text("Do $target %") }
                            )
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = if (calc.neededBatteryKwh <= 0.01) {
                            "Baterie už je na cílové hodnotě ($safeTo %)."
                        } else {
                            "Potřeba dodat do baterie: ${String.format(czLocale, "%.1f kWh", calc.neededBatteryKwh)} ($safeFrom % → $safeTo %)"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    val orderedEstimates = remember(calc, defaultPreset) {
                        calc.estimates.sortedByDescending { it.preset == defaultPreset }
                    }
                    orderedEstimates.forEach { est ->
                        val isDefault = est.preset == defaultPreset
                        val durationText = Formatters.formatRemainingMinutes(est.estimatedMinutes) ?: "${est.estimatedMinutes} min"
                        val finishText = SpringChargeCalculator.formatEstimatedFinishClock(est.estimatedMinutes)
                        Surface(
                            color = if (isDefault) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (isDefault) 10.dp else 0.dp, vertical = if (isDefault) 8.dp else 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isDefault) "${est.label} · výchozí" else est.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isDefault) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isDefault) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "při startu teď hotovo kolem $finishText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isDefault) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "~$durationText",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Card 2: Local Cache Statistics Summary
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Statistiky z lokální cache",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatMetric(
                            label = "Dojezd při 100 %",
                            value = (currentFullRange ?: localStats.latestFullRangeKm)?.let { "$it km" } ?: "—"
                        )
                        StatMetric(
                            label = "Průměr (30 dní)",
                            value = localStats.avg30dFullRangeKm?.let { "$it km" } ?: "—"
                        )
                        StatMetric(
                            label = "Rozsah (30 dní)",
                            value = if (localStats.min30dFullRangeKm != null && localStats.max30dFullRangeKm != null) {
                                "${localStats.min30dFullRangeKm}–${localStats.max30dFullRangeKm} km"
                            } else "—"
                        )
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatMetric(
                            label = "Najeto za 7 dní",
                            value = localStats.kmLast7Days?.let { "${it.roundToInt()} km" } ?: "—"
                        )
                        StatMetric(
                            label = "Najeto za 30 dní",
                            value = localStats.kmLast30Days?.let { "${it.roundToInt()} km" } ?: "—"
                        )
                        StatMetric(
                            label = "Uložených záznamů",
                            value = localStats.sampleCount.toString()
                        )
                    }
                }
            }

            // Card 3: Estimated 100% Range History Chart
            val rangePoints = remember(history) {
                history.filter { it.estimatedFullRangeKm != null }.takeLast(40)
            }
            HistoryLineChartCard(
                title = "Vývoj přepočteného dojezdu při 100 %",
                subtitle = "Ukazuje sezónní vliv teploty a stylu jízdy (zima vs. léto)",
                points = rangePoints.map { it.recordedAtEpochMs to it.estimatedFullRangeKm!!.toFloat() },
                unitSuffix = " km",
                lineColor = MaterialTheme.colorScheme.primary
            )

            // Card 4: Battery SoC History Chart
            val socPoints = remember(history) {
                history.filter { it.batteryLevel != null }.takeLast(40)
            }
            HistoryLineChartCard(
                title = "Vývoj nabití baterie (SoC)",
                subtitle = "Poslední lokálně uložené snímky stavu baterie",
                points = socPoints.map { it.recordedAtEpochMs to it.batteryLevel!!.toFloat() },
                unitSuffix = " %",
                lineColor = MaterialTheme.colorScheme.tertiary,
                fixedMin = 0f,
                fixedMax = 100f
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun HistoryLineChartCard(
    title: String,
    subtitle: String,
    points: List<Pair<Long, Float>>,
    unitSuffix: String,
    lineColor: Color,
    fixedMin: Float? = null,
    fixedMax: Float? = null
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    val dateFmt = remember {
        DateTimeFormatter.ofPattern("d.M.", Locale("cs", "CZ")).withZone(ZoneId.systemDefault())
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = null, tint = lineColor)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (points.size < 2) {
                Text(
                    text = "Graf se vykreslí automaticky po uložení alespoň 2 různých stavů z vašeho Springu (zatím záznamů: ${points.size}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val rawMin = fixedMin ?: points.minOf { it.second }
                val rawMax = fixedMax ?: points.maxOf { it.second }
                val minVal = if (fixedMin != null) rawMin else (rawMin - 10f).coerceAtLeast(0f)
                val maxVal = if (fixedMax != null) rawMax else (rawMax + 10f).coerceAtLeast(minVal + 10f)
                val span = (maxVal - minVal).coerceAtLeast(1f)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Max: ${points.maxOf { it.second }.roundToInt()}$unitSuffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Min: ${points.minOf { it.second }.roundToInt()}$unitSuffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .padding(vertical = 4.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    // 3 subtle horizontal grid lines
                    for (i in 0..2) {
                        val y = h * i / 2f
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                    }

                    val path = Path()
                    val stepX = w / (points.size - 1).coerceAtLeast(1)
                    points.forEachIndexed { idx, (_, value) ->
                        val x = idx * stepX
                        val normY = ((value - minVal) / span).coerceIn(0f, 1f)
                        val y = h - normY * h
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    points.forEachIndexed { idx, (_, value) ->
                        val x = idx * stepX
                        val normY = ((value - minVal) / span).coerceIn(0f, 1f)
                        val y = h - normY * h
                        drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = Offset(x, y))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = dateFmt.format(Instant.ofEpochMilli(points.first().first)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = dateFmt.format(Instant.ofEpochMilli(points.last().first)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
