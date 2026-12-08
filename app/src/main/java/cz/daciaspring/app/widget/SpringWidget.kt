package cz.daciaspring.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cz.daciaspring.app.MainActivity
import cz.daciaspring.app.SpringApp
import cz.daciaspring.app.data.api.dto.ChargeState
import cz.daciaspring.app.data.api.dto.PlugState
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import cz.daciaspring.app.util.Formatters

class SpringWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as SpringApp
        val manager = GlanceAppWidgetManager(context)
        val appWidgetId = runCatching { manager.getAppWidgetId(id) }.getOrDefault(-1)
        val boundVin = if (appWidgetId != -1) WidgetPrefs.getVinForWidget(context, appWidgetId) else null

        val allVehicles = runCatching { app.container.vehicleRepository.getVehicles() }.getOrDefault(emptyList())
        val item = allVehicles.firstOrNull { it.vehicle.vin == boundVin } ?: allVehicles.firstOrNull()

        provideContent {
            WidgetContent(context = context, item = item)
        }
    }

    @Composable
    private fun WidgetContent(context: Context, item: VehicleWithSnapshot?) {
        val bgColor = ColorProvider(Color(0xFF1A241E))
        val textPrimary = ColorProvider(Color(0xFFF1F5F2))
        val textSecondary = ColorProvider(Color(0xFFA9B9AE))
        val accentLime = ColorProvider(Color(0xFFA3E635))
        val chipBg = ColorProvider(Color(0xFF2B3B31))

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (item != null) {
                putExtra(MainActivity.EXTRA_VIN, item.vehicle.vin)
            }
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bgColor)
                .cornerRadius(18.dp)
                .padding(14.dp)
                .clickable(actionStartActivity(openIntent)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item == null) {
                Text(
                    text = "Spring Control",
                    style = TextStyle(color = accentLime, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                )
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    text = "Přihlaste účet Dacia v aplikaci",
                    style = TextStyle(color = textSecondary, fontSize = 12.sp)
                )
                return@Column
            }

            val snap = item.snapshot
            val soc = snap?.batteryLevel
            val rangeKm = snap?.batteryAutonomyKm
            val chargeState = ChargeState.fromCode(snap?.chargingStatus)
            val plugState = PlugState.fromCode(snap?.plugStatus)
            val isCharging = chargeState?.isCharging == true

            // Header row: vehicle name + refresh button
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.vehicle.effectiveName,
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                    style = TextStyle(
                        color = textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    text = "↻ Obnovit",
                    modifier = GlanceModifier
                        .background(chipBg)
                        .cornerRadius(10.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clickable(actionRunCallback<RefreshWidgetAction>()),
                    style = TextStyle(
                        color = accentLime,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }

            Spacer(GlanceModifier.height(6.dp))

            // Main metrics: SoC % and Range
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = if (soc != null) "$soc %" else "— %",
                    style = TextStyle(
                        color = if (isCharging) ColorProvider(Color(0xFF4ADE80)) else accentLime,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(GlanceModifier.width(12.dp))
                Text(
                    text = if (rangeKm != null) "$rangeKm km" else "— km",
                    style = TextStyle(
                        color = textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
                Spacer(GlanceModifier.defaultWeight())
                if (snap?.socTarget != null) {
                    Text(
                        text = "Limit ${snap.socTarget} %",
                        style = TextStyle(color = textSecondary, fontSize = 11.sp)
                    )
                }
            }

            Spacer(GlanceModifier.height(6.dp))

            LinearProgressIndicator(
                progress = ((soc ?: 0) / 100f).coerceIn(0f, 1f),
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .cornerRadius(3.dp),
                color = if (isCharging) ColorProvider(Color(0xFF4ADE80)) else accentLime,
                backgroundColor = chipBg
            )

            Spacer(GlanceModifier.height(6.dp))

            // Charging status & last updated line
            val chargeLabel = chargeState?.displayLabelCz(item.vehicle.modelCode, plugState)
            val statusText = buildString {
                if (isCharging) {
                    append("⚡ Nabíjí se")
                    snap?.chargingInstantaneousPowerKw?.takeIf { it > 0.05 }?.let {
                        append(" · ${Formatters.formatPowerKw(it)}")
                    }
                    Formatters.formatRemainingMinutes(snap?.chargingRemainingTimeMin)?.let {
                        append(" · $it")
                    }
                } else if (plugState == PlugState.PLUGGED) {
                    append("🔌 ${chargeLabel ?: "Kabel připojen"}")
                } else {
                    append(chargeLabel ?: "Kabel odpojen")
                }
            }

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = statusText,
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                    style = TextStyle(color = textSecondary, fontSize = 11.sp)
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = Formatters.formatShortTime(snap?.lastFetchedEpochMs ?: 0L),
                    style = TextStyle(color = textSecondary, fontSize = 11.sp)
                )
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(SpringWidget::class.java)
            ids.forEach { glanceId ->
                runCatching { SpringWidget().update(context, glanceId) }
            }
        }
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as SpringApp
        if (app.container.rateLimitGuard.isBlocked()) {
            SpringWidget().update(context, glanceId)
            return
        }
        val manager = GlanceAppWidgetManager(context)
        val appWidgetId = runCatching { manager.getAppWidgetId(glanceId) }.getOrDefault(-1)
        val boundVin = if (appWidgetId != -1) WidgetPrefs.getVinForWidget(context, appWidgetId) else null
        val targetVin = boundVin ?: app.container.vehicleRepository.getVehicles().firstOrNull()?.vehicle?.vin
        if (targetVin != null) {
            runCatching { app.container.vehicleRepository.refreshBatteryOnly(targetVin) }
        }
        SpringWidget().update(context, glanceId)
    }
}

class SpringWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SpringWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetPrefs.removeWidget(context, it) }
    }
}
