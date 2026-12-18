package com.lastwave.app.data.repository

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import com.lastwave.app.data.local.ThemePreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

data class ThemeUiState(
    val darkColorScheme: ColorScheme,
    val lightColorScheme: ColorScheme,
    val uiHaptics: Boolean = true,
) {
    val colorScheme: ColorScheme get() = darkColorScheme
}

/**
 * Stock Material 3 theming: system light/dark with the platform dynamic
 * schemes on Android 12+, plain default schemes below. No accent, wallpaper,
 * artwork or signature-theme customization — the app follows the system.
 */
@Singleton
class ThemeRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val themePreferences: ThemePreferences,
    private val applicationScope: CoroutineScope,
) {
    private val darkScheme: ColorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { dynamicDarkColorScheme(context) }.getOrDefault(darkColorScheme())
    } else {
        darkColorScheme()
    }

    private val lightScheme: ColorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { dynamicLightColorScheme(context) }.getOrDefault(lightColorScheme())
    } else {
        lightColorScheme()
    }

    private val stockState = ThemeUiState(
        darkColorScheme = darkScheme,
        lightColorScheme = lightScheme,
    )

    val uiState: StateFlow<ThemeUiState> = themePreferences.prefs
        .map { ThemeUiState(darkScheme, lightScheme, uiHaptics = it.uiHaptics) }
        .stateIn(
            applicationScope,
            SharingStarted.Eagerly,
            stockState,
        )

    suspend fun setUiHaptics(enabled: Boolean) = themePreferences.setUiHaptics(enabled)
}
