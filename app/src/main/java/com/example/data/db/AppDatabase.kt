package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConfiguredApplication::class,
        SavedValue::class,
        SequenceState::class,
        UserSettings::class,
        InstallQueueItem::class,
        AutomationLogEntry::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun applicationDao(): ApplicationDao
    abstract fun savedValueDao(): SavedValueDao
    abstract fun sequenceStateDao(): SequenceStateDao
    abstract fun userSettingsDao(): UserSettingsDao
    abstract fun installQueueDao(): InstallQueueDao
    abstract fun automationLogDao(): AutomationLogDao

    companion object {
        const val DATABASE_NAME = "asifs_method_secure.db"

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*DatabaseMigrations.ALL)
                .build()
        }
    }
}
