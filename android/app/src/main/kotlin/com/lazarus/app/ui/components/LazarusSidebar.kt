package com.lazarus.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import dev.chrisbanes.haze.HazeState

/** Top-level patient/caregiver destinations reachable from the Lazarus sidebar. */
enum class AppDestination(val title: String, val subtitle: String) {
    WORD_MODE("Word Mode", "Lip reading & gaze"),
    EMERGENCY("Emergency", "Instant spoken phrases"),
    ANALYTICS("Analytics", "Telemetry & learning"),
    SETTINGS("Settings", "Caregiver setup"),
}

private val AppDestination.icon: ImageVector
    get() = when (this) {
        AppDestination.WORD_MODE -> Icons.Rounded.RecordVoiceOver
        AppDestination.EMERGENCY -> Icons.Rounded.Emergency
        AppDestination.ANALYTICS -> Icons.Rounded.Insights
        AppDestination.SETTINGS -> Icons.Rounded.Settings
    }

/** Active-state palette: rose clay for Emergency, deep teal clay for everything else. */
private data class ActiveNavColors(
    val container: Color,
    val content: Color,
    val indicator: Color,
    val border: Color,
)

private fun activeColorsFor(destination: AppDestination): ActiveNavColors =
    if (destination == AppDestination.EMERGENCY) {
        ActiveNavColors(
            container = LazarusColors.SosContainer,
            content = LazarusColors.SosText,
            indicator = LazarusColors.SosText,
            border = LazarusColors.SoftRedBorder,
        )
    } else {
        ActiveNavColors(
            container = LazarusColors.ClaySpeakButton,
            content = LazarusColors.SpeakLabel,
            indicator = LazarusColors.FocusRing,
            border = LazarusColors.FocusRing,
        )
    }

/**
 * Compact 46.dp floating Liquid Glass squircle that opens the navigation sidebar.
 * Lives inside [LazarusTopBar] next to the Lazarus logo, so the collapsed home screen spends
 * zero width on a permanent rail. Static — no idle animation.
 */
@Composable
fun LazarusSidebarToggleButton(
    onClick: () -> Unit,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    LazarusGlassSidebarSurface(
        hazeState = hazeState,
        modifier = modifier.size(46.dp),
        shape = shape,
        blurRadius = 16.dp,
        shadowElevation = 6.dp,
    ) {
        // Clickable lives inside the clipped glass so the ripple follows the squircle.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Expand navigation sidebar"
                    role = Role.Button
                }
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            SidebarLeftGlyph(color = LazarusColors.PrimaryText)
        }
    }
}

/**
 * Minimal "sidebar.left"-style glyph: rounded window outline, left pane divider, and two
 * short nav dashes inside the left pane. Decorative (the parent carries the description).
 */
@Composable
private fun SidebarLeftGlyph(color: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val strokePx = 1.8.dp.toPx()
        val half = strokePx / 2f
        val frameHeight = 17.dp.toPx()
        val top = (size.height - frameHeight) / 2f + half
        val bottom = top + frameHeight - strokePx
        val left = half
        val right = size.width - half
        val corner = 4.5.dp.toPx()

        drawRoundRect(
            color = color,
            topLeft = Offset(left, top),
            size = Size(right - left, bottom - top),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = strokePx),
        )
        // Left pane divider.
        val dividerX = 8.4.dp.toPx()
        drawLine(
            color = color,
            start = Offset(dividerX, top),
            end = Offset(dividerX, bottom),
            strokeWidth = strokePx,
        )
        // Two tiny nav dashes in the left pane.
        val dashStart = 3.6.dp.toPx()
        val dashEnd = 5.5.dp.toPx()
        val firstDashY = top + 3.8.dp.toPx()
        val secondDashY = firstDashY + 3.2.dp.toPx()
        listOf(firstDashY, secondDashY).forEach { y ->
            drawLine(
                color = color,
                start = Offset(dashStart, y),
                end = Offset(dashEnd, y),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Legacy collapsed slim frosted-glass navigation rail (60.dp). Kept compiling for backward
 * compatibility; the home screen now uses [LazarusSidebarToggleButton] inside [LazarusTopBar]
 * plus [LazarusSidebarDrawerOverlay] instead of a permanent rail. Static — no idle animation.
 */
@Composable
fun LazarusSidebarRail(
    activeDestination: AppDestination,
    onSelectDestination: (AppDestination) -> Unit,
    onExpand: () -> Unit,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
) {
    LazarusGlassSidebarSurface(
        hazeState = hazeState,
        modifier = modifier
            .fillMaxHeight()
            .width(60.dp),
        shape = RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp),
        blurRadius = 22.dp,
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(LazarusColors.SolidPanel)
                    .border(1.dp, LazarusColors.Border, CircleShape)
                    .semantics {
                        contentDescription = "Expand navigation sidebar"
                        role = Role.Button
                    }
                    .clickable(role = Role.Button, onClick = onExpand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = LazarusColors.PrimaryText,
                    modifier = Modifier.size(26.dp),
                )
            }

            Box(
                modifier = Modifier
                    .padding(vertical = 2.dp)
                    .width(28.dp)
                    .height(1.dp)
                    .background(LazarusColors.Border),
            )

            AppDestination.entries.forEach { destination ->
                RailItem(
                    destination = destination,
                    active = destination == activeDestination,
                    onClick = { onSelectDestination(destination) },
                )
            }
        }
    }
}

@Composable
private fun RailItem(
    destination: AppDestination,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = activeColorsFor(destination)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            // Thin left indicator bar so the active tab is unmistakable at a glance.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(4.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(colors.indicator),
            )
            LazarusClayCard(
                onClick = onClick,
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = destination.title
                        selected = true
                        role = Role.Tab
                    },
                containerColor = colors.container,
                contentColor = colors.content,
                cornerRadius = 16.dp,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.5.dp, colors.border),
                shadowElevation = 4.dp,
            ) {
                Icon(
                    imageVector = destination.icon,
                    contentDescription = null,
                    tint = colors.content,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(24.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .semantics {
                        contentDescription = destination.title
                        selected = false
                        role = Role.Tab
                    }
                    .clickable(role = Role.Tab, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = destination.icon,
                    contentDescription = null,
                    tint = LazarusColors.SecondaryText,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * Floating Liquid Glass navigation sidebar (276.dp inset sheet, 34.dp corners) over an
 * ultra-light airy scrim, so the app stays luminous right behind the glass.
 * Slides/fades in on open; instant when the system reduced-motion setting is on.
 * Tap-only: tapping a row selects + dismisses, tapping the scrim or Back dismisses.
 */
@Composable
fun LazarusSidebarDrawerOverlay(
    expanded: Boolean,
    activeDestination: AppDestination,
    onSelectDestination: (AppDestination) -> Unit,
    onDismiss: () -> Unit,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotionEnabled()

    BackHandler(enabled = expanded, onBack = onDismiss)

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(220)),
            exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(180)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LazarusColors.PrimaryText.copy(alpha = 0.12f))
                    .semantics { contentDescription = "Close navigation sidebar" }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            modifier = Modifier.fillMaxHeight(),
            enter = if (reducedMotion) {
                EnterTransition.None
            } else {
                slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { fullWidth -> -fullWidth } +
                    fadeIn(tween(220))
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { fullWidth -> -fullWidth } +
                    fadeOut(tween(180))
            },
        ) {
            LazarusGlassSidebarSurface(
                hazeState = hazeState,
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(start = 12.dp, top = 8.dp, bottom = 12.dp)
                    .width(276.dp)
                    // Swallow taps on empty panel area so they don't fall through to the scrim.
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(34.dp),
                blurRadius = 22.dp,
                shadowElevation = 20.dp,
            ) {
                DrawerContent(
                    activeDestination = activeDestination,
                    onSelectDestination = onSelectDestination,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun DrawerContent(
    activeDestination: AppDestination,
    onSelectDestination: (AppDestination) -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazarusLogoMark(size = 38.dp, cornerRadius = 12.dp, iconSize = 21.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Lazarus",
                color = LazarusColors.PrimaryText,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            GlassCollapseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(14.dp))
        // Delicate glass divider.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.45f)),
        )
        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                // Inner padding keeps the active pill's soft shadow inside the scroll viewport.
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppDestination.entries.forEach { destination ->
                GlassNavPill(
                    destination = destination,
                    active = destination == activeDestination,
                    onClick = {
                        onSelectDestination(destination)
                        onDismiss()
                    },
                )
            }
        }

        Text(
            text = "On-device · Tap-only",
            color = LazarusColors.SecondaryText,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, start = 8.dp),
        )
    }
}

/** 40.dp circular translucent glass collapse button with a crisp white rim. */
@Composable
private fun GlassCollapseButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.45f))
            .border(1.dp, Color.White.copy(alpha = 0.90f), CircleShape)
            .semantics {
                contentDescription = "Collapse navigation sidebar"
                role = Role.Button
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.ChevronLeft,
            contentDescription = null,
            tint = LazarusColors.PrimaryText,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * Airy translucent Liquid Glass navigation pill.
 * - Unselected: White @ 0.34 glass with a White @ 0.62 specular hairline, translucent icon disc.
 * - Active: vibrant tinted pill (deep teal for Word Mode / Analytics / Settings, rose for
 *   Emergency) with a glossy top-left highlight edge and a soft hue-matched shadow.
 */
@Composable
private fun GlassNavPill(
    destination: AppDestination,
    active: Boolean,
    onClick: () -> Unit,
) {
    val isEmergency = destination == AppDestination.EMERGENCY
    val pillShape = RoundedCornerShape(22.dp)

    val container: Color
    val titleColor: Color
    val subtitleColor: Color
    val discColor: Color
    val iconTint: Color
    val shadowTint: Color
    when {
        active && isEmergency -> {
            container = LazarusColors.SosContainer.copy(alpha = 0.94f)
            titleColor = LazarusColors.SosText
            subtitleColor = LazarusColors.SosText
            discColor = LazarusColors.SosText.copy(alpha = 0.10f)
            iconTint = LazarusColors.SosText
            shadowTint = LazarusColors.SosText
        }
        active -> {
            container = LazarusColors.ClaySpeakButton.copy(alpha = 0.90f)
            titleColor = LazarusColors.SpeakLabel
            subtitleColor = LazarusColors.SpeakLabel
            discColor = Color.White.copy(alpha = 0.16f)
            iconTint = LazarusColors.SpeakLabel
            shadowTint = LazarusColors.ClaySpeakButton
        }
        else -> {
            container = Color.White.copy(alpha = 0.34f)
            titleColor = LazarusColors.PrimaryText
            subtitleColor = LazarusColors.SecondaryText
            discColor = Color.White.copy(alpha = 0.68f)
            iconTint = LazarusColors.PrimaryText
            shadowTint = Color.Transparent
        }
    }
    val borderBrush = remember(active) {
        if (active) {
            // Glossy top-left highlight fading out toward the bottom-right.
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.38f),
                0.55f to Color.White.copy(alpha = 0.06f),
                1f to Color.White.copy(alpha = 0f),
            )
        } else {
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.62f)),
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(
                if (active) {
                    Modifier.shadow(
                        elevation = 8.dp,
                        shape = pillShape,
                        clip = false,
                        ambientColor = shadowTint.copy(alpha = 0.24f),
                        spotColor = shadowTint.copy(alpha = 0.32f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(pillShape)
            .background(container)
            .border(width = 1.dp, brush = borderBrush, shape = pillShape)
            .semantics(mergeDescendants = true) { selected = active }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(discColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = destination.icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = destination.title,
                    color = titleColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = destination.subtitle,
                    color = subtitleColor,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
