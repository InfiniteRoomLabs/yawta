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
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanViewModel
import com.infiniteroomlabs.yawta.ui.settings.ImportActions
import com.infiniteroomlabs.yawta.ui.settings.ImportFlow
import com.infiniteroomlabs.yawta.ui.settings.SharedPlan
import com.infiniteroomlabs.yawta.ui.settings.isAcceptableSource
import com.infiniteroomlabs.yawta.ui.settings.sharedPlanOf
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme

/**
 * The only activity: the launcher entry point that hosts the Compose UI, and the target of the
 * share sheet for a plan file (spec F-14, section 7). It is `singleTop`, which helps a sender that
 * starts the share with `FLAG_ACTIVITY_NEW_TASK` (and neither `NEW_DOCUMENT` nor `MULTIPLE_TASK`)
 * while this activity is the top of the app's own task: the share then reaches it through
 * [onNewIntent]. A sender that does not set `NEW_TASK` gets a new instance in its own task, and the
 * Files app always starts a new task; every instance shows the process-wide flow.
 */
class MainActivity : ComponentActivity() {
    private val viewModel: PlanViewModel by viewModels {
        PlanViewModel.factory((application as YawtaApplication).container)
    }

    private val importFlow: ImportFlow get() = (application as YawtaApplication).container.importFlow

    // The system document picker; a null result is a cancelled pick, which imports nothing.
    private val pickPlan =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importPicked(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A share is consumed once: an activity that is recreated (rotation, process death) has a
        // saved state and its intent is the one that was already handled.
        if (savedInstanceState == null) handle(intent)
        // Spec F-02, F-16: while the activity is visible the screen follows a change of the local
        // date at once (midnight, a time zone change, a clock change); when it becomes visible
        // again it reads the clock, so a change while it was away shows before it is resumed.
        lifecycle.addObserver(DateChangeObserver(applicationContext, viewModel::refreshToday))
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val imports by importFlow.state.collectAsStateWithLifecycle()
            val actions =
                ImportActions(
                    onPick = { pickPlan.launch(PICKER_TYPES) },
                    onConfirm = importFlow::confirm,
                    onDismiss = importFlow::dismiss,
                    onCancel = importFlow::cancel,
                    onRestoreSample = importFlow::askRestore,
                    onConfirmRestore = importFlow::restoreSample,
                    onMessageShown = importFlow::messageShown,
                )
            val planActions =
                PlanActions(
                    onSelectDay = viewModel::selectDay,
                    onTapSet = viewModel::tapSet,
                    onToggleCheck = viewModel::toggleCheck,
                    onChooseSets = viewModel::chooseSets,
                    onSetValue = viewModel::setValue,
                    onRecoveredMessageShown = viewModel::recoveredMessageShown,
                )
            val log by viewModel.log.collectAsStateWithLifecycle()
            YawtaTheme {
                YawtaApp(state, planActions, imports, actions, log)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Starts the import flow for a plan shared to the app; anything else is not ours to handle. */
    private fun handle(intent: Intent?) {
        when (val shared = sharedPlanOf(intent, packageName, ::providerPackageOf)) {
            SharedPlan.None -> Unit
            SharedPlan.Unusable -> importFlow.import({ null }, fromShare = true)
            is SharedPlan.File -> importFrom(shared.uri, fromShare = true)
        }
    }

    /**
     * The document picker's result goes through the same check as a share: any app might answer
     * the picker's intent, and `file:` or a provider of the app's own must not be read.
     */
    private fun importPicked(uri: Uri) {
        if (isAcceptableSource(uri, packageName, ::providerPackageOf)) {
            importFrom(uri, fromShare = false)
        } else {
            importFlow.import({ null })
        }
    }

    private fun importFrom(
        uri: Uri,
        fromShare: Boolean,
    ) {
        // The application's resolver, so the source that the flow keeps while it reads does not
        // hold on to the activity.
        val resolver = applicationContext.contentResolver
        importFlow.import({ resolver.openInputStream(uri) }, fromShare)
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
