package uk.co.drhconsulting.droidthumb.services.transport

import android.content.Context
import android.content.Intent
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepository
import uk.co.drhconsulting.droidthumb.services.accessibility.McpAccessibilityService
import uk.co.drhconsulting.droidthumb.utils.Logger
import uk.co.drhconsulting.droidthumb.utils.PermissionUtils
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts [TransportService] with no user action (design doc §8.8 revision): the connection comes
 * up on its own once accessibility is enabled, and again after a reboot or an app update — the
 * only thing left for the user to control is Pause. Called from three places:
 * [OnboardingViewModel][uk.co.drhconsulting.droidthumb.ui.viewmodels.OnboardingViewModel]
 * whenever accessibility is enabled, [TransportBootReceiver] on `BOOT_COMPLETED`, and
 * [TransportPackageReplacedReceiver] on `MY_PACKAGE_REPLACED`.
 *
 * Deliberately NOT gated on being signed in to an account: the device identity (Keystore key), not
 * the account, is what the transport connects and authenticates with — `sign_in` is sent *over*
 * an already-connected transport (`AccountViewModel.signIn` → `DeviceTransportClient.signIn`), so
 * requiring an account first would deadlock sign-in entirely (confirmed live:
 * founder's phone test round 2, "Not connected to the server" on every sign-in attempt after an
 * earlier version of this file required `accountId != null` here). A self-hosted device that skips
 * sign-in entirely (design doc D-33 Phase 2) also legitimately runs with no account, ever.
 *
 * A paused device is deliberately left stopped here rather than started-then-immediately-gated:
 * [DeviceTransportClientImpl]'s own pause check only covers `step` dispatch, which needs a live
 * connection to answer over — starting the service anyway while paused would hold that connection
 * open for nothing since there is nothing it would currently be allowed to do with it. [resume]
 * (called when the user explicitly unpauses) re-runs this same check, so a resume while the
 * prerequisites are already met starts the service exactly the way enabling accessibility does.
 */
@Singleton
class TransportAutoStart
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
    ) {
        /** Whether the transport is currently allowed to run: accessibility is enabled and the owner
         *  hasn't paused. Also asked by [TransportService] itself when Android restarts it. */
        suspend fun canStart(context: Context): Boolean {
            val accessibilityEnabled =
                PermissionUtils.isAccessibilityServiceEnabled(context, McpAccessibilityService::class.java)
            val paused = settingsRepository.getPauseState().isEffectivePause(System.currentTimeMillis())
            if (!accessibilityEnabled || paused) {
                Logger.i(TAG, "Not auto-starting: accessibility=$accessibilityEnabled paused=$paused")
                return false
            }
            return true
        }

        suspend fun maybeStart(context: Context) {
            if (!canStart(context)) return
            settingsRepository.updateTransportEnabled(true)
            val intent =
                Intent(context, TransportService::class.java).apply { action = TransportService.ACTION_START }
            context.startForegroundService(intent)
            Logger.i(TAG, "Transport auto-started")
        }

        private companion object {
            private const val TAG = "MCP:TransportAutoStart"
        }
    }
