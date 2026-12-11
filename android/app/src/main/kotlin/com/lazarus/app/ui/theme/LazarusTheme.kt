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
 * Option A ("Warm Linen & Calm Teal") semantic palette and backward-compatible
 * aliases for all Lazarus Compose screens.
 *
 * Canonical hex values match docs/ui-mockups/ACCESSIBILITY_AND_TOKENS.md and
 * docs/ui-mockups/OPTION_A_GLASS_SPEC.md (WCAG AAA >= 7.83:1 on primary/status/action text).
 */
object LazarusColors {
    // --- Canonical Option A Semantic Tokens (16) ---
    val Surface = Color(0xFFF4F0E7)
    val SolidPanel = Color(0xFFFFFCF5)
    val ClayCardDefault = Color(0xFFF2EBDF)
    val ClayCardTop1 = Color(0xFFD8E8DF)
    val ClaySpeakButton = Color(0xFF124C45)
    val FrostedBackdropOverlay = Color(0xCCFFF9EE)
    val PrimaryText = Color(0xFF1F2D2A)
    val SecondaryText = Color(0xFF465B54)
    val FocusRing = Color(0xFF155D55)
    val SosContainer = Color(0xFFFBE4DF)
    val SosText = Color(0xFF6D1D22)
    val StatusLockedBg = Color(0xFFE0EBDD)
    val StatusLockedText = Color(0xFF224D37)
    val SpeakLabel = Color(0xFFFFFCF5)
    val ClayHighlight = Color(0xFFFFFFFF)
    val ClayShadow = Color(0xFF2B4038)

    // --- Static Warm Glass Backdrop Blobs (non-interactive decoration only) ---
    val WarmBackdropTop = Color(0xFFF6F2E8)
    val WarmBackdropBottom = Color(0xFFEBE3D3)
    val WarmBlobTeal = Color(0xFFBEDFD5)
    val WarmBlobCream = Color(0xFFF3DEC0)
    val WarmBlobSage = Color(0xFFD5E6DC)

    // --- Backward-Compatible Legacy Tokens (harmoniously mapped to Option A) ---
    val Navy = PrimaryText
    val Teal = Color(0xFF2FA89B)
    val TealDeep = FocusRing
    val SoftMint = StatusLockedBg
    val MintBorder = Color(0xFF9AC5B7)

    val AccentRed = Color(0xFFB4333A)
    val AccentRedDeep = SosText
    val SoftRedBg = SosContainer
    val SoftRedBorder = Color(0xFFE4B5AE)

    val CardWhite = SolidPanel
    val Border = Color(0xFFD7CFC0)
    val MutedText = SecondaryText

    val Amber = Color(0xFFB06D16)
    val SoftAmberBg = Color(0xFFFAF0DC)
    val SoftAmberBorder = Color(0xFFE4CFA3)
}

private val LazarusLightScheme = lightColorScheme(
    primary = LazarusColors.ClaySpeakButton,
    onPrimary = LazarusColors.SpeakLabel,
    primaryContainer = LazarusColors.ClayCardTop1,
    onPrimaryContainer = LazarusColors.PrimaryText,
    secondary = LazarusColors.FocusRing,
    onSecondary = LazarusColors.SolidPanel,
    secondaryContainer = LazarusColors.ClayCardTop1,
    onSecondaryContainer = LazarusColors.PrimaryText,
    background = LazarusColors.Surface,
    onBackground = LazarusColors.PrimaryText,
    surface = LazarusColors.SolidPanel,
    onSurface = LazarusColors.PrimaryText,
    surfaceVariant = LazarusColors.ClayCardDefault,
    onSurfaceVariant = LazarusColors.SecondaryText,
    outline = LazarusColors.FocusRing,
    error = LazarusColors.SosText,
    onError = LazarusColors.SosContainer,
    errorContainer = LazarusColors.SosContainer,
    onErrorContainer = LazarusColors.SosText,
)

private val LazarusShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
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
