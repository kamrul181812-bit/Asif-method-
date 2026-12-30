package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ApplicationDao {

    @Query("SELECT * FROM configured_applications ORDER BY sortOrder ASC, addedAt ASC")
    fun observeAll(): Flow<List<ConfiguredApplication>>

    @Query("SELECT * FROM configured_applications ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getAll(): List<ConfiguredApplication>

    @Query("SELECT * FROM configured_applications WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackageName(packageName: String): ConfiguredApplication?

    @Query("SELECT * FROM configured_applications WHERE packageName = :packageName LIMIT 1")
    fun observeByPackageName(packageName: String): Flow<ConfiguredApplication?>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM configured_applications")
    suspend fun getNextSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(app: ConfiguredApplication): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: ConfiguredApplication)

    @Update
    suspend fun updateAll(apps: List<ConfiguredApplication>)

    @Query("DELETE FROM configured_applications WHERE packageName = :packageName")
    suspend fun deleteByPackageName(packageName: String)

    @Query("DELETE FROM configured_applications")
    suspend fun deleteAll()
}

@Dao
interface SavedValueDao {

    @Query("SELECT * FROM saved_values WHERE packageName = :packageName ORDER BY sortOrder ASC, id ASC")
    fun observeByPackageName(packageName: String): Flow<List<SavedValue>>

    @Query("SELECT * FROM saved_values WHERE packageName = :packageName ORDER BY sortOrder ASC, id ASC")
    suspend fun getByPackageName(packageName: String): List<SavedValue>

    @Query("SELECT * FROM saved_values ORDER BY packageName ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<SavedValue>>

    @Query("SELECT * FROM saved_values ORDER BY packageName ASC, sortOrder ASC, id ASC")
    suspend fun getAll(): List<SavedValue>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM saved_values WHERE packageName = :packageName")
    suspend fun getNextSortOrder(packageName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(value: SavedValue): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(values: List<SavedValue>)

    @Update
    suspend fun update(value: SavedValue)

    @Update
    suspend fun updateAll(values: List<SavedValue>)

    @Query("DELETE FROM saved_values WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM saved_values WHERE packageName = :packageName")
    suspend fun deleteByPackageName(packageName: String)
}

@Dao
interface SequenceStateDao {

    @Query("SELECT * FROM sequence_states")
    fun observeAll(): Flow<List<SequenceState>>

    @Query("SELECT * FROM sequence_states WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackageName(packageName: String): SequenceState?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SequenceState)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(states: List<SequenceState>)

    @Query("UPDATE sequence_states SET currentIndex = 0, lastUpdatedAt = :now")
    suspend fun resetAll(now: Long = System.currentTimeMillis())

    @Query("UPDATE sequence_states SET currentIndex = 0, lastUpdatedAt = :now WHERE packageName = :packageName")
    suspend fun resetForPackage(packageName: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM sequence_states WHERE packageName = :packageName")
    suspend fun deleteByPackageName(packageName: String)
}

@Dao
interface UserSettingsDao {

    @Query("SELECT * FROM user_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<UserSettings?>

    @Query("SELECT * FROM user_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): UserSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: UserSettings)

    @Transaction
    suspend fun ensureDefaults(): UserSettings {
        val existing = getSettings()
        if (existing != null) return existing
        val defaults = UserSettings()
        upsert(defaults)
        return defaults
    }
}
