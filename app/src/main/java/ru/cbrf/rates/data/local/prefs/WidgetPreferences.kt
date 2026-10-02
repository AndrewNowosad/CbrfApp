package ru.cbrf.rates.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.widgetDataStore: DataStore<Preferences> by preferencesDataStore(name = "widget_prefs")

@Singleton
class WidgetPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val store = context.widgetDataStore

    private fun currencyKey(appWidgetId: Int) = stringPreferencesKey("widget_${appWidgetId}_currencies")

    fun getCurrencies(appWidgetId: Int): Flow<List<String>> = store.data.map { prefs ->
        prefs[currencyKey(appWidgetId)]
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }

    suspend fun getCurrenciesOnce(appWidgetId: Int): List<String> =
        getCurrencies(appWidgetId).first()

    suspend fun setCurrencies(appWidgetId: Int, currencies: List<String>) {
        store.edit { prefs ->
            prefs[currencyKey(appWidgetId)] = currencies.joinToString(",")
        }
    }

    suspend fun removeWidget(appWidgetId: Int) {
        store.edit { prefs -> prefs.remove(currencyKey(appWidgetId)) }
    }

    /**
     * Drops every per-widget key whose widget id is not in [activeIds] — settings of widgets
     * deleted without an onDelete callback (e.g. when their provider was removed from the app).
     */
    suspend fun retainWidgets(activeIds: Set<Int>) {
        store.edit { prefs ->
            prefs.asMap().keys
                .filter { key ->
                    val id = WIDGET_KEY.matchEntire(key.name)?.groupValues?.get(1)?.toIntOrNull()
                    id != null && id !in activeIds
                }
                .forEach { prefs.remove(it) }
        }
    }

    private companion object {
        val WIDGET_KEY = Regex("""widget_(\d+)_.+""")
    }
}
