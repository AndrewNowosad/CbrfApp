package ru.cbrf.rates.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.EntryPointAccessors
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition

object WidgetUpdateHelper {

    suspend fun requestUpdate(context: Context) {
        val activeIds = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, RateWidgetReceiver::class.java))
        EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
            .widgetPreferences()
            .retainWidgets(activeIds.toSet())

        val widget = RateWidget()
        val glanceIds = GlanceAppWidgetManager(context).getGlanceIds(RateWidget::class.java)
        for (glanceId in glanceIds) {
            val data = widget.loadData(context, glanceId) ?: continue
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                prefs.toMutablePreferences().also {
                    it.writeWidgetData(data)
                    it.remove(WidgetStateKeys.REFRESHING)
                }
            }
            widget.update(context, glanceId)
        }
    }
}
