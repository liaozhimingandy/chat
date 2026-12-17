package com.aim.core.design.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun AimTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val dynamic = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            // Dynamic colors are allowed for surfaces, but AIM brand primary cannot be replaced.
            if (darkTheme) dynamic.copy(
                primary = AimColor.DarkScheme.primary,
                onPrimary = AimColor.DarkScheme.onPrimary,
                primaryContainer = AimColor.DarkScheme.primaryContainer,
                onPrimaryContainer = AimColor.DarkScheme.onPrimaryContainer,
            ) else dynamic.copy(
                primary = AimColor.Brand,
                onPrimary = AimColor.LightScheme.onPrimary,
                primaryContainer = AimColor.BrandSoft,
                onPrimaryContainer = AimColor.LightScheme.onPrimaryContainer,
            )
        }
        darkTheme -> AimColor.DarkScheme
        else -> AimColor.LightScheme
    }
    MaterialTheme(
        colorScheme = colors,
        typography = AimTypography.Default,
        shapes = AimShapes.Material,
        content = content,
    )
}