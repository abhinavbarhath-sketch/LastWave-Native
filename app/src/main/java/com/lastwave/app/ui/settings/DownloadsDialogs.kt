@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.lastwave.app.ui.settings

import com.lastwave.app.ui.common.PredictiveBackScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.download.AlternateDownloadFile
import com.lastwave.app.data.download.CleanupCandidates
import com.lastwave.app.data.download.DownloadProgress
import com.lastwave.app.data.download.canDowngradeTrack
import com.lastwave.app.data.download.downgradeTargetsForTrack
import com.lastwave.app.data.download.estimatedDownloadSizeBytesForTrack
import com.lastwave.app.data.download.estimatedStorageSavingBytes
import com.lastwave.app.data.download.qualityRankForTarget
import com.lastwave.app.data.download.qualityRankOf
import com.lastwave.app.data.download.selectDowngradeCandidates
import com.lastwave.app.data.download.selectUpgradeCandidates
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.ui.common.ArtworkImage
import com.lastwave.app.ui.common.ExpressiveHeader
import com.lastwave.app.ui.common.ExpressiveModalSheet
import com.lastwave.app.ui.common.ExpressiveSegmentedGroup
import com.lastwave.app.ui.common.ExpressiveSegmentedOptionRow
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.adaptiveContentWidth
import com.lastwave.app.ui.common.groupPositionFor
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.common.safeDrawingBottomPadding
import com.lastwave.app.ui.player.LocalMiniPlayerScrollClearance
import com.lastwave.app.ui.player.LocalMusicPlayer
import com.lastwave.app.ui.player.PlayingWaveBars
import com.lastwave.app.ui.shell.FloatingNavDefaults
import com.lastwave.app.ui.theme.ArtworkShape
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


internal class PersistableOpenDocumentTree : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: android.content.Context, input: android.net.Uri?): android.content.Intent =
        super.createIntent(context, input).addFlags(
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
}

@Composable
internal fun DownloadLocationDialog(
    currentDescription: String,
    isCustom: Boolean,
    isUsable: Boolean,
    onChoose: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(com.lastwave.app.R.string.dl_location)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_location_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    currentDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCustom && !isUsable) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
                if (isCustom && !isUsable) {
                    Text(
                        stringResource(com.lastwave.app.R.string.dl_location_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onChoose) {
                Text(stringResource(com.lastwave.app.R.string.dl_location_choose))
            }
        },
        dismissButton = {
            Row {
                if (isCustom) {
                    TextButton(onClick = onReset) {
                        Text(stringResource(com.lastwave.app.R.string.dl_location_reset))
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(com.lastwave.app.R.string.common_cancel)) }
            }
        },
    )
}

@Composable
internal fun DownloadFolderDialog(
    currentFolder: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember(currentFolder) { mutableStateOf(currentFolder) }
    val sanitized = remember(input) {
        com.lastwave.app.data.local.sanitizeDownloadFolderName(input.ifBlank { currentFolder })
    }
    val isChanged = sanitized != currentFolder
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(com.lastwave.app.R.string.dl_folder)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_folder_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(com.lastwave.app.R.string.dl_folder_name)) },
                    prefix = { Text("Music/") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isChanged) {
                    Text(
                        stringResource(com.lastwave.app.R.string.dl_folder_will_save, sanitized),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(input) },
                enabled = input.isNotBlank() && isChanged,
            ) { Text(stringResource(com.lastwave.app.R.string.common_save)) }
        },
        dismissButton = {
            Row {
                if (currentFolder != com.lastwave.app.data.local.DEFAULT_DOWNLOAD_FOLDER) {
                    TextButton(onClick = { onConfirm(com.lastwave.app.data.local.DEFAULT_DOWNLOAD_FOLDER) }) {
                        Text(stringResource(com.lastwave.app.R.string.common_reset))
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(com.lastwave.app.R.string.common_cancel)) }
            }
        },
    )
}

@Composable
internal fun FolderOrganizationDialog(
    currentStructure: com.lastwave.app.data.local.DownloadFolderStructure,
    useAlbumArtist: Boolean,
    primaryOnly: Boolean,
    downloadFolder: String,
    onDismiss: () -> Unit,
    onStructureChange: (com.lastwave.app.data.local.DownloadFolderStructure) -> Unit,
    onUseAlbumArtistChange: (Boolean) -> Unit,
    onPrimaryOnlyChange: (Boolean) -> Unit,
) {
    val structures = com.lastwave.app.data.local.DownloadFolderStructure.entries
    ExpressiveModalSheet(
        title = stringResource(com.lastwave.app.R.string.dl_org),
        subtitle = stringResource(com.lastwave.app.R.string.dl_org_desc, downloadFolder),
        icon = Icons.Rounded.FolderOpen,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ExpressiveSegmentedGroup {
                structures.forEachIndexed { index, structure ->
                    ExpressiveSegmentedOptionRow(
                        selected = structure == currentStructure,
                        position = groupPositionFor(index, structures.size),
                        title = stringResource(structure.titleRes),
                        subtitle = structure.example.replace("<dir>", downloadFolder),
                        icon = Icons.Rounded.Folder,
                        onClick = { onStructureChange(structure) },
                    )
                }
            }

            ExpressiveSegmentedGroup {
                ExpressiveSegmentedOptionRow(
                    selected = false,
                    position = GroupPosition.TOP,
                    title = stringResource(com.lastwave.app.R.string.dl_use_album_artist),
                    subtitle = stringResource(com.lastwave.app.R.string.dl_use_album_artist_sub),
                    showSelectionIndicator = false,
                    trailingContent = {
                        Switch(checked = useAlbumArtist, onCheckedChange = null)
                    },
                    onClick = { onUseAlbumArtistChange(!useAlbumArtist) },
                )
                ExpressiveSegmentedOptionRow(
                    selected = false,
                    position = GroupPosition.BOTTOM,
                    title = stringResource(com.lastwave.app.R.string.dl_primary_only),
                    subtitle = stringResource(com.lastwave.app.R.string.dl_primary_only_sub),
                    showSelectionIndicator = false,
                    trailingContent = {
                        Switch(checked = primaryOnly, onCheckedChange = null)
                    },
                    onClick = { onPrimaryOnlyChange(!primaryOnly) },
                )
            }

            Button(
                onClick = onDismiss,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(stringResource(com.lastwave.app.R.string.common_done), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun UpgradeQualityDialog(
    tracks: List<DownloadedTrackEntity>,
    singleTrack: DownloadedTrackEntity? = null,
    defaultQuality: Int,
    onDismiss: () -> Unit,
    onConfirm: (targetQuality: Int, nonLosslessOnly: Boolean) -> Unit,
) {
    val initialQuality = if (defaultQuality in listOf(
            LosslessMusicApi.QUALITY_DOLBY_ATMOS,
            LosslessMusicApi.QUALITY_MAX_HI_RES,
            LosslessMusicApi.QUALITY_HI_RES_96,
            LosslessMusicApi.QUALITY_CD_LOSSLESS,
            LosslessMusicApi.QUALITY_MP3_320,
        )
    ) {
        defaultQuality
    } else {
        LosslessMusicApi.QUALITY_MAX_HI_RES
    }
    var selectedQuality by remember { mutableIntStateOf(initialQuality) }
    var nonLosslessOnly by remember { mutableStateOf(true) }
    val tiers = listOf(
        LosslessMusicApi.QUALITY_MAX_HI_RES to ("Hi-Res (24-bit / 192 kHz)" to "Highest lossless master quality"),
        LosslessMusicApi.QUALITY_HI_RES_96 to ("Hi-Res (24-bit / 96 kHz)" to "24-bit studio quality FLAC"),
        LosslessMusicApi.QUALITY_CD_LOSSLESS to ("CD Lossless (16-bit / 44.1 kHz)" to "Standard bit-perfect FLAC"),
        LosslessMusicApi.QUALITY_MP3_320 to ("320 kbps High" to "Compact high-bitrate audio"),
        LosslessMusicApi.QUALITY_DOLBY_ATMOS to ("Dolby Atmos" to "Spatial mix when available"),
    )
    val eligibleCount = remember(tracks, singleTrack, selectedQuality, nonLosslessOnly) {
        if (singleTrack != null) 1 else selectUpgradeCandidates(tracks, selectedQuality, nonLosslessOnly).size
    }
    val sheetTitle = if (singleTrack != null) {
        stringResource(com.lastwave.app.R.string.dl_upgrade_quality_track_title, singleTrack.title)
    } else {
        stringResource(com.lastwave.app.R.string.dl_upgrade_quality_title)
    }
    val sheetSubtitle = singleTrack?.let {
        stringResource(com.lastwave.app.R.string.dl_upgrade_quality_sub, it.formatBadge)
    }

    ExpressiveModalSheet(
        title = sheetTitle,
        subtitle = sheetSubtitle,
        icon = Icons.Rounded.HighQuality,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ExpressiveSegmentedGroup {
                tiers.forEachIndexed { index, (qualityId, labels) ->
                    ExpressiveSegmentedOptionRow(
                        selected = selectedQuality == qualityId,
                        position = groupPositionFor(index, tiers.size),
                        title = labels.first,
                        subtitle = labels.second,
                        icon = Icons.Rounded.HighQuality,
                        onClick = { selectedQuality = qualityId },
                    )
                }
            }

            if (singleTrack == null) {
                ExpressiveSegmentedGroup {
                    ExpressiveSegmentedOptionRow(
                        selected = false,
                        position = GroupPosition.SINGLE,
                        title = stringResource(com.lastwave.app.R.string.dl_upgrade_non_lossless_only),
                        subtitle = stringResource(com.lastwave.app.R.string.dl_upgrade_non_lossless_only_sub, eligibleCount),
                        showSelectionIndicator = false,
                        trailingContent = {
                            Switch(checked = nonLosslessOnly, onCheckedChange = null)
                        },
                        onClick = { nonLosslessOnly = !nonLosslessOnly },
                    )
                }
            }

            Button(
                onClick = { onConfirm(selectedQuality, nonLosslessOnly) },
                enabled = eligibleCount > 0,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    if (singleTrack != null) {
                        stringResource(com.lastwave.app.R.string.dl_upgrade_quality_single)
                    } else {
                        "${stringResource(com.lastwave.app.R.string.dl_upgrade_quality_single)} ($eligibleCount)"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun DowngradeQualityDialog(
    tracks: List<DownloadedTrackEntity>,
    singleTrack: DownloadedTrackEntity? = null,
    onDismiss: () -> Unit,
    onConfirm: (targetQuality: Int) -> Unit,
) {
    val allTiers = listOf(
        LosslessMusicApi.QUALITY_MP3_320 to ("320 kbps High" to "Best balance of quality and size"),
        LosslessMusicApi.QUALITY_YOUTUBE to ("YouTube Music" to "Standard streaming quality"),
        LosslessMusicApi.QUALITY_DATA_SAVER to ("Data Saver (96 kbps)" to "Smallest files"),
    )
    val tiers = if (singleTrack != null) {
        val allowed = downgradeTargetsForTrack(singleTrack).toSet()
        allTiers.filter { it.first in allowed }
    } else {
        allTiers
    }
    var selectedQuality by remember(singleTrack) {
        mutableIntStateOf(tiers.firstOrNull()?.first ?: LosslessMusicApi.QUALITY_MP3_320)
    }
    val candidates = remember(tracks, singleTrack, selectedQuality) {
        if (singleTrack != null) {
            if (canDowngradeTrack(singleTrack, selectedQuality)) listOf(singleTrack) else emptyList()
        } else {
            selectDowngradeCandidates(tracks, selectedQuality)
        }
    }
    val estimatedSavingBytes = remember(candidates, selectedQuality) {
        candidates.sumOf { estimatedStorageSavingBytes(it, selectedQuality) ?: 0L }
    }
    val sheetTitle = if (singleTrack != null) {
        stringResource(com.lastwave.app.R.string.dl_downgrade_quality_track_title, singleTrack.title)
    } else {
        stringResource(com.lastwave.app.R.string.dl_downgrade_quality_title)
    }
    val sheetSubtitle = singleTrack?.let {
        stringResource(
            com.lastwave.app.R.string.dl_downgrade_quality_sub,
            it.formatBadge,
            formatBytes(it.fileSizeBytes),
        )
    }

    ExpressiveModalSheet(
        title = sheetTitle,
        subtitle = sheetSubtitle,
        icon = Icons.Rounded.Compress,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tiers.isEmpty()) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_downgrade_none_eligible),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                ExpressiveSegmentedGroup {
                    tiers.forEachIndexed { index, (qualityId, labels) ->
                        ExpressiveSegmentedOptionRow(
                            selected = selectedQuality == qualityId,
                            position = groupPositionFor(index, tiers.size),
                            title = labels.first,
                            subtitle = labels.second,
                            icon = Icons.Rounded.Compress,
                            onClick = { selectedQuality = qualityId },
                        )
                    }
                }
            }

            if (candidates.isNotEmpty()) {
                Text(
                    if (estimatedSavingBytes > 0L) {
                        stringResource(
                            com.lastwave.app.R.string.dl_downgrade_estimated_saving,
                            candidates.size,
                            formatBytes(estimatedSavingBytes),
                        )
                    } else {
                        stringResource(com.lastwave.app.R.string.dl_downgrade_eligible_count, candidates.size)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Button(
                onClick = { onConfirm(selectedQuality) },
                enabled = candidates.isNotEmpty(),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    if (singleTrack != null) {
                        stringResource(com.lastwave.app.R.string.dl_downgrade_quality_single)
                    } else {
                        "${stringResource(com.lastwave.app.R.string.dl_downgrade_quality_single)} (${candidates.size})"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun ChangeQualityDialog(
    track: DownloadedTrackEntity,
    loadAlternates: suspend () -> List<AlternateDownloadFile>,
    onDismiss: () -> Unit,
    onConfirmQuality: (targetQuality: Int) -> Unit,
    onConfirmFile: (AlternateDownloadFile) -> Unit,
    onDeleteFile: (AlternateDownloadFile) -> Unit,
    onChooseSource: (() -> Unit)? = null,
) {
    val currentRank = qualityRankOf(track)
    val allTiers = listOf(
        LosslessMusicApi.QUALITY_DOLBY_ATMOS to ("Dolby Atmos" to "Spatial mix when available"),
        LosslessMusicApi.QUALITY_MAX_HI_RES to ("Hi-Res (24-bit / 192 kHz)" to "Highest lossless master quality"),
        LosslessMusicApi.QUALITY_HI_RES_96 to ("Hi-Res (24-bit / 96 kHz)" to "24-bit studio quality FLAC"),
        LosslessMusicApi.QUALITY_CD_LOSSLESS to ("CD Lossless (16-bit / 44.1 kHz)" to "Standard bit-perfect FLAC"),
        LosslessMusicApi.QUALITY_MP3_320 to ("320 kbps High" to "Compact high-bitrate audio"),
        LosslessMusicApi.QUALITY_YOUTUBE to ("YouTube Music" to "Standard streaming quality"),
        LosslessMusicApi.QUALITY_DATA_SAVER to ("Data Saver (96 kbps)" to "Smallest files"),
    )
    val tiers = allTiers.filter { qualityRankForTarget(it.first) != currentRank }
    var selectedQuality by remember(track.trackKey) {
        val below = tiers.filter { qualityRankForTarget(it.first) < currentRank }
            .maxByOrNull { qualityRankForTarget(it.first) }
        val above = tiers.filter { qualityRankForTarget(it.first) > currentRank }
            .minByOrNull { qualityRankForTarget(it.first) }
        mutableIntStateOf((below ?: above ?: tiers.firstOrNull())?.first ?: LosslessMusicApi.QUALITY_MP3_320)
    }
    var alternates by remember(track.trackKey) { mutableStateOf(emptyList<AlternateDownloadFile>()) }
    val currentLabel = stringResource(com.lastwave.app.R.string.dl_change_quality_current)
    LaunchedEffect(track.trackKey) {
        alternates = runCatching { loadAlternates() }.getOrDefault(emptyList())
    }
    val selectedSaving = estimatedStorageSavingBytes(track, selectedQuality) ?: 0L

    ExpressiveModalSheet(
        title = stringResource(com.lastwave.app.R.string.dl_change_quality_track_title, track.title),
        subtitle = stringResource(
            com.lastwave.app.R.string.dl_change_quality_sub,
            track.formatBadge,
            formatBytes(track.fileSizeBytes),
        ),
        icon = Icons.Rounded.Compress,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                stringResource(com.lastwave.app.R.string.dl_change_quality_download),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            ExpressiveSegmentedGroup {
                tiers.forEachIndexed { index, (qualityId, labels) ->
                    val saving = estimatedStorageSavingBytes(track, qualityId)
                    val estimate = if (saving == null) estimatedDownloadSizeBytesForTrack(track, qualityId) else null
                    val tierSubtitle = labels.second + when {
                        saving != null && saving > 0L -> " \u2022 ${formatBytes(saving)} saved"
                        estimate != null && estimate > 0L -> " \u2022 ~${formatBytes(estimate)}"
                        else -> ""
                    }
                    ExpressiveSegmentedOptionRow(
                        selected = selectedQuality == qualityId,
                        position = groupPositionFor(index, tiers.size),
                        title = labels.first,
                        subtitle = tierSubtitle,
                        icon = Icons.Rounded.Compress,
                        onClick = { selectedQuality = qualityId },
                    )
                }
            }

            if (selectedSaving > 0L) {
                Text(
                    stringResource(
                        com.lastwave.app.R.string.dl_downgrade_estimated_saving,
                        1,
                        formatBytes(selectedSaving),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (alternates.isNotEmpty()) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_change_quality_on_device),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                ExpressiveSegmentedGroup {
                    alternates.forEachIndexed { index, file ->
                        val fileSubtitle = buildString {
                            append(file.name)
                            if (file.isCurrent) {
                                append(" \u2022 ")
                                append(currentLabel)
                            }
                        }
                        ExpressiveSegmentedOptionRow(
                            selected = file.isCurrent,
                            position = groupPositionFor(index, alternates.size),
                            title = "${file.formatBadge} \u2022 ${formatBytes(file.sizeBytes)}",
                            subtitle = fileSubtitle,
                            icon = Icons.Rounded.Compress,
                            onClick = { if (!file.isCurrent) onConfirmFile(file) },
                            trailingContent = {
                                if (!file.isCurrent) {
                                    TextButton(
                                        onClick = {
                                            alternates = alternates.filterNot { it.path == file.path }
                                            onDeleteFile(file)
                                        },
                                    ) {
                                        Text(
                                            stringResource(com.lastwave.app.R.string.dl_delete_file),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }

            Button(
                onClick = { onConfirmQuality(selectedQuality) },
                enabled = tiers.isNotEmpty(),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_change_quality_single),
                    fontWeight = FontWeight.Bold,
                )
            }
            if (onChooseSource != null) {
                OutlinedButton(
                    onClick = onChooseSource,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(stringResource(com.lastwave.app.R.string.dl_choose_source))
                }
            }
        }
    }
}


@Composable
internal fun CleanupDownloadsDialog(
    candidates: CleanupCandidates,
    onDismiss: () -> Unit,
    onDelete: (tracks: List<DownloadedTrackEntity>, orphanPaths: List<String>) -> Unit,
) {
    var selectedTrackIds by remember(candidates) {
        mutableStateOf(candidates.duplicateGroups.flatMap { it.extras }.map { it.id }.toSet())
    }
    var selectedOrphanPaths by remember(candidates) { mutableStateOf(emptySet<String>()) }
    val selectedTracks = candidates.duplicateGroups.flatMap { it.extras }.filter { it.id in selectedTrackIds }
    val selectedOrphans = candidates.orphanFiles.filter { it.path in selectedOrphanPaths }
    val selectedBytes = selectedTracks.sumOf { it.fileSizeBytes } + selectedOrphans.sumOf { it.sizeBytes }

    ExpressiveModalSheet(
        title = stringResource(com.lastwave.app.R.string.dl_cleanup_title),
        icon = Icons.Rounded.DeleteSweep,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (candidates.unwantedCount == 0) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_cleanup_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (candidates.duplicateGroups.isNotEmpty()) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_cleanup_duplicates),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                candidates.duplicateGroups.forEach { group ->
                    val keeper = group.tracks.first()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = true, onCheckedChange = null, enabled = false)
                        Column(Modifier.weight(1f)) {
                            Text("${keeper.title} — ${keeper.artist}", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${keeper.formatBadge} \u2022 ${formatBytes(keeper.fileSizeBytes)} \u2022 " +
                                    stringResource(com.lastwave.app.R.string.dl_cleanup_keep_best),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    group.extras.forEach { extra ->
                        val checked = extra.id in selectedTrackIds
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    selectedTrackIds = if (on) selectedTrackIds + extra.id else selectedTrackIds - extra.id
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text("${extra.title} — ${extra.artist}", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${extra.formatBadge} \u2022 ${formatBytes(extra.fileSizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (candidates.orphanFiles.isNotEmpty()) {
                Text(
                    stringResource(com.lastwave.app.R.string.dl_cleanup_leftovers),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                candidates.orphanFiles.forEach { file ->
                    val checked = file.path in selectedOrphanPaths
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on ->
                                selectedOrphanPaths = if (on) selectedOrphanPaths + file.path else selectedOrphanPaths - file.path
                            },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${file.formatBadge} \u2022 ${formatBytes(file.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Button(
                onClick = { onDelete(selectedTracks, selectedOrphans.map { it.path }) },
                enabled = selectedTracks.isNotEmpty() || selectedOrphans.isNotEmpty(),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Text(
                    if (selectedBytes > 0L) {
                        "${stringResource(com.lastwave.app.R.string.dl_cleanup_delete)} \u2022 ${formatBytes(selectedBytes)}"
                    } else {
                        stringResource(com.lastwave.app.R.string.dl_cleanup_delete)
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
