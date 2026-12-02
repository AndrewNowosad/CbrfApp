package ru.cbrf.rates.domain.model

import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.Serializable

data class RateEntry(
    val date: LocalDate,
    val charCode: String,
    val nameRu: String,
    val nameEn: String,
    val nominal: Int,
    val value: Double,
    val flagEmoji: String
) {
    /** Rate per 1 unit of currency (nominal already divided out) */
    val unitValue: Double get() = value / nominal
}

@Serializable
data class CurrencyRateUiModel(
    val charCode: String,
    val nameRu: String,
    val nameEn: String,
    val flagEmoji: String,
    val todayValue: Double,
    val tomorrowValue: Double?,
    val previousValue: Double?,
    /** CBR's quotation unit for the currency, e.g. 10000 for IDR, 100 for JPY, 1 for USD. */
    val nominal: Int = 1,
    /** The values are per [nominal] units (after [quotedPerNominal]), not per one unit. */
    val perNominal: Boolean = false
) {
    val trend: Int? get() = previousValue?.let { todayValue.compareTo(it) }
    val tomorrowTrend: Int? get() = tomorrowValue?.compareTo(todayValue)
    val displayName: String get() = if (Locale.getDefault().language == "ru") nameRu else nameEn

    /**
     * Currency code; per nominal — prefixed with it, including 1, so every row reads the same:
     * `10000 IDR`, `1 USD`.
     */
    val codeLabel: String get() = if (perNominal) "$nominal $charCode" else charCode

    /** The same rates quoted per CBR's [nominal] instead of per one unit. */
    fun quotedPerNominal(): CurrencyRateUiModel {
        if (perNominal) return this
        return copy(
            todayValue = todayValue * nominal,
            tomorrowValue = tomorrowValue?.times(nominal),
            previousValue = previousValue?.times(nominal),
            perNominal = true
        )
    }
}

/** Applies the "rate per CBR nominal" setting: [CurrencyRateUiModel.quotedPerNominal] when [perNominal]. */
fun List<CurrencyRateUiModel>.quoted(perNominal: Boolean): List<CurrencyRateUiModel> =
    if (perNominal) map { it.quotedPerNominal() } else this
