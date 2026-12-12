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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
 * Floating Liquid Glass panel (modeled on iOS 26 Liquid Glass optics) for the navigation
 * sidebar drawer, the sidebar toggle button, and the legacy rail.
 *
 * Optical stack (bottom -> top, all static, zero looping motion):
 * 1. Soft floating elevation shadow drawn before clipping.
 * 2. High-clarity backdrop:
 *    - API 31+ with a shared [hazeState]: real Haze GPU blur of whatever the parent registered
 *      as `hazeSource` (never the live camera view), with only a ~27% warm tint so the real
 *      colors underneath shine through.
 *    - API 31+ without a [hazeState]: blurs its own static warm-blob backdrop.
 *    - API 28-30: clean warm high-opacity cream fallback.
 * 3. Convex lens sheen: top crescent highlight + faint bottom caustic bounce, crystal-clear
 *    middle so the blur stays unobstructed.
 * 4. Fresnel rim: outer contrast hairline + inner luminous specular rim (bright top-left,
 *    refractive teal bounce bottom-right).
 *
 * [content] is drawn above everything so text stays crisp.
 */
@Composable
fun LazarusGlassSidebarSurface(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(34.dp),
    blurRadius: Dp = 20.dp,
    shadowElevation: Dp = 18.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val glassEnabled = remember { supportsRealGlassBlur() }
    val localHazeState = rememberHazeState()
    val clampedRadius = blurRadius.coerceIn(14.dp, 26.dp)
    val glassStyle = remember(clampedRadius) {
        HazeStyle(
            backgroundColor = Color.Transparent,
            tint = HazeTint(Color(0x46FFFDF9)),
            blurRadius = clampedRadius,
            noiseFactor = 0.015f,
            fallbackTint = HazeTint(Color(0xEBFFFBF2)),
        )
    }
    // Fades use White @ 0 (not Color.Transparent, which is black @ 0) to avoid grey banding.
    val lensSheenBrush = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.38f),
            0.15f to Color.White.copy(alpha = 0.06f),
            0.50f to Color.White.copy(alpha = 0f),
            0.86f to Color.White.copy(alpha = 0f),
            1f to Color.White.copy(alpha = 0.22f),
        )
    }
    val hairlineColor = remember { LazarusColors.ClayShadow.copy(alpha = 0.14f) }
    val fresnelRimBrush = remember {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.96f),
            0.32f to Color.White.copy(alpha = 0.30f),
            0.68f to LazarusColors.WarmBlobTeal.copy(alpha = 0.34f),
            1f to Color.White.copy(alpha = 0.78f),
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                clip = false,
                ambientColor = LazarusColors.ClayShadow.copy(alpha = 0.18f),
                spotColor = LazarusColors.ClayShadow.copy(alpha = 0.26f),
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
                // API 28-30: no RenderEffect blur, so a clean warm high-opacity cream panel.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color(0xF0FFFBF2)),
                )
            }
        }
        // Convex lens sheen + outer contrast hairline + inner Fresnel specular rim (static).
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(lensSheenBrush)
                .border(width = 0.75.dp, color = hairlineColor, shape = shape)
                .padding(0.75.dp)
                .border(width = 1.5.dp, brush = fresnelRimBrush, shape = shape),
        )
        content()
    }
}

/**
 * Puffy, pillowy matte-3D soft-clay card.
 *
 * - Opaque audited [containerColor] with `tonalElevation = 0.dp`, so WCAG AAA text contrast
 *   at the center of the card stays exact (shading only lives in the edge bands).
 * - Hue-matched shading derived from [containerColor] luminance: rose clay shades into deep
 *   berry-rose, teal clay into deep pine-teal, cream clay into warm oat-sand (never flat grey).
 * - Thick soft top/left pillow highlights, deep bottom/right clay cushion shadows, a glossy
 *   inner specular bevel, and a warm diffused outer drop shadow. No wireframe border by default.
 * - Squishy press-in ONLY when [pressed] or actively touched: spring scale to 0.95 (instant
 *   when reduced motion is enabled), shadow drops, and the pillow gradients invert.
 * - Disabled keeps a gentle matte soft-clay pillow instead of a flat rectangle.
 */
@Composable
fun LazarusClayCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LazarusColors.ClayCardDefault,
    contentColor: Color = LazarusColors.PrimaryText,
    cornerRadius: Dp = 26.dp,
    shape: RoundedCornerShape = RoundedCornerShape(cornerRadius),
    border: BorderStroke? = null,
    pressed: Boolean = false,
    enabled: Boolean = true,
    shadowElevation: Dp = 9.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val touchPressed by interactionSource.collectIsPressedAsState()
    val isPressed = enabled && (pressed || touchPressed)
    // Hue-matched shade (luminance-adaptive) for the warm diffused outer drop shadow.
    val deepClayShade = remember(containerColor) { deepClayShadeOf(containerColor) }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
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
        !enabled -> 2.dp
        isPressed -> 1.5.dp
        else -> shadowElevation
    }
    val resolvedShadow by animateDpAsState(
        targetValue = targetShadow,
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMedium),
        label = "ClayPressShadow",
    )

    // Warm diffused hue-matched drop shadow (deep clay shade instead of neutral black). The
    // Surface below keeps tonalElevation = 0.dp so the audited opaque fill stays exact.
    val clayModifier = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .shadow(
            elevation = resolvedShadow,
            shape = shape,
            clip = false,
            ambientColor = deepClayShade.copy(alpha = 0.34f),
            spotColor = deepClayShade.copy(alpha = 0.48f),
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
                    .clayPillowShading(
                        cornerRadius = cornerRadius,
                        containerColor = containerColor,
                        isPressed = isPressed,
                        enabled = enabled,
                    ),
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
                    .clayPillowShading(
                        cornerRadius = cornerRadius,
                        containerColor = containerColor,
                        isPressed = isPressed,
                        enabled = enabled,
                    ),
                content = content,
            )
        }
    }
}

/**
 * Puffy clay push-button built on [LazarusClayCard]. Borderless by default (the pillow
 * shading carries the edge); pass a non-transparent [borderColor] to opt into a 1.5.dp rim.
 * Disabled state uses opaque audited fills (`ClayCardDefault` / `SecondaryText`), never alpha
 * fading, and keeps a soft matte clay pillow.
 */
@Composable
fun LazarusClayButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = LazarusColors.ClaySpeakButton,
    contentColor: Color = LazarusColors.SpeakLabel,
    borderColor: Color = Color.Transparent,
    enabled: Boolean = true,
    pressed: Boolean = false,
    cornerRadius: Dp = 28.dp,
    minHeight: Dp = 60.dp,
    fontSize: TextUnit = 17.sp,
    contentDescription: String? = null,
) {
    val resolvedContainer = if (enabled) containerColor else LazarusColors.ClayCardDefault
    val resolvedContent = if (enabled) contentColor else LazarusColors.SecondaryText
    val resolvedBorder = if (enabled) borderColor else Color.Transparent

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
        border = if (resolvedBorder.alpha > 0f) BorderStroke(1.5.dp, resolvedBorder) else null,
        pressed = pressed,
        enabled = enabled,
        shadowElevation = if (enabled) 10.dp else 2.dp,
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

/** True for deep clay fills (e.g. `ClaySpeakButton` teal) that need white-based highlights. */
private fun isDarkClay(containerColor: Color): Boolean = containerColor.luminance() < 0.25f

/**
 * Hue-matched deep clay shade: rose -> deep berry-rose, teal -> deep pine-teal,
 * cream -> warm oat-sand. Never a muddy flat grey.
 */
private fun deepClayShadeOf(containerColor: Color): Color =
    lerp(containerColor, Color.Black, if (isDarkClay(containerColor)) 0.55f else 0.34f)

/**
 * Draws cached puffy clay pillow shading BEFORE child content so labels sit cleanly above it
 * on the opaque fill: soft top + left pillow highlight bands, deep bottom + right clay cushion
 * bands, and a glossy 2.dp inner specular bevel (inset 1.dp). Pressed inverts the pillow so it
 * squishes inward; disabled keeps a gentler matte pillow.
 */
private fun Modifier.clayPillowShading(
    cornerRadius: Dp,
    containerColor: Color,
    isPressed: Boolean,
    enabled: Boolean = true,
): Modifier = drawWithCache {
    val darkClay = isDarkClay(containerColor)
    val deepClayShade = deepClayShadeOf(containerColor)
    val clayGlow = if (darkClay) Color.White else LazarusColors.ClayHighlight

    val topTint: Color
    val leftTint: Color
    val bottomTint: Color
    val rightTint: Color
    val bevelStart: Color
    val bevelEnd: Color
    when {
        !enabled -> {
            topTint = clayGlow.copy(alpha = 0.35f)
            leftTint = clayGlow.copy(alpha = 0.20f)
            bottomTint = deepClayShade.copy(alpha = 0.16f)
            rightTint = deepClayShade.copy(alpha = 0.10f)
            bevelStart = clayGlow.copy(alpha = 0.50f)
            bevelEnd = deepClayShade.copy(alpha = 0.14f)
        }
        isPressed -> {
            topTint = deepClayShade.copy(alpha = 0.28f)
            leftTint = deepClayShade.copy(alpha = 0.14f)
            bottomTint = clayGlow.copy(alpha = 0.22f)
            rightTint = clayGlow.copy(alpha = 0.12f)
            bevelStart = deepClayShade.copy(alpha = 0.30f)
            bevelEnd = clayGlow.copy(alpha = 0.40f)
        }
        else -> {
            topTint = clayGlow.copy(alpha = if (darkClay) 0.22f else 0.62f)
            leftTint = clayGlow.copy(alpha = if (darkClay) 0.12f else 0.36f)
            bottomTint = deepClayShade.copy(alpha = if (darkClay) 0.52f else 0.32f)
            rightTint = deepClayShade.copy(alpha = if (darkClay) 0.30f else 0.20f)
            bevelStart = clayGlow.copy(alpha = if (darkClay) 0.38f else 0.88f)
            bevelEnd = deepClayShade.copy(alpha = if (darkClay) 0.45f else 0.28f)
        }
    }

    val w = size.width
    val h = size.height
    val topH = h * 0.30f
    val leftW = w * 0.18f
    val bottomH = h * 0.34f
    val rightW = w * 0.18f

    // Each tone fades to its own zero-alpha variant (not Color.Transparent) to avoid grey banding.
    val topBrush = Brush.verticalGradient(
        colors = listOf(topTint, topTint.copy(alpha = 0f)),
        startY = 0f,
        endY = topH,
    )
    val leftBrush = Brush.horizontalGradient(
        colors = listOf(leftTint, leftTint.copy(alpha = 0f)),
        startX = 0f,
        endX = leftW,
    )
    val bottomBrush = Brush.verticalGradient(
        colors = listOf(bottomTint.copy(alpha = 0f), bottomTint),
        startY = h - bottomH,
        endY = h,
    )
    val rightBrush = Brush.horizontalGradient(
        colors = listOf(rightTint.copy(alpha = 0f), rightTint),
        startX = w - rightW,
        endX = w,
    )
    val bevelBrush = Brush.linearGradient(
        0f to bevelStart,
        0.48f to bevelStart.copy(alpha = 0f),
        0.52f to bevelEnd.copy(alpha = 0f),
        1f to bevelEnd,
        start = Offset.Zero,
        end = Offset(w, h),
    )
    val strokePx = 2.dp.toPx()
    // Stroke outer edge sits 1.dp inside the card edge, so its centerline is inset 1.dp + stroke/2.
    val bevelInset = 1.dp.toPx() + strokePx / 2f
    val bevelRadius = (cornerRadius.toPx() - bevelInset).coerceAtLeast(0f)
    val canDraw = w > bevelInset * 2f && h > bevelInset * 2f

    onDrawWithContent {
        if (canDraw) {
            drawRect(brush = topBrush, topLeft = Offset.Zero, size = Size(w, topH))
            drawRect(brush = leftBrush, topLeft = Offset.Zero, size = Size(leftW, h))
            drawRect(brush = bottomBrush, topLeft = Offset(0f, h - bottomH), size = Size(w, bottomH))
            drawRect(brush = rightBrush, topLeft = Offset(w - rightW, 0f), size = Size(rightW, h))
            drawRoundRect(
                brush = bevelBrush,
                topLeft = Offset(bevelInset, bevelInset),
                size = Size(w - 2f * bevelInset, h - 2f * bevelInset),
                cornerRadius = CornerRadius(bevelRadius, bevelRadius),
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
