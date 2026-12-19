package com.lastwave.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsPreferencesSpatial8dTest {
    @get:Rule val tmpDir = TemporaryFolder()

    private fun newStore(
        scope: CoroutineScope,
        fileName: String,
    ) = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmpDir.root, fileName) })

    @Test fun legacyEnabledFlagMigratesToOrbitMode() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope, "spatial_legacy.preferences_pb")
            val prefs = SettingsPreferences(store, mockk<Context>(relaxed = true))
            // Pre-M3 installs only ever wrote the legacy boolean.
            store.edit { it[SettingsPreferences.Keys.SPATIAL_8D_ENABLED] = true }
            val migrated = withTimeout(5_000L) { prefs.settings.first { it.spatial8dMode == 1 } }
            assertThat(migrated.spatial8dEnabled).isTrue()
            assertThat(migrated.spatial8dAzimuthDeg).isEqualTo(0f)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test fun modeWriteRoundTripsAndLegacySetterPreservesStatic() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope, "spatial_mode.preferences_pb")
            val prefs = SettingsPreferences(store, mockk<Context>(relaxed = true))

            prefs.setSpatial8dMode(mode = 2, azimuthDeg = 90f)
            val static = withTimeout(5_000L) { prefs.settings.first { it.spatial8dMode == 2 } }
            assertThat(static.spatial8dEnabled).isTrue()
            assertThat(static.spatial8dAzimuthDeg).isEqualTo(90f)

            // Orbit-shaped writes (sliders) must not clobber the static mode.
            prefs.setSpatial8d(enabled = true, speedHz = 0.20f, intensity = 0.70f, roomMix = 0.40f)
            val preserved = withTimeout(5_000L) {
                prefs.settings.first { it.spatial8dMode == 2 && it.spatial8dSpeedHz == 0.20f }
            }
            assertThat(preserved.spatial8dIntensity).isEqualTo(0.70f)

            prefs.setSpatial8d(enabled = false, speedHz = 0.20f, intensity = 0.70f, roomMix = 0.40f)
            val off = withTimeout(5_000L) { prefs.settings.first { it.spatial8dMode == 0 } }
            assertThat(off.spatial8dEnabled).isFalse()
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }
}
