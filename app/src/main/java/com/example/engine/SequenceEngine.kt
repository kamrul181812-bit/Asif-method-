package com.example.engine

import com.example.data.repository.AppDataRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Independent sequential value dispatcher.
 * Each configured application maintains its own cursor; long-pressing advances ONLY that app's
 * sequence and wraps back to index 0 after the final value.
 * Never logs or exposes plaintext values in UI overlays.
 */
class SequenceEngine(private val repository: AppDataRepository) {

    private val mutex = Mutex()

    data class DispatchItem(
        val valueText: String,
        val isSensitive: Boolean
    )

    suspend fun nextValueForApp(packageName: String): DispatchItem? = mutex.withLock {
        val values = repository.getDecryptedValuesForApp(packageName)
        if (values.isEmpty()) return null

        val rawIndex = repository.getSequenceIndex(packageName)
        val safeIndex = if (rawIndex in values.indices) rawIndex else rawIndex % values.size
        val selected = values[safeIndex]
        val nextIndex = (safeIndex + 1) % values.size

        repository.setSequenceIndex(packageName, nextIndex)
        DispatchItem(
            valueText = selected.plaintext,
            isSensitive = selected.isSensitive
        )
    }

    suspend fun resetAll() = mutex.withLock {
        repository.resetAllSequences()
    }
}
