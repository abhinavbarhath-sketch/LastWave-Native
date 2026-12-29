package com.lastwave.app.ui.effects

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.effects.dsp.SpatialFlowEffectsController

/**
 * Self-contained host for the verbatim SpatialFlow Effects Suite (Hub + 5 detail screens).
 * Keeps LastWave's existing DSP/Spatial Studio accessible inside the unified Effects Hub
 * without replacing OG LastWave screens.
 */
@Composable
fun SpatialFlowEffectsStudio(
    isLockedByBitPerfect: Boolean = false,
    onBack: () -> Unit,
    onOpenAudioSettings: () -> Unit = onBack,
    onOpenSpatialDome: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        SpatialFlowEffectsController.ensureInitialized(context)
        com.lastwave.app.effects.dolby.DolbyAtmosManager.init(context)
    }
    LaunchedEffect(Unit) {
        SnackbarController.messages.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val state by SpatialFlowEffectsController.state.collectAsStateWithLifecycle()
    var currentRoute by remember { mutableStateOf(EffectsRoutes.HUB) }

    BackHandler {
        if (currentRoute == EffectsRoutes.HUB) onBack() else currentRoute = EffectsRoutes.HUB
    }

    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = currentRoute,
                transitionSpec = {
                    val forward = targetState != EffectsRoutes.HUB
                    if (forward) {
                        (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 6 } + fadeOut())
                    } else {
                        (slideInHorizontally { -it / 6 } + fadeIn()) togetherWith
                            (slideOutHorizontally { it / 4 } + fadeOut())
                    }
                },
                label = "spatialflow_effects_route",
            ) { route ->
                when (route) {
                    EffectsRoutes.EQUALIZER -> EqualizerDetailScreen(
                        state = state,
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        onNavigateUp = { currentRoute = EffectsRoutes.HUB },
                        onOpenAudioSettings = onOpenAudioSettings,
                        onEqToggle = SpatialFlowEffectsController::setEqualizerEnabled,
                        onModeChange = SpatialFlowEffectsController::setEqMode,
                        onPreampChange = SpatialFlowEffectsController::setEqPreampDb,
                        onBand10Change = SpatialFlowEffectsController::setBand10,
                        onBand20Change = SpatialFlowEffectsController::setBand20,
                        onParametricBandChange = SpatialFlowEffectsController::setParametricBand,
                        onApplyPreset = SpatialFlowEffectsController::applyPreset,
                        onSaveCustomPreset = SpatialFlowEffectsController::saveCustomPreset,
                        onDeleteCustomPreset = SpatialFlowEffectsController::deleteCustomPreset,
                        onApplyAutoEq = SpatialFlowEffectsController::applyAutoEqProfile,
                        onAutoEqToggle = SpatialFlowEffectsController::setAutoEqEnabled,
                        onAutoEqStrengthChange = SpatialFlowEffectsController::setAutoEqStrength,
                        onClearAutoEq = SpatialFlowEffectsController::clearAutoEqProfile,
                    )
                    EffectsRoutes.ENHANCERS -> EnhancersDetailScreen(
                        state = state,
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        onNavigateUp = { currentRoute = EffectsRoutes.HUB },
                        onOpenAudioSettings = onOpenAudioSettings,
                        onDeepBassChange = SpatialFlowEffectsController::setDeepBass,
                        onWarmChange = SpatialFlowEffectsController::setWarmAudio,
                        onBrightChange = SpatialFlowEffectsController::setBrightAudio,
                        onClearChange = SpatialFlowEffectsController::setClearAudio,
                        onLoudnessToggle = SpatialFlowEffectsController::setLoudnessEnabled,
                        onLoudnessGainChange = SpatialFlowEffectsController::setLoudnessGain,
                    )
                    EffectsRoutes.SPATIAL -> SpatialDetailScreen(
                        state = state,
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        onNavigateUp = { currentRoute = EffectsRoutes.HUB },
                        onOpenAudioSettings = onOpenAudioSettings,
                        onSpatialToggle = SpatialFlowEffectsController::setSpatialAudioEnabled,
                        onCrossfeedChange = SpatialFlowEffectsController::setCrossfeed,
                        on8DToggle = SpatialFlowEffectsController::set8DEnabled,
                        on8DSpeedChange = SpatialFlowEffectsController::set8DSpeed,
                        on8DReverbChange = SpatialFlowEffectsController::set8DReverb,
                        onReverbToggle = SpatialFlowEffectsController::setReverbEnabled,
                        onReverbPresetChange = SpatialFlowEffectsController::setReverbPreset,
                        onReverbIntensityChange = SpatialFlowEffectsController::setReverbIntensity,
                    )
                    EffectsRoutes.DYNAMICS -> DynamicsDetailScreen(
                        state = state,
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        onNavigateUp = { currentRoute = EffectsRoutes.HUB },
                        onOpenAudioSettings = onOpenAudioSettings,
                        onCompressorChange = SpatialFlowEffectsController::setCompressor,
                        onApplyCompressorPreset = SpatialFlowEffectsController::applyCompressorPreset,
                        onSmartVolumeChange = SpatialFlowEffectsController::setSmartVolume,
                        onReplayGainChange = SpatialFlowEffectsController::setReplayGain,
                    )
                    EffectsRoutes.DOLBY_ATMOS -> DolbyAtmosDetailScreen(
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        onNavigateUp = { currentRoute = EffectsRoutes.HUB },
                        onOpenAudioSettings = onOpenAudioSettings,
                    )
                    EffectsRoutes.PLAYBACK -> PlaybackFxDetailScreen(
                        state = state,
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        onNavigateUp = { currentRoute = EffectsRoutes.HUB },
                        onOpenAudioSettings = onOpenAudioSettings,
                        onBalanceToggle = SpatialFlowEffectsController::setBalanceEnabled,
                        onBalanceChange = SpatialFlowEffectsController::setBalance,
                        onSpeedToggle = SpatialFlowEffectsController::setSpeedEnabled,
                        onSpeedChange = SpatialFlowEffectsController::setPlaybackSpeed,
                        onPitchMatchChange = SpatialFlowEffectsController::setPitchMatched,
                    )
                    else -> EffectsHubScreen(
                        state = state,
                        isLockedByBitPerfect = isLockedByBitPerfect,
                        dacStats = UsbDacManager.liveDacStats.collectAsStateWithLifecycle().value,
                        onNavigateToRoute = { next ->
                            if (next == "audio_settings") onOpenAudioSettings() else currentRoute = next
                        },
                        onOpenAudioSettings = onOpenAudioSettings,
                        onOpenSpatialDome = onOpenSpatialDome,
                    )
                }
            }
        }
    }
}
