package com.infiniteroomlabs.yawta.ui.settings

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/** What an incoming intent asks of the import flow. */
sealed interface SharedPlan {
    /** Not a share, or one that must not be handled again: nothing to do. */
    data object None : SharedPlan

    /** A share that names no file the app may read. The user is told the file could not be read. */
    data object Unusable : SharedPlan

    /**
     * A share of one `content` URI.
     *
     * @property uri the file to read.
     */
    data class File(
        val uri: Uri,
    ) : SharedPlan
}

/**
 * Reads what an intent shares (spec F-14). Any app on the device can send this intent, so its
 * content is untrusted:
 *
 * - only `ACTION_SEND` counts, and an intent the system re-delivers from the recents list does not,
 *   so a plan is never imported twice from one share;
 * - the file is the `EXTRA_STREAM` URI, and only a `content` URI is accepted: not `file`, which
 *   would name a path, and not `android.resource` or anything else;
 * - an authority with user information (`user@host`) is refused: Android finds the provider
 *   without that prefix, so a text check of the authority would be checked against another string;
 * - the provider is decided by resolving the authority, not by its text: a URI whose provider
 *   belongs to the app itself, or does not resolve at all, is refused, so a sender cannot point
 *   the import at the app's own providers. The text of the authority is compared as well (any
 *   case, the package name alone or followed by a dot), as a second line;
 * - the declared MIME type is not looked at, nor is the file's display name: only the content
 *   decides, by parsing;
 * - an extra that cannot be read as a URI (a malformed parcel) is an unusable share, not a crash.
 *
 * What the URI then gives is the import flow's business: it is read once, off the main thread,
 * at most one byte more than a plan may have, and a source that cannot be opened is an outcome.
 *
 * @param ownPackage the app's package name, which its provider authorities begin with.
 * @param providerPackage the package of the provider an authority resolves to, or null when it
 *   resolves to none (the platform's `PackageManager.resolveContentProvider`).
 */
fun sharedPlanOf(
    intent: Intent?,
    ownPackage: String,
    providerPackage: (authority: String) -> String?,
): SharedPlan =
    when {
        intent == null || intent.action != Intent.ACTION_SEND -> {
            SharedPlan.None
        }

        intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0 -> {
            SharedPlan.None
        }

        else -> {
            streamOf(intent)?.takeIf { acceptable(it, ownPackage, providerPackage) }?.let { SharedPlan.File(it) }
                ?: SharedPlan.Unusable
        }
    }

private fun streamOf(intent: Intent): Uri? =
    try {
        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
    } catch (ignored: RuntimeException) {
        // A malformed parcel from another app (BadParcelableException and kin).
        null
    }

private fun acceptable(
    uri: Uri,
    ownPackage: String,
    providerPackage: (String) -> String?,
): Boolean {
    val authority = uri.authority.orEmpty()
    val lower = authority.lowercase()
    val own = ownPackage.lowercase()
    val textOk = lower.isNotEmpty() && '@' !in authority && lower != own && !lower.startsWith("$own.")
    val provider = if (textOk) providerPackage(authority) else null
    return uri.scheme == ContentResolver.SCHEME_CONTENT && provider != null &&
        !provider.equals(ownPackage, ignoreCase = true)
}
