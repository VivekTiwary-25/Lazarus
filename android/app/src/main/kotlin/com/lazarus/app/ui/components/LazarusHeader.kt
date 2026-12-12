package com.lazarus.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale
import dev.chrisbanes.haze.HazeState

internal fun localeAccessibilityLabel(locale: SupportedLocale): String = when (locale) {
    SupportedLocale.EN_IN -> "English (EN)"
    SupportedLocale.HI_IN -> "Hindi (हिंदी)"
    SupportedLocale.KN_IN -> "Kannada (ಕನ್ನಡ)"
}

/**
 * Tactile deep-teal clay squircle carrying the Lazarus `GraphicEq` mark.
 * Shared by [LazarusTopBar] and the expanded navigation drawer. Decorative only
 * (callers place the "Lazarus" wordmark next to it), so it has no content description.
 */
@Composable
internal fun LazarusLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    cornerRadius: Dp = 14.dp,
    iconSize: Dp = 24.dp,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 4.dp,
                shape = shape,
                clip = false,
                ambientColor = LazarusColors.ClayShadow.copy(alpha = 0.30f),
                spotColor = LazarusColors.ClayShadow.copy(alpha = 0.38f),
            )
            .clip(shape)
            .background(LazarusColors.ClaySpeakButton)
            .drawWithCache {
                val sheenHeight = this.size.height * 0.45f
                val sheen = Brush.verticalGradient(
                    colors = listOf(
                        LazarusColors.ClayHighlight.copy(alpha = 0.26f),
                        LazarusColors.ClayHighlight.copy(alpha = 0f),
                    ),
                    startY = 0f,
                    endY = sheenHeight,
                )
                val shade = Brush.verticalGradient(
                    colors = listOf(
                        LazarusColors.ClayShadow.copy(alpha = 0f),
                        LazarusColors.ClayShadow.copy(alpha = 0.28f),
                    ),
                    startY = this.size.height * 0.6f,
                    endY = this.size.height,
                )
                onDrawWithContent {
                    drawRect(brush = sheen, size = Size(this.size.width, sheenHeight))
                    drawRect(brush = shade)
                    drawContent()
                }
            }
            .border(
                width = 1.25.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        LazarusColors.ClayHighlight.copy(alpha = 0.55f),
                        LazarusColors.ClayHighlight.copy(alpha = 0.08f),
                        LazarusColors.ClayShadow.copy(alpha = 0.30f),
                    ),
                ),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = LazarusColors.SpeakLabel,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Patient-facing brand header, top-left only: an optional compact Liquid Glass sidebar toggle
 * ([LazarusSidebarToggleButton], shown when [onOpenSidebar] is non-null), then the Lazarus clay
 * logo mark + "Lazarus" wordmark. Nothing on the right — no status chip or diagnostics gear
 * (those live in Settings now).
 *
 * [usbConnected] and [onOpenDiagnostics] are kept (with defaults) purely for call-site
 * backward compatibility and are intentionally not rendered. [hazeState] is the shared
 * backdrop the toggle button blurs on Android 12+ (it blurs its own static backdrop when null).
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun LazarusTopBar(
    usbConnected: Boolean = false,
    modifier: Modifier = Modifier,
    onOpenDiagnostics: (() -> Unit)? = null,
    onOpenSidebar: (() -> Unit)? = null,
    hazeState: HazeState? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        if (onOpenSidebar != null) {
            LazarusSidebarToggleButton(onClick = onOpenSidebar, hazeState = hazeState)
            Spacer(Modifier.width(10.dp))
        }
        // Brand heading is merged separately so the toggle button keeps its own button semantics.
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazarusLogoMark(size = 42.dp, cornerRadius = 14.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Lazarus",
                color = LazarusColors.PrimaryText,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ModeTabRow(
    activeMode: LazarusMode,
    onSelectMode: (LazarusMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazarusGlassBar(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        blurRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ModePill(
                label = "Emergency",
                selected = activeMode == LazarusMode.EMERGENCY_MENU,
                onClick = { onSelectMode(LazarusMode.EMERGENCY_MENU) },
                modifier = Modifier.weight(1f),
            )
            ModePill(
                label = "Word Mode",
                selected = activeMode == LazarusMode.WORD_MODE,
                onClick = { onSelectMode(LazarusMode.WORD_MODE) },
                modifier = Modifier.weight(1f),
            )
            ModePill(
                label = "Recorder",
                selected = activeMode == LazarusMode.RECORDER_MODE,
                onClick = { onSelectMode(LazarusMode.RECORDER_MODE) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(pillShape)
            .background(if (selected) LazarusColors.SolidPanel else Color.Transparent)
            .then(
                if (selected) {
                    Modifier.border(1.5.dp, LazarusColors.FocusRing, pillShape)
                } else {
                    Modifier
                },
            )
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) LazarusColors.PrimaryText else LazarusColors.SecondaryText,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun LocaleSelectorPill(
    selected: SupportedLocale,
    onSelect: (SupportedLocale) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .shadow(
                elevation = 3.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = LazarusColors.ClayShadow.copy(alpha = 0.28f),
                spotColor = LazarusColors.ClayShadow.copy(alpha = 0.32f),
            )
            .clip(CircleShape)
            .background(LazarusColors.ClayCardDefault)
            .border(
                width = 1.25.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        LazarusColors.ClayHighlight.copy(alpha = 0.85f),
                        LazarusColors.Border,
                    ),
                ),
                shape = CircleShape,
            )
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        LocaleChip(
            label = "EN",
            accessibilityLabel = localeAccessibilityLabel(SupportedLocale.EN_IN),
            selected = selected == SupportedLocale.EN_IN,
        ) { onSelect(SupportedLocale.EN_IN) }
        LocaleChip(
            label = "हिंदी",
            accessibilityLabel = localeAccessibilityLabel(SupportedLocale.HI_IN),
            selected = selected == SupportedLocale.HI_IN,
        ) { onSelect(SupportedLocale.HI_IN) }
        LocaleChip(
            label = "ಕನ್ನಡ",
            accessibilityLabel = localeAccessibilityLabel(SupportedLocale.KN_IN),
            selected = selected == SupportedLocale.KN_IN,
        ) { onSelect(SupportedLocale.KN_IN) }
    }
}

@Composable
private fun LocaleChip(
    label: String,
    accessibilityLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .then(
                if (selected) {
                    Modifier.shadow(
                        elevation = 2.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = LazarusColors.ClayShadow.copy(alpha = 0.30f),
                        spotColor = LazarusColors.ClayShadow.copy(alpha = 0.36f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(CircleShape)
            .background(if (selected) LazarusColors.ClaySpeakButton else LazarusColors.SolidPanel)
            .then(
                if (selected) {
                    Modifier.drawWithCache {
                        val sheenHeight = size.height * 0.5f
                        val sheen = Brush.verticalGradient(
                            colors = listOf(
                                LazarusColors.ClayHighlight.copy(alpha = 0.22f),
                                LazarusColors.ClayHighlight.copy(alpha = 0f),
                            ),
                            startY = 0f,
                            endY = sheenHeight,
                        )
                        onDrawWithContent {
                            drawRect(brush = sheen, size = Size(size.width, sheenHeight))
                            drawContent()
                        }
                    }
                } else {
                    Modifier.border(1.dp, LazarusColors.Border, CircleShape)
                },
            )
            .semantics {
                contentDescription = accessibilityLabel
                this.selected = selected
                role = Role.Tab
            }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) LazarusColors.SpeakLabel else LazarusColors.PrimaryText,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}
