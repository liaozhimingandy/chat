package com.alsoapp.aim

import androidx.compose.runtime.Composable

/**
 * Debug and release share the same entry: always start from the real login/session flow.
 * The former local preview mode has been removed so the app no longer ships a demo landing page.
 */
@Composable
fun AimEntry(openCallFromNotification: Boolean = false) {
    AimApp(openCallFromNotification = openCallFromNotification)
}