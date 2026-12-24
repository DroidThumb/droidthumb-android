@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList")

package uk.co.drhconsulting.droidthumb.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.drhconsulting.droidthumb.R
import uk.co.drhconsulting.droidthumb.services.accessibility.McpAccessibilityService
import uk.co.drhconsulting.droidthumb.ui.components.AccountAvatarMenu
import uk.co.drhconsulting.droidthumb.ui.components.AccountSessionCard
import uk.co.drhconsulting.droidthumb.ui.components.AiClientsSection
import uk.co.drhconsulting.droidthumb.ui.components.BatteryOptimizationCard
import uk.co.drhconsulting.droidthumb.ui.components.CalloutCard
import uk.co.drhconsulting.droidthumb.ui.components.HomeStatusIndicator
import uk.co.drhconsulting.droidthumb.ui.components.OemBackgroundGuidanceSection
import uk.co.drhconsulting.droidthumb.ui.components.SavedFlowsSection
import uk.co.drhconsulting.droidthumb.ui.components.ThisDeviceSection
import uk.co.drhconsulting.droidthumb.ui.viewmodels.AccountSignInState
import uk.co.drhconsulting.droidthumb.ui.viewmodels.AccountViewModel
import uk.co.drhconsulting.droidthumb.ui.viewmodels.MainViewModel
import uk.co.drhconsulting.droidthumb.ui.viewmodels.TransportViewModel
import uk.co.drhconsulting.droidthumb.utils.PermissionUtils

/** Second permission-status refresh after disableSelf(), long enough for the system setting to have caught up. */
private const val PERMISSION_REFRESH_RETRY_DELAY_MS = 1_000L

/** Returns whether Home should show the "Pause permission" button under the status indicator:
 *  only while the accessibility service is running (once it's off, the warning card's re-enable
 *  shortcut takes over). Top-level and `internal` so the decision is unit-testable. */
internal fun shouldShowPausePermissionButton(isAccessibilityEnabled: Boolean): Boolean = isAccessibilityEnabled

/** Returns whether Home should show the battery warning card: whenever the Doze exemption is
 *  missing OR Android has restricted the app's background activity (either can silently kill
 *  the connection while the phone is idle — 17 Oct phone test). Top-level and `internal` so the
 *  decision is unit-testable. */
internal fun shouldShowBatteryWarningCard(
    isBatteryOptimizationIgnored: Boolean,
    isBackgroundRestricted: Boolean,
): Boolean = !isBatteryOptimizationIgnored || isBackgroundRestricted

/**
 * The Home tab's main screen (plan 70 US3) — replaces the old "Server" tab's card stack with a
 * single status indicator plus the account-centric sections the approved mockup's `Main.dc.html`
 * shows (AI clients, Saved flows, This device). The permission/battery warning cards aren't in
 * the mockup (which only depicts the already-set-up happy path) but stay, above the status
 * indicator, same as before — losing visibility into a revoked permission would be a real
 * regression the mockup simply didn't need to depict.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToClientDetail: (clientId: String) -> Unit,
    onNavigateToAddClient: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = hiltViewModel(),
    transportViewModel: TransportViewModel = hiltViewModel(),
    accountViewModel: AccountViewModel = hiltViewModel(),
) {
    val context = LocalContext.current

    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val isBatteryOptimizationIgnored by viewModel.isBatteryOptimizationIgnored.collectAsStateWithLifecycle()
    val isBackgroundRestricted by viewModel.isBackgroundRestricted.collectAsStateWithLifecycle()

    val transportStatus by transportViewModel.transportStatus.collectAsStateWithLifecycle()
    val pauseState by transportViewModel.pauseState.collectAsStateWithLifecycle()

    val accountId by accountViewModel.accountId.collectAsStateWithLifecycle()
    val signInState by accountViewModel.signInState.collectAsStateWithLifecycle()
    val connectionsState by accountViewModel.connectionsState.collectAsStateWithLifecycle()
    val accountProfile by accountViewModel.accountProfile.collectAsStateWithLifecycle()
    val sessionState by accountViewModel.sessionState.collectAsStateWithLifecycle()

    // The authoritative session check (plan A1a): runs when Home starts and every time the app
    // resumes. Single-flight in the view model — overlapping triggers start nothing extra, and
    // there is no retry or timer anywhere: one trigger is one attempt.
    LifecycleResumeEffect(Unit) {
        accountViewModel.checkSession(context)
        onPauseOrDispose { }
    }

    // Same durable sign-in semantics as the old ServerScreen: the list refresh never puts up
    // Google's own account-picker UI by itself (founder feedback, PR #8 round 5) — the refresh
    // only touches Google silently, and the list itself travels over the phone connection.
    LaunchedEffect(accountId) {
        if (accountId != null && signInState !is AccountSignInState.SignedIn) {
            accountViewModel.loadConnections(context)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.tab_home)) },
            windowInsets = WindowInsets(0),
            actions = {
                AccountAvatarMenu(
                    profile = accountProfile,
                    sessionState = sessionState,
                    onSignInClick = { accountViewModel.signIn(context) },
                    onSignOutClick = { accountViewModel.signOut(context) },
                    modifier = Modifier.padding(end = 12.dp),
                )
            },
        )
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
        ) {
            if (!isAccessibilityEnabled) {
                PermissionWarningCard(
                    onClick = {
                        // 16 Oct phone test: open OUR service's own settings page directly, not
                        // the generic Permissions screen - re-enabling the accessibility service
                        // is a multi-tap hunt otherwise.
                        PermissionUtils.openAccessibilityServiceSettings(
                            context,
                            McpAccessibilityService::class.java,
                        )
                    },
                )
                Spacer(Modifier.height(16.dp))
            }

            if (shouldShowBatteryWarningCard(isBatteryOptimizationIgnored, isBackgroundRestricted)) {
                // A8 (17 Oct phone test): the card's Fix opens OUR App Info page, where the
                // person taps Battery and allows background use — clearer than the system
                // battery list the first-setup step still uses. Re-checks on every resume
                // (MainActivity.onResume), so the card disappears once the exemption is on.
                BatteryOptimizationCard(
                    onFixClick = { PermissionUtils.openAppInfoSettings(context) },
                )
                // OEM-specific background-manager guidance (founder phone-test feedback, PR #9
                // round 1) — a small non-blocking addition right below the existing card, shown
                // for as long as the standard exemption isn't granted, same condition as the card.
                // No extra horizontal padding here — the enclosing Column already applies 16.dp to
                // every child, including BatteryOptimizationCard right above it.
                OemBackgroundGuidanceSection()
                Spacer(Modifier.height(16.dp))
            }

            HomeStatusIndicator(
                status = transportStatus,
                pauseState = pauseState,
                onPauseFor1Hour = transportViewModel::pauseFor1Hour,
                onPauseUntilTomorrow = transportViewModel::pauseUntilTomorrow,
                onPauseIndefinitely = transportViewModel::pauseIndefinitely,
                onResumeClick = transportViewModel::resume,
                onConnectClick = {
                    if (isAccessibilityEnabled) {
                        transportViewModel.ensureRunning()
                    } else {
                        // The transport can't run without the accessibility service, so the tap
                        // goes where the warning card above does.
                        PermissionUtils.openAccessibilityServiceSettings(
                            context,
                            McpAccessibilityService::class.java,
                        )
                    }
                },
            )

            // One-tap pause of the accessibility permission itself (16 Oct phone test: banking
            // apps like Viettel Tammi refuse to open while ANY accessibility service is on).
            // Shown only while the service is on - once it's off, the warning card above takes
            // over with the re-enable shortcut. disableSelf() turns the service off system-wide
            // without the user having to find it in Settings; refreshing the permission status
            // immediately surfaces that warning card, and again after 1s because disableSelf()
            // may not have updated the system setting by the time the immediate refresh reads it.
            if (shouldShowPausePermissionButton(isAccessibilityEnabled)) {
                var showPausePermissionDialog by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                TextButton(
                    onClick = { showPausePermissionDialog = true },
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(stringResource(R.string.pause_permission_action))
                }

                if (showPausePermissionDialog) {
                    AlertDialog(
                        onDismissRequest = { showPausePermissionDialog = false },
                        title = { Text(stringResource(R.string.pause_permission_dialog_title)) },
                        text = {
                            Text(stringResource(R.string.pause_permission_dialog_body))
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showPausePermissionDialog = false
                                    val service = McpAccessibilityService.instance
                                    if (service != null) {
                                        service.disableSelf()
                                        viewModel.refreshPermissionStatus(context)
                                        scope.launch {
                                            delay(PERMISSION_REFRESH_RETRY_DELAY_MS)
                                            viewModel.refreshPermissionStatus(context)
                                        }
                                    } else {
                                        // Setting says enabled but the service isn't bound:
                                        // the user switches it off on our service's settings page.
                                        PermissionUtils.openAccessibilityServiceSettings(
                                            context,
                                            McpAccessibilityService::class.java,
                                        )
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.pause_permission_dialog_confirm))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showPausePermissionDialog = false }) {
                                Text(stringResource(R.string.server_logs_clear_dialog_cancel))
                            }
                        },
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // One sign-in status card driven by the single AccountSessionState (plan A1a); hidden
            // entirely in the signed-in steady state.
            AccountSessionCard(
                sessionState = sessionState,
                onSignInClick = { accountViewModel.signIn(context) },
                // "Link this phone" runs the sign-in (plan A1b) — the same one-pass chain.
                onLinkPhoneClick = { accountViewModel.signIn(context) },
                onRetryClick = { accountViewModel.checkSession(context) },
            )

            Spacer(Modifier.height(20.dp))

            AiClientsSection(
                connectionsState = connectionsState,
                onClientClick = onNavigateToClientDetail,
                onAddClientClick = onNavigateToAddClient,
            )

            Spacer(Modifier.height(20.dp))

            SavedFlowsSection()

            Spacer(Modifier.height(20.dp))

            ThisDeviceSection(
                deviceModel = accountViewModel.deviceModel,
                sessionState = sessionState,
            )
        }
    }
}

@Composable
private fun PermissionWarningCard(onClick: () -> Unit) {
    CalloutCard(
        icon = Icons.Default.Warning,
        title = stringResource(R.string.permission_warning_title),
    ) {
        TextButton(onClick = onClick) {
            Text(stringResource(R.string.permission_warning_action))
        }
    }
}
