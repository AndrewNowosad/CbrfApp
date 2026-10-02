package ru.cbrf.rates.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.EntryPointAccessors
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition

object WidgetUpdateHelper {

    /** Every widget type with the receiver that hosts it. */
    private val widgets = listOf(
        RateWidget() to RateWidgetReceiver::class.java,
        SimpleRateWidget() to SimpleRateWidgetReceiver::class.java
    )

    suspend fun requestUpdate(context: Context) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        // Ids of all widget types: pruning with one type's ids would wipe the others' settings
        val activeIds = widgets.flatMap { (_, receiver) ->
            appWidgetManager.getAppWidgetIds(ComponentName(context, receiver)).toList()
        }
        EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
            .widgetPreferences()
            .retainWidgets(activeIds.toSet())

        val glanceManager = GlanceAppWidgetManager(context)
        for ((widget, _) in widgets) {
            for (glanceId in glanceManager.getGlanceIds(widget.javaClass)) {
                val data = loadWidgetData(context, glanceId) ?: continue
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
}
