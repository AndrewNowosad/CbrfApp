package ru.cbrf.rates.widget

import android.content.Context
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import ru.cbrf.rates.BuildConfig
import ru.cbrf.rates.domain.model.quoted
import ru.cbrf.rates.util.LocaleHelper
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Data loading shared by all widget types: the widget's currencies at the effective date. */
internal suspend fun loadWidgetData(context: Context, glanceId: GlanceId): WidgetDisplayData? {
    val ep = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
    if (BuildConfig.DEBUG) Log.d("CbrfWidget", "loadData START appWidgetId=$appWidgetId glanceId=$glanceId")

    return try {
        withTimeout(30_000L) {
            val widgetPrefs = ep.widgetPreferences()
            val appPrefs = ep.appPreferences()
            val getRates = ep.getRatesForDisplay()
            val repository = ep.rateRepository()
            val today = LocalDate.now()

            val (currencies, decimalPlaces, invertColors, perNominal, bgAlpha, cornerRadius, bgColorMode) = coroutineScope {
                val c = async { widgetPrefs.getCurrenciesOnce(appWidgetId).take(MAX_WIDGET_CURRENCIES) }
                val d = async { appPrefs.decimalPlaces.first() }
                val i = async { appPrefs.invertColors.first() }
                val n = async { appPrefs.ratePerNominal.first() }
                val a = async { appPrefs.widgetBgAlpha.first() }
                val r = async { appPrefs.widgetCornerRadius.first() }
                val m = async { appPrefs.widgetBgColorMode.first() }
                PrefsSnapshot(c.await(), d.await(), i.await(), n.await(), a.await(), r.await(), m.await())
            }
            if (BuildConfig.DEBUG) Log.d("CbrfWidget", "loadData currencies=$currencies bgAlpha=$bgAlpha")

            // Find effective date; if DB is empty, fetch from network first
            var effectiveDate = repository.getLatestAvailableDate(today) ?: run {
                ep.refreshTodayRates()(force = false)
                repository.getLatestAvailableDate(today) ?: today
            }

            val rates = if (currencies.isEmpty()) {
                emptyList()
            } else {
                var result = getRates(effectiveDate, today)
                    .filter { it.charCode in currencies }
                    .sortedBy { currencies.indexOf(it.charCode).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }

                if (result.isEmpty()) {
                    // Data missing for selected currencies — fetch and retry
                    ep.refreshTodayRates()(force = false)
                    effectiveDate = repository.getLatestAvailableDate(today) ?: today
                    result = getRates(effectiveDate, today)
                        .filter { it.charCode in currencies }
                        .sortedBy { currencies.indexOf(it.charCode).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
                }
                result.quoted(perNominal)
            }

            // Same base format as MainScreen ("dd MMM yyyy") + weekday, in the app language
            val locale = LocaleHelper.selectedLocale(context)
            val dateStr = effectiveDate.format(DateTimeFormatter.ofPattern("dd MMM yyyy, EEE", locale))
            if (BuildConfig.DEBUG) Log.d("CbrfWidget", "loadData END effectiveDate=$effectiveDate rates=${rates.size}")

            WidgetDisplayData(
                appWidgetId = appWidgetId,
                currencies = rates,
                displayDate = dateStr,
                decimalPlaces = decimalPlaces,
                invertColors = invertColors,
                bgAlpha = bgAlpha,
                cornerRadius = cornerRadius,
                bgColorMode = bgColorMode
            )
        }
    } catch (e: TimeoutCancellationException) {
        Log.w("CbrfWidget", "loadData timed out after 30 s for appWidgetId=$appWidgetId")
        null
    }
}

/** [loadWidgetData] + writes the result into the widget's Glance state. */
internal suspend fun loadAndPersistWidgetData(context: Context, glanceId: GlanceId): WidgetDisplayData? {
    val data = loadWidgetData(context, glanceId) ?: return null
    updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
        prefs.toMutablePreferences().also { it.writeWidgetData(data) }
    }
    return data
}

/** Drops the per-widget settings of a deleted widget. */
internal suspend fun removeWidgetPreferences(context: Context, glanceId: GlanceId) {
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
    EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
        .widgetPreferences()
        .removeWidget(appWidgetId)
}
