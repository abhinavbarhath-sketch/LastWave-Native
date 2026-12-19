package com.lastwave.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.download.OrphanCleaner
import com.lastwave.app.data.download.OrphanScanReport
import com.lastwave.app.data.local.ExtraUiConfig
import com.lastwave.app.data.local.ExtraUiConfigStore
import com.lastwave.app.data.local.StreamingConfigStore
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.usage.DataUsageLedger
import com.lastwave.app.data.usage.DataUsageSummary
import com.lastwave.app.diagnostics.SafeModeGuard
import com.lastwave.app.playback.NetworkResilienceEngine
import com.lastwave.app.playback.NetworkDiagnosticsSnapshot
import com.lastwave.app.widget.WidgetStudioStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the two opt-in expansion settings screens. Without this, both screens
 * were unreachable and every control wrote DataStore without a consumer.
 */
@HiltViewModel
class ExpansionSettingsViewModel @Inject constructor(
    private val streamingConfigStore: StreamingConfigStore,
    private val extraUiConfigStore: ExtraUiConfigStore,
    private val dataUsageLedger: DataUsageLedger,
    private val orphanCleaner: OrphanCleaner,
    networkResilienceEngine: NetworkResilienceEngine,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    val streamingConfig: StateFlow<StreamingExpansionConfig> = streamingConfigStore.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StreamingExpansionConfig.FACTORY_DEFAULT)

    val extraUiConfig: StateFlow<ExtraUiConfig> = extraUiConfigStore.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExtraUiConfig.FACTORY_DEFAULT)

    val usageSummary: StateFlow<DataUsageSummary> = dataUsageLedger.observeMonthlySummary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataUsageSummary())

    val diagnostics: StateFlow<NetworkDiagnosticsSnapshot> = networkResilienceEngine.diagnostics

    private val _orphanReport = MutableStateFlow<OrphanScanReport?>(null)
    val orphanReport: StateFlow<OrphanScanReport?> = _orphanReport

    fun updateStreaming(transform: (StreamingExpansionConfig) -> StreamingExpansionConfig) {
        viewModelScope.launch { streamingConfigStore.update(transform) }
    }

    fun updateExtraUi(transform: (ExtraUiConfig) -> ExtraUiConfig) {
        viewModelScope.launch { extraUiConfigStore.update(transform) }
    }

    fun resetStreamingDefaults() {
        viewModelScope.launch { streamingConfigStore.resetToDefaults() }
    }

    fun resetExtraUiDefaults() {
        viewModelScope.launch { extraUiConfigStore.resetToDefaults() }
    }

    fun clearSafeMode() {
        SafeModeGuard.clearSafeMode(appContext)
    }

    /** Scans only; deletion is a separate explicit action so nothing is removed unseen. */
    fun scanOrphans() {
        viewModelScope.launch { _orphanReport.value = orphanCleaner.scan() }
    }

    fun deleteScannedOrphans() {
        viewModelScope.launch {
            val report = _orphanReport.value ?: return@launch
            orphanCleaner.deleteCandidates(report)
            _orphanReport.value = null
        }
    }

    fun copyWidgetStyleJson() {
        val json = WidgetStudioStyle.fromConfig(extraUiConfig.value).toClipboardJson()
        clipboard().setPrimaryClip(ClipData.newPlainText("LastWave widget style", json))
    }

    fun pasteWidgetStyleJson() {
        val raw = clipboard().primaryClip?.getItemAt(0)?.coerceToText(appContext)?.toString()
        val style = WidgetStudioStyle.fromClipboardJson(raw) ?: return
        viewModelScope.launch { extraUiConfigStore.update { style.applyTo(it) } }
    }

    private fun clipboard(): ClipboardManager =
        appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
}
