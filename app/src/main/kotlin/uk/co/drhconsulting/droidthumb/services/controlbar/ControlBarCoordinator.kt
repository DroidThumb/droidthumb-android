package uk.co.drhconsulting.droidthumb.services.controlbar

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepository
import uk.co.drhconsulting.droidthumb.di.ApplicationScope
import uk.co.drhconsulting.droidthumb.services.apps.AppLabelResolver
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

interface CurrentForegroundAppProvider {
    /** `null` package means the launcher is foreground - see [ReturnTarget]. */
    fun current(): ReturnTarget
}

/**
 * The floating control bar's state machine (plan 71, D-31/D-39): session start/end heuristics,
 * caption updates, the pause/resume bridge to [SettingsRepository]'s existing [PauseState], and
 * the single current-step cancellation hook Stop uses.
 *
 * Session-start heuristic (client-side only, no server/protocol involvement): a step is a new
 * session when idle for >= [SESSION_IDLE_TIMEOUT_MS] or no session is currently shown. A
 * [SESSION_IDLE_TIMEOUT_MS] timer, reset on every step (including `read_screen` via
 * [touchSession]), auto-ends the session with no summary if neither `task_done` nor a new step
 * arrives in time (plan 71 US1).
 */
@Singleton
@Suppress("TooManyFunctions") // one cohesive state machine; each method is a single, small, named transition
class ControlBarCoordinator
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val foregroundAppProvider: CurrentForegroundAppProvider,
        private val appLabelResolver: AppLabelResolver,
        @ApplicationScope private val scope: CoroutineScope,
        private val timeoutScheduler: ControlBarTimeoutScheduler,
    ) {
        // Written from the step-dispatch path (IO dispatcher, via StepDispatcher/DeviceTransportClient)
        // and read/written from bar button taps (Main dispatcher) - @Volatile for the same reason
        // DeviceTransportClientImpl marks its own equivalent cross-thread fields (currentOutbox,
        // pendingRegenerate, pendingSignIn) @Volatile; plain vars here would let a Stop tap race
        // invisibly against a step just starting or finishing.
        @Volatile
        private var lastStepAtMs = 0L

        @Volatile
        private var fallbackEndJob: Job? = null

        @Volatile
        private var endedAutoCloseJob: Job? = null

        /** Staleness guard for [timeoutScheduler]'s AlarmManager backstop - see
         *  [ControlBarTimeoutScheduler]'s doc comment on `token`. Every arm AND every cancel of
         *  either timer assigns a fresh value from this single shared sequence (sharing it between
         *  both timers is fine - uniqueness only matters within each field's own comparisons). */
        private val armTokenSeq = AtomicLong(0)

        @Volatile
        private var fallbackArmToken: Long = NO_ARM_TOKEN

        @Volatile
        private var endedAutoCloseArmToken: Long = NO_ARM_TOKEN

        @Volatile
        private var currentStepCancel: (() -> Unit)? = null

        // Session-open bookkeeping independent of pause: what the bar shows when NOT paused.
        private val sessionShownState = MutableStateFlow<ControlBarState>(ControlBarState.Hidden)

        /** Combines session bookkeeping with the live [SettingsRepository.pauseState] so every
         *  pause source (this bar, the notification, Home's dialog) reflects here immediately.
         *  [sessionShownState] itself is NEVER [ControlBarState.Paused] - Paused is only ever this
         *  combined projection's own output, never written back - so clearing the pause always
         *  naturally re-surfaces [sessionShownState]'s real last state (Running with its real last
         *  caption, Ended, or Hidden) with no special-casing needed: there is nothing to recapture
         *  because nothing was ever lost. */
        val state: StateFlow<ControlBarState> =
            combine(sessionShownState, settingsRepository.pauseState) { shown, pause ->
                if (pause.isEffectivePause(System.currentTimeMillis())) {
                    when (shown) {
                        is ControlBarState.Running -> ControlBarState.Paused(shown.returnTarget)

                        // Pause asserted with no session open (Hidden/Ended) - intentionally a
                        // no-op: there is nothing for the bar to show differently, since pausing
                        // only gates FUTURE steps and none are running or expected now.
                        else -> shown
                    }
                } else {
                    shown
                }
            }.stateIn(scope, SharingStarted.Eagerly, ControlBarState.Hidden)

        /** Emitted once per dispatched step at the point [beginStep] sets the caption (decision
         *  2: every call, caption changed or not) - the accessibility service collects this and
         *  pulses the edge glow view. `read_screen` ([touchSession]) and `task_done`
         *  ([taskDone]) never emit. The pause gate lives upstream
         *  ([uk.co.drhconsulting.droidthumb.services.transport.DeviceTransportClient] holds
         *  steps while paused), so this is only ever reached un-paused (decision 6).
         *  `extraBufferCapacity = 1` with `DROP_OLDEST`: a collector momentarily busy still sees
         *  the latest step's pulse, stale ones are dropped - pulses are fire-and-forget visuals,
         *  nothing may ever block or queue up on this flow. */
        val stepPulses = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** Called by [uk.co.drhconsulting.droidthumb.wireprotocol.StepDispatcher] for
         *  every op except `read_screen`/`task_done`, immediately after that early-return. [nowMs]
         *  defaults to the real wall-clock time; production call sites never override it - it
         *  exists so a test can drive the idle-gap heuristic deterministically without depending on
         *  real elapsed time or the (virtual-time-only) coroutine test dispatcher, neither of which
         *  advances [System.currentTimeMillis]. */
        fun beginStep(
            op: String,
            params: JsonObject,
            nowMs: Long = System.currentTimeMillis(),
        ) {
            val now = nowMs
            val idleGapMs = now - lastStepAtMs
            lastStepAtMs = now
            cancelFallbackEndTimer()
            cancelEndedAutoCloseTimer() // a new session starting must never be hidden by a stale Ended-dismiss timer

            val wasOpen = sessionShownState.value is ControlBarState.Running
            val returnTarget =
                if (!wasOpen || idleGapMs >= SESSION_IDLE_TIMEOUT_MS) {
                    foregroundAppProvider.current()
                } else {
                    (sessionShownState.value as? ControlBarState.Running)?.returnTarget
                        ?: foregroundAppProvider.current()
                }

            val caption = stepCaption(op, params) { pkg -> appLabelResolver.labelFor(pkg) }
            sessionShownState.value = ControlBarState.Running(caption, returnTarget)
            stepPulses.tryEmit(Unit)
            armFallbackEndTimer()
        }

        /** Called by [uk.co.drhconsulting.droidthumb.wireprotocol.StepDispatcher] for
         *  `read_screen`, immediately after the lock check: reading the screen is session activity
         *  too, so it keeps an open session alive and opens one when none is running. When a
         *  session is [ControlBarState.Running], its caption and return target are kept as-is and
         *  only the timers and [lastStepAtMs] are refreshed (exactly what [beginStep] does to
         *  them); otherwise a new session is started exactly like [beginStep] starts one, with
         *  the fixed [LOOKING_AT_SCREEN_CAPTION]. [nowMs] exists for the same reason as
         *  [beginStep]'s. */
        fun touchSession(nowMs: Long = System.currentTimeMillis()) {
            lastStepAtMs = nowMs
            cancelFallbackEndTimer()
            cancelEndedAutoCloseTimer() // a new session starting must never be hidden by a stale Ended-dismiss timer

            val current = sessionShownState.value as? ControlBarState.Running
            sessionShownState.value =
                if (current != null) {
                    ControlBarState.Running(current.caption, current.returnTarget)
                } else {
                    ControlBarState.Running(LOOKING_AT_SCREEN_CAPTION, foregroundAppProvider.current())
                }
            armFallbackEndTimer()
        }

        // Runs on the injected @ApplicationScope (Dispatchers.Default in production, a test's
        // backgroundScope in tests) while beginStep/stop/resume may be called from IO or Main -
        // safe today since StateFlow.value writes are thread-safe and currentStepCancel/
        // fallbackEndJob/lastStepAtMs are @Volatile, but keep that invariant in mind before adding
        // any new non-atomic state touched from this timer.
        private fun armFallbackEndTimer() {
            val token = armTokenSeq.incrementAndGet()
            fallbackArmToken = token
            fallbackEndJob =
                scope.launch {
                    delay(SESSION_IDLE_TIMEOUT_MS)
                    taskDone(summary = null)
                }
            // AlarmManager backstop alongside the coroutine above - see
            // ControlBarTimeoutScheduler's doc comment for why both exist.
            timeoutScheduler.scheduleFallbackEnd(SESSION_IDLE_TIMEOUT_MS, token)
        }

        /** Cancels both the coroutine and the AlarmManager backstop, AND invalidates
         *  [fallbackArmToken] so a stale alarm the OS already dispatched before this cancel could
         *  reach it is a no-op in [onFallbackTimerFired] - see [ControlBarTimeoutScheduler]'s doc
         *  comment on `token` (code-review finding: without this, a stale fallback-end alarm could
         *  fire into a session [beginStep] already restarted, or overwrite an already-real
         *  `task_done` summary with `null`). */
        private fun cancelFallbackEndTimer() {
            fallbackArmToken = armTokenSeq.incrementAndGet()
            fallbackEndJob?.cancel()
            timeoutScheduler.cancelFallbackEnd()
        }

        /** Fired by [ControlBarTimeoutReceiver] if the AlarmManager backstop wins the race against
         *  [armFallbackEndTimer]'s own coroutine - see [ControlBarTimeoutScheduler]'s doc comment.
         *  [taskDone] is idempotent (a second call just re-sets the same Ended state and restarts
         *  its own already-idempotent auto-close timer), so no ordering guarantee is needed between
         *  the two paths - but [token] must still match the CURRENT arm, or this is a stale alarm
         *  the OS already dispatched before a later [cancelFallbackEndTimer]/[armFallbackEndTimer]
         *  could suppress it (see that function's doc comment). */
        fun onFallbackTimerFired(token: Long) {
            if (token != fallbackArmToken) return
            taskDone(summary = null)
        }

        fun taskDone(summary: String?) {
            cancelFallbackEndTimer()
            val target =
                (sessionShownState.value as? ControlBarState.Running)?.returnTarget
                    ?: foregroundAppProvider.current()
            sessionShownState.value = ControlBarState.Ended(summary, target)
            armEndedAutoCloseTimer()
        }

        /** The Done bar auto-dismisses 5s after it appears if the owner doesn't tap it first
         *  (founder phone-test feedback round 2: "can't be closed and never goes away" - the bar
         *  had no dedicated close affordance before and nothing timed it out). */
        private fun armEndedAutoCloseTimer() {
            val token = armTokenSeq.incrementAndGet()
            endedAutoCloseArmToken = token
            endedAutoCloseJob =
                scope.launch {
                    delay(ENDED_AUTO_CLOSE_MS)
                    close()
                }
            // AlarmManager backstop alongside the coroutine above - see
            // ControlBarTimeoutScheduler's doc comment for why both exist.
            timeoutScheduler.scheduleEndedAutoClose(ENDED_AUTO_CLOSE_MS, token)
        }

        /** Cancels both the coroutine and the AlarmManager backstop, AND invalidates
         *  [endedAutoCloseArmToken] - see [cancelFallbackEndTimer]'s doc comment, same reasoning. */
        private fun cancelEndedAutoCloseTimer() {
            endedAutoCloseArmToken = armTokenSeq.incrementAndGet()
            endedAutoCloseJob?.cancel()
            timeoutScheduler.cancelEndedAutoClose()
        }

        /** Fired by [ControlBarTimeoutReceiver] if the AlarmManager backstop wins the race against
         *  [armEndedAutoCloseTimer]'s own coroutine - see [ControlBarTimeoutScheduler]'s doc
         *  comment. [close] is idempotent (a second call just re-sets the already-Hidden state) -
         *  but [token] must still match the CURRENT arm, same reasoning as
         *  [onFallbackTimerFired]. */
        fun onEndedAutoCloseFired(token: Long) {
            if (token != endedAutoCloseArmToken) return
            close()
        }

        /** Registers the currently in-flight step's cancellation hook - only one step is ever in
         *  flight per connection (dispatch is serialized), so a plain overwrite is correct. */
        fun registerCurrentStep(cancel: () -> Unit) {
            currentStepCancel = cancel
        }

        fun clearCurrentStep() {
            currentStepCancel = null
        }

        /** The bar's own Pause button: applies the indefinite pause ONLY - gates future steps,
         *  same as the notification/Home-dialog pause, but never cancels one already in flight
         *  (that's [stop]'s job, via the dedicated Stop button). */
        fun pause() {
            scope.launch { settingsRepository.pauseUntil(null) }
        }

        /** Stop: aborts the in-flight step (if any - it replies to the AI with
         *  `stopped_by_owner`/"Stopped by the device owner", wired by
         *  [uk.co.drhconsulting.droidthumb.services.transport.DeviceTransportClient]'s
         *  own registration of [registerCurrentStep]'s hook) and ends the session exactly like
         *  [taskDone] does - Done, with a fixed summary making clear the OWNER stopped it, 5s
         *  auto-dismiss like any other Ended bar.
         *
         *  Deliberately does NOT pause (round 3 phone-feedback fix - founder: "Stop behaves like
         *  Pause: it shows 'Paused' and the bar stays... Stop must end the session"). Stop and
         *  [pause] are now fully orthogonal: Stop ends THIS interaction without affecting whether
         *  the AI can start a new one; Pause gates FUTURE steps indefinitely without touching one
         *  already running. Conflating the two was the actual bug - a real Stop tap left the owner
         *  with no visible way to tell whether anything had happened, and no way to dismiss it. */
        fun stop() {
            currentStepCancel?.invoke()
            taskDone(STOP_SUMMARY)
        }

        fun resume() {
            scope.launch { settingsRepository.resume() }
        }

        fun close() {
            cancelFallbackEndTimer()
            cancelEndedAutoCloseTimer()
            sessionShownState.value = ControlBarState.Hidden
        }

        companion object {
            /** Sentinel for [fallbackArmToken]/[endedAutoCloseArmToken] before either timer has
             *  ever been armed - [armTokenSeq] starts real tokens at `1`, so this never matches a
             *  real arm. */
            private const val NO_ARM_TOKEN = 0L

            /** One session length for the bar: a session ends on a real `task_done` step, the
             *  bar's Stop, or this long with no step (including `read_screen`) from the AI -
             *  used both by the new-session idle heuristic and the fallback end timer
             *  (coroutine and AlarmManager backstop). */
            internal const val SESSION_IDLE_TIMEOUT_MS = 180_000L

            /** Caption [touchSession] opens a session with when `read_screen` starts one. */
            internal const val LOOKING_AT_SCREEN_CAPTION = "Looking at the screen…"

            /** How long the Done bar stays up before auto-dismissing (founder phone-test
             *  feedback round 2). */
            internal const val ENDED_AUTO_CLOSE_MS = 5_000L

            /** [stop]'s own Ended summary - deliberately the same wording as
             *  [uk.co.drhconsulting.droidthumb.services.transport.DeviceTransportClient]'s
             *  `STOPPED_BY_OWNER_MESSAGE` (the in-flight step's own error text), not a shared
             *  constant: the two live at different layers (wire-protocol error vs. bar display)
             *  that don't otherwise depend on each other, but the phrase itself should read
             *  identically wherever the owner sees it. */
            internal const val STOP_SUMMARY = "Stopped by the device owner"
        }
    }
