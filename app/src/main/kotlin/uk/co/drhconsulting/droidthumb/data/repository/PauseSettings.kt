package uk.co.drhconsulting.droidthumb.data.repository

import kotlinx.coroutines.flow.Flow
import uk.co.drhconsulting.droidthumb.data.model.PauseState

/**
 * Pause slice of the settings surface (design doc §8.8 revision): the only user control over the
 * transport is Pause, not Start/Stop — see [PauseState] for what "paused" means. Same split as
 * [TransportSettings]/[AccountSettings].
 */
interface PauseSettings {
    val pauseState: Flow<PauseState>

    suspend fun getPauseState(): PauseState

    /** Pauses until [resumeAtEpochMs] (a timed pause), or indefinitely when `null` ("until I
     *  resume") — the caller computes the deadline; this layer only persists it. */
    suspend fun pauseUntil(resumeAtEpochMs: Long?)

    suspend fun resume()

    /** How long [uk.co.drhconsulting.droidthumb.services.transport
     *  .DeviceTransportClientImpl] holds an incoming step while paused, waiting for Resume, before
     *  giving up and replying `device_paused` (round 4 phone-feedback redesign) - see
     *  [PauseSettingsImpl] for the current default and why. */
    val pauseHoldCapMs: Flow<Long>

    suspend fun getPauseHoldCapMs(): Long

    suspend fun setPauseHoldCapMs(capMs: Long)
}
