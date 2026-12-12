package com.lazarus.app.ui.components

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * iPhone-grade frosted glass panel for the navigation sidebar rail / drawer.
 *
 * - API 31+ with a shared [hazeState]: real Haze GPU blur of whatever the parent registered
 *   as `hazeSource` (never the live camera view).
 * - API 31+ without a [hazeState]: blurs its own static warm-blob backdrop so it always
 *   renders real glass.
 * - API 28-30: clean warm frosted cream fallback.
 *
 * A luminous vertical specular sheen and a crisp diagonal highlight edge sit on top of
 * the glass; [content] is drawn above both so text stays crisp.
 */
@Composable
fun LazarusGlassSidebarSurface(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
    blurRadius: Dp = 24.dp,
    shadowElevation: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val glassEnabled = remember { supportsRealGlassBlur() }
    val localHazeState = rememberHazeState()
    val clampedRadius = blurRadius.coerceIn(16.dp, 28.dp)
    val glassStyle = remember(clampedRadius) {
        HazeStyle(
            backgroundColor = LazarusColors.SolidPanel,
            tint = HazeTint(Color(0xB8FFFBF2)),
            blurRadius = clampedRadius,
            noiseFactor = 0.03f,
            fallbackTint = HazeTint(Color(0xF2FFFBF2)),
        )
    }
    val specularBrush = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.42f),
            0.5f to Color.White.copy(alpha = 0.06f),
            1f to LazarusColors.WarmBlobCream.copy(alpha = 0.14f),
        )
    }
    val edgeBrush = remember {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.88f),
            0.5f to Color.White.copy(alpha = 0.30f),
            1f to LazarusColors.ClayShadow.copy(alpha = 0.18f),
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                clip = false,
                ambientColor = LazarusColors.ClayShadow.copy(alpha = 0.35f),
                spotColor = LazarusColors.ClayShadow.copy(alpha = 0.40f),
            )
            .clip(shape),
    ) {
        when {
            glassEnabled && hazeState != null -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .hazeEffect(state = hazeState, style = glassStyle),
                )
            }
            glassEnabled -> {
                WarmStaticBlobBackdrop(
                    modifier = Modifier
                        .matchParentSize()
                        .hazeSource(state = localHazeState),
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .hazeEffect(state = localHazeState, style = glassStyle),
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color(0xF5FFFBF2)),
                )
            }
        }
        // Luminous specular sheen + crisp highlight edge (static, no animation).
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(specularBrush)
                .border(width = 1.25.dp, brush = edgeBrush, shape = shape),
        )
        content()
    }
}

/**
 * Chunky tactile soft-clay card with warm ambient elevation, lush dual bevel rims
 * (`ClayHighlight` top-left sheen + `ClayShadow` bottom-right cushion), zero tonal
 * elevation (preserving audited WCAG AAA contrast pairs on the opaque fill), and a
 * spring press-in ONLY when [pressed] or actively touched (instant when reduced motion
 * is enabled). Pressing inverts the bevel so it reads as pushing into soft clay.
 */
@Composable
fun LazarusClayCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LazarusColors.ClayCardDefault,
    contentColor: Color = LazarusColors.PrimaryText,
    cornerRadius: Dp = 22.dp,
    shape: RoundedCornerShape = RoundedCornerShape(cornerRadius),
    border: BorderStroke? = BorderStroke(1.dp, LazarusColors.Border),
    pressed: Boolean = false,
    enabled: Boolean = true,
    shadowElevation: Dp = 6.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val touchPressed by interactionSource.collectIsPressedAsState()
    val isPressed = enabled && (pressed || touchPressed)

    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.95f else 1f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.55f,
                stiffness = Spring.StiffnessMediumLow,
            )
        },
        label = "ClayPressScale",
    )

    val targetShadow = when {
        !enabled -> 0.dp
        isPressed -> 1.5.dp
        else -> shadowElevation
    }
    val resolvedShadow by animateDpAsState(
        targetValue = targetShadow,
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMedium),
        label = "ClayPressShadow",
    )

    // Warm-tinted soft clay shadow (ClayShadow instead of neutral black). The Surface below
    // keeps tonalElevation = 0.dp so the audited opaque fill stays exact.
    val clayModifier = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .shadow(
            elevation = resolvedShadow,
            shape = shape,
            clip = false,
            ambientColor = LazarusColors.ClayShadow.copy(alpha = 0.30f),
            spotColor = LazarusColors.ClayShadow.copy(alpha = 0.38f),
        )

    if (onClick != null) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactionSource,
            modifier = clayModifier,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .clayBevelRims(cornerRadius = cornerRadius, isPressed = isPressed, enabled = enabled),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = clayModifier,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .clayBevelRims(cornerRadius = cornerRadius, isPressed = isPressed, enabled = enabled),
                content = content,
            )
        }
    }
}

/**
 * Chunky clay push-button built on [LazarusClayCard]. Disabled state uses opaque
 * audited fills (`ClayCardDefault` / `SecondaryText` / `Border`), never alpha fading.
 */
@Composable
fun LazarusClayButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = LazarusColors.ClaySpeakButton,
    contentColor: Color = LazarusColors.SpeakLabel,
    borderColor: Color = LazarusColors.FocusRing,
    enabled: Boolean = true,
    pressed: Boolean = false,
    cornerRadius: Dp = 22.dp,
    minHeight: Dp = 56.dp,
    fontSize: TextUnit = 16.sp,
    contentDescription: String? = null,
) {
    val resolvedContainer = if (enabled) containerColor else LazarusColors.ClayCardDefault
    val resolvedContent = if (enabled) contentColor else LazarusColors.SecondaryText
    val resolvedBorder = if (enabled) {
        BorderStroke(1.5.dp, borderColor)
    } else {
        BorderStroke(1.dp, LazarusColors.Border)
    }

    LazarusClayCard(
        modifier = modifier
            .heightIn(min = minHeight)
            .semantics {
                if (contentDescription != null) this.contentDescription = contentDescription
                role = Role.Button
            },
        containerColor = resolvedContainer,
        contentColor = resolvedContent,
        cornerRadius = cornerRadius,
        shape = RoundedCornerShape(cornerRadius),
        border = resolvedBorder,
        pressed = pressed,
        enabled = enabled,
        shadowElevation = 6.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 22.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedContent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = text,
                color = resolvedContent,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Draws cached Option A clay bevels (outer 2dp rim, inner 2dp cushion rim, 8dp top sheen,
 * 8dp bottom shade) BEFORE child content so labels stay crisp on the opaque fill.
 * Pressed inverts the light direction; disabled is flatter and subtler.
 */
private fun Modifier.clayBevelRims(
    cornerRadius: Dp,
    isPressed: Boolean,
    enabled: Boolean = true,
): Modifier = drawWithCache {
    val topTone: Color
    val bottomTone: Color
    val topSheen: Color
    val bottomShade: Color
    when {
        !enabled -> {
            topTone = LazarusColors.ClayHighlight.copy(alpha = 0.40f)
            bottomTone = LazarusColors.ClayShadow.copy(alpha = 0.10f)
            topSheen = LazarusColors.ClayHighlight.copy(alpha = 0.12f)
            bottomShade = LazarusColors.ClayShadow.copy(alpha = 0.05f)
        }
        isPressed -> {
            topTone = LazarusColors.ClayShadow.copy(alpha = 0.22f)
            bottomTone = LazarusColors.ClayHighlight.copy(alpha = 0.35f)
            topSheen = LazarusColors.ClayShadow.copy(alpha = 0.10f)
            bottomShade = LazarusColors.ClayHighlight.copy(alpha = 0.18f)
        }
        else -> {
            topTone = LazarusColors.ClayHighlight.copy(alpha = 0.72f)
            bottomTone = LazarusColors.ClayShadow.copy(alpha = 0.24f)
            topSheen = LazarusColors.ClayHighlight.copy(alpha = 0.30f)
            bottomShade = LazarusColors.ClayShadow.copy(alpha = 0.14f)
        }
    }

    val w = size.width
    val h = size.height
    val diagonalEnd = Offset(w, h)
    // Fade each tone to its own zero-alpha variant (not Color.Transparent) to avoid grey banding.
    val outerBrush = Brush.linearGradient(
        0f to topTone,
        0.55f to topTone.copy(alpha = 0f),
        1f to topTone.copy(alpha = 0f),
        start = Offset.Zero,
        end = diagonalEnd,
    )
    val innerBrush = Brush.linearGradient(
        0f to bottomTone.copy(alpha = 0f),
        0.45f to bottomTone.copy(alpha = 0f),
        1f to bottomTone,
        start = Offset.Zero,
        end = diagonalEnd,
    )
    val sheenPx = minOf(8.dp.toPx(), h / 3f)
    val topSheenBrush = Brush.verticalGradient(
        colors = listOf(topSheen, topSheen.copy(alpha = 0f)),
        startY = 0f,
        endY = sheenPx,
    )
    val bottomShadeBrush = Brush.verticalGradient(
        colors = listOf(bottomShade.copy(alpha = 0f), bottomShade),
        startY = h - sheenPx,
        endY = h,
    )
    val strokePx = 2.dp.toPx()
    val outerInset = strokePx / 2f
    val innerInset = strokePx + strokePx / 2f
    val radiusPx = cornerRadius.toPx()

    onDrawWithContent {
        if (w > innerInset * 2f && h > innerInset * 2f && sheenPx > 0f) {
            drawRect(
                brush = topSheenBrush,
                topLeft = Offset.Zero,
                size = Size(w, sheenPx),
            )
            drawRect(
                brush = bottomShadeBrush,
                topLeft = Offset(0f, h - sheenPx),
                size = Size(w, sheenPx),
            )
            drawRoundRect(
                brush = outerBrush,
                topLeft = Offset(outerInset, outerInset),
                size = Size(w - 2f * outerInset, h - 2f * outerInset),
                cornerRadius = CornerRadius(
                    (radiusPx - outerInset).coerceAtLeast(0f),
                    (radiusPx - outerInset).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokePx),
            )
            drawRoundRect(
                brush = innerBrush,
                topLeft = Offset(innerInset, innerInset),
                size = Size(w - 2f * innerInset, h - 2f * innerInset),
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

/**
 * Static (non-animated) warm linen backdrop with soft decorative teal/cream/sage blobs.
 * Internal so calibration/sidebar surfaces in this package can reuse it.
 */
@Composable
internal fun WarmStaticBlobBackdrop(modifier: Modifier = Modifier) {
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
