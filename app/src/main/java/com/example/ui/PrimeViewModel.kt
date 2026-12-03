package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.download.ActiveDownloadState
import com.example.data.download.DownloadRepository
import com.example.data.local.DownloadHistoryEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.VideoPlatform
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.UserPreferences
import com.example.data.remote.InspectionResult
import com.example.data.remote.VideoInspectorService
import com.example.domain.InvalidUrlReason
import com.example.domain.UrlClassifier
import com.example.domain.UrlValidationResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val urlInput: String = "",
    val detectedPlatform: VideoPlatform? = null,
    val detectedSubLabel: String? = null,
    val validationError: InvalidUrlReason? = null,
    val isInspecting: Boolean = false,
    val inspectionResult: InspectionResult? = null,
    val ownershipConfirmed: Boolean = false,
    val actionMessage: String? = null
)

class PrimeViewModel(
    private val inspectorService: VideoInspectorService,
    private val downloadRepository: DownloadRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    val userPreferences: StateFlow<UserPreferences> = preferencesRepository.userPreferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserPreferences()
        )

    val activeDownloads: StateFlow<List<ActiveDownloadState>> = downloadRepository.activeDownloads
        .let { flow ->
            MutableStateFlow<List<ActiveDownloadState>>(emptyList()).also { out ->
                viewModelScope.launch {
                    flow.collect { map ->
                        out.value = map.values.sortedByDescending { it.historyId }
                    }
                }
            }
        }

    val historyItems: StateFlow<List<DownloadHistoryEntity>> = downloadRepository.historyFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun onUrlChanged(newValue: String) {
        val classification = if (newValue.isBlank()) null else UrlClassifier.classify(newValue)
        val valid = classification as? UrlValidationResult.Valid
        _homeState.update {
            it.copy(
                urlInput = newValue,
                detectedPlatform = valid?.platform,
                detectedSubLabel = valid?.subLabel,
                validationError = null,
                actionMessage = null
            )
        }
    }

    fun pasteUrl(pastedText: String?) {
        if (pastedText.isNullOrBlank()) {
            _homeState.update { it.copy(actionMessage = "Clipboard is empty or contains no link.") }
            return
        }
        onUrlChanged(pastedText.trim())
        inspectCurrentUrl()
    }

    fun selectSampleUrl(sampleUrl: String) {
        onUrlChanged(sampleUrl)
        inspectCurrentUrl()
    }

    fun clearUrl() {
        _homeState.value = HomeUiState()
    }

    fun clearActionMessage() {
        _homeState.update { it.copy(actionMessage = null) }
    }

    fun setOwnershipConfirmed(confirmed: Boolean) {
        _homeState.update { it.copy(ownershipConfirmed = confirmed) }
    }

    fun inspectCurrentUrl() {
        val currentInput = _homeState.value.urlInput
        when (val validation = UrlClassifier.classify(currentInput)) {
            is UrlValidationResult.Invalid -> {
                _homeState.update {
                    it.copy(
                        validationError = validation.reason,
                        inspectionResult = null,
                        ownershipConfirmed = false,
                        isInspecting = false
                    )
                }
            }
            is UrlValidationResult.Valid -> {
                _homeState.update {
                    it.copy(
                        urlInput = validation.normalizedUrl,
                        detectedPlatform = validation.platform,
                        detectedSubLabel = validation.subLabel,
                        validationError = null,
                        isInspecting = true,
                        inspectionResult = null,
                        ownershipConfirmed = false,
                        actionMessage = null
                    )
                }
                viewModelScope.launch {
                    val result = inspectorService.inspect(validation)
                    val updatedPlatform = when (result) {
                        is InspectionResult.OfficialPreview -> result.platform
                        is InspectionResult.UnsupportedLink -> result.platform
                        is InspectionResult.Error -> validation.platform
                    }
                    _homeState.update {
                        it.copy(
                            detectedPlatform = updatedPlatform,
                            isInspecting = false,
                            inspectionResult = result
                        )
                    }
                }
            }
        }
    }

    fun startDownload(onStarted: () -> Unit) {
        val state = _homeState.value
        val preview = state.inspectionResult as? InspectionResult.OfficialPreview ?: return
        if (!preview.isDownloadPermitted || !state.ownershipConfirmed) return

        viewModelScope.launch {
            val result = downloadRepository.startAuthorizedDownload(preview)
            result.onSuccess {
                _homeState.update { it.copy(actionMessage = "Download started. Track live progress on the Progress tab.") }
                onStarted()
            }.onFailure { err ->
                _homeState.update {
                    it.copy(actionMessage = err.localizedMessage ?: "Unable to start download.")
                }
            }
        }
    }

    fun cancelDownload(historyId: Long) {
        downloadRepository.cancelDownload(historyId)
    }

    fun dismissActiveDownload(historyId: Long) {
        downloadRepository.dismissActiveDownload(historyId)
    }

    fun retryHistoryItem(item: DownloadHistoryEntity, onStarted: () -> Unit) {
        viewModelScope.launch {
            val res = downloadRepository.retryDownload(item)
            res.onSuccess { onStarted() }
                .onFailure { err ->
                    _homeState.update { it.copy(actionMessage = err.localizedMessage ?: "Retry failed.") }
                }
        }
    }

    fun deleteHistoryItem(item: DownloadHistoryEntity) {
        viewModelScope.launch {
            downloadRepository.deleteHistoryItem(item)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            downloadRepository.clearHistory()
        }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDarkMode(enabled) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setWifiOnly(enabled) }
    }

    fun setExportToPublicDownloads(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setExportToPublicDownloads(enabled) }
    }

    fun openExternalUrl(context: Context, url: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun shareUrl(context: Context, url: String, title: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, "$title\n$url")
            type = "text/plain"
        }
        val chooser = Intent.createChooser(sendIntent, "Share Video Link").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    fun openDownloadedVideo(context: Context, item: DownloadHistoryEntity): Boolean {
        val intent = downloadRepository.buildOpenVideoIntent(item) ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openDownloadedById(context: Context, historyId: Long): Boolean {
        val match = historyItems.value.firstOrNull {
            it.id == historyId && it.status == DownloadStatus.COMPLETED.name
        } ?: return false
        return openDownloadedVideo(context, match)
    }

    companion object {
        fun factory(
            inspectorService: VideoInspectorService,
            downloadRepository: DownloadRepository,
            preferencesRepository: PreferencesRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PrimeViewModel(
                    inspectorService = inspectorService,
                    downloadRepository = downloadRepository,
                    preferencesRepository = preferencesRepository
                ) as T
            }
        }
    }
}
