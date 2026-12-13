package com.lastwave.app.ui.settings

import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import com.lastwave.app.ui.common.ExpressiveInlineLoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.R
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Settings
import com.lastwave.app.data.mornye.InstalledMornyePlugin
import com.lastwave.app.data.mornye.MornyeRegistryEntry
import com.lastwave.app.data.plugin.InstalledProviderModule
import com.lastwave.app.ui.player.MiniPlayerAwareSnackbarHost

import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lastwave.app.data.addon.AddonHealth

/**
 * Settings -> Provider Modules & Addons.
 * Configure external HTTP Addons or install .lwp packages, toggle, remove.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModulesScreen(
    onBack: () -> Unit = {},
    viewModel: ModulesViewModel = hiltViewModel(),
) {
    val textContext = LocalContext.current

    val modules by viewModel.modules.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val preferModules by viewModel.preferModules.collectAsStateWithLifecycle()
    val httpAddons by viewModel.httpAddons.collectAsStateWithLifecycle()
    val addonRace by viewModel.addonRace.collectAsStateWithLifecycle()
    val addonHealthMap by viewModel.addonHealthMap.collectAsStateWithLifecycle()
    val jioSaavnEnabled by viewModel.jioSaavnEnabled.collectAsStateWithLifecycle()
    val mornyeEnabled by viewModel.mornyeEnabled.collectAsStateWithLifecycle()
    val mornyeFolder by viewModel.mornyeFolder.collectAsStateWithLifecycle()
    val mornyeTidalEndpoint by viewModel.mornyeTidalEndpoint.collectAsStateWithLifecycle()
    val mornyeQobuzEndpoint by viewModel.mornyeQobuzEndpoint.collectAsStateWithLifecycle()
    val mornyeQobuzApiKey by viewModel.mornyeQobuzApiKey.collectAsStateWithLifecycle()
    val mornyeStatus by viewModel.mornyeStatus.collectAsStateWithLifecycle()
    val mornyePlugins by viewModel.mornyePlugins.collectAsStateWithLifecycle()
    val mornyeRegistry by viewModel.mornyeRegistry.collectAsStateWithLifecycle()
    val mornyeCustomRegistries by viewModel.mornyeCustomRegistries.collectAsStateWithLifecycle()
    val mornyeRegistryLoading by viewModel.mornyeRegistryLoading.collectAsStateWithLifecycle()
    val mornyeRegistryError by viewModel.mornyeRegistryError.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var showMornyeFolderDialog by remember { mutableStateOf(false) }
    var mornyeFolderInput by remember { mutableStateOf("") }
    var showMornyeEndpointsDialog by remember { mutableStateOf(false) }
    var showMornyePluginsDialog by remember { mutableStateOf(false) }
    var showMornyeAddUrlDialog by remember { mutableStateOf(false) }
    var mornyeAddUrlInput by remember { mutableStateOf("") }
    var editingPlugin by remember { mutableStateOf<InstalledMornyePlugin?>(null) }
    var mornyeTidalInput by remember { mutableStateOf("") }
    var mornyeQobuzInput by remember { mutableStateOf("") }
    var mornyeQobuzKeyInput by remember { mutableStateOf("") }
    var showAddonDialog by remember { mutableStateOf(false) }
    var editingAddonId by remember { mutableStateOf<String?>(null) }
    var addonInputText by remember { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }

    // "*/*": providers misreport .lwp as octet-stream; real validation
    // happens in ModuleManager.install after the file is read.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.install(uri)
    }
    val sflxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.installMornyePluginFromUri(uri)
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAddonStatuses()
                viewModel.refreshMornyeStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(notice) {
        notice?.let {
            snackbar.showSnackbar(it)
            viewModel.clearNotice()
        }
    }

    if (showAddonDialog) {
        AlertDialog(
            onDismissRequest = { showAddonDialog = false },
            title = { Text(if (editingAddonId == null) textContext.getString(R.string.set_add_streaming_addon) else textContext.getString(R.string.set_edit_streaming_addon)) },
            text = {
                Column {
                    Text(
                        textContext.getString(R.string.mod_service_url_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = addonInputText,
                        onValueChange = { addonInputText = it },
                        label = { Text(stringResource(R.string.mod_addon_url)) },
                        placeholder = { Text("https://example.com/a/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toSave = addonInputText.trim()
                        if (toSave.isNotBlank()) {
                            viewModel.saveAddon(editingAddonId, toSave)
                            showAddonDialog = false
                        }
                    },
                ) {
                    Text(if (editingAddonId == null) textContext.getString(R.string.cookie_login_connect) else textContext.getString(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddonDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showMornyeFolderDialog) {
        AlertDialog(
            onDismissRequest = { showMornyeFolderDialog = false },
            title = { Text(stringResource(R.string.mornye_folder_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.mornye_folder_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = mornyeFolderInput,
                        onValueChange = { mornyeFolderInput = it },
                        label = { Text(stringResource(R.string.mornye_folder_title)) },
                        placeholder = { Text("Mornye") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setMornyeFolder(mornyeFolderInput)
                        showMornyeFolderDialog = false
                    },
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMornyeFolderDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showMornyeEndpointsDialog) {
        AlertDialog(
            onDismissRequest = { showMornyeEndpointsDialog = false },
            title = { Text(stringResource(R.string.mornye_endpoints_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.mornye_endpoints_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = mornyeTidalInput,
                        onValueChange = { mornyeTidalInput = it },
                        label = { Text(stringResource(R.string.mornye_tidal_endpoint)) },
                        placeholder = { Text("https://your-hifi-api.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = mornyeQobuzInput,
                        onValueChange = { mornyeQobuzInput = it },
                        label = { Text(stringResource(R.string.mornye_qobuz_endpoint)) },
                        placeholder = { Text("https://your-qobuz-api.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = mornyeQobuzKeyInput,
                        onValueChange = { mornyeQobuzKeyInput = it },
                        label = { Text(stringResource(R.string.mornye_qobuz_key)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setMornyeEndpoints(mornyeTidalInput, mornyeQobuzInput, mornyeQobuzKeyInput)
                        showMornyeEndpointsDialog = false
                    },
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMornyeEndpointsDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showMornyePluginsDialog) {
        AlertDialog(
            onDismissRequest = { showMornyePluginsDialog = false },
            title = { Text(stringResource(R.string.mornye_plugins_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        stringResource(R.string.mornye_plugins_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(onClick = { sflxPicker.launch(arrayOf("*/*")) }) {
                            Text(stringResource(R.string.mornye_plugins_import))
                        }
                        TextButton(
                            onClick = {
                                mornyeAddUrlInput = ""
                                showMornyeAddUrlDialog = true
                            },
                        ) {
                            Text(stringResource(R.string.mornye_plugins_add_url))
                        }
                        TextButton(
                            onClick = viewModel::refreshMornyeRegistry,
                            enabled = !mornyeRegistryLoading,
                        ) {
                            Text(stringResource(R.string.mornye_plugins_refresh))
                        }
                    }

                    if (mornyeCustomRegistries.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.mornye_plugins_custom_registries),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        mornyeCustomRegistries.forEach { regUrl ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    regUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { viewModel.removeMornyeRegistry(regUrl) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = null)
                                }
                            }
                        }
                    }

                    if (mornyePlugins.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.mornye_plugins_installed),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        mornyePlugins.forEach { plugin ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${plugin.displayName} v${plugin.version}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val statusText = if (plugin.needsCustomEndpointOrMornyeApp && !plugin.hasCustomEndpointConfigured) {
                                        stringResource(R.string.mornye_plugins_needs_endpoint)
                                    } else {
                                        stringResource(R.string.mornye_plugins_ready)
                                    }
                                    Text(
                                        statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (plugin.settingsSpecs.isNotEmpty()) {
                                    IconButton(onClick = { editingPlugin = plugin }) {
                                        Icon(Icons.Rounded.Settings, contentDescription = null)
                                    }
                                }
                                IconButton(onClick = { viewModel.uninstallMornyePlugin(plugin.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = null)
                                }
                                Switch(
                                    checked = plugin.enabled,
                                    onCheckedChange = { viewModel.setMornyePluginEnabled(plugin.id, it) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.mornye_plugins_registry),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (mornyeRegistryLoading) {
                        Spacer(Modifier.height(8.dp))
                        ExpressiveInlineLoadingIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                    } else if (!mornyeRegistryError.isNullOrBlank()) {
                        Text(
                            mornyeRegistryError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        val installedIds = mornyePlugins.mapTo(HashSet()) { it.id }
                        mornyeRegistry
                            .filter { it.category.equals("download", ignoreCase = true) || it.category.isBlank() }
                            .forEach { entry ->
                                val alreadyInstalled = entry.id in installedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${entry.displayName} v${entry.version}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            entry.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                        )
                                    }
                                    TextButton(
                                        onClick = { viewModel.installMornyePlugin(entry) },
                                        enabled = !busy,
                                    ) {
                                        Text(
                                            stringResource(
                                                if (alreadyInstalled) R.string.mornye_plugins_installed_badge
                                                else R.string.mornye_plugins_install,
                                            ),
                                        )
                                    }
                                }
                            }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMornyePluginsDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }

    if (showMornyeAddUrlDialog) {
        AlertDialog(
            onDismissRequest = { showMornyeAddUrlDialog = false },
            title = { Text(stringResource(R.string.mornye_plugins_add_url_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.mornye_plugins_add_url_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = mornyeAddUrlInput,
                        onValueChange = { mornyeAddUrlInput = it },
                        label = { Text(stringResource(R.string.mornye_plugins_add_url_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.addMornyePluginOrRegistryUrl(mornyeAddUrlInput)
                        showMornyeAddUrlDialog = false
                    },
                    enabled = mornyeAddUrlInput.isNotBlank() && !busy,
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMornyeAddUrlDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    editingPlugin?.let { plugin ->
        val draft = remember(plugin.id) {
            androidx.compose.runtime.mutableStateMapOf<String, String>().apply {
                plugin.settingsSpecs.forEach { spec ->
                    put(spec.key, plugin.settingsValues[spec.key] ?: spec.defaultValue)
                }
            }
        }
        AlertDialog(
            onDismissRequest = { editingPlugin = null },
            title = { Text(stringResource(R.string.mornye_plugins_settings_title, plugin.displayName)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    plugin.settingsSpecs.forEach { spec ->
                        OutlinedTextField(
                            value = draft[spec.key].orEmpty(),
                            onValueChange = { draft[spec.key] = it },
                            label = { Text(spec.label) },
                            supportingText = spec.description.takeIf { it.isNotBlank() }?.let { desc ->
                                { Text(desc) }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateMornyePluginSettings(plugin.id, draft.toMap())
                        editingPlugin = null
                    },
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingPlugin = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_modules_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
        snackbarHost = { MiniPlayerAwareSnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // --- Section 1: HTTP Addons ---
            item {
                Text(
                    textContext.getString(R.string.set_streaming_addons),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    textContext.getString(R.string.mod_parallel_sources_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            itemsIndexed(httpAddons, key = { _, it -> it.id }) { index, addon ->
                val health = addonHealthMap[addon.id]
                Card(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Cloud,
                                contentDescription = null,
                                tint = if (health is AddonHealth.Unreachable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    addon.name.ifBlank { textContext.getString(R.string.set_http_addon) },
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                val masked = if (addon.url.length > 36) addon.url.take(24) + "..." + addon.url.takeLast(8) else addon.url
                                Text(
                                    masked,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = addon.enabled,
                                onCheckedChange = { viewModel.toggleAddon(addon.id, it) },
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        val statusText = when (health) {
                            is AddonHealth.Ok -> health.info?.takeIf { it.isNotBlank() }
                                ?.let { textContext.getString(R.string.addon_active_connected_info, it) } ?: textContext.getString(R.string.addon_active_connected)
                            is AddonHealth.Unreachable -> textContext.getString(R.string.set_unreachable_value, health.reason)
                            is AddonHealth.Rejected -> textContext.getString(R.string.set_rejected_value, health.reason)
                            null -> if (addon.enabled) textContext.getString(R.string.set_enabled) else textContext.getString(R.string.set_disabled)
                        }
                        val statusColor = when (health) {
                            is AddonHealth.Ok -> MaterialTheme.colorScheme.primary
                            is AddonHealth.Unreachable, is AddonHealth.Rejected -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        // Status on its own line: with the HTTP code it no longer fits beside the buttons.
                        Text(
                            statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // Order only matters when addons are asked one after another.
                                if (!addonRace && httpAddons.size > 1) {
                                    IconButton(onClick = { viewModel.moveAddon(addon.id, -1) }, enabled = index > 0) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.mod_move_up_cd))
                                    }
                                    IconButton(onClick = { viewModel.moveAddon(addon.id, 1) }, enabled = index < httpAddons.lastIndex) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = stringResource(R.string.mod_move_down_cd))
                                    }
                                }
                                TextButton(
                                    onClick = { viewModel.testAddon(addon.id) },
                                    enabled = !busy,
                                ) {
                                    Text(stringResource(R.string.mod_test))
                                }
                                IconButton(
                                    onClick = {
                                        editingAddonId = addon.id
                                        addonInputText = addon.url
                                        showAddonDialog = true
                                    },
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.mod_edit_cd))
                                }
                                IconButton(
                                    onClick = { viewModel.removeAddon(addon.id) },
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.mod_remove_cd))
                                }
                            }
                        }
                    }
                }
            }


            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("JioSaavn", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (jioSaavnEnabled) textContext.getString(R.string.jiosaavn_enabled_sub)
                                else textContext.getString(R.string.jiosaavn_disabled_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = jioSaavnEnabled,
                            onCheckedChange = viewModel::setJioSaavnEnabled,
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.HighQuality,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Mornye", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when {
                                        !mornyeStatus.installed -> textContext.getString(R.string.mornye_not_installed_sub)
                                        !mornyeEnabled -> textContext.getString(R.string.mornye_disabled_sub)
                                        else -> textContext.getString(
                                            R.string.mornye_installed_sub,
                                            mornyeStatus.versionName?.let { "v$it" } ?: "",
                                            mornyeFolder,
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = mornyeEnabled,
                                onCheckedChange = viewModel::setMornyeEnabled,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (mornyeStatus.installed) {
                                TextButton(onClick = viewModel::openMornye) {
                                    Text(stringResource(R.string.mornye_open))
                                }
                                IconButton(
                                    onClick = {
                                        mornyeFolderInput = mornyeFolder
                                        showMornyeFolderDialog = true
                                    },
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.mornye_folder_title))
                                }
                            } else {
                                TextButton(onClick = viewModel::installMornye) {
                                    Text(stringResource(R.string.mornye_get))
                                }
                            }
                            TextButton(
                                onClick = {
                                    if (mornyeRegistry.isEmpty() && !mornyeRegistryLoading) {
                                        viewModel.refreshMornyeRegistry()
                                    }
                                    showMornyePluginsDialog = true
                                },
                            ) {
                                Text(stringResource(R.string.mornye_plugins_button))
                            }
                            TextButton(
                                onClick = {
                                    mornyeTidalInput = mornyeTidalEndpoint
                                    mornyeQobuzInput = mornyeQobuzEndpoint
                                    mornyeQobuzKeyInput = mornyeQobuzApiKey
                                    showMornyeEndpointsDialog = true
                                },
                            ) {
                                Text(stringResource(R.string.mornye_endpoints_button))
                            }
                        }
                    }
                }
            }

            if (httpAddons.size > 1) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(if (addonRace) R.string.mod_addon_race else R.string.mod_addon_order),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    stringResource(if (addonRace) R.string.mod_addon_race_desc else R.string.mod_addon_order_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Switch(checked = addonRace, onCheckedChange = viewModel::setAddonRace)
                        }
                    }
                }
            }

            item {
                Card(
                    onClick = {
                        editingAddonId = null
                        addonInputText = ""
                        showAddonDialog = true
                    },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (httpAddons.isEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (httpAddons.isEmpty()) Icons.Rounded.Cloud else Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                textContext.getString(R.string.set_add_streaming_addon),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                if (httpAddons.isEmpty()) textContext.getString(R.string.mod_connect_sub) else textContext.getString(R.string.mod_add_server_sub),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }


            // --- Section 2: Local .lwp Packages ---
            item {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_modules_query_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.settings_modules_query_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = preferModules, onCheckedChange = viewModel::setPreferModules)
                }
            }

            item {
                Card(
                    onClick = { if (!busy) com.lastwave.app.ui.common.launchSafely(picker, arrayOf("*/*"), textContext) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (busy) {
                            ExpressiveInlineLoadingIndicator(size = 22.dp)
                        } else {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.settings_modules_add),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(R.string.settings_modules_add_sub),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (modules.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.settings_modules_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
            items(modules, key = { it.manifest.id }) { module ->
                ModuleRow(
                    module = module,
                    onToggle = { viewModel.setEnabled(module.manifest.id, it) },
                    onRemove = { viewModel.remove(module.manifest.id) },
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ModuleRow(
    module: InstalledProviderModule,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val textContext = LocalContext.current

    val manifest = module.manifest
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Extension, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(manifest.name.ifBlank { manifest.id }, fontWeight = FontWeight.Bold)
                Text(
                    textContext.getString(R.string.set_clarity_row, (manifest.version.ifBlank { "?" }).toString(), (manifest.capabilities.take(4).joinToString(", ")).toString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = module.enabled, onCheckedChange = onToggle)
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Delete, contentDescription = null)
            }
        }
    }
}
