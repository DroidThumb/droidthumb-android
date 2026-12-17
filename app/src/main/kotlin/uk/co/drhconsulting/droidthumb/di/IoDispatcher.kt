package uk.co.drhconsulting.droidthumb.di

import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Qualifier

/** Qualifier for the IO [CoroutineDispatcher]. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher
