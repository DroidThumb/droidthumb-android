package uk.co.drhconsulting.droidthumb.ui.viewmodels

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepository
import uk.co.drhconsulting.droidthumb.services.accessibility.McpAccessibilityService
import uk.co.drhconsulting.droidthumb.services.power.BatteryOptimizationManager
import uk.co.drhconsulting.droidthumb.services.transport.TransportAutoStart
import uk.co.drhconsulting.droidthumb.utils.PermissionUtils

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("OnboardingViewModel")
class OnboardingViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val batteryOptimizationManager = mockk<BatteryOptimizationManager>()
    private val transportAutoStart = mockk<TransportAutoStart>(relaxed = true)
    private val settingsRepository = mockk<SettingsRepository>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private lateinit var viewModel: OnboardingViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockkObject(PermissionUtils)
        coEvery { transportAutoStart.maybeStart(context) } returns Unit
        stubStoredAccount(null)
        viewModel = OnboardingViewModel(batteryOptimizationManager, transportAutoStart, settingsRepository)
    }

    @AfterEach
    fun teardown() {
        unmockkObject(PermissionUtils)
        Dispatchers.resetMain()
    }

    private fun stubAccessibility(enabled: Boolean) {
        every {
            PermissionUtils.isAccessibilityServiceEnabled(context, McpAccessibilityService::class.java)
        } returns enabled
    }

    private fun stubStoredAccount(accountId: String?) {
        coEvery { settingsRepository.getAccountId() } returns accountId
    }

    @Test
    fun `shows accessibility first while it's off`() {
        stubAccessibility(false)
        every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns false

        viewModel.refresh(context)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(OnboardingStep.ACCESSIBILITY, viewModel.step.value)
    }

    @Test
    fun `accessibility being off does not auto-start the transport`() =
        runTest(testDispatcher) {
            stubAccessibility(false)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns false

            viewModel.refresh(context)
            advanceUntilIdle()

            coVerify(exactly = 0) { transportAutoStart.maybeStart(context) }
        }

    @Test
    fun `an already-enabled accessibility service skips straight to battery`() {
        stubAccessibility(true)
        every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns false

        viewModel.refresh(context)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(OnboardingStep.BATTERY, viewModel.step.value)
    }

    @Test
    fun `accessibility alone - regardless of account or battery - auto-starts the transport`() =
        runTest(testDispatcher) {
            stubAccessibility(true)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns false

            viewModel.refresh(context)
            advanceUntilIdle()

            // The transport connects on device identity, not the account - sign_in is sent
            // *over* an already-connected transport, so this must NOT be gated on accountId (a
            // real regression found live: gating on accountId deadlocked sign-in entirely, since
            // signing in requires a connection that would never have been allowed to start).
            coVerify { transportAutoStart.maybeStart(context) }
        }

    @Test
    fun `an already-ignored battery optimization skips straight to sign-in`() {
        stubAccessibility(true)
        every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns true

        viewModel.refresh(context)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(OnboardingStep.GOOGLE_SIGN_IN, viewModel.step.value)
    }

    @Test
    fun `an already signed-in account (restored from a previous session) skips straight to done`() =
        runTest(testDispatcher) {
            stubAccessibility(true)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns true

            stubStoredAccount("acc_1")
            viewModel.refresh(context)
            advanceUntilIdle()

            assertEquals(OnboardingStep.DONE, viewModel.step.value)
        }

    @Test
    fun `a signed-in device never sees the sign-in step while the stored account is still loading`() =
        runTest(testDispatcher) {
            stubAccessibility(true)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns true
            val storedAccount = CompletableDeferred<String?>()
            coEvery { settingsRepository.getAccountId() } coAnswers { storedAccount.await() }

            viewModel.refresh(context)
            advanceUntilIdle()
            assertEquals(OnboardingStep.LOADING, viewModel.step.value)

            storedAccount.complete("acc_1")
            advanceUntilIdle()
            assertEquals(OnboardingStep.DONE, viewModel.step.value)
        }

    @Test
    fun `skipSignIn moves to done without an account, and a later refresh does not bounce back`() =
        runTest(testDispatcher) {
            stubAccessibility(true)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns true

            viewModel.skipSignIn()
            assertEquals(OnboardingStep.DONE, viewModel.step.value)

            viewModel.refresh(context)
            advanceUntilIdle()
            assertEquals(OnboardingStep.DONE, viewModel.step.value)
        }

    @Test
    fun `markSignedIn moves to done`() {
        viewModel.markSignedIn()

        assertEquals(OnboardingStep.DONE, viewModel.step.value)
    }

    @Test
    fun `skipBattery moves past BATTERY to sign-in, and a later refresh does not bounce back this session`() =
        runTest(testDispatcher) {
            stubAccessibility(true)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns false

            viewModel.refresh(context)
            advanceUntilIdle()
            assertEquals(OnboardingStep.BATTERY, viewModel.step.value)

            viewModel.skipBattery(context)
            advanceUntilIdle()
            assertEquals(OnboardingStep.GOOGLE_SIGN_IN, viewModel.step.value)

            // Still not re-ignored (the owner chose not to, didn't actually grant it) - must not
            // bounce back to BATTERY on the next refresh this same session.
            viewModel.refresh(context)
            advanceUntilIdle()
            assertEquals(OnboardingStep.GOOGLE_SIGN_IN, viewModel.step.value)
        }

    @Test
    fun `skipBattery with an already signed-in account lands on done, not a stale sign-in prompt`() =
        runTest(testDispatcher) {
            stubAccessibility(true)
            every { batteryOptimizationManager.isIgnoringBatteryOptimizations() } returns false

            // An already-signed-in device skipping battery must not be routed back through
            // GOOGLE_SIGN_IN as if it had never signed in.
            stubStoredAccount("acc_1")
            viewModel.skipBattery(context)
            advanceUntilIdle()

            assertEquals(OnboardingStep.DONE, viewModel.step.value)
        }
}
