package uk.co.drhconsulting.droidthumb.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import uk.co.drhconsulting.droidthumb.data.repository.AccountSettings
import uk.co.drhconsulting.droidthumb.data.repository.AccountSettingsImpl
import uk.co.drhconsulting.droidthumb.data.repository.ConnectorUrlSettings
import uk.co.drhconsulting.droidthumb.data.repository.ConnectorUrlSettingsImpl
import uk.co.drhconsulting.droidthumb.data.repository.ControlBarSettings
import uk.co.drhconsulting.droidthumb.data.repository.ControlBarSettingsImpl
import uk.co.drhconsulting.droidthumb.data.repository.PauseSettings
import uk.co.drhconsulting.droidthumb.data.repository.PauseSettingsImpl
import uk.co.drhconsulting.droidthumb.data.repository.ServerLogRepository
import uk.co.drhconsulting.droidthumb.data.repository.ServerLogRepositoryImpl
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepository
import uk.co.drhconsulting.droidthumb.data.repository.SettingsRepositoryImpl
import uk.co.drhconsulting.droidthumb.data.repository.TransportSettings
import uk.co.drhconsulting.droidthumb.data.repository.TransportSettingsImpl
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityNodeCache
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityNodeCacheImpl
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityServiceProvider
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityServiceProviderImpl
import uk.co.drhconsulting.droidthumb.services.accessibility.ActionExecutor
import uk.co.drhconsulting.droidthumb.services.accessibility.ActionExecutorImpl
import uk.co.drhconsulting.droidthumb.services.accessibility.ImeSubmitController
import uk.co.drhconsulting.droidthumb.services.accessibility.ImeSubmitControllerImpl
import uk.co.drhconsulting.droidthumb.services.accessibility.ScreenStateSnapshotCache
import uk.co.drhconsulting.droidthumb.services.accessibility.ScreenStateSnapshotCacheImpl
import uk.co.drhconsulting.droidthumb.services.accessibility.TypeInputController
import uk.co.drhconsulting.droidthumb.services.accessibility.TypeInputControllerImpl
import uk.co.drhconsulting.droidthumb.services.account.AccountApiClient
import uk.co.drhconsulting.droidthumb.services.account.AccountApiClientImpl
import uk.co.drhconsulting.droidthumb.services.account.GoogleSignInClient
import uk.co.drhconsulting.droidthumb.services.account.GoogleSignInClientImpl
import uk.co.drhconsulting.droidthumb.services.apps.AppLabelResolver
import uk.co.drhconsulting.droidthumb.services.apps.AppLabelResolverImpl
import uk.co.drhconsulting.droidthumb.services.apps.AppManager
import uk.co.drhconsulting.droidthumb.services.apps.AppManagerImpl
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarGeometry
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarGeometryImpl
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarTimeoutScheduler
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarTimeoutSchedulerImpl
import uk.co.drhconsulting.droidthumb.services.controlbar.CurrentForegroundAppProvider
import uk.co.drhconsulting.droidthumb.services.controlbar.CurrentForegroundAppProviderImpl
import uk.co.drhconsulting.droidthumb.services.identity.ConnectorSecretCrypto
import uk.co.drhconsulting.droidthumb.services.identity.ConnectorSecretCryptoImpl
import uk.co.drhconsulting.droidthumb.services.identity.DefaultDeviceInfoProvider
import uk.co.drhconsulting.droidthumb.services.identity.DefaultInstallHintProvider
import uk.co.drhconsulting.droidthumb.services.identity.DeviceIdentityKeyStore
import uk.co.drhconsulting.droidthumb.services.identity.DeviceIdentityKeyStoreImpl
import uk.co.drhconsulting.droidthumb.services.identity.DeviceInfoProvider
import uk.co.drhconsulting.droidthumb.services.identity.InstallHintProvider
import uk.co.drhconsulting.droidthumb.services.intents.IntentDispatcher
import uk.co.drhconsulting.droidthumb.services.intents.IntentDispatcherImpl
import uk.co.drhconsulting.droidthumb.services.lockscreen.LockStateProvider
import uk.co.drhconsulting.droidthumb.services.lockscreen.LockStateProviderImpl
import uk.co.drhconsulting.droidthumb.services.power.BatteryOptimizationManager
import uk.co.drhconsulting.droidthumb.services.power.BatteryOptimizationManagerImpl
import uk.co.drhconsulting.droidthumb.services.screencapture.ApiLevelProvider
import uk.co.drhconsulting.droidthumb.services.screencapture.DefaultApiLevelProvider
import uk.co.drhconsulting.droidthumb.services.screencapture.ScreenCaptureProvider
import uk.co.drhconsulting.droidthumb.services.screencapture.ScreenCaptureProviderImpl
import uk.co.drhconsulting.droidthumb.services.transport.DeviceRegistrationClient
import uk.co.drhconsulting.droidthumb.services.transport.DeviceRegistrationClientImpl
import uk.co.drhconsulting.droidthumb.services.transport.DeviceTransportClient
import uk.co.drhconsulting.droidthumb.services.transport.DeviceTransportClientImpl
import javax.inject.Singleton

/** Extension property for creating the Preferences DataStore on [Context]. */
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
)

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    /**
     * Provides the application-scoped [DataStore] for settings persistence.
     */
    @Provides
    @Singleton
    fun provideDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.settingsDataStore

    /**
     * Provides [Dispatchers.IO] for background work.
     */
    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    /**
     * A process-lifetime [CoroutineScope] for singletons' own background coroutines (e.g.
     * [uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarCoordinator]'s
     * session-fallback timer) - injected so a unit test can substitute `runTest`'s own
     * `backgroundScope` instead of a real [Dispatchers.Default], making timer-based behavior
     * testable under virtual time.
     */
    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    /**
     * Binds [SettingsRepositoryImpl] as the implementation of [SettingsRepository].
     */
    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    /** Binds the M2 transport settings slice that [SettingsRepositoryImpl] delegates to. */
    @Binds
    @Singleton
    abstract fun bindTransportSettings(impl: TransportSettingsImpl): TransportSettings

    /** Binds the disk-backed server log used by the in-app logs viewer. */
    @Binds
    @Singleton
    abstract fun bindServerLogRepository(impl: ServerLogRepositoryImpl): ServerLogRepository

    /** Binds the M3 connector-URL settings slice that [SettingsRepositoryImpl] delegates to. */
    @Binds
    @Singleton
    abstract fun bindConnectorUrlSettings(impl: ConnectorUrlSettingsImpl): ConnectorUrlSettings

    /** Binds the account settings slice (D-33) that [SettingsRepositoryImpl] delegates to. */
    @Binds
    @Singleton
    abstract fun bindAccountSettings(impl: AccountSettingsImpl): AccountSettings

    /** Binds the pause settings slice (design doc §8.8 revision) that [SettingsRepositoryImpl]
     *  delegates to. */
    @Binds
    @Singleton
    abstract fun bindPauseSettings(impl: PauseSettingsImpl): PauseSettings

    /** Binds the floating control bar kill-switch slice (plan 71 round 3) that
     *  [SettingsRepositoryImpl] delegates to. */
    @Binds
    @Singleton
    abstract fun bindControlBarSettings(impl: ControlBarSettingsImpl): ControlBarSettings
}

@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions") // one trivial @Binds per interface — splitting would hurt cohesion, not help it
abstract class ServiceModule {
    @Binds
    @Singleton
    abstract fun bindAccessibilityNodeCache(impl: AccessibilityNodeCacheImpl): AccessibilityNodeCache

    @Binds
    @Singleton
    abstract fun bindScreenStateSnapshotCache(impl: ScreenStateSnapshotCacheImpl): ScreenStateSnapshotCache

    @Binds
    @Singleton
    abstract fun bindApiLevelProvider(impl: DefaultApiLevelProvider): ApiLevelProvider

    @Binds
    @Singleton
    abstract fun bindTypeInputController(impl: TypeInputControllerImpl): TypeInputController

    @Binds
    @Singleton
    abstract fun bindActionExecutor(impl: ActionExecutorImpl): ActionExecutor

    @Binds
    @Singleton
    abstract fun bindAccessibilityServiceProvider(impl: AccessibilityServiceProviderImpl): AccessibilityServiceProvider

    @Binds
    @Singleton
    abstract fun bindScreenCaptureProvider(impl: ScreenCaptureProviderImpl): ScreenCaptureProvider

    @Binds
    @Singleton
    abstract fun bindAppManager(impl: AppManagerImpl): AppManager

    @Binds
    @Singleton
    abstract fun bindIntentDispatcher(impl: IntentDispatcherImpl): IntentDispatcher

    @Binds
    @Singleton
    abstract fun bindBatteryOptimizationManager(impl: BatteryOptimizationManagerImpl): BatteryOptimizationManager

    @Binds
    @Singleton
    abstract fun bindDeviceTransportClient(impl: DeviceTransportClientImpl): DeviceTransportClient

    @Binds
    @Singleton
    abstract fun bindDeviceIdentityKeyStore(impl: DeviceIdentityKeyStoreImpl): DeviceIdentityKeyStore

    @Binds
    @Singleton
    abstract fun bindDeviceInfoProvider(impl: DefaultDeviceInfoProvider): DeviceInfoProvider

    @Binds
    @Singleton
    abstract fun bindInstallHintProvider(impl: DefaultInstallHintProvider): InstallHintProvider

    @Binds
    @Singleton
    abstract fun bindImeSubmitController(impl: ImeSubmitControllerImpl): ImeSubmitController

    @Binds
    @Singleton
    abstract fun bindLockStateProvider(impl: LockStateProviderImpl): LockStateProvider

    @Binds
    @Singleton
    abstract fun bindConnectorSecretCrypto(impl: ConnectorSecretCryptoImpl): ConnectorSecretCrypto

    @Binds
    @Singleton
    abstract fun bindDeviceRegistrationClient(impl: DeviceRegistrationClientImpl): DeviceRegistrationClient

    @Binds
    @Singleton
    abstract fun bindGoogleSignInClient(impl: GoogleSignInClientImpl): GoogleSignInClient

    @Binds
    @Singleton
    abstract fun bindAccountApiClient(impl: AccountApiClientImpl): AccountApiClient

    @Binds
    @Singleton
    abstract fun bindAppLabelResolver(impl: AppLabelResolverImpl): AppLabelResolver

    @Binds
    @Singleton
    abstract fun bindCurrentForegroundAppProvider(impl: CurrentForegroundAppProviderImpl): CurrentForegroundAppProvider

    @Binds
    @Singleton
    abstract fun bindControlBarTimeoutScheduler(impl: ControlBarTimeoutSchedulerImpl): ControlBarTimeoutScheduler

    @Binds
    @Singleton
    abstract fun bindControlBarGeometry(impl: ControlBarGeometryImpl): ControlBarGeometry
}
