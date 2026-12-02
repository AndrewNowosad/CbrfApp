package ru.cbrf.rates.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceComposable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import ru.cbrf.rates.R
import ru.cbrf.rates.domain.model.CurrencyRateUiModel
import ru.cbrf.rates.presentation.MainActivity
import ru.cbrf.rates.util.LocaleHelper
import ru.cbrf.rates.widget.config.WidgetConfigActivity

/**
 * Plain-text widget straight on the wallpaper, styled after the launcher's At a Glance line:
 * one `🇺🇸 USD 81.50 → 81.85` line per currency (today → tomorrow once tomorrow's rates are
 * published), top-left aligned at a fixed pitch; lines that don't fit entirely are hidden.
 * When the two rates don't fit the width, every line shows only the most recent one.
 *
 * Glance text has no shadow, so each line is an XML [RemoteViews] row ([R.layout.simple_widget_row]).
 */
class SimpleRateWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = loadAndPersistWidgetData(context, id)
        val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, data?.appWidgetId ?: 0)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val mainIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        provideContent {
            val displayData = currentState<Preferences>().readWidgetData() ?: data ?: return@provideContent
            val context = LocalContext.current
            val resources = context.resources
            // Resolved by the system: includes the (possibly non-linear) font scale
            val textSizeDp = resources.getDimension(R.dimen.simple_widget_text_size) /
                    resources.displayMetrics.density
            val rowHeightDp = simpleRowHeightDp(textSizeDp)

            if (displayData.currencies.isEmpty()) {
                SimpleRoot(configIntent) {
                    TextRow(
                        LocaleHelper.localized(context).getString(R.string.simple_widget_empty_hint),
                        rowHeightDp
                    )
                }
                return@provideContent
            }

            val count = simpleRowCount(
                currencyCount = displayData.currencies.size,
                contentHeightDp = LocalSize.current.height.value - 2 * SIMPLE_PADDING_DP,
                rowHeightDp = rowHeightDp
            )
            val shown = displayData.currencies.take(count)
            val decimals = displayData.decimalPlaces
            val textWidthPx = (LocalSize.current.width.value - SIMPLE_PADDING_START_DP - SIMPLE_PADDING_DP -
                    2 * SIMPLE_TEXT_PADDING_DP) * resources.displayMetrics.density
            val paint = Paint().apply {
                typeface = rowFont.typeface
                textSize = resources.getDimension(R.dimen.simple_widget_text_size)
            }
            // One format for all lines, so they don't switch back and forth
            val withToday = shown.all { paint.measure(rowText(it, decimals, withToday = true)) <= textWidthPx }
            SimpleRoot(mainIntent) {
                shown.forEachIndexed { index, rate ->
                    if (index > 0) Spacer(GlanceModifier.height(SIMPLE_ROW_GAP_DP.dp))
                    TextRow(rowText(rate, decimals, withToday), rowHeightDp)
                }
            }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) =
        removeWidgetPreferences(context, glanceId)
}

class SimpleRateWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SimpleRateWidget()
}

/**
 * The widget root. The outer Box opts out of the launcher's enforced rounded corners (Android 12+),
 * which would clip the top-left glyphs: the launcher leaves a widget alone when its
 * `android:id/background` view clips to its own outline.
 */
@GlanceComposable
@Composable
private fun SimpleRoot(clickIntent: Intent, content: @Composable ColumnScope.() -> Unit) {
    Box(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(0.dp)) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(
                    start = SIMPLE_PADDING_START_DP.dp,
                    top = SIMPLE_PADDING_DP.dp,
                    end = SIMPLE_PADDING_DP.dp,
                    bottom = SIMPLE_PADDING_DP.dp
                )
                .clickable(actionStartActivity(clickIntent)),
            content = content
        )
    }
}

/** Horizontal padding of the row TextView (`SimpleWidgetText` style). */
private const val SIMPLE_TEXT_PADDING_DP = 2f

/** Weight of the `SimpleWidgetText` styles. */
private const val SIMPLE_TEXT_WEIGHT = 600

/** The tomorrow arrow at this fraction of the text size: full size it looks out of proportion. */
private const val ARROW_SCALE = 0.75f

/** The row layout and the typeface the launcher will render it with, for measuring. */
private class RowFont(val layout: Int, val typeface: Typeface)

/**
 * Google Sans Flex matches At a Glance best, but only recent Pixel builds have it; [Typeface.create]
 * returns the default typeface for an unknown family name.
 */
private val rowFont: RowFont by lazy {
    val flex = Typeface.create("variable-title-medium-emphasized", Typeface.NORMAL)
    if (flex != Typeface.DEFAULT) {
        RowFont(R.layout.simple_widget_row_flex, Typeface.create(flex, SIMPLE_TEXT_WEIGHT, false))
    } else {
        val sans = Typeface.create("google-sans", Typeface.NORMAL)
        RowFont(R.layout.simple_widget_row, Typeface.create(sans, SIMPLE_TEXT_WEIGHT, false))
    }
}

/**
 * `🇺🇸 USD 81.50 → 81.85`, or `🇺🇸 USD 81.85` without [withToday] or tomorrow's rate. An en space
 * sets the code apart from the rates. Per CBR's nominal the code is prefixed with it: `🇮🇩 10000 IDR`.
 */
private fun rowText(rate: CurrencyRateUiModel, decimals: Int, withToday: Boolean): CharSequence {
    val text = SpannableStringBuilder("${rate.flagEmoji} ${rate.codeLabel}\u2002")
    val tomorrow = rate.tomorrowValue
    when {
        tomorrow == null -> text.append(rate.todayValue.formatRate(decimals))
        !withToday -> text.append(tomorrow.formatRate(decimals))
        else -> {
            text.append(rate.todayValue.formatRate(decimals)).append(' ')
            val arrowStart = text.length
            text.append('→')
            text.setSpan(RelativeSizeSpan(ARROW_SCALE), arrowStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(' ').append(tomorrow.formatRate(decimals))
        }
    }
    return text
}

/** Width of [text] in px, honoring its [RelativeSizeSpan]s. */
private fun Paint.measure(text: CharSequence): Float {
    if (text !is Spanned) return measureText(text, 0, text.length)
    val base = textSize
    var width = 0f
    var start = 0
    while (start < text.length) {
        val end = text.nextSpanTransition(start, text.length, RelativeSizeSpan::class.java)
        val scale = text.getSpans(start, end, RelativeSizeSpan::class.java).fold(1f) { acc, span -> acc * span.sizeChange }
        textSize = base * scale
        width += measureText(text, start, end)
        start = end
    }
    textSize = base
    return width
}

@GlanceComposable
@Composable
private fun TextRow(text: CharSequence, heightDp: Float) {
    val row = RemoteViews(LocalContext.current.packageName, rowFont.layout).apply {
        setTextViewText(R.id.simple_row_ambient, text)
        setTextViewText(R.id.simple_row_key, text)
    }
    AndroidRemoteViews(row, GlanceModifier.fillMaxWidth().height(heightDp.dp))
}
