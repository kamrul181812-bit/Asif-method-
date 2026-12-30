package com.example.ui.screens.permissions

import android.content.Context
import androidx.lifecycle.ViewModel
import com.example.util.PermissionsHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PermissionsViewModel : ViewModel() {

    private val _snapshot = MutableStateFlow(
        PermissionsHelper.PermissionStatusSnapshot(
            overlayGranted = false,
            accessibilityGranted = false,
            notificationsGranted = true,
            foregroundServiceCapable = true
        )
    )
    val snapshot: StateFlow<PermissionsHelper.PermissionStatusSnapshot> = _snapshot.asStateFlow()

    fun refresh(context: Context) {
        _snapshot.value = PermissionsHelper.snapshot(context)
    }
}
