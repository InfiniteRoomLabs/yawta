package com.infiniteroomlabs.yawta.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.ui.plan.PlanViewModel
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme

/** The only activity: the launcher entry point that hosts the Compose UI. */
class MainActivity : ComponentActivity() {
    private val viewModel: PlanViewModel by viewModels {
        PlanViewModel.factory((application as YawtaApplication).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            YawtaTheme {
                YawtaApp(state, viewModel::selectDay, viewModel::recoveredMessageShown)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Spec F-02: after the local date changed while the app was away, the week and the
        // selection follow today.
        viewModel.refreshToday()
    }
}
