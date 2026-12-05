package com.github.kusl.scribblepad

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class ScribblePadApp : Application() {
    // Outlives the activity and its ViewModel, so a page write started in onStop always finishes.
    private val appScope = CoroutineScope(SupervisorJob())

    val pageStore by lazy { PageStore(File(noBackupFilesDir, "page.bin"), appScope) }
    val settings by lazy { Settings(getSharedPreferences("settings", MODE_PRIVATE)) }
}

class Settings(private val prefs: SharedPreferences) {
    private val _location = MutableStateFlow(if (prefs.contains(LOCATION)) prefs.getBoolean(LOCATION, false) else null)

    /** Whether saves are tagged with location; null until the user has been asked. */
    val location: StateFlow<Boolean?> = _location.asStateFlow()

    fun setLocation(on: Boolean) {
        prefs.edit().putBoolean(LOCATION, on).apply()
        _location.value = on
    }

    private companion object {
        const val LOCATION = "location"
    }
}

fun Context.versionName(): String = runCatching {
    val info = if (Build.VERSION.SDK_INT >= 33) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }
    info.versionName
}.getOrNull() ?: "dev"
