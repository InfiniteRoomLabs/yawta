package com.infiniteroomlabs.yawta.ui

import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * [value] as [locale] writes a number: at most two decimals, the locale's decimal separator and
 * digits, and no grouping (an input would not read a group separator back).
 */
fun numberText(
    value: Double,
    locale: Locale,
): String =
    NumberFormat
        .getNumberInstance(locale)
        .apply {
            maximumFractionDigits = TrackedValues.DECIMALS
            minimumFractionDigits = 0
            isGroupingUsed = false
        }.format(value)

/** The character [locale] writes between the whole and the fraction of a number. */
fun decimalSeparator(locale: Locale): Char = DecimalFormatSymbols.getInstance(locale).decimalSeparator

/** The character [locale] writes between groups of thousands. */
fun groupingSeparator(locale: Locale): Char = DecimalFormatSymbols.getInstance(locale).groupingSeparator

/** [date] as [locale] writes a date with its weekday and month in words. */
fun dateText(
    date: LocalDate,
    locale: Locale,
): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(date)

/** [date] as [locale] writes a date with the month in words and no weekday. */
fun shortDateText(
    date: LocalDate,
    locale: Locale,
): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)
