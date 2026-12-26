package uk.co.drhconsulting.droidthumb.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.co.drhconsulting.droidthumb.data.model.PauseDeadlines
import uk.co.drhconsulting.droidthumb.data.model.PauseState
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepository
import uk.co.drhconsulting.droidthumb.di.IoDispatcher
import uk.co.drhconsulting.droidthumb.services.transport.TransportAutoStart
import uk.co.drhconsulting.droidthumb.services.transport.TransportService
import uk.co.drhconsulting.droidthumb.services.transport.TransportStatus
import uk.co.drhconsulting.droidthumb.utils.Logger
import javax.inject.Inject

@HiltViewModel
class TransportViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val transportAutoStart: TransportAutoStart,
        @ApplicationContext private val appContext: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        val transportStatus: StateFlow<TransportStatus> = TransportService.serviceStatus

        /** The only user control over the transport (design doc §8.8 revision) — it starts on its
         *  own once signed in and accessible, and the UI only ever lets the owner pause/resume it. */
        val pauseState: StateFlow<PauseState> =
            settingsRepository.pauseState
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PauseState())

        fun pauseFor1Hour() = pauseUntil(System.currentTimeMillis() + ONE_HOUR_MS)

        fun pauseUntilTomorrow() = pauseUntil(PauseDeadlines.startOfNextLocalDayEpochMs())

        fun pauseIndefinitely() = pauseUntil(null)

        /** Resuming only clears [PauseSettings] - it does not by itself guarantee the service is
         *  running (it never was, if the owner paused before ever signing in). [TransportAutoStart]
         *  re-runs the same signed-in+accessible+not-paused check completing onboarding does, so a
         *  resume while those are already met starts the service exactly the way that does. */
        fun resume() {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.resume()
                transportAutoStart.maybeStart(appContext)
            }
        }

        /** Starts the transport if its service isn't running - on every app open, and when the owner
         *  taps the "Not running" status. Does nothing while it is running in any state (it retries
         *  on its own); [TransportAutoStart] still refuses while paused or without accessibility. */
        fun ensureRunning() {
            if (transportStatus.value !is TransportStatus.Idle) return
            viewModelScope.launch(ioDispatcher) {
                try {
                    transportAutoStart.maybeStart(appContext)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException (Android 12+): the app left the
                    // foreground before this ran. The next app open tries again.
                    Logger.w(TAG, "Could not start the transport: ${e.message}")
                }
            }
        }

        private fun pauseUntil(resumeAtEpochMs: Long?) {
            viewModelScope.launch(ioDispatcher) { settingsRepository.pauseUntil(resumeAtEpochMs) }
        }

        companion object {
            private const val TAG = "MCP:TransportViewModel"
            private const val STOP_TIMEOUT_MS = 5000L
            private const val ONE_HOUR_MS = 60 * 60 * 1000L
        }
    }
