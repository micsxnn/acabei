package com.micaelsan.acabei.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightScheme = lightColorScheme(
    primary = Tangerine,
    onPrimary = OnTangerine,
    primaryContainer = TangerineContainer,
    onPrimaryContainer = OnTangerineContainer,
    secondary = Mint,
    onSecondary = OnMint,
    secondaryContainer = MintContainer,
    onSecondaryContainer = OnMintContainer,
    background = Paper,
    onBackground = Ink,
    surface = SurfaceWarm,
    onSurface = Ink,
    surfaceVariant = SurfaceVariantWarm,
    onSurfaceVariant = Muted,
    outline = OutlineStrong,
    outlineVariant = OutlineWarm,
    error = Attention,
    onError = SurfaceWarm,
    errorContainer = AttentionContainer,
    onErrorContainer = OnAttentionContainer,
    scrim = Ink,
)

private val DarkScheme = darkColorScheme(
    primary = DarkTangerine,
    onPrimary = OnTangerine,
    primaryContainer = DarkTangerineContainer,
    onPrimaryContainer = DarkOnTangerineContainer,
    secondary = DarkMint,
    onSecondary = OnMint,
    secondaryContainer = DarkMintContainer,
    onSecondaryContainer = DarkOnMintContainer,
    background = DarkPaper,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkMuted,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    scrim = DarkPaper,
)

@Composable
fun AcabeiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkScheme
        else -> LightScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AcabeiTypography,
        shapes = AcabeiShapes,
        content = content,
    )
}
