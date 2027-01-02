/*
 * Categorized searchable lyrics style picker following LastWave DESIGN.md
 * (M3 Expressive + Liquid Glass). Hosts all 6 LastWave styles + all 86 ported
 * NetherFlow styles (26 Anim + Mixed + 59 Extreme/Theme FX) and customization.
 */
package com.lastwave.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lastwave.app.R
import com.lastwave.app.ui.player.netherlyrics.MixedChangeMode
import com.lastwave.app.ui.player.netherlyrics.MixedMood
import com.lastwave.app.ui.player.netherlyrics.NetherExtremeLooks
import com.lastwave.app.ui.player.netherlyrics.NetherLyricsOptions
import com.lastwave.app.ui.player.netherlyrics.NfCapsMode
import com.lastwave.app.ui.player.netherlyrics.NfColorMode
import com.lastwave.app.ui.player.netherlyrics.NfGroundsMode
import com.lastwave.app.ui.player.netherlyrics.NfLinesAround
import com.lastwave.app.ui.player.netherlyrics.NfShaderBackdrop
import com.lastwave.app.ui.player.netherlyrics.NfWordEntrance
import com.lastwave.app.ui.player.netherlyrics.NfWordLift
import com.lastwave.app.ui.skin.SkinCornerShape
import com.lastwave.app.ui.theme.LiquidSlider
import com.lastwave.app.ui.theme.ThemedIcon as Icon
import com.lastwave.app.ui.theme.ThemedIconButton as IconButton
import com.lastwave.app.ui.theme.ThemedSwitch
import com.lastwave.app.ui.theme.floatingBackdrop
import com.lastwave.app.ui.theme.floatingGlass
import com.lastwave.app.ui.theme.oledPanel
import kotlin.math.roundToInt

/**
 * Categorized searchable modal picker for selecting a [LyricsStyle] and tuning
 * NetherFlow kinetic lyrics / 3D Fluent Emoji / theme options.
 */
@Composable
fun LyricsStyleDialog(
    currentStyle: LyricsStyle,
    onSelectStyle: (LyricsStyle) -> Unit,
    onDismiss: () -> Unit,
    netherOptions: NetherLyricsOptions = NetherLyricsOptions(),
    onNetherOptionsChange: ((NetherLyricsOptions) -> Unit)? = null,
) {
    val textContext = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<LyricsStyleCategory?>(null) }
    var showCustomize by rememberSaveable { mutableStateOf(false) }

    val filtered = remember(query, selectedCategory) {
        val q = query.trim().lowercase()
        LyricsStyle.entries.filter { style ->
            (selectedCategory == null || style.category == selectedCategory) &&
                (q.isEmpty() || style.displayName.lowercase().contains(q) || style.nfKey.lowercase().contains(q))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val source = floatingBackdrop()
        val panel = SkinCornerShape(28.dp)
        val scheme = MaterialTheme.colorScheme
        Surface(
            shape = panel,
            color = when {
                source != null -> Color.Transparent
                scheme.background == Color.Black -> scheme.oledPanel
                else -> scheme.surfaceContainerHigh
            },
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.84f)
                .padding(vertical = 12.dp)
                .floatingGlass(panel, source),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = textContext.getString(R.string.common_lyrics_style),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = buildString {
                                append("${filtered.size} styles · ${currentStyle.displayName}")
                                if (currentStyle.category == LyricsStyleCategory.NF_3D) append(" · 3D front-tracking")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (onNetherOptionsChange != null) {
                        IconButton(onClick = { showCustomize = !showCustomize }) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Customize styles",
                                tint = if (showCustomize) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = textContext.getString(R.string.common_close),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }

                // Search bar
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search ${LyricsStyle.entries.size} styles…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = scheme.onSurfaceVariant) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = scheme.onSurfaceVariant)
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = SkinCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = scheme.primary.copy(alpha = 0.7f),
                        unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.5f),
                        focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.35f),
                        unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.25f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Category filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${LyricsStyle.entries.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = scheme.primaryContainer,
                            selectedLabelColor = scheme.onPrimaryContainer,
                        ),
                    )
                    LyricsStyleCategory.entries.forEach { cat ->
                        val count = remember(cat) { LyricsStyle.entries.count { it.category == cat } }
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text("${cat.label} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = scheme.primaryContainer,
                                selectedLabelColor = scheme.onPrimaryContainer,
                            ),
                        )
                    }
                }

                // Expandable NetherFlow customization drawer
                if (onNetherOptionsChange != null) {
                    AnimatedVisibility(
                        visible = showCustomize,
                        enter = expandVertically(),
                        exit = shrinkVertically(),
                    ) {
                        NetherCustomizeCard(
                            options = netherOptions,
                            onChange = onNetherOptionsChange,
                        )
                    }
                }

                // Categorized 2-column style grid
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.id }) { style ->
                        val selected = style == currentStyle
                        val accentDot = when (style.category) {
                            LyricsStyleCategory.LASTWAVE -> scheme.primary
                            LyricsStyleCategory.NF_EASY -> scheme.tertiary
                            LyricsStyleCategory.NF_2D -> scheme.secondary
                            LyricsStyleCategory.NF_3D -> scheme.primary.copy(alpha = 0.8f)
                            LyricsStyleCategory.NF_EXTREME -> scheme.tertiary.copy(alpha = 0.9f)
                            LyricsStyleCategory.NF_THEME -> scheme.secondary.copy(alpha = 0.9f)
                        }
                        Surface(
                            onClick = { onSelectStyle(style) },
                            shape = SkinCornerShape(16.dp),
                            color = if (selected) scheme.primaryContainer.copy(alpha = 0.65f)
                            else scheme.surfaceContainerHighest.copy(alpha = 0.34f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) scheme.primary else accentDot.copy(alpha = 0.7f)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = style.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = style.category.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                                            maxLines = 1,
                                        )
                                        if (style.supportsEmoji && netherOptions.emojiEnabled) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = "3D Emojis",
                                                tint = scheme.primary.copy(alpha = 0.8f),
                                                modifier = Modifier.size(12.dp),
                                            )
                                        }
                                        if (style.isFlashing) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bolt,
                                                contentDescription = "Contains flashing light",
                                                tint = scheme.error,
                                                modifier = Modifier.size(12.dp),
                                            )
                                        }
                                    }
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetherCustomizeCard(
    options: NetherLyricsOptions,
    onChange: (NetherLyricsOptions) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var showMixedChecklist by rememberSaveable { mutableStateOf(false) }

    Surface(
        shape = SkinCornerShape(18.dp),
        color = scheme.surfaceContainerHighest.copy(alpha = 0.30f),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 350.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel("BACKDROP & READABILITY", Modifier.weight(1f))
                Surface(
                    onClick = { onChange(NetherLyricsOptions()) },
                    shape = CircleShape,
                    color = scheme.surfaceContainerHigh,
                    contentColor = scheme.primary,
                ) {
                    Text(
                        text = "Reset defaults",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            OptionChipRow(
                label = "Shader bg",
                items = NfShaderBackdrop.entries.map { it to it.label },
                selected = options.shaderBackdrop,
                onSelect = { onChange(options.copy(shaderBackdrop = it)) },
            )
            OptionChipRow(
                label = "Grounds",
                items = NfGroundsMode.entries.map { it to it.label },
                selected = options.groundsMode,
                onSelect = { onChange(options.copy(groundsMode = it)) },
            )
            OptionSwitchRow("Music video behind lyrics", options.showMusicVideoBg) {
                onChange(options.copy(showMusicVideoBg = it))
            }
            OptionSliderRow(
                label = "Backdrop darkening ${(options.scrimDarkening * 100).roundToInt()}%",
                value = options.scrimDarkening,
                range = 0f..0.80f,
                onValueChange = { onChange(options.copy(scrimDarkening = it)) },
            )
            OptionSliderRow(
                label = "Edge margin ${(options.marginFraction * 100).roundToInt()}%",
                value = options.marginFraction,
                range = 0f..0.15f,
                onValueChange = { onChange(options.copy(marginFraction = it)) },
            )
            OptionSliderRow(
                label = "Unsung brightness ${(options.upcomingWordAlpha * 100).roundToInt()}%",
                value = options.upcomingWordAlpha,
                range = 0.10f..0.70f,
                onValueChange = { onChange(options.copy(upcomingWordAlpha = it)) },
            )
            OptionChipRow(
                label = "Sweep edge",
                items = listOf(0.4f to "Sharp", 1.0f to "Soft", 1.8f to "Very soft"),
                selected = options.sweepEdgeSoftness,
                onSelect = { onChange(options.copy(sweepEdgeSoftness = it)) },
            )

            Spacer(Modifier.height(2.dp))
            SectionLabel("APPEARANCE & COLORS")
            OptionChipRow(
                label = "Color mode",
                items = NfColorMode.entries.map { it to it.label },
                selected = options.colorMode,
                onSelect = { mode ->
                    onChange(
                        options.copy(
                            colorMode = mode,
                            followLastWaveTheme = mode != NfColorMode.ORIGINAL,
                        ),
                    )
                },
            )
            if (options.colorMode == NfColorMode.CUSTOM) {
                SwatchPickerRow(
                    label = "Primary",
                    selectedArgb = options.customPrimaryArgb,
                    onSelect = { onChange(options.copy(customPrimaryArgb = it)) },
                )
                SwatchPickerRow(
                    label = "Secondary",
                    selectedArgb = options.customSecondaryArgb,
                    onSelect = { onChange(options.copy(customSecondaryArgb = it)) },
                )
            }
            OptionSwitchRow("Use LastWave lyric font", options.usePlayerFont) {
                onChange(options.copy(usePlayerFont = it))
            }
            OptionSwitchRow("Bigger accent word", options.biggerAccentWord) {
                onChange(options.copy(biggerAccentWord = it))
            }
            OptionChipRow(
                label = "Capitals",
                items = NfCapsMode.entries.map { it to it.label },
                selected = options.capsMode,
                onSelect = { onChange(options.copy(capsMode = it)) },
            )
            OptionChipRow(
                label = "Lines around",
                items = NfLinesAround.entries.map { it to it.label },
                selected = options.linesAround,
                onSelect = { onChange(options.copy(linesAround = it)) },
            )

            Spacer(Modifier.height(2.dp))
            SectionLabel("EMOJIS & UNDER-LINE")
            OptionSwitchRow("3D Fluent Emojis", options.emojiEnabled) {
                onChange(options.copy(emojiEnabled = it))
            }
            OptionSwitchRow("Emojis on all styles", options.emojiOnAllStyles) {
                onChange(options.copy(emojiOnAllStyles = it))
            }
            OptionSwitchRow("Readable line caption", options.showReadableCaption) {
                onChange(options.copy(showReadableCaption = it))
            }
            OptionSwitchRow("Backing vocals", options.showBackingVocals) {
                onChange(options.copy(showBackingVocals = it))
            }
            OptionSwitchRow("Translation line", options.showTranslationLine) {
                onChange(options.copy(showTranslationLine = it))
            }

            Spacer(Modifier.height(2.dp))
            SectionLabel("MOTION & EXTREME")
            OptionChipRow(
                label = "Word lift",
                items = NfWordLift.entries.map { it to it.label },
                selected = options.wordLift,
                onSelect = { onChange(options.copy(wordLift = it)) },
            )
            OptionChipRow(
                label = "Entrance",
                items = NfWordEntrance.entries.map { it to it.label },
                selected = options.wordEntrance,
                onSelect = { onChange(options.copy(wordEntrance = it)) },
            )
            OptionChipRow(
                label = "Word size",
                items = listOf(0.8f to "0.8×", 1.0f to "1×", 1.2f to "1.2×", 1.45f to "1.45×"),
                selected = options.wordSizeScale,
                onSelect = { onChange(options.copy(wordSizeScale = it)) },
            )
            OptionChipRow(
                label = "Words / shot",
                items = listOf(2 to "2", 3 to "3", 5 to "5"),
                selected = options.wordsPerShot,
                onSelect = { onChange(options.copy(wordsPerShot = it)) },
            )
            OptionChipRow(
                label = "Mixed mood",
                items = MixedMood.entries.map { it to it.label },
                selected = options.mixedMood,
                onSelect = { onChange(options.copy(mixedMood = it)) },
            )
            OptionChipRow(
                label = "Change rate",
                items = MixedChangeMode.entries.map { it to it.label },
                selected = options.mixedChangeMode,
                onSelect = { onChange(options.copy(mixedChangeMode = it)) },
            )
            val enabledCount = NetherExtremeLooks.ALL.size - options.disabledMixedLooks.size
            Surface(
                onClick = { showMixedChecklist = true },
                shape = SkinCornerShape(12.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Mixed looks checklist",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$enabledCount / ${NetherExtremeLooks.ALL.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                    )
                }
            }
            OptionSliderRow(
                label = "Glow ${(options.glowLevel * 100).roundToInt()}%",
                value = options.glowLevel,
                range = 0f..1f,
                onValueChange = { onChange(options.copy(glowLevel = it)) },
            )
            OptionSliderRow(
                label = "Beat kick ${(options.kickIntensity * 100).roundToInt()}%",
                value = options.kickIntensity,
                range = 0f..1.5f,
                onValueChange = { onChange(options.copy(kickIntensity = it)) },
            )
            OptionSwitchRow("Flashes (WCAG ≤ 2/s)", options.flashesEnabled) {
                onChange(options.copy(flashesEnabled = it))
            }
        }
    }

    if (showMixedChecklist) {
        MixedLooksChecklistDialog(
            disabledKeys = options.disabledMixedLooks,
            onUpdate = { onChange(options.copy(disabledMixedLooks = it)) },
            onDismiss = { showMixedChecklist = false },
        )
    }
}

private val CUSTOM_SWATCHES = listOf(
    0xFFFF5F6D.toInt(),
    0xFF7C9CFF.toInt(),
    0xFF00E5A3.toInt(),
    0xFFFFC837.toInt(),
    0xFFFF40C5.toInt(),
    0xFF39D0FF.toInt(),
    0xFFFF7844.toInt(),
    0xFFFFFFFF.toInt(),
)

@Composable
private fun SwatchPickerRow(
    label: String,
    selectedArgb: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        CUSTOM_SWATCHES.forEach { argb ->
            val active = argb == selectedArgb
            Box(
                modifier = Modifier
                    .size(if (active) 28.dp else 24.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (active) 2.5.dp else 1.dp,
                        color = if (active) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.25f),
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) },
            )
        }
    }
}

@Composable
private fun MixedLooksChecklistDialog(
    disabledKeys: Set<String>,
    onUpdate: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = SkinCornerShape(24.dp),
            color = scheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Mixed looks (${NetherExtremeLooks.ALL.size - disabledKeys.size}/${NetherExtremeLooks.ALL.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = { onUpdate(emptySet()) },
                        shape = CircleShape,
                        color = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    ) {
                        Text(
                            text = "All on",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(NetherExtremeLooks.ALL, key = { it.key }) { look ->
                        val enabled = look.key !in disabledKeys
                        Surface(
                            onClick = {
                                val next = if (enabled) disabledKeys + look.key else disabledKeys - look.key
                                onUpdate(next)
                            },
                            shape = SkinCornerShape(12.dp),
                            color = if (enabled) scheme.primaryContainer.copy(alpha = 0.72f)
                            else scheme.surfaceContainerHighest.copy(alpha = 0.35f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = look.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (enabled) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (enabled) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 2.dp),
    )
}

@Composable
private fun OptionSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        LiquidSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun OptionSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(SkinCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        ThemedSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> OptionChipRow(
    label: String,
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        items.forEach { (value, text) ->
            val active = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = CircleShape,
                color = if (active) scheme.primary else scheme.surfaceContainerHigh,
                contentColor = if (active) scheme.onPrimary else scheme.onSurfaceVariant,
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}
