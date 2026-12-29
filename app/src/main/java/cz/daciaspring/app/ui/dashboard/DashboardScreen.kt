package cz.daciaspring.app.ui.dashboard

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.PowerOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.api.EndpointRegistry
import cz.daciaspring.app.data.api.dto.ChargeState
import cz.daciaspring.app.data.api.dto.EvProgramType
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.api.dto.PlugState
import cz.daciaspring.app.data.local.VehicleSnapshotEntity
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import cz.daciaspring.app.ui.theme.ChargingGreen
import cz.daciaspring.app.ui.theme.WarningAmber
import cz.daciaspring.app.util.ChargerPreset
import cz.daciaspring.app.util.Formatters
import cz.daciaspring.app.util.SpringChargeCalculator
import androidx.compose.material.icons.automirrored.filled.ShowChart
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenAccounts: (addImmediately: Boolean) -> Unit,
    onOpenSchedules: (vin: String) -> Unit,
    onOpenStats: (vin: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var showHornConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Spring Control",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        state.selectedVehicle?.let { sel ->
                            Text(
                                text = listOfNotNull(
                                    sel.vehicle.effectiveName,
                                    sel.vehicle.modelCode
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    if (state.selectedVehicle != null) {
                        IconButton(
                            onClick = { viewModel.refreshSelected(silent = false) },
                            enabled = !state.isRefreshing
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Obnovit stav")
                        }
                    }
                    IconButton(onClick = { onOpenAccounts(false) }) {
                        Icon(Icons.Default.ManageAccounts, contentDescription = "Účty a vozy")
                    }
                    IconButton(onClick = onOpenDiagnostics) {
                        Icon(Icons.Default.BugReport, contentDescription = "Diagnostika")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Nastavení")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        val selected = state.selectedVehicle

        if (selected == null) {
            EmptyWelcomeView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                onAddAccount = { onOpenAccounts(true) }
            )
            return@Scaffold
        }

        val caps = EndpointRegistry.capabilitiesFor(selected.vehicle.modelCode)
        val commandBusy = state.activeCommandLabel != null

        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.refreshSelected(silent = false) },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (state.isRefreshing || commandBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // Multi-vehicle quick switcher
                VehicleSwitcherRow(
                    vehicles = state.vehicles,
                    selectedVin = selected.vehicle.vin,
                    onSelect = { viewModel.selectVehicle(it) },
                    onAddAccount = { onOpenAccounts(true) }
                )

                // Active command / auto-retry banner with Cancel button
                state.activeCommandLabel?.let { label ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            TextButton(onClick = { viewModel.cancelActiveCommand() }) {
                                Text("Zrušit")
                            }
                        }
                    }
                } ?: if (state.cooldownSecondsRemaining > 0) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(
                            text = "Vůz zpracovává předchozí požadavek (~${state.cooldownSecondsRemaining} s). Další příkaz případně automaticky počká ve frontě.",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else Unit

                // App update available banner (from GitHub Releases)
                state.availableUpdate?.let { update ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "K dispozici je nová verze v${update.latestVersion}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Máte verzi v${update.currentVersion}. Stáhněte nové APK z GitHub Releases pro snadnou aktualizaci.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl))
                                        runCatching { context.startActivity(intent) }
                                    }
                                ) {
                                    Text("Stáhnout aktualizaci")
                                }
                                TextButton(
                                    onClick = { viewModel.dismissUpdateBanner(update.latestVersion) }
                                ) {
                                    Text("Později")
                                }
                            }
                        }
                    }
                }

                // Rate-limit circuit breaker banner
                if (state.rateLimitState.isBlocked()) {
                    val remMin = state.rateLimitState.remainingMinutes()
                    val untilStr = Formatters.formatShortTime(state.rateLimitState.blockedUntilEpochMs)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Pozastaveny automatické dotazy (do $untilStr, ~$remMin min)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = state.rateLimitState.reason
                                        ?: "Server Dacia omezil požadavky – widget i automatická obnova jsou dočasně pozastaveny.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(onClick = { viewModel.clearRateLimitPause() }) {
                                Text("Zrušit")
                            }
                        }
                    }
                }

                // Auth expired or refresh error banner
                StatusAndErrorSection(
                    selected = selected,
                    onRetry = { viewModel.refreshSelected(silent = false) },
                    onReauth = { onOpenAccounts(false) }
                )

                // Hero Battery & Charging card
                BatteryHeroCard(
                    modelCode = selected.vehicle.modelCode,
                    snapshot = selected.snapshot,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                // Local Spring 26.8 kWh charging estimate & 100% range card (0 API calls)
                ChargingCalculatorPreviewCard(
                    snapshot = selected.snapshot,
                    defaultChargerPreset = state.settings.defaultChargerPreset,
                    onOpenStats = { onOpenStats(selected.vehicle.vin) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                // Charge Limit (soc-levels) card directly on main screen
                if (caps.supportsSocLevels) {
                    SocLimitCard(
                        currentTarget = selected.snapshot?.socTarget,
                        enabled = !commandBusy,
                        onApplyTarget = { viewModel.setSocTarget(it) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // Charging Schedules summary card (ev/settings)
                if (caps.supportsEvSettingsSchedule) {
                    ChargingSchedulesSummaryCard(
                        evSettings = state.evSettings,
                        onOpenSchedules = { onOpenSchedules(selected.vehicle.vin) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // Charging + HVAC Controls card
                ControlsCard(
                    snapshot = selected.snapshot,
                    supportsChargeStop = caps.supportsChargeStop,
                    supportsHvacTargetTemperature = caps.supportsHvacTargetTemperature,
                    targetHvacTempC = state.targetHvacTempC,
                    enabled = !commandBusy,
                    onStartCharging = { viewModel.startCharging() },
                    onStopCharging = { viewModel.stopCharging() },
                    onAdjustTemp = { viewModel.adjustHvacTemp(it) },
                    onStartHvac = { viewModel.startHvac() },
                    onStopHvac = { viewModel.stopHvac() },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                // Horn & Lights card (confirmed supported on XBG2VE)
                if (caps.supportsHornLights) {
                    HornLightsCard(
                        enabled = !commandBusy,
                        onLights = { viewModel.triggerLights() },
                        onHornClick = { showHornConfirm = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // Bottom info tiles: Cockpit mileage + GPS Location
                CockpitAndLocationSection(
                    vehicleName = selected.vehicle.effectiveName,
                    snapshot = selected.snapshot,
                    enabled = !commandBusy,
                    onRefreshLocation = { viewModel.refreshLocation() },
                    onOpenMap = { lat, lon, label ->
                        val encodedLabel = Uri.encode(label)
                        val geoUri = Uri.parse("geo:$lat,$lon?q=$lat,$lon($encodedLabel)")
                        val intent = Intent(Intent.ACTION_VIEW, geoUri)
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }

    if (showHornConfirm) {
        AlertDialog(
            onDismissRequest = { showHornConfirm = false },
            title = { Text("Zatroubit?") },
            text = { Text("Vůz krátce zatroubí, abyste jej snadněji našli na parkovišti.") },
            confirmButton = {
                Button(onClick = {
                    showHornConfirm = false
                    viewModel.triggerHorn()
                }) {
                    Text("Zatroubit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showHornConfirm = false }) {
                    Text("Zrušit")
                }
            }
        )
    }
}

@Composable
private fun EmptyWelcomeView(
    modifier: Modifier,
    onAddAccount: () -> Unit
) {
    Column(
        modifier = modifier.padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.DirectionsCar,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Vítejte ve Spring Control",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Rychlý přehled baterie, limitu nabíjení, předehřevu a polohy pro Dacii Spring (včetně podpory více účtů a více vozů).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAddAccount) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Přihlásit účet My Dacia")
        }
    }
}

@Composable
private fun VehicleSwitcherRow(
    vehicles: List<VehicleWithSnapshot>,
    selectedVin: String,
    onSelect: (String) -> Unit,
    onAddAccount: () -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(vehicles, key = { it.vehicle.vin }) { item ->
            val isSelected = item.vehicle.vin == selectedVin
            val socSuffix = item.snapshot?.batteryLevel?.let { " · $it %" } ?: ""
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(item.vehicle.vin) },
                label = {
                    Text(
                        text = "${item.vehicle.effectiveName}$socSuffix",
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (ChargeState.fromCode(item.snapshot?.chargingStatus)?.isCharging == true) {
                            Icons.Default.Bolt
                        } else {
                            Icons.Default.DirectionsCar
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }
        item(key = "add_vehicle_chip") {
            AssistChip(
                onClick = onAddAccount,
                label = { Text("Přidat účet") },
                leadingIcon = {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            )
        }
    }
}

@Composable
private fun StatusAndErrorSection(
    selected: VehicleWithSnapshot,
    onRetry: () -> Unit,
    onReauth: () -> Unit
) {
    val snap = selected.snapshot
    val account = selected.account

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Sync timestamps line
        val fetchedText = Formatters.formatRelativeEpochMs(snap?.lastFetchedEpochMs ?: 0L)
        val carTimeText = Formatters.formatIsoTimestamp(snap?.batteryTimestamp)
        Text(
            text = buildString {
                append("Stažen stav: $fetchedText")
                if (carTimeText != null) append(" · data z vozu: $carTimeText")
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (account?.needsReauth == true) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Přihlášení účtu ${account.email} vypršelo",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = "Zobrazena jsou poslední uložená data z cache.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    TextButton(onClick = onReauth) {
                        Text("Obnovit")
                    }
                }
            }
        } else if (!snap?.lastRefreshError.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (snap!!.lastRefreshErrorIsNetwork) Icons.Default.WifiOff else Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (snap.lastRefreshErrorIsNetwork) "Chyba sítě" else "Chyba serveru Dacia/Renault",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = snap.lastRefreshError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    TextButton(onClick = onRetry) {
                        Text("Znovu")
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryHeroCard(
    modelCode: String?,
    snapshot: VehicleSnapshotEntity?,
    modifier: Modifier = Modifier
) {
    val soc = snapshot?.batteryLevel
    val rangeKm = snapshot?.batteryAutonomyKm
    val plugState = PlugState.fromCode(snapshot?.plugStatus)
    val chargeState = ChargeState.fromCode(snapshot?.chargingStatus)
    val isCharging = chargeState?.isCharging == true

    val ringColor = when {
        isCharging -> ChargingGreen
        soc != null && soc <= 15 -> MaterialTheme.colorScheme.error
        soc != null && soc <= 30 -> WarningAmber
        else -> MaterialTheme.colorScheme.primary
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Circular SoC Gauge
                Box(
                    modifier = Modifier.size(112.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(
                            color = trackColor,
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            style = stroke
                        )
                        val sweep = ((soc ?: 0).coerceIn(0, 100) / 100f) * 270f
                        if (sweep > 0f) {
                            drawArc(
                                color = ringColor,
                                startAngle = 135f,
                                sweepAngle = sweep,
                                useCenter = false,
                                style = stroke
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (soc != null) "$soc %" else "— %",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = ringColor
                        )
                        if (snapshot?.socTarget != null) {
                            Text(
                                text = "cíl ${snapshot.socTarget} %",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.width(18.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (rangeKm != null) "$rangeKm km" else "— km",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Odhadovaný dojezd",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(2.dp))

                    // Plug status row
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (plugState == PlugState.PLUGGED) Icons.Default.Power else Icons.Default.PowerOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (plugState == PlugState.PLUGGED) ChargingGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = plugState.labelCz,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Charging status row
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (isCharging) ChargingGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = chargeState?.displayLabelCz(modelCode, plugState) ?: "Stav nabíjení neznámý",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCharging) ChargingGreen else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Extra telemetry strip (charging power, remaining time, battery temp)
            val powerStr = snapshot?.chargingInstantaneousPowerKw?.takeIf { it > 0.05 }?.let { Formatters.formatPowerKw(it) }
            val remStr = Formatters.formatRemainingMinutes(snapshot?.chargingRemainingTimeMin)
            val tempStr = snapshot?.batteryTemperatureC?.let { "$it °C" }
            val energyStr = snapshot?.batteryAvailableEnergyKwh?.let { "$it kWh" }

            if (powerStr != null || remStr != null || tempStr != null || energyStr != null) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    powerStr?.let { MetricPill("Výkon", it) }
                    remStr?.let { MetricPill("Zbývá", it) }
                    tempStr?.let { MetricPill("Baterie", it) }
                    energyStr?.let { MetricPill("Energie", it) }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SocLimitCard(
    currentTarget: Int?,
    enabled: Boolean,
    onApplyTarget: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var sliderValue by remember(currentTarget) {
        mutableFloatStateOf((currentTarget ?: 80).coerceIn(ApiConstants.MIN_SOC_TARGET, ApiConstants.MAX_SOC_TARGET).toFloat())
    }
    val roundedSlider = ((sliderValue / ApiConstants.SOC_STEP).roundToInt() * ApiConstants.SOC_STEP)
        .coerceIn(ApiConstants.MIN_SOC_TARGET, ApiConstants.MAX_SOC_TARGET)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.EvStation, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Limit nabíjení",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = currentTarget?.let { "Aktuálně $it %" } ?: "—",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Quick one-tap presets: 80 % / 90 % / 100 %
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(80, 90, 100).forEach { preset ->
                    val selected = currentTarget == preset
                    if (selected) {
                        Button(
                            onClick = { onApplyTarget(preset) },
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Text("$preset %", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = {
                                sliderValue = preset.toFloat()
                                onApplyTarget(preset)
                            },
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Text("$preset %")
                        }
                    }
                }
            }

            // Fine slider 55%..100% step 5%
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "55 %",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    valueRange = ApiConstants.MIN_SOC_TARGET.toFloat()..ApiConstants.MAX_SOC_TARGET.toFloat(),
                    steps = (ApiConstants.MAX_SOC_TARGET - ApiConstants.MIN_SOC_TARGET) / ApiConstants.SOC_STEP - 1,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )
                Text(
                    text = "100 %",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (roundedSlider != currentTarget) {
                OutlinedButton(
                    onClick = { onApplyTarget(roundedSlider) },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Nastavit vlastní limit na $roundedSlider %")
                }
            }
        }
    }
}

@Composable
private fun ControlsCard(
    snapshot: VehicleSnapshotEntity?,
    supportsChargeStop: Boolean,
    supportsHvacTargetTemperature: Boolean,
    targetHvacTempC: Double,
    enabled: Boolean,
    onStartCharging: () -> Unit,
    onStopCharging: () -> Unit,
    onAdjustTemp: (Double) -> Unit,
    onStartHvac: () -> Unit,
    onStopHvac: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hvacStatusRaw = snapshot?.hvacStatus
    val hvacRunning = hvacStatusRaw.equals("on", ignoreCase = true) ||
        hvacStatusRaw.equals("running", ignoreCase = true)
    val czLocale = Locale("cs", "CZ")

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Ovládání vozu",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            // Charging controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onStartCharging,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Spustit nabíjení")
                }
                if (supportsChargeStop) {
                    OutlinedButton(
                        onClick = onStopCharging,
                        enabled = enabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Zastavit")
                    }
                }
            }

            HorizontalDivider()

            // HVAC status header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.AcUnit,
                    contentDescription = null,
                    tint = if (hvacRunning) ChargingGreen else MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Předehřev / klimatizace",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = buildString {
                            append("Stav: ")
                            append(
                                when {
                                    hvacRunning -> "Aktivní"
                                    hvacStatusRaw.equals("off", ignoreCase = true) -> "Vypnuto"
                                    !hvacStatusRaw.isNullOrBlank() -> hvacStatusRaw
                                    else -> "—"
                                }
                            )
                            snapshot?.externalTemperatureC?.let {
                                append(" · venku ${String.format(czLocale, "%.1f", it)} °C")
                            }
                            snapshot?.internalTemperatureC?.let {
                                append(" · uvnitř ${String.format(czLocale, "%.1f", it)} °C")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Target temp selector row (only for models supporting automatic target temperature)
            if (supportsHvacTargetTemperature) {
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
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Cílová teplota", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onAdjustTemp(-0.5) }, enabled = enabled) {
                            Icon(Icons.Default.Remove, contentDescription = "Snížit teplotu")
                        }
                        Text(
                            text = String.format(czLocale, "%.1f °C", targetHvacTempC),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { onAdjustTemp(0.5) }, enabled = enabled) {
                            Icon(Icons.Default.Add, contentDescription = "Zvýšit teplotu")
                        }
                    }
                }
            } else {
                Text(
                    text = "Dacia Spring nepodporuje nastavení cílové teploty – předehřev topí/chladí podle manuálního nastavení vozu.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onStartHvac,
                    enabled = enabled,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Icon(Icons.Default.AcUnit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Spustit předehřev")
                }
                OutlinedButton(
                    onClick = onStopHvac,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Vypnout")
                }
            }
        }
    }
}

@Composable
private fun HornLightsCard(
    enabled: Boolean,
    onLights: () -> Unit,
    onHornClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Vyhledání vozu",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onLights,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FlashlightOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Bliknout")
                }
                OutlinedButton(
                    onClick = onHornClick,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Zatroubit")
                }
            }
        }
    }
}

@Composable
private fun CockpitAndLocationSection(
    vehicleName: String,
    snapshot: VehicleSnapshotEntity?,
    enabled: Boolean,
    onRefreshLocation: () -> Unit,
    onOpenMap: (lat: Double, lon: Double, label: String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Odometer / Cockpit tile
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Najeté kilometry",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = Formatters.formatMileage(snapshot?.totalMileageKm),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // GPS Location tile
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GPS poloha",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val lat = snapshot?.gpsLatitude
                        val lon = snapshot?.gpsLongitude
                        Text(
                            text = if (lat != null && lon != null) {
                                String.format(Locale.US, "%.5f, %.5f", lat, lon)
                            } else {
                                "Poloha zatím není k dispozici"
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Formatters.formatIsoTimestamp(snapshot?.locationTimestamp)?.let { ts ->
                            Text(
                                text = "Aktualizováno: $ts",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onRefreshLocation, enabled = enabled) {
                        Icon(Icons.Default.MyLocation, contentDescription = "Aktualizovat polohu")
                    }
                }

                val lat = snapshot?.gpsLatitude
                val lon = snapshot?.gpsLongitude
                if (lat != null && lon != null) {
                    FilledTonalButton(
                        onClick = { onOpenMap(lat, lon, vehicleName) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Otevřít v Mapách")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChargingSchedulesSummaryCard(
    evSettings: EvSettingsDto?,
    onOpenSchedules: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePrograms = evSettings?.programs?.filter { it.programActivationStatus }.orEmpty()
    val isScheduled = evSettings?.chargeModeRq.equals("SCHEDULED", ignoreCase = true)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Plány nabíjení",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = when {
                        evSettings == null -> "—"
                        isScheduled -> "Plánované"
                        else -> "Okamžité"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (evSettings == null) {
                Text(
                    text = "Klepněte pro načtení a nastavení více časů nabíjení ve voze.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val endHhMm = SpringChargeCalculator.formatWindowEndHhMm(evSettings.chargeTimeStart, evSettings.chargeDuration)
                val windowText = buildString {
                    if (endHhMm != null) {
                        append("Okno: ${evSettings.chargeTimeStart} → $endHhMm")
                    } else {
                        append("Okno: od ${evSettings.chargeTimeStart}")
                    }
                    if (evSettings.chargeDuration in 1..1440) {
                        Formatters.formatRemainingMinutes(evSettings.chargeDuration)?.let { append(" ($it)") }
                    }
                }
                Text(
                    text = "$windowText · Aktivních časů: ${activePrograms.size}/${evSettings.programs.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (activePrograms.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        activePrograms.take(4).forEach { prog ->
                            Text(
                                text = "• ${prog.programDepartureTime} – ${EvProgramType.fromWire(prog.programType).labelCz} (${prog.activeDaysSummaryCz()})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (activePrograms.size > 4) {
                            Text(
                                text = "… a další (${activePrograms.size - 4})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            FilledTonalButton(
                onClick = onOpenSchedules,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nastavit časy a profily nabíjení")
            }
        }
    }
}

@Composable
private fun ChargingCalculatorPreviewCard(
    snapshot: VehicleSnapshotEntity?,
    defaultChargerPreset: ChargerPreset,
    onOpenStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    val soc = snapshot?.batteryLevel
    val target = (snapshot?.socTarget ?: 80).let { t ->
        if (soc != null && soc >= t) 100 else t
    }
    val fullRange = SpringChargeCalculator.estimateFullRangeKm(soc, snapshot?.batteryAutonomyKm)
    val calc = if (soc != null && soc < target) SpringChargeCalculator.calculate(soc, target) else null
    val czLocale = Locale("cs", "CZ")

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Odhad nabíjení & dojezdu",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (fullRange != null) {
                    Text(
                        text = "100 % ≈ $fullRange km",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            val defaultEst = calc?.estimateFor(defaultChargerPreset)
            if (calc != null && defaultEst != null) {
                val durationStr = Formatters.formatRemainingMinutes(defaultEst.estimatedMinutes)
                    ?: "${defaultEst.estimatedMinutes} min"
                val finishClock = SpringChargeCalculator.formatEstimatedFinishClock(defaultEst.estimatedMinutes)
                Text(
                    text = "${calc.currentSoc} % → ${calc.targetSoc} % (${String.format(czLocale, "%.1f kWh", calc.neededBatteryKwh)}) · ${defaultEst.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Předpokládaný čas nabití: ~$durationStr (při startu teď kolem $finishClock)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            } else {
                Text(
                    text = "Lokální kalkulačka pro Spring (26,8 kWh · ${defaultChargerPreset.shortLabel}) a graf vývoje dojezdu bez dalších dotazů na server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onOpenStats,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Kalkulačka & grafy")
            }
        }
    }
}


