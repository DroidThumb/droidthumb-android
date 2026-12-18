package uk.co.drhconsulting.droidthumb.services.controlbar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Plan A12a §Tests: the pulse trigger - a step starts or restarts the pulse, never while paused,
 *  never when animators are disabled (injected check); cancel resets the scale. The animation
 *  mechanism itself is injected so no real `ValueAnimator` handler loop runs on the JVM. */
@DisplayName("EdgePulse")
class EdgePulseTest {
    private val scales = mutableListOf<Float>()

    private val startedPlays = mutableListOf<(Float) -> Unit>()

    private var cancelCalls = 0

    private var animatorsEnabled = true

    private lateinit var pulse: EdgePulse

    @BeforeEach
    fun setUp() {
        pulse =
            EdgePulse(
                onScale = { scales.add(it) },
                animatorsEnabled = { animatorsEnabled },
                play = ::fakePlay,
            )
    }

    private fun fakePlay(onScale: (Float) -> Unit): () -> Unit {
        startedPlays.add(onScale)
        return { cancelCalls += 1 }
    }

    @Test
    fun `start plays the pulse and delivers the scale callback`() {
        pulse.start()
        assertEquals(1, startedPlays.size)
        startedPlays[0](0.5f)
        assertEquals(listOf(0.5f), scales)
    }

    @Test
    fun `a step arriving during a pulse restarts it - the previous one is cancelled`() {
        pulse.start()
        pulse.start()
        assertEquals(2, startedPlays.size)
        assertEquals(1, cancelCalls)
    }

    @Test
    fun `no pulse while paused`() {
        pulse.paused = true
        pulse.start()
        assertTrue(startedPlays.isEmpty())
    }

    @Test
    fun `no pulse when animators are disabled`() {
        animatorsEnabled = false
        pulse.start()
        assertTrue(startedPlays.isEmpty())
    }

    @Test
    fun `cancel stops the pulse and resets the scale to 1_0`() {
        pulse.start()
        startedPlays[0](0.35f)
        pulse.cancel()
        assertEquals(1, cancelCalls)
        assertEquals(0.35f, scales.first())
        assertEquals(1f, scales.last())
    }

    @Test
    fun `cancel with nothing running still resets the scale to 1_0`() {
        pulse.cancel()
        assertEquals(0, cancelCalls)
        assertEquals(listOf(1f), scales)
    }
}
