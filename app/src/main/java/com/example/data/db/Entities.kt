package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Installed application configured inside Asif's Method.
 * Uses packageName as a stable unique identifier.
 */
@Entity(tableName = "configured_applications")
data class ConfiguredApplication(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val sortOrder: Int,
    val addedAt: Long = System.currentTimeMillis()
)

/**
 * Saved clipboard value belonging to a single ConfiguredApplication.
 * Value content is stored encrypted at rest using Android Keystore AES-256-GCM.
 */
@Entity(
    tableName = "saved_values",
    foreignKeys = [
        ForeignKey(
            entity = ConfiguredApplication::class,
            parentColumns = ["packageName"],
            childColumns = ["packageName"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["packageName", "sortOrder"])
    ]
)
data class SavedValue(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val label: String,
    val encryptedValue: String,
    val isSensitive: Boolean = false,
    val sortOrder: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Independent sequential paste cursor for each configured application.
 * Resetting sets currentIndex to 0 without modifying saved values.
 */
@Entity(
    tableName = "sequence_states",
    foreignKeys = [
        ForeignKey(
            entity = ConfiguredApplication::class,
            parentColumns = ["packageName"],
            childColumns = ["packageName"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class SequenceState(
    @PrimaryKey val packageName: String,
    val currentIndex: Int = 0,
    val lastUpdatedAt: Long = System.currentTimeMillis()
)

/**
 * Single-row user preferences persisted in Room (id = 1).
 */
@Entity(tableName = "user_settings")
data class UserSettings(
    @PrimaryKey val id: Int = 1,
    val isLauncherEnabled: Boolean = false,
    val buttonSizeDp: Int = 46,
    val buttonOpacity: Float = 0.92f,
    val dockSide: String = DOCK_RIGHT,
    val iconSizeDp: Int = 38,
    val animationsEnabled: Boolean = true,
    val darkThemeEnabled: Boolean = true,
    val hapticEnabled: Boolean = true,
    val buttonYFraction: Float = 0.42f,
    val isAppLockEnabled: Boolean = false,
    val appLockPinHash: String = "",
    val appLockPinSalt: String = "",
    val useClipboardFallbackOnly: Boolean = false
) {
    companion object {
        const val DOCK_RIGHT = "RIGHT"
        const val DOCK_LEFT = "LEFT"
    }
}

/**
 * Persistent app queue entry for Work Profile Play Store installation automation (V2).
 */
@Entity(
    tableName = "install_queue_items",
    indices = [
        Index(value = ["packageName"], unique = true),
        Index(value = ["sortOrder"])
    ]
)
data class InstallQueueItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val displayName: String,
    val sourceUrl: String = "",
    val sortOrder: Int = 0,
    val status: String = STATUS_PENDING,
    val statusNote: String = "",
    val isValidPackage: Boolean = true,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_INSTALLED = "INSTALLED"
        const val STATUS_SKIPPED = "SKIPPED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_UNAVAILABLE = "UNAVAILABLE"
        const val STATUS_NEEDS_APPROVAL = "NEEDS_APPROVAL"
    }
}

/**
 * Audit trail entry for workflow automation executions (V2).
 * Never stores passwords, saved clipboard values, or typed text.
 */
@Entity(tableName = "automation_logs")
data class AutomationLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val workflowName: String,
    val outcome: String,
    val summary: String,
    val timestamp: Long = System.currentTimeMillis()
) {
    companion object {
        const val OUTCOME_SUCCESS = "SUCCESS"
        const val OUTCOME_SKIPPED = "SKIPPED"
        const val OUTCOME_FAILED = "FAILED"
        const val OUTCOME_CANCELLED = "CANCELLED"
        const val OUTCOME_NEEDS_APPROVAL = "NEEDS_APPROVAL"
    }
}

