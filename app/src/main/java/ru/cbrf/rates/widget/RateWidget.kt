package ru.cbrf.rates.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceComposable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import android.util.Log
import ru.cbrf.rates.BuildConfig
import ru.cbrf.rates.R
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import ru.cbrf.rates.data.local.prefs.WidgetBgColorMode
import ru.cbrf.rates.domain.model.CurrencyRateUiModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import ru.cbrf.rates.presentation.MainActivity
import ru.cbrf.rates.presentation.theme.trendColor
import ru.cbrf.rates.util.LocaleHelper
import ru.cbrf.rates.widget.config.WidgetConfigActivity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The single home screen widget: up to [MAX_WIDGET_CURRENCIES] currencies laid out by
 * [chooseLayout] to fit the current size; currencies that don't fit are hidden, last first.
 */
class RateWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = loadDataAndPersistState(context, id)
        val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, data?.appWidgetId ?: 0)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val mainIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        provideContent {
            val prefs = currentState<Preferences>()
            val displayData = prefs.readWidgetData() ?: data ?: return@provideContent
            val configuration = LocalContext.current.resources.configuration
            val isDark = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            val bgBase = when (displayData.bgColorMode) {
                WidgetBgColorMode.LIGHT -> Color.White
                WidgetBgColorMode.DARK -> Color(0xFF1C1B1F)
                WidgetBgColorMode.AUTO -> if (isDark) Color(0xFF1C1B1F) else Color.White
            }
            val bgColor = bgBase.copy(alpha = displayData.bgAlpha)
            val isDarkBg = when (displayData.bgColorMode) {
                WidgetBgColorMode.DARK -> true
                WidgetBgColorMode.LIGHT -> false
                WidgetBgColorMode.AUTO -> isDark
            }
            val contentColor = if (isDarkBg) Color(0xFFE1E1E1) else Color(0xFF212121)
            val secondaryColor = if (isDarkBg) Color(0xFF9E9E9E) else Color(0xFF757575)

            val size = LocalSize.current
            val fontScale = configuration.fontScale
            val hc = headerConfig(size.width.value, size.height.value)

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .appWidgetBackground()
                    .background(bgColor)
                    .cornerRadius(displayData.cornerRadius.dp)
                    .padding(hc.paddingDp.dp)
            ) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = displayData.displayDate,
                            style = TextStyle(fontSize = hc.headerSizeSp.sp, color = ColorProvider(secondaryColor)),
                            modifier = GlanceModifier.defaultWeight(),
                            maxLines = 1
                        )
                        if (prefs[WidgetStateKeys.REFRESHING] == true) {
                            CircularProgressIndicator(
                                modifier = GlanceModifier.size(hc.iconSizeSp.dp),
                                color = ColorProvider(secondaryColor)
                            )
                        } else {
                            Text(
                                text = "↻",
                                style = TextStyle(fontSize = hc.iconSizeSp.sp, color = ColorProvider(secondaryColor)),
                                modifier = GlanceModifier.clickable(actionRunCallback<WidgetRefreshCallback>())
                            )
                        }
                        Text(
                            text = " ⚙",
                            style = TextStyle(fontSize = hc.iconSizeSp.sp, color = ColorProvider(secondaryColor)),
                            modifier = GlanceModifier.clickable(actionStartActivity(configIntent))
                        )
                    }

                    if (displayData.currencies.isNotEmpty()) {
                        val layout = chooseLayout(
                            currencyCount = displayData.currencies.size,
                            contentWidthDp = size.width.value - 2 * hc.paddingDp,
                            contentHeightDp = size.height.value - 2 * hc.paddingDp - hc.heightDp(fontScale),
                            valueChars = displayData.currencies.maxOf {
                                it.todayValue.formatRate(displayData.decimalPlaces).length
                            },
                            fontScale = fontScale
                        )
                        CurrencyList(displayData, layout, contentColor, secondaryColor, mainIntent)
                    } else {
                        EmptyState(secondaryColor, configIntent, hc)
                    }
                }
            }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
            .widgetPreferences()
            .removeWidget(appWidgetId)
    }

    internal suspend fun loadData(context: Context, glanceId: GlanceId): WidgetDisplayData? {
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

                val (currencies, decimalPlaces, invertColors, bgAlpha, cornerRadius, bgColorMode) = coroutineScope {
                    val c = async { widgetPrefs.getCurrenciesOnce(appWidgetId).take(MAX_WIDGET_CURRENCIES) }
                    val d = async { appPrefs.decimalPlaces.first() }
                    val i = async { appPrefs.invertColors.first() }
                    val a = async { appPrefs.widgetBgAlpha.first() }
                    val r = async { appPrefs.widgetCornerRadius.first() }
                    val m = async { appPrefs.widgetBgColorMode.first() }
                    PrefsSnapshot(c.await(), d.await(), i.await(), a.await(), r.await(), m.await())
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
                    result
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

    private suspend fun loadDataAndPersistState(context: Context, glanceId: GlanceId): WidgetDisplayData? {
        val data = loadData(context, glanceId) ?: return null
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().also { it.writeWidgetData(data) }
        }
        return data
    }
}

class RateWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = RateWidget()
}

@GlanceComposable
@Composable
private fun EmptyState(secondaryColor: Color, configIntent: Intent, hc: HeaderConfig) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity(configIntent)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (hc.compact) {
                "⚙"
            } else {
                LocaleHelper.localized(LocalContext.current).getString(R.string.widget_empty_hint)
            },
            style = TextStyle(
                fontSize = if (hc.compact) hc.iconSizeSp.sp else 11.sp,
                color = ColorProvider(secondaryColor)
            )
        )
    }
}

/** The first [WidgetLayout.count] currencies in one column, one per row. */
@GlanceComposable
@Composable
private fun CurrencyList(
    displayData: WidgetDisplayData,
    layout: WidgetLayout,
    contentColor: Color,
    secondaryColor: Color,
    mainIntent: Intent
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity(mainIntent)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        displayData.currencies.take(layout.count).forEach { rate ->
            Box(
                modifier = GlanceModifier.fillMaxWidth().then(
                    layout.rowHeightDp?.let { GlanceModifier.height(it.dp) } ?: GlanceModifier.defaultWeight()
                ),
                contentAlignment = when (layout.style) {
                    CellStyle.ROW -> Alignment.CenterStart
                    CellStyle.STACKED -> Alignment.Center
                }
            ) {
                CurrencyCell(rate, layout, displayData, contentColor, secondaryColor)
            }
        }
    }
}

@GlanceComposable
@Composable
private fun CurrencyCell(
    rate: CurrencyRateUiModel,
    layout: WidgetLayout,
    displayData: WidgetDisplayData,
    contentColor: Color,
    secondaryColor: Color
) {
    val decimals = displayData.decimalPlaces
    val codeText = if (layout.showFlag) "${rate.flagEmoji} ${rate.charCode}" else rate.charCode
    val codeStyle = TextStyle(
        fontSize = layout.codeSizeSp.sp,
        fontWeight = FontWeight.Medium,
        color = ColorProvider(contentColor)
    )
    val valueStyle = TextStyle(
        fontSize = layout.valueSizeSp.sp,
        fontWeight = FontWeight.Bold,
        color = ColorProvider(trendColor(rate.trend, displayData.invertColors) ?: contentColor)
    )
    val tomorrow = rate.tomorrowValue?.takeIf { layout.showTomorrow }
    val tomorrowStyle = valueStyle.copy(
        color = ColorProvider(trendColor(rate.tomorrowTrend, displayData.invertColors) ?: secondaryColor)
    )

    when (layout.style) {
        CellStyle.ROW -> Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(codeText, style = codeStyle, modifier = GlanceModifier.defaultWeight(), maxLines = 1)
            Text(rate.todayValue.formatRate(decimals), style = valueStyle, maxLines = 1)
            if (tomorrow != null) {
                Text(
                    "→ ${tomorrow.formatRate(decimals)}",
                    style = tomorrowStyle,
                    modifier = GlanceModifier.padding(start = 6.dp),
                    maxLines = 1
                )
            }
        }
        CellStyle.STACKED -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(codeText, style = codeStyle, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(rate.todayValue.formatRate(decimals), style = valueStyle, maxLines = 1)
                if (tomorrow != null) {
                    Text(
                        "→ ${tomorrow.formatRate(decimals)}",
                        style = tomorrowStyle,
                        modifier = GlanceModifier.padding(start = 4.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

internal fun Double.formatRate(decimals: Int) = "%.${decimals}f".format(this)
