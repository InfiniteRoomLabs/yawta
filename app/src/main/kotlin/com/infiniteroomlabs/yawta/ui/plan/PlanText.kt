package com.infiniteroomlabs.yawta.ui.plan

import java.time.DateTimeException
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
 * times are shown in the device's format). The pattern is the platform's (ICU letters), read by
 * `java.time`; where `java.time` refuses one (locale `tok` writes `#HH:mm`), the time is shown in
 * the plain 12 or 24 hour form the pattern asks for.
 */
fun clockText(
    time: LocalTime,
    pattern: String,
    locale: Locale,
): String =
    try {
        DateTimeFormatter.ofPattern(pattern, locale).format(time)
    } catch (ignored: IllegalArgumentException) {
        plainClockText(time, pattern, locale)
    } catch (ignored: DateTimeException) {
        plainClockText(time, pattern, locale)
    }

/** [time] as `h:mm a` when [pattern] has a 12-hour letter (`h` or `K`), otherwise as `HH:mm`. */
private fun plainClockText(
    time: LocalTime,
    pattern: String,
    locale: Locale,
): String {
    val twelveHour = pattern.any { it == 'h' || it == 'K' }
    return DateTimeFormatter.ofPattern(if (twelveHour) TWELVE_HOUR else TWENTY_FOUR_HOUR, locale).format(time)
}

private const val TWELVE_HOUR = "h:mm a"
private const val TWENTY_FOUR_HOUR = "HH:mm"
