package com.example.data.model

import android.graphics.Bitmap

data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

data class ConfiguredAppSummary(
    val packageName: String,
    val appLabel: String,
    val sortOrder: Int,
    val valueCount: Int,
    val currentIndex: Int
)

data class DecryptedSavedValue(
    val id: Long,
    val packageName: String,
    val label: String,
    val plaintext: String,
    val isSensitive: Boolean,
    val sortOrder: Int
)

data class BackupPayload(
    val version: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val apps: List<BackupAppEntry>
)

data class BackupAppEntry(
    val packageName: String,
    val appLabel: String,
    val sortOrder: Int,
    val values: List<BackupValueEntry>
)

data class BackupValueEntry(
    val label: String,
    val plaintext: String,
    val isSensitive: Boolean,
    val sortOrder: Int
)

data class CachedAppIcon(
    val packageName: String,
    val bitmap: Bitmap
)
