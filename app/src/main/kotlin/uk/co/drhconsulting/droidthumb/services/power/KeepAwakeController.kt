package uk.co.drhconsulting.droidthumb.services.power

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import uk.co.drhconsulting.droidthumb.di.ApplicationScope
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarCoordinator
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarState
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the screen on for the whole of an AI session (A10) and releases it the moment it should
 * not be held: the owner pressed power (or the screen timed out), or the phone is locked.
 *
 * The hold itself is a `FLAG_KEEP_SCREEN_ON` window owned by
 * [uk.co.drhconsulting.droidthumb.services.accessibility.McpAccessibilityService], registered
 * here via [registerToggle] (same pattern as the bar's own overlay wiring) - this class holds no
 * WindowManager dependency of its own. It is independent of whether the control bar's overlay is
 * enabled in settings: a session must keep the screen on either way.
 *
 * The screen is held on while [ControlBarCoordinator.state] is [ControlBarState.Running] or
 * [ControlBarState.Paused] AND the controller is not [blocked]; [ControlBarState.Ended] and
 * [ControlBarState.Hidden] release it. Blocked is set by [onScreenOff] and [onLockedStep] and
 * cleared by [onUnlockedStep]; blocked always releases.
 *
 * The registered toggle is invoked only when the wanted value changes, so no repeated
 * window add/remove churn happens across repeated emissions or repeated `on...` calls. Toggle
 * calls always run on [Dispatchers.Main], since the toggle performs real `WindowManager` view
 * operations that must run on the thread that created the view hierarchy.
 */
@Singleton
class KeepAwakeController
    @Inject
    constructor(
        private val controlBarCoordinator: ControlBarCoordinator,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        @Volatile
        private var blocked = false

        @Volatile
        private var lastWanted: Boolean? = null

        @Volatile
        private var toggle: ((Boolean) -> Unit)? = null

        init {
            // Recompute on every coordinator state change; the collector runs on the injected
            // application scope, and every toggle invocation is confined to Main.
            scope.launch {
                controlBarCoordinator.state.collect { recompute() }
            }
        }

        /** Registers the toggle that applies/releases the keep-screen-on window; see the class
         *  doc. Recomputes immediately so a session already running when the service connects
         *  takes effect without waiting for the next event. */
        fun registerToggle(toggle: (Boolean) -> Unit) {
            this.toggle = toggle
            // Clear the remembered value so the recompute below always reaches the toggle: a
            // service that reconnects mid-session would otherwise see lastWanted already equal
            // to the wanted value and never re-apply the hold on its new window.
            lastWanted = null
            recompute()
        }

        /** Drops the toggle (service disconnecting); the next registration re-applies the hold
         *  from scratch. */
        fun unregisterToggle() {
            toggle = null
            lastWanted = null
        }

        /** The owner pressed power or the screen timed out: never hold the screen on again until
         *  the next unlocked step proves the session is still live. */
        fun onScreenOff() {
            blocked = true
            recompute()
        }

        /** A step ran while the phone was locked: release the hold. */
        fun onLockedStep() {
            blocked = true
            recompute()
        }

        /** A step ran while the phone was unlocked: the session is live on-screen again, so the
         *  hold applies (unless the coordinator's state says otherwise). */
        fun onUnlockedStep() {
            blocked = false
            recompute()
        }

        @Synchronized
        private fun recompute() {
            val state = controlBarCoordinator.state.value
            val wanted =
                !blocked && (state is ControlBarState.Running || state is ControlBarState.Paused)
            if (wanted == lastWanted) return
            lastWanted = wanted
            val currentToggle = toggle ?: return
            scope.launch(Dispatchers.Main) { currentToggle(wanted) }
        }
    }
