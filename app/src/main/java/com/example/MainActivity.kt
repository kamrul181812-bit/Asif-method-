package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.UserSettings
import com.example.ui.navigation.AppNavHost
import com.example.ui.screens.lock.AppLockScreen
import com.example.ui.theme.AsifsMethodTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as AsifsMethodApp).container

        setContent {
            val settings by container.repository.settings.collectAsStateWithLifecycle(
                initialValue = UserSettings()
            )
            var isUnlocked by rememberSaveable { mutableStateOf(false) }

            AsifsMethodTheme(darkTheme = settings.darkThemeEnabled) {
                val requiresLock = settings.isAppLockEnabled &&
                    settings.appLockPinHash.isNotEmpty() &&
                    !isUnlocked

                if (requiresLock) {
                    AppLockScreen(
                        storedHash = settings.appLockPinHash,
                        storedSalt = settings.appLockPinSalt,
                        onUnlocked = { isUnlocked = true }
                    )
                } else {
                    AppNavHost(container = container)
                }
            }
        }
    }
}
