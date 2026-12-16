package cz.daciaspring.app.ui.schedules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.daciaspring.app.data.api.dto.EvProgramDto
import cz.daciaspring.app.data.api.dto.EvProgramType
import cz.daciaspring.app.data.local.ScheduleProfileEntity
import cz.daciaspring.app.util.Formatters
import cz.daciaspring.app.util.SpringChargeCalculator
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChargingSchedulesScreen(
    viewModel: ChargingSchedulesViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showWindowTimePicker by remember { mutableStateOf(false) }
    var showTargetFinishTimePicker by remember { mutableStateOf(false) }
    var overrideTargetSoc by remember { mutableStateOf<Int?>(null) }
    var editingProgramIndex by remember { mutableStateOf<Int?>(null) } // null = closed, -1 = new, >=0 = edit existing
    var selectedProfileForAction by remember { mutableStateOf<ScheduleProfileEntity?>(null) }
    var showSaveProfileDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    val settings = state.settings
    val isScheduledMode = settings.chargeModeRq.equals("SCHEDULED", ignoreCase = true)
    val hasPreconditioningProgram = settings.programs.any {
        val type = EvProgramType.fromWire(it.programType)
        type == EvProgramType.CHARGE_AND_PRECONDITIONING || type == EvProgramType.PRECONDITIONING
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Časy nabíjení")
                        if (state.vehicleName.isNotBlank()) {
                            Text(
                                text = state.vehicleName,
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
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshFromServer(forceOverwrite = true) },
                        enabled = !state.isLoading && !state.isSaving
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Načíst z vozu")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.hasUnsavedChanges) "Neuložené změny" else "Synchronizováno",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.hasUnsavedChanges) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Programů: ${settings.programs.size} (aktivních: ${settings.programs.count { it.programActivationStatus }})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { viewModel.saveToVehicle() },
                        enabled = !state.isSaving && !state.isLoading
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Uložit do vozu")
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.isLoading || state.isSaving) {
                item(key = "progress") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            state.saveStatusLabel?.let { statusText ->
                item(key = "save_status") {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statusText,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            TextButton(onClick = { viewModel.cancelSave() }) {
                                Text("Zrušit")
                            }
                        }
                    }
                }
            }

            state.errorMessage?.let { err ->
                item(key = "error") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // Card 0: One-click schedule profiles
            item(key = "quick_profiles") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Rychlé profily (1 klepnutí)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Klepnutím na profil přepnete celou sadu časů",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.profiles.forEach { profile ->
                                AssistChip(
                                    onClick = { selectedProfileForAction = profile },
                                    enabled = !state.isSaving,
                                    label = { Text(profile.name) }
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { showSaveProfileDialog = true },
                            enabled = !state.isSaving,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Uložit aktuální časy jako profil")
                        }
                    }
                }
            }

            // Card 0.5: Smart backward calculation from target finish time (default +40 min reserve)
            item(key = "target_finish_calculator") {
                val (targetH, targetM) = parseHhMm(state.targetFinishTimeHhMm, 7, 0)
                val effectiveTargetSoc = overrideTargetSoc ?: state.vehicleSocTarget ?: 80
                val currentSoc = state.currentBatteryLevel
                val czLocale = Locale("cs", "CZ")
                val plan = currentSoc?.let { soc ->
                    SpringChargeCalculator.planForTargetFinishTime(
                        currentSoc = soc,
                        targetSoc = effectiveTargetSoc,
                        targetFinishHour = targetH,
                        targetFinishMinute = targetM,
                        chargerPreset = state.defaultChargerPreset,
                        reserveMinutes = state.targetFinishReserveMinutes
                    )
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Nabít do cílového času",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Dopočítá začátek podle stavu baterie (${state.defaultChargerPreset.shortLabel} + ${state.targetFinishReserveMinutes} min rezerva)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Target finish time row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Cílový čas (dokdy nabít)", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "Např. čas ranního odjezdu",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(onClick = { showTargetFinishTimePicker = true }) {
                                Text(
                                    text = state.targetFinishTimeHhMm,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Quick target clock presets
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("06:00", "06:30", "07:00", "08:00").forEach { presetTime ->
                                FilterChip(
                                    selected = state.targetFinishTimeHhMm == presetTime,
                                    onClick = { viewModel.setTargetFinishTime(presetTime) },
                                    label = { Text(presetTime) }
                                )
                            }
                        }

                        // Target SoC for calculation & reserve selector
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val autoLimit = state.vehicleSocTarget ?: 80
                            FilterChip(
                                selected = overrideTargetSoc == null,
                                onClick = { overrideTargetSoc = null },
                                label = { Text("Limit vozu ($autoLimit %)") }
                            )
                            listOf(80, 90, 100).filter { it != autoLimit }.forEach { pct ->
                                FilterChip(
                                    selected = overrideTargetSoc == pct,
                                    onClick = { overrideTargetSoc = pct },
                                    label = { Text("Cíl $pct %") }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Časová rezerva",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(20, 40, 60).forEach { mins ->
                                    FilterChip(
                                        selected = state.targetFinishReserveMinutes == mins,
                                        onClick = { viewModel.setTargetFinishReserveMinutes(mins) },
                                        label = { Text("+$mins min") }
                                    )
                                }
                            }
                        }

                        // Live calculation preview
                        Surface(
                            color = when {
                                plan?.startsImmediatelyWarning == true -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                when {
                                    plan == null -> {
                                        Text(
                                            text = "Stav baterie zatím není načtený — obnovte nejprve data vozu na hlavní obrazovce.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    plan.alreadyAtTarget -> {
                                        Text(
                                            text = "Baterie už má ${plan.currentSoc} % (cíl ${plan.targetSoc} %) — není potřeba nabíjet.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }

                                    else -> {
                                        val chargeDur = Formatters.formatRemainingMinutes(plan.chargingMinutes)
                                            ?: "${plan.chargingMinutes} min"
                                        val totalDur = Formatters.formatRemainingMinutes(plan.totalWindowMinutes)
                                            ?: "${plan.totalWindowMinutes} min"
                                        val textColor = if (plan.startsImmediatelyWarning) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                        Text(
                                            text = "${plan.currentSoc} % → ${plan.targetSoc} % (${String.format(czLocale, "%.1f kWh", plan.neededBatteryKwh)}) · ${plan.chargerPreset.label}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = textColor.copy(alpha = 0.85f)
                                        )
                                        Text(
                                            text = "Nabíjení ~$chargeDur + ${plan.reserveMinutes} min rezerva → okno $totalDur",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = textColor
                                        )
                                        Text(
                                            text = "Okno nabíjení: ${plan.recommendedStartHhMm} → ${plan.windowEndHhMm}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = textColor
                                        )
                                        if (plan.startsImmediatelyWarning) {
                                            val shortStr = Formatters.formatRemainingMinutes(plan.shortfallMinutes)
                                                ?: "${plan.shortfallMinutes} min"
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    Icons.Default.Warning,
                                                    contentDescription = null,
                                                    tint = textColor,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = "Do ${plan.targetFinishHhMm} už chybí ~$shortStr — nabíjení začne hned od ${plan.recommendedStartHhMm}.",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = textColor
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (plan != null && !plan.alreadyAtTarget) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.applyTargetFinishWindow(
                                            startHhMm = plan.recommendedStartHhMm,
                                            durationMinutes = plan.totalWindowMinutes,
                                            windowEndHhMm = plan.windowEndHhMm,
                                            saveImmediately = false
                                        )
                                    },
                                    enabled = !state.isSaving,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Vyplnit okno")
                                }
                                Button(
                                    onClick = {
                                        viewModel.applyTargetFinishWindow(
                                            startHhMm = plan.recommendedStartHhMm,
                                            durationMinutes = plan.totalWindowMinutes,
                                            windowEndHhMm = plan.windowEndHhMm,
                                            saveImmediately = true
                                        )
                                    },
                                    enabled = !state.isSaving,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Nastavit a uložit")
                                }
                            }
                        }
                    }
                }
            }

            // Card 1: Mode & Base Charging Window (low-tariff / off-peak window)
            item(key = "mode_and_window") {
                val computedWindowEnd = SpringChargeCalculator.formatWindowEndHhMm(
                    settings.chargeTimeStart,
                    settings.chargeDuration
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Režim a časové okno nabíjení",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (computedWindowEnd != null) {
                                Text(
                                    text = "${settings.chargeTimeStart} → $computedWindowEnd",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !isScheduledMode,
                                onClick = { viewModel.setChargeMode("ALWAYS") },
                                label = { Text("Okamžité nabíjení") },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = isScheduledMode,
                                onClick = { viewModel.setChargeMode("SCHEDULED") },
                                label = { Text("Plánované časy") },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        HorizontalDivider()

                        // Charge window start time
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.AccessTime, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Začátek okna nabíjení", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = if (computedWindowEnd != null) {
                                        "Auto může nabíjet od ${settings.chargeTimeStart} do $computedWindowEnd"
                                    } else {
                                        "Např. začátek nízkého tarifu (HDO)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(onClick = { showWindowTimePicker = true }) {
                                Text(
                                    text = settings.chargeTimeStart,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Charge window duration
                        val durationLabel = if (settings.chargeDuration > 1440) {
                            "Výchozí (${settings.chargeDuration} min)"
                        } else {
                            Formatters.formatRemainingMinutes(settings.chargeDuration) ?: "${settings.chargeDuration} min"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Délka okna nabíjení", style = MaterialTheme.typography.bodyMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val base = if (settings.chargeDuration > 1440) 480 else settings.chargeDuration
                                        viewModel.setChargeDurationMinutes(base - 30)
                                    }
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "Zkrátit")
                                }
                                Text(
                                    text = durationLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                IconButton(
                                    onClick = {
                                        val base = if (settings.chargeDuration > 1440) 480 else settings.chargeDuration
                                        viewModel.setChargeDurationMinutes(base + 30)
                                    }
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Prodloužit")
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(120 to "2 h", 240 to "4 h", 360 to "6 h", 480 to "8 h", 600 to "10 h").forEach { (mins, lbl) ->
                                FilterChip(
                                    selected = settings.chargeDuration == mins,
                                    onClick = { viewModel.setChargeDurationMinutes(mins) },
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        if (hasPreconditioningProgram && state.supportsHvacTargetTemperature) {
                            HorizontalDivider()
                            val temp = settings.preconditioningTemperature ?: 21.0
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Thermostat,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Teplota předehřevu v plánu", style = MaterialTheme.typography.bodyMedium)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { viewModel.adjustPreconditioningTemp(-0.5) }) {
                                        Icon(Icons.Default.Remove, contentDescription = "Snížit")
                                    }
                                    Text(
                                        text = String.format(Locale("cs", "CZ"), "%.1f °C", temp),
                                        fontWeight = FontWeight.Bold
                                    )
                                    IconButton(onClick = { viewModel.adjustPreconditioningTemp(0.5) }) {
                                        Icon(Icons.Default.Add, contentDescription = "Zvýšit")
                                    }
                                }
                            }
                        }

                        Formatters.formatIsoTimestamp(settings.lastSettingsUpdateTimestamp)?.let { ts ->
                            Text(
                                text = "Poslední aktualizace plánů v autě: $ts",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Section header for multiple programs
            item(key = "programs_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Časové programy (${settings.programs.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = { editingProgramIndex = -1 }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Přidat čas")
                    }
                }
            }

            if (settings.programs.isEmpty()) {
                item(key = "programs_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Zatím není nastavený žádný časový program",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Klepněte na „Přidat čas“ a nastavte si libovolný počet časů nabíjení pro různé dny v týdnu (např. pracovní dny vs. víkend). Poté uložte do vozu.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = settings.programs,
                    key = { idx, p -> "$idx-${p.programDepartureTime}-${p.programType}" }
                ) { index, program ->
                    ProgramCard(
                        program = program,
                        onToggle = { viewModel.toggleProgram(index, it) },
                        onEdit = { editingProgramIndex = index },
                        onDelete = { viewModel.deleteProgram(index) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showWindowTimePicker) {
        val (initH, initM) = parseHhMm(settings.chargeTimeStart, 22, 0)
        TimePickerDialogWrapper(
            title = "Začátek okna nabíjení",
            initialHour = initH,
            initialMinute = initM,
            onDismiss = { showWindowTimePicker = false },
            onConfirm = { h, m ->
                viewModel.setChargeTimeStart(formatHhMm(h, m))
                showWindowTimePicker = false
            }
        )
    }

    if (showTargetFinishTimePicker) {
        val (initH, initM) = parseHhMm(state.targetFinishTimeHhMm, 7, 0)
        TimePickerDialogWrapper(
            title = "Cílový čas nabití",
            initialHour = initH,
            initialMinute = initM,
            onDismiss = { showTargetFinishTimePicker = false },
            onConfirm = { h, m ->
                viewModel.setTargetFinishTime(formatHhMm(h, m))
                showTargetFinishTimePicker = false
            }
        )
    }

    editingProgramIndex?.let { idx ->
        val existing = if (idx >= 0) settings.programs.getOrNull(idx) else null
        ProgramEditorDialog(
            initial = existing ?: EvProgramDto(
                programActivationStatus = true,
                programType = EvProgramType.CHARGE.wireValue,
                programDepartureTime = "07:00"
            ),
            isNew = existing == null,
            onDismiss = { editingProgramIndex = null },
            onSave = { updatedProgram ->
                if (existing == null) {
                    viewModel.addProgram(updatedProgram)
                } else {
                    viewModel.updateProgram(idx, updatedProgram)
                }
                editingProgramIndex = null
            }
        )
    }

    selectedProfileForAction?.let { profile ->
        val modeLabel = if (profile.chargeModeRq.equals("SCHEDULED", ignoreCase = true)) "Plánované" else "Okamžité"
        AlertDialog(
            onDismissRequest = { selectedProfileForAction = null },
            title = { Text(profile.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Režim: $modeLabel · okno od ${profile.chargeTimeStart} (${Formatters.formatRemainingMinutes(profile.chargeDuration) ?: "${profile.chargeDuration} min"})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            viewModel.applyProfile(profile, saveImmediately = true)
                            selectedProfileForAction = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Použít a hned uložit do vozu")
                    }
                    FilledTonalButton(
                        onClick = {
                            viewModel.applyProfile(profile, saveImmediately = false)
                            selectedProfileForAction = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Jen načíst k úpravě")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            viewModel.deleteProfile(profile)
                            selectedProfileForAction = null
                        }
                    ) {
                        Text("Smazat", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { selectedProfileForAction = null }) {
                        Text("Zavřít")
                    }
                }
            }
        )
    }

    if (showSaveProfileDialog) {
        var profileNameDraft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveProfileDialog = false },
            title = { Text("Uložit jako profil") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Aktuální režim, časové okno a všech ${settings.programs.size} programů se uloží lokálně pro přepnutí jedním klepnutím.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = profileNameDraft,
                        onValueChange = { profileNameDraft = it },
                        label = { Text("Název profilu (např. Zima práce)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCurrentAsProfile(profileNameDraft)
                        showSaveProfileDialog = false
                    },
                    enabled = profileNameDraft.trim().isNotEmpty()
                ) {
                    Text("Uložit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveProfileDialog = false }) {
                    Text("Zrušit")
                }
            }
        )
    }
}

@Composable
private fun ProgramCard(
    program: EvProgramDto,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val type = EvProgramType.fromWire(program.programType)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (program.programActivationStatus) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = program.programDepartureTime,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (program.programActivationStatus) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Text(
                        text = "${type.labelCz} · ${program.activeDaysSummaryCz()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = program.programActivationStatus,
                    onCheckedChange = onToggle
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val days = listOf(
                        "Po" to program.programActivationMonday,
                        "Út" to program.programActivationTuesday,
                        "St" to program.programActivationWednesday,
                        "Čt" to program.programActivationThursday,
                        "Pá" to program.programActivationFriday,
                        "So" to program.programActivationSaturday,
                        "Ne" to program.programActivationSunday
                    )
                    days.forEach { (label, active) ->
                        Surface(
                            color = if (active) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = label,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Upravit čas")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Smazat čas")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProgramEditorDialog(
    initial: EvProgramDto,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (EvProgramDto) -> Unit
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var showTimePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nový čas nabíjení" else "Upravit čas nabíjení") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Departure / target time
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Cílový čas (odjezd)", style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton(onClick = { showTimePicker = true }) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = draft.programDepartureTime,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Type chips
                Text("Typ programu", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EvProgramType.entries.forEach { type ->
                        FilterChip(
                            selected = EvProgramType.fromWire(draft.programType) == type,
                            onClick = { draft = draft.copy(programType = type.wireValue) },
                            label = { Text(type.labelCz) }
                        )
                    }
                }

                // Days of week
                Text("Dny v týdnu", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = draft.programActivationMonday,
                        onClick = { draft = draft.copy(programActivationMonday = !draft.programActivationMonday) },
                        label = { Text("Po") }
                    )
                    FilterChip(
                        selected = draft.programActivationTuesday,
                        onClick = { draft = draft.copy(programActivationTuesday = !draft.programActivationTuesday) },
                        label = { Text("Út") }
                    )
                    FilterChip(
                        selected = draft.programActivationWednesday,
                        onClick = { draft = draft.copy(programActivationWednesday = !draft.programActivationWednesday) },
                        label = { Text("St") }
                    )
                    FilterChip(
                        selected = draft.programActivationThursday,
                        onClick = { draft = draft.copy(programActivationThursday = !draft.programActivationThursday) },
                        label = { Text("Čt") }
                    )
                    FilterChip(
                        selected = draft.programActivationFriday,
                        onClick = { draft = draft.copy(programActivationFriday = !draft.programActivationFriday) },
                        label = { Text("Pá") }
                    )
                    FilterChip(
                        selected = draft.programActivationSaturday,
                        onClick = { draft = draft.copy(programActivationSaturday = !draft.programActivationSaturday) },
                        label = { Text("So") }
                    )
                    FilterChip(
                        selected = draft.programActivationSunday,
                        onClick = { draft = draft.copy(programActivationSunday = !draft.programActivationSunday) },
                        label = { Text("Ne") }
                    )
                }

                // Quick day presets
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            draft = draft.copy(
                                programActivationMonday = true,
                                programActivationTuesday = true,
                                programActivationWednesday = true,
                                programActivationThursday = true,
                                programActivationFriday = true,
                                programActivationSaturday = false,
                                programActivationSunday = false
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Po–Pá", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            draft = draft.copy(
                                programActivationMonday = false,
                                programActivationTuesday = false,
                                programActivationWednesday = false,
                                programActivationThursday = false,
                                programActivationFriday = false,
                                programActivationSaturday = true,
                                programActivationSunday = true
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Víkend", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            draft = draft.copy(
                                programActivationMonday = true,
                                programActivationTuesday = true,
                                programActivationWednesday = true,
                                programActivationThursday = true,
                                programActivationFriday = true,
                                programActivationSaturday = true,
                                programActivationSunday = true
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Vše", fontSize = 12.sp) }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Program aktivní", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = draft.programActivationStatus,
                        onCheckedChange = { draft = draft.copy(programActivationStatus = it) }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draft) }) {
                Text(if (isNew) "Přidat" else "Hotovo")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Zrušit")
            }
        }
    )

    if (showTimePicker) {
        val (initH, initM) = parseHhMm(draft.programDepartureTime, 7, 0)
        TimePickerDialogWrapper(
            title = "Vyberte čas",
            initialHour = initH,
            initialMinute = initM,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                draft = draft.copy(programDepartureTime = formatHhMm(h, m))
                showTimePicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialogWrapper(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit
) {
    val pickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = pickerState) },
        confirmButton = {
            Button(onClick = { onConfirm(pickerState.hour, pickerState.minute) }) {
                Text("Vybrat")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Zrušit")
            }
        }
    )
}

private fun parseHhMm(value: String, fallbackHour: Int, fallbackMinute: Int): Pair<Int, Int> {
    val parts = value.trim().split(":")
    if (parts.size != 2) return fallbackHour to fallbackMinute
    val h = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: fallbackHour
    val m = parts[1].toIntOrNull()?.coerceIn(0, 59) ?: fallbackMinute
    return h to m
}

private fun formatHhMm(hour: Int, minute: Int): String {
    return String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}
