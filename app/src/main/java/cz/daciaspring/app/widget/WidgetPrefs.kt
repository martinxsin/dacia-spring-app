package cz.daciaspring.app.widget

import android.content.Context

object WidgetPrefs {
    private const val PREFS_NAME = "spring_widget_bindings"

    fun setVinForWidget(context: Context, appWidgetId: Int, vin: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key(appWidgetId), vin)
            .apply()
    }

    fun getVinForWidget(context: Context, appWidgetId: Int): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key(appWidgetId), null)
    }

    fun removeWidget(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(key(appWidgetId))
            .apply()
    }

    fun getAllBoundVins(context: Context): Set<String> {
        val all = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).all
        return all.values.filterIsInstance<String>().filter { it.isNotBlank() }.toSet()
    }

    private fun key(appWidgetId: Int) = "widget_vin_$appWidgetId"
}
