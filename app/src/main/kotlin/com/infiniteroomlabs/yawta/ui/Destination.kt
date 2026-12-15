package com.infiniteroomlabs.yawta.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.infiniteroomlabs.yawta.R

/**
 * The four destinations of the bottom navigation (spec F-01), Plan first.
 *
 * @property label the destination's name.
 * @property icon the destination's icon.
 */
enum class Destination(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    /** Today and the week (the start destination). */
    PLAN(R.string.nav_plan, R.drawable.ic_nav_plan),

    /** Every date with progress or tracked values, newest first (spec F-21). */
    LOG(R.string.nav_log, R.drawable.ic_nav_log),

    /** The plan's notes. */
    NOTES(R.string.nav_notes, R.drawable.ic_nav_notes),

    /** Settings; a placeholder in this version. */
    SETTINGS(R.string.nav_settings, R.drawable.ic_nav_settings),
}
