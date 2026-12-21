package com.lastwave.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.local.ActiveTrackIndicator
import com.lastwave.app.data.local.ArtworkFitMode
import com.lastwave.app.data.local.ExtraUiConfig
import com.lastwave.app.data.local.HeaderCollapseMode
import com.lastwave.app.data.local.ListBackgroundMode

/**
 * Settings screen for Track B: The 10 Extra Opt-In UI & Appearance Options,
 * including Safe-Mode recovery banner and dedicated "Reset Extra UI Defaults".
 */
@Composable
fun ExtraUiExpansionScreen(
    config: ExtraUiConfig,
    isSafeModeActive: Boolean,
    onClearSafeMode: () -> Unit,
    onUpdate: ((ExtraUiConfig) -> ExtraUiConfig) -> Unit,
    onCopyWidgetStyleJson: () -> Unit,
    onPasteWidgetStyleJson: () -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Extra UI & Appearance Options",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (isSafeModeActive) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Safe-Mode Visual Guard Active",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = "Custom overlays were temporarily disabled after repeated startup crashes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(onClick = onClearSafeMode) {
                            Text("Re-enable Visual Overlays")
                        }
                    }
                }
            }
        }

        // B1: Home Screen Widget Studio
        item { SectionHeader("Home Screen Widget Studio") }
        item {
            SliderRow(
                title = "Widget Opacity (${(config.widgetOpacity * 100).toInt()}%)",
                value = config.widgetOpacity,
                range = 0.1f..1.0f,
                onValueChange = { v -> onUpdate { it.copy(widgetOpacity = v) } },
            )
        }
        item {
            SliderRow(
                title = "Corner Radius (${config.widgetCornerRadiusDp} dp)",
                value = config.widgetCornerRadiusDp.toFloat(),
                range = 0f..36f,
                onValueChange = { v -> onUpdate { it.copy(widgetCornerRadiusDp = v.toInt()) } },
            )
        }
        item {
            OutlinedButton(onClick = onCopyWidgetStyleJson, modifier = Modifier.fillMaxWidth()) {
                Text("Copy Widget Style JSON")
            }
        }
        item {
            OutlinedButton(onClick = onPasteWidgetStyleJson, modifier = Modifier.fillMaxWidth()) {
                Text("Paste Widget Style JSON")
            }
        }

        // B2: List / Library Background Tuning
        item { SectionHeader("List & Library Background") }
        item {
            ToggleRow(
                title = "Blurred Album Art List Background",
                subtitle = "Show subtle blurred artwork behind track & library lists",
                checked = config.listBackgroundMode == ListBackgroundMode.CURRENT_ALBUM_ART,
                onCheckedChange = { enabled ->
                    onUpdate {
                        it.copy(
                            listBackgroundMode = if (enabled) {
                                ListBackgroundMode.CURRENT_ALBUM_ART
                            } else {
                                ListBackgroundMode.NONE
                            },
                        )
                    }
                },
            )
        }
        item {
            SliderRow(
                title = "Background Blur (${(config.listBackgroundBlur * 100).toInt()}%)",
                value = config.listBackgroundBlur,
                range = 0f..1f,
                onValueChange = { v -> onUpdate { it.copy(listBackgroundBlur = v) } },
            )
        }
        item {
            SliderRow(
                title = "Background Intensity (${(config.listBackgroundIntensity * 100).toInt()}%)",
                value = config.listBackgroundIntensity,
                range = 0f..0.85f,
                onValueChange = { v -> onUpdate { it.copy(listBackgroundIntensity = v) } },
            )
        }

        // B3 - B10
        item { SectionHeader("Home, Player & Chrome") }
        item {
            ToggleRow(
                title = "Favorite Playlists Home Section (#426)",
                subtitle = "Pin & reorder favorite playlists at the top of Home",
                checked = config.showFavoritePlaylistsSection,
                onCheckedChange = { v -> onUpdate { it.copy(showFavoritePlaylistsSection = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Custom Lockscreen Player",
                subtitle = "Opt-in landscape-friendly lockscreen playback overlay",
                checked = config.customLockscreenPlayerEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(customLockscreenPlayerEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Unified 6-Button Action Slots",
                subtitle = "Share custom action buttons across Player, Notification & Auto",
                checked = config.actionSlotsEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(actionSlotsEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Fit Non-Square Artwork (Instead of Crop)",
                subtitle = "Preserve full wide YouTube thumbnails without cropping",
                checked = config.artworkFitMode == ArtworkFitMode.FIT,
                onCheckedChange = { fit ->
                    onUpdate { it.copy(artworkFitMode = if (fit) ArtworkFitMode.FIT else ArtworkFitMode.CROP) }
                },
            )
        }
        item {
            ToggleRow(
                title = "Per-Playlist / Per-Artist Visual Overrides",
                subtitle = "Allow custom accent & tint per playlist or artist",
                checked = config.entityVisualOverridesEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(entityVisualOverridesEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Active Track Mini Equalizer Bars",
                subtitle = "Animate equalizer bars on the currently playing row",
                checked = config.activeTrackIndicator == ActiveTrackIndicator.MINI_EQUALIZER,
                onCheckedChange = { eq ->
                    onUpdate {
                        it.copy(
                            activeTrackIndicator = if (eq) {
                                ActiveTrackIndicator.MINI_EQUALIZER
                            } else {
                                ActiveTrackIndicator.NONE
                            },
                        )
                    }
                },
            )
        }
        item {
            ToggleRow(
                title = "Slim Static Top Header",
                subtitle = "Replace tall collapsing headers with a compact static bar",
                checked = config.headerCollapseMode == HeaderCollapseMode.SLIM_STATIC,
                onCheckedChange = { slim ->
                    onUpdate {
                        it.copy(
                            headerCollapseMode = if (slim) {
                                HeaderCollapseMode.SLIM_STATIC
                            } else {
                                HeaderCollapseMode.COLLAPSING
                            },
                        )
                    }
                },
            )
        }
        item {
            ToggleRow(
                title = "High-Contrast TV & Keyboard Focus Rings",
                subtitle = "Draw bright focus borders for D-pad and keyboard navigation",
                checked = config.highContrastFocusRingsEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(highContrastFocusRingsEnabled = v) } },
            )
        }

        item {
            HorizontalDivider()
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onResetDefaults,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Reset Extra UI Defaults")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
