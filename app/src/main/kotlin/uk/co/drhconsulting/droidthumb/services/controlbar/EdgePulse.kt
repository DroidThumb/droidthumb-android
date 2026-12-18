package uk.co.drhconsulting.droidthumb.services.controlbar

import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator

/** The edge's once-per-step pulse (plan A12a): every dot shrinks and grows back together, scale
 *  1.0 -> 0.35 -> 1.0 over [PULSE_DURATION_MS], each leg eased by the platform
 *  `PathInterpolator(0.4f, 0f, 0.2f, 1f)` (the same curve as FastOutSlowIn; decision 8). A step
 *  arriving during a running pulse restarts it from scale 1.0; [cancel] stops whatever is running
 *  and resets the scale to 1.0. No pulse while paused, and none when Android's "Remove
 *  animations" accessibility setting is on - [animatorsEnabled] (injectable for tests) is checked
 *  on every start, and if it reports false nothing happens at all (dots stay at scale 1.0).
 *
 *  The actual animation mechanism is injected ([play]) so tests can drive pulse logic on the JVM
 *  without `ValueAnimator`'s real handler loop; [defaultPlay] is the production implementation.
 *
 *  Main thread only: call start, cancel and set paused from the main thread. */
class EdgePulse(
    private val onScale: (Float) -> Unit,
    private val animatorsEnabled: () -> Boolean = { ValueAnimator.areAnimatorsEnabled() },
    private val play: ((Float) -> Unit) -> (() -> Unit) = { onScaleStep -> defaultPlay(onScaleStep) },
) {
    /** Set (by the owning view) whenever the session switches to paused; no pulse ever starts
     *  while true (plan A12a). */
    @Volatile
    var paused: Boolean = false

    private var cancelCurrent: (() -> Unit)? = null

    /** Starts (or restarts from scale 1.0) the pulse - unless paused or animators-disabled. */
    fun start() {
        if (paused || !animatorsEnabled()) return
        cancelCurrent?.invoke()
        cancelCurrent = play(onScale)
    }

    /** Cancels any running pulse and resets the scale to 1.0 (plan A12a). */
    fun cancel() {
        cancelCurrent?.invoke()
        cancelCurrent = null
        onScale(1f)
    }

    companion object {
        internal const val PULSE_DURATION_MS = 700L

        /** The scale at the pulse's deepest point (plan A12a). */
        internal const val MIN_SCALE = 0.35f

        /** Half of the pulse's duration - the scale bottoms out exactly here. */
        internal const val MID_FRACTION = 0.5f

        /** Production pulse: one 0..1 `ValueAnimator`, each half of the run easing 1.0 -> 0.35
         *  and 0.35 -> 1.0 through [PathInterpolator]. Returns the cancel hook. */
        internal fun defaultPlay(onScale: (Float) -> Unit): () -> Unit {
            val interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            val animator = ValueAnimator.ofFloat(0f, 1f)
            animator.duration = PULSE_DURATION_MS
            // The per-leg easing below consumes the raw fraction, so the animator's own
            // interpolator must be linear (its default is accelerated, which would double-curve).
            animator.interpolator = LinearInterpolator()
            animator.addUpdateListener { animation ->
                onScale(scaleForFraction(animation.animatedFraction, interpolator::getInterpolation))
            }
            animator.start()
            return { animator.cancel() }
        }

        /** scale(fraction): the down-leg (first half) and up-leg (second half), each eased by
         *  [ease], so the curve's shape is symmetric around the 0.35 floor. */
        internal fun scaleForFraction(
            fraction: Float,
            ease: (Float) -> Float,
        ): Float =
            if (fraction <= MID_FRACTION) {
                1f - (1f - MIN_SCALE) * ease(fraction / MID_FRACTION)
            } else {
                MIN_SCALE + (1f - MIN_SCALE) * ease((fraction - MID_FRACTION) / MID_FRACTION)
            }
    }
}
