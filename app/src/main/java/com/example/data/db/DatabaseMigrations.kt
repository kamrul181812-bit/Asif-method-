package com.example.data.db

import androidx.room.migration.Migration

/**
 * Central registry for non-destructive Room database migrations.
 * Future schema changes append explicit Migration(from, to) definitions here
 * so user saved values are never wiped on upgrade.
 */
object DatabaseMigrations {
    val ALL: Array<Migration> = emptyArray()
}
