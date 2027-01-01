package com.example.data.repository

import android.content.Context
import android.content.pm.PackageManager
import androidx.room.withTransaction
import com.example.data.db.AppDatabase
import com.example.data.db.AutomationLogEntry
import com.example.data.db.InstallQueueItem
import com.example.util.PlayStoreUrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * Persistent repository for the V2 Work Profile Play Store installation queue
 * and automation execution logs.
 */
class InstallQueueRepository(
    context: Context,
    private val database: AppDatabase
) {
    private val packageManager: PackageManager = context.applicationContext.packageManager
    private val queueDao = database.installQueueDao()
    private val logDao = database.automationLogDao()

    val queueItems: Flow<List<InstallQueueItem>> = queueDao.observeAll()
    val recentLogs: Flow<List<AutomationLogEntry>> = logDao.observeRecent()

    sealed class AddResult {
        data class Added(val item: InstallQueueItem) : AddResult()
        data class Duplicate(val packageName: String) : AddResult()
        data class Invalid(val reason: String) : AddResult()
    }

    suspend fun addFromInput(rawInput: String, customLabel: String = ""): AddResult =
        withContext(Dispatchers.IO) {
            val parsed = PlayStoreUrlParser.parse(rawInput)
            if (!parsed.isValid || parsed.packageName == null) {
                return@withContext AddResult.Invalid(
                    parsed.errorMessage ?: "Invalid Play URL or package name."
                )
            }

            val pkg = parsed.packageName
            val existing = queueDao.getByPackageName(pkg)
            if (existing != null) {
                return@withContext AddResult.Duplicate(pkg)
            }

            val resolvedLabel = customLabel.trim()
                .ifEmpty { resolveLocalAppLabel(pkg) ?: PlayStoreUrlParser.fallbackDisplayName(pkg) }

            val nextOrder = queueDao.getNextSortOrder()
            val item = InstallQueueItem(
                packageName = pkg,
                displayName = resolvedLabel,
                sourceUrl = parsed.sourceUrl,
                sortOrder = nextOrder,
                status = InstallQueueItem.STATUS_PENDING,
                statusNote = "",
                isValidPackage = true
            )
            val id = queueDao.insert(item)
            if (id <= 0L) {
                AddResult.Duplicate(pkg)
            } else {
                AddResult.Added(item.copy(id = id))
            }
        }

    suspend fun getAllItems(): List<InstallQueueItem> = withContext(Dispatchers.IO) {
        queueDao.getAll()
    }

    suspend fun updateItemStatus(id: Long, status: String, note: String = "") {
        withContext(Dispatchers.IO) {
            queueDao.updateStatus(id, status, note)
        }
    }

    suspend fun resetAllStatuses() {
        withContext(Dispatchers.IO) {
            queueDao.resetAllStatuses()
        }
    }

    suspend fun retryFailedItems(): Int = withContext(Dispatchers.IO) {
        queueDao.resetFailedStatuses()
    }

    suspend fun clearQueue() {
        withContext(Dispatchers.IO) {
            queueDao.clearAll()
        }
    }

    suspend fun removeItem(id: Long) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                queueDao.deleteById(id)
                normalizeSortOrders()
            }
        }
    }

    suspend fun reorderItems(orderedIds: List<Long>) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val byId = queueDao.getAll().associateBy { it.id }
                val now = System.currentTimeMillis()
                val updated = orderedIds.mapIndexedNotNull { index, id ->
                    byId[id]?.copy(sortOrder = index, updatedAt = now)
                }
                if (updated.isNotEmpty()) {
                    queueDao.updateAll(updated)
                }
            }
        }
    }

    suspend fun logAutomation(workflowName: String, outcome: String, summary: String) {
        withContext(Dispatchers.IO) {
            logDao.insert(
                AutomationLogEntry(
                    workflowName = workflowName,
                    outcome = outcome,
                    summary = summary
                )
            )
        }
    }

    suspend fun clearLogs() {
        withContext(Dispatchers.IO) {
            logDao.clearAll()
        }
    }

    private suspend fun normalizeSortOrders() {
        val remaining = queueDao.getAll()
        val now = System.currentTimeMillis()
        val reindexed = remaining.mapIndexed { idx, item -> item.copy(sortOrder = idx, updatedAt = now) }
        if (reindexed.isNotEmpty()) {
            queueDao.updateAll(reindexed)
        }
    }

    private fun resolveLocalAppLabel(packageName: String): String? {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}
