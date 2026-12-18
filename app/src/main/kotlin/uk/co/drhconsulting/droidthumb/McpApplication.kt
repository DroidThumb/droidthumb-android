package uk.co.drhconsulting.droidthumb

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import uk.co.drhconsulting.droidthumb.services.apps.AppIconCache
import javax.inject.Inject

@HiltAndroidApp
class McpApplication : Application() {
    @Inject
    lateinit var appIconCache: AppIconCache

    override fun onCreate() {
        super.onCreate()
        appIconCache.preload()
        Log.i(TAG, "Application initialized")
    }

    companion object {
        private const val TAG = "MCP:Application"
    }
}
