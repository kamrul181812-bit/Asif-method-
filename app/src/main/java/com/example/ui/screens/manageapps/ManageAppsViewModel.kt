package com.example.ui.screens.manageapps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.ConfiguredAppSummary
import com.example.data.repository.AppDataRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ManageAppsViewModel(
    private val repository: AppDataRepository
) : ViewModel() {

    val apps: StateFlow<List<ConfiguredAppSummary>> = repository.appSummaries
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun moveApp(index: Int, delta: Int) {
        val current = apps.value.toMutableList()
        val target = index + delta
        if (index !in current.indices || target !in current.indices) return
        val item = current.removeAt(index)
        current.add(target, item)
        viewModelScope.launch {
            repository.reorderApplications(current.map { it.packageName })
        }
    }

    fun deleteApp(packageName: String) {
        viewModelScope.launch {
            repository.deleteApplication(packageName)
        }
    }

    class Factory(private val repository: AppDataRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ManageAppsViewModel(repository) as T
        }
    }
}
