package com.infiniteroomlabs.yawta.ui.plan

import java.time.DayOfWeek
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
