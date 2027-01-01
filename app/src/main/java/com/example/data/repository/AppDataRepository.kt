package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.db.AppDatabase
import com.example.data.db.ConfiguredApplication
import com.example.data.db.SavedValue
import com.example.data.db.SequenceState
import com.example.data.db.UserSettings
import com.example.data.model.BackupAppEntry
import com.example.data.model.BackupPayload
import com.example.data.model.BackupValueEntry
import com.example.data.model.ConfiguredAppSummary
import com.example.data.model.DecryptedSavedValue
import com.example.security.ValueCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Single source of truth for configured apps, encrypted saved values,
 * independent sequence cursors, user settings, and portable encrypted backups.
 */
class AppDataRepository(
    private val database: AppDatabase,
    private val cipher: ValueCipher
) {
    private val appDao = database.applicationDao()
    private val valueDao = database.savedValueDao()
    private val sequenceDao = database.sequenceStateDao()
    private val settingsDao = database.userSettingsDao()

    val configuredApps: Flow<List<ConfiguredApplication>> = appDao.observeAll()

    val appSummaries: Flow<List<ConfiguredAppSummary>> = combine(
        appDao.observeAll(),
        valueDao.observeAll(),
        sequenceDao.observeAll()
    ) { apps, values, states ->
        val countsByPkg = values.groupingBy { it.packageName }.eachCount()
        val stateByPkg = states.associateBy { it.packageName }
        apps.map { app ->
            val count = countsByPkg[app.packageName] ?: 0
            val rawIdx = stateByPkg[app.packageName]?.currentIndex ?: 0
            val clampedIdx = if (count == 0) 0 else rawIdx % count
            ConfiguredAppSummary(
                packageName = app.packageName,
                appLabel = app.appLabel,
                sortOrder = app.sortOrder,
                valueCount = count,
                currentIndex = clampedIdx
            )
        }
    }

    val settings: Flow<UserSettings> = settingsDao.observeSettings()
        .map { it ?: UserSettings() }

    fun observeApp(packageName: String): Flow<ConfiguredApplication?> =
        appDao.observeByPackageName(packageName)

    fun observeValuesForApp(packageName: String): Flow<List<DecryptedSavedValue>> =
        valueDao.observeByPackageName(packageName).map { rows ->
            rows.map { row ->
                DecryptedSavedValue(
                    id = row.id,
                    packageName = row.packageName,
                    label = row.label,
                    plaintext = cipher.decrypt(row.encryptedValue),
                    isSensitive = row.isSensitive,
                    sortOrder = row.sortOrder
                )
            }
        }

    suspend fun ensureSettings(): UserSettings = withContext(Dispatchers.IO) {
        settingsDao.ensureDefaults()
    }

    suspend fun getSettingsOnce(): UserSettings = withContext(Dispatchers.IO) {
        settingsDao.ensureDefaults()
    }

    suspend fun updateSettings(transform: (UserSettings) -> UserSettings) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val current = settingsDao.ensureDefaults()
                settingsDao.upsert(transform(current).copy(id = 1))
            }
        }
    }

    suspend fun addApplication(packageName: String, appLabel: String) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val existing = appDao.getByPackageName(packageName)
                if (existing == null) {
                    val nextOrder = appDao.getNextSortOrder()
                    appDao.insert(
                        ConfiguredApplication(
                            packageName = packageName,
                            appLabel = appLabel.trim(),
                            sortOrder = nextOrder
                        )
                    )
                    sequenceDao.upsert(SequenceState(packageName = packageName, currentIndex = 0))
                }
            }
        }
    }

    suspend fun deleteApplication(packageName: String) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                appDao.deleteByPackageName(packageName)
                normalizeAppSortOrders()
            }
        }
    }

    suspend fun reorderApplications(orderedPackageNames: List<String>) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val existingByPkg = appDao.getAll().associateBy { it.packageName }
                val updated = orderedPackageNames.mapIndexedNotNull { idx, pkg ->
                    existingByPkg[pkg]?.copy(sortOrder = idx)
                }
                if (updated.isNotEmpty()) {
                    appDao.updateAll(updated)
                }
            }
        }
    }

    suspend fun addValue(
        packageName: String,
        label: String,
        plaintext: String,
        isSensitive: Boolean
    ): Long = withContext(Dispatchers.IO) {
        val nextOrder = valueDao.getNextSortOrder(packageName)
        val encrypted = cipher.encrypt(plaintext)
        valueDao.insert(
            SavedValue(
                packageName = packageName,
                label = label.trim(),
                encryptedValue = encrypted,
                isSensitive = isSensitive,
                sortOrder = nextOrder
            )
        )
    }

    suspend fun updateValue(
        id: Long,
        packageName: String,
        label: String,
        plaintext: String,
        isSensitive: Boolean,
        sortOrder: Int
    ) {
        withContext(Dispatchers.IO) {
            val encrypted = cipher.encrypt(plaintext)
            valueDao.update(
                SavedValue(
                    id = id,
                    packageName = packageName,
                    label = label.trim(),
                    encryptedValue = encrypted,
                    isSensitive = isSensitive,
                    sortOrder = sortOrder,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun deleteValue(id: Long, packageName: String) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                valueDao.deleteById(id)
                val remaining = valueDao.getByPackageName(packageName)
                val reindexed = remaining.mapIndexed { index, item ->
                    item.copy(sortOrder = index)
                }
                if (reindexed.isNotEmpty()) {
                    valueDao.updateAll(reindexed)
                }
                val current = sequenceDao.getByPackageName(packageName)?.currentIndex ?: 0
                val clamped = if (remaining.isEmpty()) 0 else current % remaining.size
                sequenceDao.upsert(
                    SequenceState(
                        packageName = packageName,
                        currentIndex = clamped,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    suspend fun reorderValues(packageName: String, orderedIds: List<Long>) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val existingById = valueDao.getByPackageName(packageName).associateBy { it.id }
                val now = System.currentTimeMillis()
                val updated = orderedIds.mapIndexedNotNull { idx, id ->
                    existingById[id]?.copy(sortOrder = idx, updatedAt = now)
                }
                if (updated.isNotEmpty()) {
                    valueDao.updateAll(updated)
                }
            }
        }
    }

    suspend fun getDecryptedValuesForApp(packageName: String): List<DecryptedSavedValue> =
        withContext(Dispatchers.IO) {
            valueDao.getByPackageName(packageName).map { row ->
                DecryptedSavedValue(
                    id = row.id,
                    packageName = row.packageName,
                    label = row.label,
                    plaintext = cipher.decrypt(row.encryptedValue),
                    isSensitive = row.isSensitive,
                    sortOrder = row.sortOrder
                )
            }
        }

    suspend fun getSequenceIndex(packageName: String): Int = withContext(Dispatchers.IO) {
        sequenceDao.getByPackageName(packageName)?.currentIndex ?: 0
    }

    suspend fun setSequenceIndex(packageName: String, index: Int) {
        withContext(Dispatchers.IO) {
            sequenceDao.upsert(
                SequenceState(
                    packageName = packageName,
                    currentIndex = index.coerceAtLeast(0),
                    lastUpdatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun resetAllSequences() {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val apps = appDao.getAll()
                val now = System.currentTimeMillis()
                val states = apps.map {
                    SequenceState(
                        packageName = it.packageName,
                        currentIndex = 0,
                        lastUpdatedAt = now
                    )
                }
                if (states.isNotEmpty()) {
                    sequenceDao.upsertAll(states)
                }
            }
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val apps = appDao.getAll()
        val valuesByPkg = valueDao.getAll().groupBy { it.packageName }
        val queueItems = database.installQueueDao().getAll()
        val payload = BackupPayload(
            version = 2,
            apps = apps.map { app ->
                val entries = valuesByPkg[app.packageName].orEmpty()
                    .sortedBy { it.sortOrder }
                    .map { v ->
                        BackupValueEntry(
                            label = v.label,
                            plaintext = cipher.decrypt(v.encryptedValue),
                            isSensitive = v.isSensitive,
                            sortOrder = v.sortOrder
                        )
                    }
                BackupAppEntry(
                    packageName = app.packageName,
                    appLabel = app.appLabel,
                    sortOrder = app.sortOrder,
                    values = entries
                )
            }
        )
        val root = JSONObject(serializeBackup(payload))
        val queueArray = JSONArray()
        for (item in queueItems) {
            val qObj = JSONObject()
            qObj.put("packageName", item.packageName)
            qObj.put("displayName", item.displayName)
            qObj.put("sourceUrl", item.sourceUrl)
            qObj.put("sortOrder", item.sortOrder)
            queueArray.put(qObj)
        }
        root.put("installQueue", queueArray)
        root.toString()
    }

    suspend fun importBackupJson(json: String, replaceExisting: Boolean): Int =
        withContext(Dispatchers.IO) {
            val root = JSONObject(json)
            val payload = parseBackup(json)
            val queueDao = database.installQueueDao()
            database.withTransaction {
                if (replaceExisting) {
                    appDao.deleteAll()
                }
                var baseOrder = if (replaceExisting) 0 else appDao.getNextSortOrder()
                val now = System.currentTimeMillis()
                for (entry in payload.apps) {
                    val pkg = entry.packageName.trim()
                    if (pkg.isEmpty()) continue
                    val existing = appDao.getByPackageName(pkg)
                    if (existing == null) {
                        appDao.insert(
                            ConfiguredApplication(
                                packageName = pkg,
                                appLabel = entry.appLabel.trim().ifEmpty { pkg },
                                sortOrder = baseOrder++
                            )
                        )
                    }
                    if (!replaceExisting && existing != null) {
                        valueDao.deleteByPackageName(pkg)
                    }
                    val entities = entry.values.sortedBy { it.sortOrder }.mapIndexed { idx, v ->
                        SavedValue(
                            packageName = pkg,
                            label = v.label.trim().ifEmpty { "Value ${idx + 1}" },
                            encryptedValue = cipher.encrypt(v.plaintext),
                            isSensitive = v.isSensitive,
                            sortOrder = idx,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                    if (entities.isNotEmpty()) {
                        valueDao.insertAll(entities)
                    }
                    sequenceDao.upsert(
                        SequenceState(packageName = pkg, currentIndex = 0, lastUpdatedAt = now)
                    )
                }

                // Restore optional V2 Work Play Store install queue without breaking V1 backups.
                val queueArray = root.optJSONArray("installQueue")
                if (queueArray != null) {
                    if (replaceExisting) {
                        queueDao.clearAll()
                    }
                    var nextQueueOrder = if (replaceExisting) 0 else queueDao.getNextSortOrder()
                    for (i in 0 until queueArray.length()) {
                        val qObj = queueArray.optJSONObject(i) ?: continue
                        val pkg = qObj.optString("packageName").trim()
                        if (pkg.isEmpty()) continue
                        if (queueDao.getByPackageName(pkg) == null) {
                            queueDao.insert(
                                com.example.data.db.InstallQueueItem(
                                    packageName = pkg,
                                    displayName = qObj.optString("displayName", pkg).ifBlank { pkg },
                                    sourceUrl = qObj.optString("sourceUrl", ""),
                                    sortOrder = nextQueueOrder++,
                                    status = com.example.data.db.InstallQueueItem.STATUS_PENDING,
                                    statusNote = "",
                                    isValidPackage = true,
                                    addedAt = now,
                                    updatedAt = now
                                )
                            )
                        }
                    }
                }
                payload.apps.size
            }
        }

    private suspend fun normalizeAppSortOrders() {
        val remaining = appDao.getAll()
        val updated = remaining.mapIndexed { idx, app -> app.copy(sortOrder = idx) }
        if (updated.isNotEmpty()) {
            appDao.updateAll(updated)
        }
    }

    private fun serializeBackup(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("version", payload.version)
        root.put("createdAt", payload.createdAt)
        val appsArray = JSONArray()
        for (app in payload.apps) {
            val appObj = JSONObject()
            appObj.put("packageName", app.packageName)
            appObj.put("appLabel", app.appLabel)
            appObj.put("sortOrder", app.sortOrder)
            val valsArray = JSONArray()
            for (v in app.values) {
                val valObj = JSONObject()
                valObj.put("label", v.label)
                valObj.put("value", v.plaintext)
                valObj.put("isSensitive", v.isSensitive)
                valObj.put("sortOrder", v.sortOrder)
                valsArray.put(valObj)
            }
            appObj.put("values", valsArray)
            appsArray.put(appObj)
        }
        root.put("apps", appsArray)
        return root.toString()
    }

    private fun parseBackup(json: String): BackupPayload {
        val root = JSONObject(json)
        val version = root.optInt("version", 1)
        require(version == 1 || version == 2) { "Unsupported backup version." }
        val appsArray = root.getJSONArray("apps")
        val apps = mutableListOf<BackupAppEntry>()
        for (i in 0 until appsArray.length()) {
            val appObj = appsArray.getJSONObject(i)
            val valsArray = appObj.optJSONArray("values") ?: JSONArray()
            val values = mutableListOf<BackupValueEntry>()
            for (j in 0 until valsArray.length()) {
                val vObj = valsArray.getJSONObject(j)
                values.add(
                    BackupValueEntry(
                        label = vObj.optString("label", "Value ${j + 1}"),
                        plaintext = vObj.optString("value", ""),
                        isSensitive = vObj.optBoolean("isSensitive", false),
                        sortOrder = vObj.optInt("sortOrder", j)
                    )
                )
            }
            apps.add(
                BackupAppEntry(
                    packageName = appObj.getString("packageName"),
                    appLabel = appObj.optString("appLabel", appObj.getString("packageName")),
                    sortOrder = appObj.optInt("sortOrder", i),
                    values = values
                )
            )
        }
        return BackupPayload(
            version = version,
            createdAt = root.optLong("createdAt", System.currentTimeMillis()),
            apps = apps
        )
    }
}
