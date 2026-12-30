package com.example.ui.screens.values

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.DecryptedSavedValue
import com.example.data.repository.AppDataRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ValuesUiState(
    val packageName: String = "",
    val appLabel: String = "",
    val values: List<DecryptedSavedValue> = emptyList(),
    val revealedIds: Set<Long> = emptySet()
)

class ValuesViewModel(
    private val packageName: String,
    private val repository: AppDataRepository
) : ViewModel() {

    private val _revealedIds = MutableStateFlow<Set<Long>>(emptySet())

    val uiState: StateFlow<ValuesUiState> = combine(
        repository.observeApp(packageName),
        repository.observeValuesForApp(packageName),
        _revealedIds
    ) { app, values, revealed ->
        ValuesUiState(
            packageName = packageName,
            appLabel = app?.appLabel ?: packageName,
            values = values,
            revealedIds = revealed
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ValuesUiState(packageName = packageName)
    )

    fun toggleReveal(id: Long) {
        val current = _revealedIds.value
        _revealedIds.value = if (id in current) current - id else current + id
    }

    fun addValue(label: String, text: String, isSensitive: Boolean) {
        if (label.isBlank() || text.isEmpty()) return
        viewModelScope.launch {
            repository.addValue(packageName, label, text, isSensitive)
        }
    }

    fun updateValue(item: DecryptedSavedValue, label: String, text: String, isSensitive: Boolean) {
        if (label.isBlank() || text.isEmpty()) return
        viewModelScope.launch {
            repository.updateValue(
                id = item.id,
                packageName = packageName,
                label = label,
                plaintext = text,
                isSensitive = isSensitive,
                sortOrder = item.sortOrder
            )
        }
    }

    fun deleteValue(id: Long) {
        viewModelScope.launch {
            repository.deleteValue(id, packageName)
            _revealedIds.value = _revealedIds.value - id
        }
    }

    fun moveValue(index: Int, delta: Int) {
        val list = uiState.value.values.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        viewModelScope.launch {
            repository.reorderValues(packageName, list.map { it.id })
        }
    }

    class Factory(
        private val packageName: String,
        private val repository: AppDataRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ValuesViewModel(packageName, repository) as T
        }
    }
}
