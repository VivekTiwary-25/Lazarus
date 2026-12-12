package com.lazarus.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.speech.OfflineTtsStatus
import com.lazarus.app.ui.components.DemoDiagnosticsUiState
import com.lazarus.app.ui.components.GAZE_PRACTICE_BUTTON_LABEL
import com.lazarus.app.ui.components.LazarusClayCard
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.app.ui.components.engineModeChipLabel
import com.lazarus.app.ui.components.enrollButtonLabel
import com.lazarus.app.ui.components.localeAccessibilityLabel
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode

/**
 * Caregiver Setup & Tools tab (Option A "Warm Linen & Calm Teal").
 *
 * Everything on this screen is setup for the caregiver / clinician — the patient never needs it
 * during communication. Language choice is limited to the three offline voices actually built
 * (EN / HI / KN). Static layout only: no idle looping animation.
 */
@Composable
fun SettingsScreen(
    activeLocale: SupportedLocale,
    ttsStatus: OfflineTtsStatus,
    diagnosticsState: DemoDiagnosticsUiState,
    onLocaleSelected: (SupportedLocale) -> Unit,
    onOpenRecorder: () -> Unit,
    onEnrollClips: () -> Unit,
    onRecalibrateGaze: () -> Unit,
    onOpenGazePractice: () -> Unit,
    onEngineModeSelected: (VsrEngineMode) -> Unit,
    onVocabPresetSelected: (VocabPreset) -> Unit,
    onClearSentence: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CaregiverHeaderBanner()

        // --- Section 1: Voice & Language (EN / HI / KN only) ---
        SettingsSection(
            title = "Spoken Language",
            subtitle = "Offline voices built for English, Hindi, and Kannada only",
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LANGUAGE_OPTIONS.forEach { option ->
                    LanguageClayButton(
                        option = option,
                        selected = activeLocale == option.locale,
                        readiness = voiceReadinessLabel(ttsStatus, option.locale),
                        onClick = { onLocaleSelected(option.locale) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
            Text(
                text = "Voice = on-device speech for built sentences · WAV = bundled emergency phrase clips",
                color = LazarusColors.SecondaryText,
                fontSize = 12.sp,
            )
        }

        // --- Section 2: Lip Training & Data Recorder ---
        SettingsSection(
            title = "Lip Training & Recorder",
            subtitle = "Record silent word takes for this patient and enroll them on-device.",
        ) {
            Text(
                text = "Enrolled: ${diagnosticsState.enrolledWordsCount} words · " +
                    "${diagnosticsState.enrolledClipsCount} clips",
                color = LazarusColors.PrimaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            SettingsClayButton(
                text = "Open Data Recorder",
                icon = Icons.Rounded.FiberManualRecord,
                onClick = onOpenRecorder,
                containerColor = LazarusColors.ClaySpeakButton,
                contentColor = LazarusColors.SpeakLabel,
                borderColor = LazarusColors.FocusRing,
                minHeight = 58.dp,
            )
            SettingsClayButton(
                text = enrollButtonLabel(diagnosticsState.isEnrolling),
                icon = if (diagnosticsState.isEnrolling) Icons.Rounded.AutoAwesome else Icons.Rounded.UploadFile,
                onClick = onEnrollClips,
                containerColor = LazarusColors.ClayCardTop1,
                contentColor = LazarusColors.PrimaryText,
                enabled = !diagnosticsState.isEnrolling,
                minHeight = 56.dp,
                a11yLabel = "Enroll recorded training clips",
            )
            diagnosticsState.enrollProgressText?.let { progress ->
                Text(
                    text = progress,
                    color = LazarusColors.StatusLockedText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LazarusColors.StatusLockedBg)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }

        // --- Section 3: Gaze Setup & Practice ---
        SettingsSection(
            title = "Eye-Gaze Setup",
            subtitle = null,
            trailing = { GazeCalibrationPill(calibrated = diagnosticsState.gazeCalibrated) },
        ) {
            SettingsClayButton(
                text = "Recalibrate Gaze (5s)",
                icon = Icons.Rounded.CenterFocusStrong,
                onClick = onRecalibrateGaze,
                containerColor = LazarusColors.ClaySpeakButton,
                contentColor = LazarusColors.SpeakLabel,
                borderColor = LazarusColors.FocusRing,
                minHeight = 58.dp,
            )
            SettingsClayButton(
                text = GAZE_PRACTICE_BUTTON_LABEL,
                icon = Icons.Rounded.Visibility,
                onClick = onOpenGazePractice,
                containerColor = LazarusColors.ClayCardTop1,
                contentColor = LazarusColors.PrimaryText,
                minHeight = 56.dp,
                a11yLabel = "Open gaze practice",
            )
        }

        // --- Section 4: Recognition Engine & Demo Controls (Caregiver Advanced) ---
        SettingsSection(
            title = "Recognition Engine & Demo Controls",
            subtitle = "Caregiver advanced settings",
        ) {
            SectionLabel("Engine mode")
            ClayChipFlow {
                ENGINE_MODES.forEach { mode ->
                    SettingsClayChip(
                        label = engineModeChipLabel(mode, diagnosticsState.pretrainedAvailable),
                        selected = diagnosticsState.engineMode == mode,
                        enabled = mode != VsrEngineMode.PRETRAINED_ONLY || diagnosticsState.pretrainedAvailable,
                        onClick = { onEngineModeSelected(mode) },
                    )
                }
            }
            SectionLabel("Vocabulary preset")
            ClayChipFlow {
                VocabPreset.entries.forEach { preset ->
                    SettingsClayChip(
                        label = preset.label,
                        selected = diagnosticsState.vocabPreset == preset,
                        onClick = { onVocabPresetSelected(preset) },
                    )
                }
            }
            SettingsClayButton(
                text = "Clear Patient Sentence",
                icon = Icons.AutoMirrored.Rounded.Backspace,
                onClick = onClearSentence,
                containerColor = LazarusColors.ClayCardDefault,
                contentColor = LazarusColors.PrimaryText,
                minHeight = 56.dp,
            )
            Text(
                text = "Prototype tested on healthy volunteers — not a medical device.",
                color = LazarusColors.SecondaryText,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

private data class LanguageOption(
    val locale: SupportedLocale,
    val nativeLabel: String,
    val englishName: String,
)

/** Only the three offline voices actually built for this prototype. */
private val LANGUAGE_OPTIONS = listOf(
    LanguageOption(SupportedLocale.EN_IN, "EN", "English"),
    LanguageOption(SupportedLocale.HI_IN, "हिंदी", "Hindi"),
    LanguageOption(SupportedLocale.KN_IN, "ಕನ್ನಡ", "Kannada"),
)

private val ENGINE_MODES = listOf(
    VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY,
    VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY,
    VsrEngineMode.PRETRAINED_ONLY,
)

/** Honest per-locale readiness derived only from the real [OfflineTtsStatus] probe results. */
private fun voiceReadinessLabel(status: OfflineTtsStatus, locale: SupportedLocale): String {
    val voiceReady = status.offlineVoiceReady[locale] == true
    val wavReady = status.clipFallbackAvailable[locale] == true
    return when {
        voiceReady && wavReady -> "Voice ✓ · WAV ✓"
        voiceReady -> "Voice ✓"
        wavReady && !status.initialized -> "WAV ✓ · Checking…"
        wavReady -> "WAV ✓"
        !status.initialized -> "Checking…"
        else -> "No offline voice"
    }
}

@Composable
private fun CaregiverHeaderBanner() {
    LazarusClayCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = LazarusColors.ClayCardTop1,
        contentColor = LazarusColors.PrimaryText,
        shape = RoundedCornerShape(24.dp),
        cornerRadius = 24.dp,
        border = BorderStroke(1.5.dp, LazarusColors.FocusRing),
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(LazarusColors.ClaySpeakButton)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MedicalServices,
                    contentDescription = null,
                    tint = LazarusColors.SpeakLabel,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "CAREGIVER SETUP",
                    color = LazarusColors.SpeakLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AdminPanelSettings,
                    contentDescription = null,
                    tint = LazarusColors.PrimaryText,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    text = "Caregiver Setup & Tools",
                    color = LazarusColors.PrimaryText,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Text(
                text = "For caregiver or clinician setup only — not needed by the patient during communication.",
                color = LazarusColors.SecondaryText,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    LazarusClayCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = LazarusColors.SolidPanel,
        contentColor = LazarusColors.PrimaryText,
        shape = RoundedCornerShape(24.dp),
        cornerRadius = 24.dp,
        border = BorderStroke(1.dp, LazarusColors.Border),
        shadowElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        color = LazarusColors.PrimaryText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            color = LazarusColors.SecondaryText,
                            fontSize = 13.sp,
                        )
                    }
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = LazarusColors.PrimaryText,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun LanguageClayButton(
    option: LanguageOption,
    selected: Boolean,
    readiness: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) LazarusColors.ClaySpeakButton else LazarusColors.ClayCardDefault
    val content = if (selected) LazarusColors.SpeakLabel else LazarusColors.PrimaryText
    val secondary = if (selected) LazarusColors.SpeakLabel else LazarusColors.SecondaryText
    val border = if (selected) {
        BorderStroke(2.dp, LazarusColors.FocusRing)
    } else {
        BorderStroke(1.dp, LazarusColors.Border)
    }
    val a11yLabel = "${localeAccessibilityLabel(option.locale)}, $readiness"

    LazarusClayCard(
        modifier = modifier
            .heightIn(min = 68.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = a11yLabel
                this.selected = selected
                role = Role.Tab
            },
        containerColor = container,
        contentColor = content,
        shape = RoundedCornerShape(20.dp),
        cornerRadius = 20.dp,
        border = border,
        shadowElevation = if (selected) 5.dp else 3.dp,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = option.nativeLabel,
                    color = content,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = option.englishName,
                color = secondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = readiness,
                color = secondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun SettingsClayButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = LazarusColors.ClayCardDefault,
    contentColor: Color = LazarusColors.PrimaryText,
    borderColor: Color = LazarusColors.Border,
    enabled: Boolean = true,
    minHeight: Dp = 56.dp,
    a11yLabel: String? = null,
) {
    val resolvedContainer = if (enabled) containerColor else LazarusColors.ClayCardDefault
    val resolvedContent = if (enabled) contentColor else LazarusColors.SecondaryText
    val resolvedBorder = if (enabled) borderColor else LazarusColors.Border

    LazarusClayCard(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (a11yLabel != null) contentDescription = a11yLabel
            },
        containerColor = resolvedContainer,
        contentColor = resolvedContent,
        shape = RoundedCornerShape(20.dp),
        cornerRadius = 20.dp,
        border = BorderStroke(if (resolvedBorder == LazarusColors.FocusRing) 1.5.dp else 1.dp, resolvedBorder),
        enabled = enabled,
        shadowElevation = 4.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedContent,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = text,
                color = resolvedContent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClayChipFlow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
private fun SettingsClayChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val container = when {
        !enabled -> LazarusColors.ClayCardDefault
        selected -> LazarusColors.ClaySpeakButton
        else -> LazarusColors.ClayCardDefault
    }
    val content = when {
        !enabled -> LazarusColors.SecondaryText
        selected -> LazarusColors.SpeakLabel
        else -> LazarusColors.PrimaryText
    }
    val border = if (selected && enabled) {
        BorderStroke(1.5.dp, LazarusColors.FocusRing)
    } else {
        BorderStroke(1.dp, LazarusColors.Border)
    }

    LazarusClayCard(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.RadioButton
            },
        containerColor = container,
        contentColor = content,
        shape = RoundedCornerShape(16.dp),
        cornerRadius = 16.dp,
        border = border,
        enabled = enabled,
        shadowElevation = if (selected) 4.dp else 2.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selected && enabled) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                color = content,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GazeCalibrationPill(calibrated: Boolean) {
    val bg = if (calibrated) LazarusColors.StatusLockedBg else LazarusColors.ClayCardDefault
    val fg = if (calibrated) LazarusColors.StatusLockedText else LazarusColors.PrimaryText
    val borderColor = if (calibrated) LazarusColors.MintBorder else LazarusColors.Border
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (calibrated) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = if (calibrated) "Calibrated" else "Using Default",
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}
