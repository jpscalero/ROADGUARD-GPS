package com.roadguard.watchdog

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.roadguard.watchdog.service.WatchdogService
import com.roadguard.watchdog.ui.WatchdogScreen

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }

        WatchdogService.start(this)

        setContent {
            WatchdogTheme {
                WatchdogScreen()
            }
        }
    }

    private companion object {
        const val REQUEST_NOTIFICATIONS = 100
    }
}

@Composable
private fun WatchdogTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF37E27A),
            onPrimary = Color(0xFF00210E),
            secondary = Color(0xFF7FD4FF),
            background = Color(0xFF0B0F0D),
            onBackground = Color(0xFFE6F0EA),
            surface = Color(0xFF131A16),
            onSurface = Color(0xFFE6F0EA),
            surfaceVariant = Color(0xFF1D2621),
            onSurfaceVariant = Color(0xFFB8C7BF),
            error = Color(0xFFFF6B6B)
        ),
        content = content
    )
}
