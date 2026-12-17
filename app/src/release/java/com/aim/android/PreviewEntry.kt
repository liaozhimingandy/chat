package com.aim.android

import androidx.compose.runtime.Composable

/**
 * Release entry: production-only. No Preview Mode code is compiled into the release variant,
 * so no Intent extra, DeepLink, config key or environment variable can activate demo data.
 */
@Composable
fun AimEntry(openCallFromNotification: Boolean = false) {
    AimApp(openCallFromNotification = openCallFromNotification)
}