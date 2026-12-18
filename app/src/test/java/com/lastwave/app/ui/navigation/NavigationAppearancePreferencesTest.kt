package com.lastwave.app.ui.navigation

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import com.lastwave.app.data.local.ThemePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationAppearancePreferencesTest {
    @Test
    fun hapticsPreferencePersistsAcrossConsumers() = runTest {
        val store = MemoryPreferences()
        val preferences = ThemePreferences(store)
        assertTrue(preferences.prefs.first().uiHaptics)

        preferences.setUiHaptics(false)

        assertEquals(false, store.data.first()[booleanPreferencesKey("lw_ui_haptics")])
        // A fresh consumer must read the saved choice, not a local switch state.
        assertFalse(ThemePreferences(store).prefs.first().uiHaptics)
        preferences.setUiHaptics(true)
        assertTrue(ThemePreferences(store).prefs.first().uiHaptics)
    }

    /** Exercises the real ThemePreferences mapping/edit code without Android I/O. */
    private class MemoryPreferences : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }
}
