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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale

internal fun localeAccessibilityLabel(locale: SupportedLocale): String = when (locale) {
    SupportedLocale.EN_IN -> "English (EN)"
    SupportedLocale.HI_IN -> "Hindi (हिंदी)"
    SupportedLocale.KN_IN -> "Kannada (ಕನ್ನಡ)"
}

@Composable
fun LazarusTopBar(
    usbConnected: Boolean,
    modifier: Modifier = Modifier,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    LazarusGlassBar(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        blurRadius = 18.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LazarusColors.ClaySpeakButton)
                        .border(
                            width = 1.dp,
                            color = LazarusColors.ClayHighlight.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(12.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Lazarus",
                        tint = LazarusColors.SpeakLabel,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Lazarus",
                    color = LazarusColors.PrimaryText,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(LazarusColors.StatusLockedBg)
                        .border(1.dp, LazarusColors.MintBorder, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = if (usbConnected) Icons.Rounded.Usb else Icons.Rounded.WifiOff,
                        contentDescription = null,
                        tint = LazarusColors.StatusLockedText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (usbConnected) "USB Connected" else "Offline",
                        color = LazarusColors.StatusLockedText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onOpenDiagnostics != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(LazarusColors.SolidPanel)
                            .border(1.dp, LazarusColors.Border, CircleShape)
                            .semantics {
                                contentDescription = "Open diagnostics"
                                role = Role.Button
                            }
                            .clickable(role = Role.Button, onClick = onOpenDiagnostics),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = LazarusColors.PrimaryText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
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
            .clip(CircleShape)
            .background(LazarusColors.SolidPanel)
            .border(1.dp, LazarusColors.Border, CircleShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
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
            .clip(CircleShape)
            .background(if (selected) LazarusColors.ClaySpeakButton else Color.Transparent)
            .semantics {
                contentDescription = accessibilityLabel
                this.selected = selected
                role = Role.Tab
            }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) LazarusColors.SpeakLabel else LazarusColors.PrimaryText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}
