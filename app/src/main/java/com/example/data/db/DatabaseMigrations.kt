package com.example.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Non-destructive Room database migrations preserving all V1 saved apps,
 * encrypted values, sequence states, and user settings across upgrades.
 */
object DatabaseMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `install_queue_items` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `packageName` TEXT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `sourceUrl` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `statusNote` TEXT NOT NULL,
                    `isValidPackage` INTEGER NOT NULL,
                    `addedAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_install_queue_items_packageName` ON `install_queue_items` (`packageName`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_install_queue_items_sortOrder` ON `install_queue_items` (`sortOrder`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `automation_logs` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `workflowName` TEXT NOT NULL,
                    `outcome` TEXT NOT NULL,
                    `summary` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
