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
import androidx.compose.ui.graphics.Color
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
 * Collapsed slim frosted-glass navigation rail (60.dp). Static — no idle animation.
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
 * Expanded frosted-glass navigation drawer (248.dp) over a warm dismiss scrim.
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
                    .background(LazarusColors.PrimaryText.copy(alpha = 0.22f))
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
                slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { fullWidth -> -fullWidth } +
                    fadeIn(tween(200))
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { fullWidth -> -fullWidth } +
                    fadeOut(tween(160))
            },
        ) {
            LazarusGlassSidebarSurface(
                hazeState = hazeState,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(248.dp)
                    // Swallow taps on empty panel area so they don't fall through to the scrim.
                    .pointerInput(Unit) { detectTapGestures { } },
                blurRadius = 26.dp,
                shadowElevation = 16.dp,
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
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazarusLogoMark(size = 40.dp, cornerRadius = 13.dp, iconSize = 22.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Lazarus",
                color = LazarusColors.PrimaryText,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(LazarusColors.SolidPanel)
                    .border(1.dp, LazarusColors.Border, CircleShape)
                    .semantics {
                        contentDescription = "Collapse navigation sidebar"
                        role = Role.Button
                    }
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = null,
                    tint = LazarusColors.PrimaryText,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppDestination.entries.forEach { destination ->
                DrawerRow(
                    destination = destination,
                    active = destination == activeDestination,
                    onClick = {
                        onSelectDestination(destination)
                        onDismiss()
                    },
                )
            }
            // Room for the clay shadow of the last row inside the scroll viewport.
            Spacer(Modifier.height(4.dp))
        }

        Text(
            text = "On-device · Tap-only menu",
            color = LazarusColors.SecondaryText,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, start = 4.dp),
        )
    }
}

@Composable
private fun DrawerRow(
    destination: AppDestination,
    active: Boolean,
    onClick: () -> Unit,
) {
    val isEmergency = destination == AppDestination.EMERGENCY
    val activeColors = activeColorsFor(destination)

    val rowContainer = when {
        active && isEmergency -> LazarusColors.SosContainer
        active -> LazarusColors.ClayCardTop1
        else -> LazarusColors.ClayCardDefault
    }
    val titleColor = if (active && isEmergency) LazarusColors.SosText else LazarusColors.PrimaryText
    val subtitleColor = if (active && isEmergency) LazarusColors.SosText else LazarusColors.SecondaryText
    val badgeContainer = if (active) {
        if (isEmergency) LazarusColors.SosText else LazarusColors.ClaySpeakButton
    } else {
        LazarusColors.SolidPanel
    }
    val badgeIcon = if (active) {
        if (isEmergency) LazarusColors.SosContainer else LazarusColors.SpeakLabel
    } else {
        LazarusColors.PrimaryText
    }
    val rowBorder = if (active) {
        BorderStroke(2.dp, activeColors.indicator)
    } else {
        BorderStroke(1.dp, LazarusColors.Border)
    }

    LazarusClayCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .semantics { selected = active },
        containerColor = rowContainer,
        contentColor = titleColor,
        cornerRadius = 20.dp,
        shape = RoundedCornerShape(20.dp),
        border = rowBorder,
        shadowElevation = if (active) 5.dp else 3.dp,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(badgeContainer)
                    .then(
                        if (active) Modifier else Modifier.border(1.dp, LazarusColors.Border, RoundedCornerShape(14.dp)),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = destination.icon,
                    contentDescription = null,
                    tint = badgeIcon,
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
