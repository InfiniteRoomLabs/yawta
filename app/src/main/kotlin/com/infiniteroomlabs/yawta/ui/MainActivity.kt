package com.infiniteroomlabs.yawta.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.ui.plan.PlanViewModel
import com.infiniteroomlabs.yawta.ui.settings.ImportActions
import com.infiniteroomlabs.yawta.ui.settings.ImportFlow
import com.infiniteroomlabs.yawta.ui.settings.SharedPlan
import com.infiniteroomlabs.yawta.ui.settings.sharedPlanOf
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme

/**
 * The only activity: the launcher entry point that hosts the Compose UI, and the target of the
 * share sheet for a plan file (spec F-14, section 7). It is `singleTop`, so a share that comes
 * from a sender that does not ask for a new task reaches the running instance through [onNewIntent];
 * one that does (the Files app does) starts another instance, and both show the process-wide flow.
 */
class MainActivity : ComponentActivity() {
    private val viewModel: PlanViewModel by viewModels {
        PlanViewModel.factory((application as YawtaApplication).container)
    }

    private val importFlow: ImportFlow get() = (application as YawtaApplication).container.importFlow

    // The system document picker; a null result is a cancelled pick, which imports nothing.
    private val pickPlan =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importFrom(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A share is consumed once: an activity that is recreated (rotation, process death) has a
        // saved state and its intent is the one that was already handled.
        if (savedInstanceState == null) handle(intent)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val imports by importFlow.state.collectAsStateWithLifecycle()
            val actions =
                ImportActions(
                    onPick = { pickPlan.launch(PICKER_TYPES) },
                    onConfirm = importFlow::confirm,
                    onDismiss = importFlow::dismiss,
                    onCancel = importFlow::cancel,
                    onRestoreSample = importFlow::restoreSample,
                )
            YawtaTheme {
                YawtaApp(state, viewModel::selectDay, viewModel::recoveredMessageShown, imports, actions)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // Spec F-02: after the local date changed while the app was away, the week and the
        // selection follow today.
        viewModel.refreshToday()
    }

    /** Starts the import flow for a plan shared to the app; anything else is not ours to handle. */
    private fun handle(intent: Intent?) {
        when (val shared = sharedPlanOf(intent, packageName, ::providerPackageOf)) {
            SharedPlan.None -> Unit
            SharedPlan.Unusable -> importFlow.import { null }
            is SharedPlan.File -> importFrom(shared.uri)
        }
    }

    private fun importFrom(uri: Uri) {
        // The application's resolver, so the source that the flow keeps while it reads does not
        // hold on to the activity.
        val resolver = applicationContext.contentResolver
        importFlow.import { resolver.openInputStream(uri) }
    }

    /** The package whose provider answers [authority], or null when none does (or it is not visible). */
    private fun providerPackageOf(authority: String): String? =
        try {
            packageManager.resolveContentProvider(authority, 0)?.packageName
        } catch (ignored: RuntimeException) {
            null
        }

    private companion object {
        // The picker lists every file; whether it is a plan is decided by parsing it, not by the
        // type a file manager declares (spec fact X-12).
        val PICKER_TYPES = arrayOf("*/*")
    }
}
