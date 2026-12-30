package com.example.ui.screens.addapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.InstalledAppInfo
import com.example.data.repository.AppDataRepository
import com.example.data.repository.InstalledAppsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AddAppUiState(
    val isLoading: Boolean = true,
    val searchQuery: String = "",
    val apps: List<InstalledAppInfo> = emptyList(),
    val addedPackages: Set<String> = emptySet()
)

class AddAppViewModel(
    private val installedAppsRepository: InstalledAppsRepository,
    private val appDataRepository: AppDataRepository
) : ViewModel() {

    private val _isLoading = MutableStateFlow(true)
    private val _searchQuery = MutableStateFlow("")
    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())

    val uiState: StateFlow<AddAppUiState> = combine(
        _isLoading,
        _searchQuery,
        _installedApps,
        appDataRepository.configuredApps
    ) { loading, query, installed, configured ->
        val filtered = if (query.isBlank()) {
            installed
        } else {
            val needle = query.trim().lowercase()
            installed.filter {
                it.label.lowercase().contains(needle) ||
                    it.packageName.lowercase().contains(needle)
            }
        }
        AddAppUiState(
            isLoading = loading,
            searchQuery = query,
            apps = filtered,
            addedPackages = configured.map { it.packageName }.toSet()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AddAppUiState()
    )

    init {
        loadApps()
    }

    fun loadApps() {
        viewModelScope.launch {
            _isLoading.value = true
            _installedApps.value = installedAppsRepository.getLaunchableApps()
            _isLoading.value = false
        }
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun selectApp(app: InstalledAppInfo, onReady: (packageName: String) -> Unit) {
        viewModelScope.launch {
            appDataRepository.addApplication(app.packageName, app.label)
            onReady(app.packageName)
        }
    }

    class Factory(
        private val installedAppsRepository: InstalledAppsRepository,
        private val appDataRepository: AppDataRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AddAppViewModel(installedAppsRepository, appDataRepository) as T
        }
    }
}
