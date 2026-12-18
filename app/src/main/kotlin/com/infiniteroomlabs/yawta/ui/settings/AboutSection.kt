package com.infiniteroomlabs.yawta.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.BuildConfig
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.MIN_TARGET
import java.io.IOException

/** Test tag of the licence texts' column, shown after the Licences button is pressed. */
const val LICENCE_TEXTS_TAG = "licence-texts"

/** The repository's address, shown as text: the app has no network permission, so nothing opens it. */
const val REPOSITORY_ADDRESS = "https://github.com/InfiniteRoomLabs/yawta"

/** Where the licence texts are in the app's assets (`app/src/main/assets/licenses`). */
private const val LICENCES_DIRECTORY = "licenses"

/**
 * The About group of Settings (Phase 10): the app's name and version, that it works offline and
 * collects nothing, the address of its repository as text, and the licences of the app, its fonts,
 * and its libraries, whose full texts show under the Licences button (they are in the app's
 * assets, read when the button is pressed).
 *
 * @param versionName the version the app shows; the build's own.
 */
@Composable
internal fun AboutSection(versionName: String = BuildConfig.VERSION_NAME) {
    val colors = LocalYawtaColors.current
    var showLicences by rememberSaveable { mutableStateOf(false) }
    SettingsSection(R.string.about_heading) {
        Text(
            stringResource(R.string.about_name_version, stringResource(R.string.app_name), versionName),
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
        )
        Text(stringResource(R.string.about_offline), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
        LabelledValue(R.string.about_source, REPOSITORY_ADDRESS)
        Text(
            stringResource(R.string.about_licences_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        OutlinedButton(onClick = { showLicences = !showLicences }, modifier = Modifier.heightIn(min = MIN_TARGET)) {
            Text(stringResource(if (showLicences) R.string.about_licences_hide else R.string.about_licences_show))
        }
        if (showLicences) LicenceTexts()
    }
}

/** The full licence texts, one after the other, each under the name of what it covers. */
@Composable
private fun LicenceTexts() {
    val colors = LocalYawtaColors.current
    val context = LocalContext.current
    val texts = remember { LICENCE_FILES.map { (title, file) -> title to readLicence(context, file) } }
    Column(Modifier.testTag(LICENCE_TEXTS_TAG), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for ((title, text) in texts) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.ink)
        }
    }
}

/** What each licence file covers, in the order shown: the string of its title and its file. */
private val LICENCE_FILES =
    listOf(
        R.string.about_licence_app to "$LICENCES_DIRECTORY/yawta-mit.txt",
        R.string.about_licence_bricolage to "$LICENCES_DIRECTORY/fonts/bricolage-grotesque/OFL.txt",
        R.string.about_licence_atkinson to "$LICENCES_DIRECTORY/fonts/atkinson-hyperlegible/OFL.txt",
        R.string.about_licence_libraries to "$LICENCES_DIRECTORY/apache-2.0.txt",
    )

/** The text of a licence file in the assets; a file that cannot be read says so instead of ending the screen. */
private fun readLicence(
    context: Context,
    path: String,
): String =
    try {
        context.assets.open(path).use { it.readBytes().decodeToString() }
    } catch (ignored: IOException) {
        path
    }
