package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The full name of [day] in [locale], such as "Monday". */
fun weekdayName(
    day: DayOfWeek,
    locale: Locale,
): String = day.getDisplayName(TextStyle.FULL, locale)

/** The short name of [day] in [locale], such as "Mon" (spec F-04). */
fun weekdayShortName(
    day: DayOfWeek,
    locale: Locale,
): String = day.getDisplayName(TextStyle.SHORT, locale)

/**
 * [time] in [pattern], the device's 12 or 24 hour pattern for [locale] (spec section 5: plan
 * times are shown in the device's format).
 */
fun clockText(
    time: LocalTime,
    pattern: String,
    locale: Locale,
): String = DateTimeFormatter.ofPattern(pattern, locale).format(time)

/** [text] led by [lead] in bold, as plan notes write paragraphs and list entries (spec F-12). */
fun withLead(
    lead: String?,
    text: String,
): AnnotatedString =
    buildAnnotatedString {
        if (lead != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(lead) }
            append(' ')
        }
        append(text)
    }
