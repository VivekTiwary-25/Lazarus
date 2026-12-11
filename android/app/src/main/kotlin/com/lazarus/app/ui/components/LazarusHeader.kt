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
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LazarusColors.Navy),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Lazarus",
                    tint = LazarusColors.Teal,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Lazarus",
                color = LazarusColors.Navy,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(LazarusColors.SoftMint)
                    .border(1.dp, LazarusColors.MintBorder, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = null,
                    tint = LazarusColors.TealDeep,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (usbConnected) "USB Connected" else "Offline",
                    color = LazarusColors.TealDeep,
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
                        .background(LazarusColors.SoftMint)
                        .border(1.dp, LazarusColors.MintBorder, CircleShape)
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
                        tint = LazarusColors.TealDeep,
                        modifier = Modifier.size(20.dp),
                    )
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFE8EEF5))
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

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) LazarusColors.CardWhite else Color.Transparent)
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) LazarusColors.Navy else LazarusColors.MutedText,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
            .background(LazarusColors.CardWhite)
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
            .background(if (selected) LazarusColors.Navy else Color.Transparent)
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
            color = if (selected) Color.White else LazarusColors.MutedText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}
