package com.lazarus.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Exact visual palette from Lazarus_Hero.jpg & Agent D spec.
 */
object LazarusColors {
    val Navy = Color(0xFF141B2D)
    val Teal = Color(0xFF2EE6C5)
    val TealDeep = Color(0xFF0D9488)
    val SoftMint = Color(0xFFE6FAF6)
    val MintBorder = Color(0xFF5EEAD4)

    val AccentRed = Color(0xFFFF4D5A)
    val AccentRedDeep = Color(0xFFD92D3B)
    val SoftRedBg = Color(0xFFFFF0F1)
    val SoftRedBorder = Color(0xFFFFCCD0)

    val Surface = Color(0xFFF6F8FC)
    val CardWhite = Color(0xFFFFFFFF)
    val Border = Color(0xFFE2E8F0)
    val MutedText = Color(0xFF64748B)

    val Amber = Color(0xFFD97706)
    val SoftAmberBg = Color(0xFFFEF3C7)
    val SoftAmberBorder = Color(0xFFFDE68A)
}

private val LazarusLightScheme = lightColorScheme(
    primary = LazarusColors.Navy,
    onPrimary = Color.White,
    primaryContainer = LazarusColors.SoftMint,
    onPrimaryContainer = LazarusColors.Navy,
    secondary = LazarusColors.TealDeep,
    onSecondary = Color.White,
    secondaryContainer = LazarusColors.SoftMint,
    onSecondaryContainer = LazarusColors.TealDeep,
    background = LazarusColors.Surface,
    onBackground = LazarusColors.Navy,
    surface = LazarusColors.CardWhite,
    onSurface = LazarusColors.Navy,
    surfaceVariant = Color(0xFFEEF2F7),
    onSurfaceVariant = LazarusColors.MutedText,
    outline = LazarusColors.Border,
    error = LazarusColors.AccentRed,
    onError = Color.White,
    errorContainer = LazarusColors.SoftRedBg,
    onErrorContainer = LazarusColors.AccentRedDeep,
)

private val LazarusShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun LazarusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LazarusLightScheme,
        typography = Typography(),
        shapes = LazarusShapes,
        content = content,
    )
}
