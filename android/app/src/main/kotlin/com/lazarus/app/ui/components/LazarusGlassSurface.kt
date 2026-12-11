package com.lazarus.app.ui.components

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lazarus.app.ui.theme.LazarusColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Returns true when real GPU RenderEffect backdrop blur is available (Android 12+ / API 31+).
 * Below API 31 (API 28-30), glass surfaces cleanly fall back to warm high-opacity cream panels.
 */
fun supportsRealGlassBlur(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Reads Android's system reduced-motion setting (`ANIMATOR_DURATION_SCALE == 0f`) safely.
 * Returns `false` if unavailable (e.g., Preview or JVM/Robolectric environment).
 */
@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Paints a static warm linen gradient with 3 soft decorative teal/cream/sage blobs
 * registered as a Haze [hazeSource] layer behind [content].
 *
 * IMPORTANT: Never wrap a live `FrontCameraView` inside this backdrop to preserve
 * `SurfaceView` / `PERFORMANCE` mode and >= 24 fps MediaPipe tracking.
 */
@Composable
fun LazarusWarmBackdropBox(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable BoxScope.(glassEnabled: Boolean, hazeState: HazeState) -> Unit,
) {
    val hazeState = rememberHazeState()
    val glassEnabled = remember { supportsRealGlassBlur() }
    val clippedModifier = if (shape == RectangleShape) modifier else modifier.clip(shape)

    Box(modifier = clippedModifier) {
        WarmStaticBlobBackdrop(
            modifier = Modifier
                .matchParentSize()
                .then(if (glassEnabled) Modifier.hazeSource(state = hazeState) else Modifier),
        )
        content(glassEnabled, hazeState)
    }
}

/**
 * Self-contained frosted glass bar with its own static warm-blob backdrop layer.
 * Uses real Haze 1.7.0 GPU blur on Android 12+ (API 31+) and falls back to a crisp
 * warm cream panel on Android 9-11 (API 28-30).
 *
 * Ideal for `LazarusTopBar`, `ModeTabRow`, and Emergency gaze/locale bars inside
 * parents that paint a flat `LazarusColors.Surface` background.
 */
@Composable
fun LazarusGlassBar(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    blurRadius: Dp = 18.dp,
    tint: Color = LazarusColors.FrostedBackdropOverlay,
    borderColor: Color = LazarusColors.ClayHighlight.copy(alpha = 0.72f),
    content: @Composable BoxScope.() -> Unit,
) {
    val hazeState = rememberHazeState()
    val glassEnabled = remember { supportsRealGlassBlur() }
    val clampedRadius = blurRadius.coerceIn(12.dp, 20.dp)
    val blurStyle = remember(clampedRadius, tint) {
        HazeStyle(
            backgroundColor = LazarusColors.SolidPanel,
            tint = HazeTint(tint),
            blurRadius = clampedRadius,
            noiseFactor = 0.04f,
            fallbackTint = HazeTint(tint.copy(alpha = 0.96f)),
        )
    }
    val glassBorderBrush = remember(borderColor) {
        Brush.linearGradient(
            colors = listOf(
                borderColor,
                LazarusColors.Border.copy(alpha = 0.85f),
            ),
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(width = 1.dp, brush = glassBorderBrush, shape = shape),
    ) {
        if (glassEnabled) {
            WarmStaticBlobBackdrop(
                modifier = Modifier
                    .matchParentSize()
                    .hazeSource(state = hazeState),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .hazeEffect(
                        state = hazeState,
                        style = blurStyle,
                    ),
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(LazarusColors.SolidPanel)
                    .background(tint.copy(alpha = 0.96f)),
            )
        }
        content()
    }
}

/**
 * Frosted glass overlay surface that samples an enclosing [LazarusWarmBackdropBox]'s [hazeState].
 * On Android 12+ (API 31+), renders real Haze 1.7.0 GPU blur tinted with [tint];
 * on API 28-30, renders a clean warm solid fallback panel.
 */
@Composable
fun LazarusGlassOverlay(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    blurRadius: Dp = 18.dp,
    tint: Color = LazarusColors.FrostedBackdropOverlay,
    borderColor: Color = LazarusColors.ClayHighlight.copy(alpha = 0.72f),
    content: @Composable BoxScope.() -> Unit,
) {
    val glassEnabled = remember { supportsRealGlassBlur() }
    val clampedRadius = blurRadius.coerceIn(12.dp, 20.dp)
    val blurStyle = remember(clampedRadius, tint) {
        HazeStyle(
            backgroundColor = LazarusColors.SolidPanel,
            tint = HazeTint(tint),
            blurRadius = clampedRadius,
            noiseFactor = 0.04f,
            fallbackTint = HazeTint(tint.copy(alpha = 0.96f)),
        )
    }
    val glassBorderBrush = remember(borderColor) {
        Brush.linearGradient(
            colors = listOf(
                borderColor,
                LazarusColors.Border.copy(alpha = 0.85f),
            ),
        )
    }

    val surfaceModifier = if (glassEnabled) {
        modifier
            .clip(shape)
            .hazeEffect(
                state = hazeState,
                style = blurStyle,
            )
            .border(width = 1.dp, brush = glassBorderBrush, shape = shape)
    } else {
        modifier
            .clip(shape)
            .background(LazarusColors.SolidPanel)
            .background(tint.copy(alpha = 0.96f))
            .border(width = 1.dp, color = LazarusColors.Border, shape = shape)
    }

    Box(modifier = surfaceModifier, content = content)
}

/**
 * Tactile soft-clay card with warm soft elevation, dual inset bevel rims
 * (`ClayHighlight` top-left + `ClayShadow` bottom-right), zero tonal elevation
 * (preserving audited WCAG AAA contrast pairs), and spring press-in/rebound
 * ONLY when [pressed] or actively touched (disabled when reduced motion is enabled).
 */
@Composable
fun LazarusClayCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LazarusColors.ClayCardDefault,
    contentColor: Color = LazarusColors.PrimaryText,
    shape: RoundedCornerShape = RoundedCornerShape(18.dp),
    cornerRadius: Dp = 18.dp,
    border: BorderStroke? = BorderStroke(1.dp, LazarusColors.Border),
    pressed: Boolean = false,
    enabled: Boolean = true,
    shadowElevation: Dp = 3.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val touchPressed by interactionSource.collectIsPressedAsState()
    val isPressed = enabled && (pressed || touchPressed)

    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = 0.55f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "ClayPressScale",
    )

    val resolvedShadow = when {
        !enabled -> 0.dp
        isPressed -> 1.dp
        else -> shadowElevation
    }

    val scaledModifier = modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactionSource,
            modifier = scaledModifier,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = resolvedShadow,
        ) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .clayBevelRims(cornerRadius = cornerRadius),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = scaledModifier,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = resolvedShadow,
        ) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .clayBevelRims(cornerRadius = cornerRadius),
                content = content,
            )
        }
    }
}

/**
 * Draws cached dual-inset Option A clay bevel rims before child content so labels
 * and progress rings remain crisp above the opaque container fill.
 */
private fun Modifier.clayBevelRims(cornerRadius: Dp): Modifier = drawWithCache {
    val light = LazarusColors.ClayHighlight.copy(alpha = 0.50f)
    val shade = LazarusColors.ClayShadow.copy(alpha = 0.16f)
    val outerBrush = Brush.linearGradient(
        colors = listOf(light, shade),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    val innerBrush = Brush.linearGradient(
        colors = listOf(shade, light),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    val strokePx = 1.dp.toPx()
    val outerInset = strokePx / 2f
    val innerInset = 2.dp.toPx() + strokePx / 2f
    val radiusPx = cornerRadius.toPx()
    onDrawWithContent {
        if (size.width > innerInset * 2f && size.height > innerInset * 2f) {
            drawRoundRect(
                brush = outerBrush,
                topLeft = Offset(outerInset, outerInset),
                size = Size(size.width - 2f * outerInset, size.height - 2f * outerInset),
                cornerRadius = CornerRadius(
                    (radiusPx - outerInset).coerceAtLeast(0f),
                    (radiusPx - outerInset).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokePx),
            )
            drawRoundRect(
                brush = innerBrush,
                topLeft = Offset(innerInset, innerInset),
                size = Size(size.width - 2f * innerInset, size.height - 2f * innerInset),
                cornerRadius = CornerRadius(
                    (radiusPx - innerInset).coerceAtLeast(0f),
                    (radiusPx - innerInset).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokePx),
            )
        }
        drawContent()
    }
}

@Composable
private fun WarmStaticBlobBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    LazarusColors.WarmBackdropTop,
                    LazarusColors.WarmBackdropBottom,
                ),
            ),
        )
        val maxDim = maxOf(size.width, size.height)
        // Soft teal blob (top-left)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    LazarusColors.WarmBlobTeal.copy(alpha = 0.72f),
                    LazarusColors.WarmBlobTeal.copy(alpha = 0f),
                ),
                center = Offset(size.width * 0.16f, size.height * 0.25f),
                radius = maxDim * 0.55f,
            ),
            radius = maxDim * 0.55f,
            center = Offset(size.width * 0.16f, size.height * 0.25f),
        )
        // Warm cream blob (center-right)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    LazarusColors.WarmBlobCream.copy(alpha = 0.78f),
                    LazarusColors.WarmBlobCream.copy(alpha = 0f),
                ),
                center = Offset(size.width * 0.84f, size.height * 0.45f),
                radius = maxDim * 0.58f,
            ),
            radius = maxDim * 0.58f,
            center = Offset(size.width * 0.84f, size.height * 0.45f),
        )
        // Soft sage blob (bottom-center)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    LazarusColors.WarmBlobSage.copy(alpha = 0.65f),
                    LazarusColors.WarmBlobSage.copy(alpha = 0f),
                ),
                center = Offset(size.width * 0.50f, size.height * 0.92f),
                radius = maxDim * 0.50f,
            ),
            radius = maxDim * 0.50f,
            center = Offset(size.width * 0.50f, size.height * 0.92f),
        )
    }
}
