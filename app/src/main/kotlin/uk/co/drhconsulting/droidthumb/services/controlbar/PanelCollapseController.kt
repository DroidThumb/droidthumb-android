package uk.co.drhconsulting.droidthumb.services.controlbar

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The open panel's 4 s auto-collapse timer (plan `docs/plans/a12c-capsule.md`): the panel closes
 *  back to the capsule 4 seconds after it opened, or 4 seconds after the last button press (a
 *  press restarts the timer). Deliberately dumb about WHO arms it: the caller (the accessibility
 *  service's overlay collector) decides when arming is appropriate - it never arms while the bar
 *  is Ended, whose own 5 s auto-dismiss still governs (see
 *  [shouldArmPanelCollapseTimer]). [onCollapse] runs on [scope]'s dispatcher. */
class PanelCollapseController(
    private val scope: CoroutineScope,
    private val collapseAfterMs: Long,
    private val onCollapse: () -> Unit,
) {
    private var job: Job? = null

    /** Arms (or re-arms) the timer: any call, including one made while already armed, restarts
     *  the full [collapseAfterMs] delay - that is what "a press restarts the timer" means. */
    fun arm() {
        job?.cancel()
        job =
            scope.launch {
                delay(collapseAfterMs)
                onCollapse()
            }
    }

    /** Cancels the timer; a later [arm] starts it fresh. Safe to call when never armed. */
    fun disarm() {
        job?.cancel()
        job = null
    }

    fun isArmed(): Boolean = job != null
}
