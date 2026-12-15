package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.cardFrame

/** While the bundled sample is the active plan, say so and where to import one (spec F-14). */
@Composable
internal fun SampleBanner() {
    val colors = LocalYawtaColors.current
    Text(
        stringResource(R.string.sample_banner),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold,
        color = colors.ink,
        modifier =
            Modifier
                .cardFrame(colors.accentSoft, colors.line)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
