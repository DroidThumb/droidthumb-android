package uk.co.drhconsulting.droidthumb.ui.viewmodels

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import uk.co.drhconsulting.droidthumb.data.model.PauseState
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepository
import uk.co.drhconsulting.droidthumb.services.transport.TransportAutoStart
import uk.co.drhconsulting.droidthumb.services.transport.TransportService
import uk.co.drhconsulting.droidthumb.services.transport.TransportStatus

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("TransportViewModel")
class TransportViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val settingsRepository = mockk<SettingsRepository>(relaxed = true)
    private val transportAutoStart = mockk<TransportAutoStart>(relaxed = true)
    private val appContext = mockk<Context>(relaxed = true)

    private val pauseStateFlow = MutableStateFlow(PauseState())

    private lateinit var viewModel: TransportViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        every { settingsRepository.pauseState } returns pauseStateFlow
        viewModel = TransportViewModel(settingsRepository, transportAutoStart, appContext, testDispatcher)
    }

    @AfterEach
    fun teardown() {
        Dispatchers.resetMain()
    }

    @Nested
    @DisplayName("pause")
    inner class Pause {
        @Test
        fun `pauseFor1Hour persists a resumeAt roughly one hour out`() =
            runTest {
                val before = System.currentTimeMillis()
                viewModel.pauseFor1Hour()
                advanceUntilIdle()

                coVerify {
                    settingsRepository.pauseUntil(
                        match { it in (before + ONE_HOUR_MS)..(before + ONE_HOUR_MS + SLACK_MS) },
                    )
                }
            }

        @Test
        fun `pauseIndefinitely persists a null resumeAt`() =
            runTest {
                viewModel.pauseIndefinitely()
                advanceUntilIdle()

                coVerify { settingsRepository.pauseUntil(null) }
            }

        @Test
        fun `resume delegates to the repository and re-runs the auto-start check`() =
            runTest {
                viewModel.resume()
                advanceUntilIdle()

                coVerify { settingsRepository.resume() }
                coVerify { transportAutoStart.maybeStart(appContext) }
            }
    }

    @Nested
    @DisplayName("ensureRunning")
    inner class EnsureRunning {
        private fun viewModelWithStatus(status: TransportStatus): TransportViewModel {
            mockkObject(TransportService.Companion)
            every { TransportService.serviceStatus } returns MutableStateFlow(status)
            return TransportViewModel(settingsRepository, transportAutoStart, appContext, testDispatcher)
        }

        @AfterEach
        fun unmockService() {
            unmockkObject(TransportService.Companion)
        }

        @Test
        fun `starts the transport when it is not running`() =
            runTest {
                viewModelWithStatus(TransportStatus.Idle).ensureRunning()
                advanceUntilIdle()

                coVerify(exactly = 1) { transportAutoStart.maybeStart(appContext) }
            }

        @Test
        fun `leaves a transport that is already running or retrying alone`() =
            runTest {
                viewModelWithStatus(TransportStatus.Reconnecting(attempt = 2, delayMs = 2_000L)).ensureRunning()
                advanceUntilIdle()

                coVerify(exactly = 0) { transportAutoStart.maybeStart(any()) }
            }

        @Test
        fun `a refused foreground-service start does not crash the app`() =
            runTest {
                coEvery { transportAutoStart.maybeStart(appContext) } throws IllegalStateException("not allowed")

                viewModelWithStatus(TransportStatus.Idle).ensureRunning()
                advanceUntilIdle()

                coVerify(exactly = 1) { transportAutoStart.maybeStart(appContext) }
            }
    }

    private companion object {
        private const val ONE_HOUR_MS = 60 * 60 * 1000L
        private const val SLACK_MS = 5_000L
    }
}
