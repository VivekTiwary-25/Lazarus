# Elderly ICU restyle: accessibility and Compose tokens

**Decision sheet for Vivek — Options A, B and C; specification only. No Kotlin, resources, layout or runtime behavior changed.**

## Read this before applying an option

Color readiness: the exact sRGB pairs below pass the stated contrast thresholds for all three options. **Layout readiness: NOT approved as an above-the-fold guarantee.** A 1080×2400 pixel resolution does not establish Compose dp dimensions, font scale or safe insets. At density 3, the requested sizes cannot all fit above the fold with the existing weights, even before app chrome is counted; see the numeric budget below. This contradiction is escalated to **vivek-pc/neon** for a layout/smoke-contract decision, not silently solved by shrinking text or targets.

Sources inspected: `LazarusTheme.kt`, `WordModeScreen.kt`, `HeroWordModeWidgets.kt`, `EmergencyMenuScreen.kt`, their parent in `MainActivity.kt`, shared `LazarusHeader.kt`, approved `android/core-contracts/`, and `android/scripts/smoke_e2e_core.py`. The current theme has `Surface` but not the other twelve requested semantic names. The names below are **proposed members of `LazarusColors`**, not claims about the current API. A palette-only edit will not upgrade the existing 9–16sp labels or 36–48dp controls.

Preserve locked behavior in every option: Top-2 left / Top-1 centre / Top-3 right; Look Up = Retry while confirming a word; the separate sentence Speak chip requests speech; Centre Re-Arm remains 900ms settle grace or glance-away/return; choosing a word never speaks automatically; SOS opens the Emergency menu; tapping/dwelling an Emergency phrase speaks immediately. Do not modify the state machine, recognition, vocabulary, strings, test semantics or ordering to implement the restyle.

## 1. Exact palettes

A is warm off-white with deep teal actions; B is a dark slate treatment with soft mint actions; C is cool mist with clinical indigo actions. Geometry, typography, status wording and interactions are identical across A/B/C.

All six-digit values are opaque **`#RRGGBB`**, encoded in Compose as `Color(0xFFRRGGBB)`. Only `FrostedBackdropOverlay` uses eight-digit **`#AARRGGBB`**; `CC` means 204/255 opacity, not 80% rounded and not CSS trailing alpha. Never infer a text color from a decorative accent.

| `LazarusColors` token | A — Warm Linen & Calm Teal | B — Night Watch Slate & Soft Mint | C — Serene Mist & Clinical Indigo |
|---|---|---|---|
| `Surface` | `#F4F0E7` | `#111B29` | `#EEF2F6` |
| `SolidPanel` | `#FFFCF5` | `#1B2938` | `#FFFFFF` |
| `ClayCardDefault` | `#F2EBDF` | `#223445` | `#E7EDF5` |
| `ClayCardTop1` | `#D8E8DF` | `#263F46` | `#DEE5F5` |
| `ClaySpeakButton` | `#124C45` | `#9DDFCA` | `#303D78` |
| `FrostedBackdropOverlay` | `#CCFFF9EE` | `#CC111B29` | `#CCEEF2F6` |
| `PrimaryText` | `#1F2D2A` | `#F4F7FA` | `#202B45` |
| `SecondaryText` | `#465B54` | `#BCCBD6` | `#495875` |
| `FocusRing` | `#155D55` | `#9DDFCA` | `#354783` |
| `SosContainer` | `#FBE4DF` | `#45272F` | `#FCE5E8` |
| `SosText` | `#6D1D22` | `#FFE8EA` | `#751F33` |
| `StatusLockedBg` | `#E0EBDD` | `#193E36` | `#E0ECE9` |
| `StatusLockedText` | `#224D37` | `#C9F6D8` | `#244B40` |
| `SpeakLabel` | `#FFFCF5` | `#111B29` | `#FFFFFF` |
| `ClayHighlight` | `#FFFFFF` | `#526B7B` | `#FFFFFF` |
| `ClayShadow` | `#2B4038` | `#080E16` | `#303B59` |

`SpeakLabel` is necessary: white text on B's mint button is not the specified pair. `ClayHighlight` and `ClayShadow` are decorative only, never labels, essential control boundaries or focus indicators.

### Option A — copyable declarations

Paste only the chosen declaration set into the eventual semantic palette, after migrating role-specific usages. These are documentation snippets, not a replacement file: removing old palette members before migrating all consumers will not compile.

```kotlin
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
```

### Option B — copyable declarations

```kotlin
val Surface = Color(0xFF111B29)
val SolidPanel = Color(0xFF1B2938)
val ClayCardDefault = Color(0xFF223445)
val ClayCardTop1 = Color(0xFF263F46)
val ClaySpeakButton = Color(0xFF9DDFCA)
val FrostedBackdropOverlay = Color(0xCC111B29)
val PrimaryText = Color(0xFFF4F7FA)
val SecondaryText = Color(0xFFBCCBD6)
val FocusRing = Color(0xFF9DDFCA)
val SosContainer = Color(0xFF45272F)
val SosText = Color(0xFFFFE8EA)
val StatusLockedBg = Color(0xFF193E36)
val StatusLockedText = Color(0xFFC9F6D8)
val SpeakLabel = Color(0xFF111B29)
val ClayHighlight = Color(0xFF526B7B)
val ClayShadow = Color(0xFF080E16)
```

### Option C — copyable declarations

```kotlin
val Surface = Color(0xFFEEF2F6)
val SolidPanel = Color(0xFFFFFFFF)
val ClayCardDefault = Color(0xFFE7EDF5)
val ClayCardTop1 = Color(0xFFDEE5F5)
val ClaySpeakButton = Color(0xFF303D78)
val FrostedBackdropOverlay = Color(0xCCEEF2F6)
val PrimaryText = Color(0xFF202B45)
val SecondaryText = Color(0xFF495875)
val FocusRing = Color(0xFF354783)
val SosContainer = Color(0xFFFCE5E8)
val SosText = Color(0xFF751F33)
val StatusLockedBg = Color(0xFFE0ECE9)
val StatusLockedText = Color(0xFF244B40)
val SpeakLabel = Color(0xFFFFFFFF)
val ClayHighlight = Color(0xFFFFFFFF)
val ClayShadow = Color(0xFF303B59)
```

### Role-by-role application map (all options)

Do not globally replace `Navy` or `TealDeep`: both currently serve multiple, incompatible roles, especially for dark Option B.

| Current usage / component | Exact final role |
|---|---|
| Root `Surface` background | `Surface`; primary/secondary copy uses the corresponding text token |
| Sentence / learning panels, permission explanation, camera telemetry labels | Opaque `SolidPanel`; `PrimaryText` and `SecondaryText` |
| Side candidate cards (Top-2/Top-3) | `ClayCardDefault`; candidate words `PrimaryText`, rank/cue `SecondaryText` |
| Centre candidate (Top-1), regardless of gaze state | `ClayCardTop1`; word `PrimaryText`, rank `SecondaryText`; focus does not replace the fill |
| Speak button and Stop speech action | `ClaySpeakButton` / `SpeakLabel`, including icon tint; never hard-coded white |
| Sentence gaze-Speak chip and non-urgent gaze phrase pills | `ClayCardTop1` / `PrimaryText`; progress `FocusRing` on `SolidPanel` track |
| SOS bar; urgent P01/P04/P05 phrase cards and their icon tile | `SosContainer` / `SosText`; phrase body may use audited `PrimaryText`; no old pink icon-tile literal |
| Currently spoken non-urgent phrase | `ClayCardTop1` / `PrimaryText`, with speaker icon + explicit “Speaking…” status |
| Currently spoken urgent phrase | Keep `SosContainer` / `SosText`; show speaking icon/text and focus frame, never erase urgency with a mint fill |
| Lips/eyes tracked; offline voice available | `StatusLockedBg` / `StatusLockedText` with existing honest state and an icon; “locked” describes tracking availability, not a clinical guarantee |
| Lips/eyes unavailable; no enrollment; Not sure; speech error/initializing | `SolidPanel` / `PrimaryText` + warning/search/error icon + explicit state text; details `SecondaryText` on that same panel; remove old amber text/fill pairing |
| Inactive / disabled action | Opaque `ClayCardDefault` / `SecondaryText`, disabled semantics and disabled cue; no whole-control opacity reduction; preserve disabled click behavior |
| Camera image and face overlay | Keep actual camera pixels/recognition overlay; put ALL adjacent text in opaque `SolidPanel` capsules, not existing 0.75–0.85 alpha navy patches |

Material role assignment for later integration: `primary=ClaySpeakButton`, `onPrimary=SpeakLabel`, `primaryContainer=ClayCardTop1`, `onPrimaryContainer=PrimaryText`, `secondary=FocusRing`, `onSecondary=SolidPanel`, `secondaryContainer=ClayCardTop1`, `onSecondaryContainer=PrimaryText`, `background=Surface`, `onBackground=PrimaryText`, `surface=SolidPanel`, `onSurface=PrimaryText`, `surfaceVariant=ClayCardDefault`, `onSurfaceVariant=SecondaryText`, `outline=FocusRing`, `error=SosText`, `onError=SosContainer`, `errorContainer=SosContainer`, `onErrorContainer=SosText`. Use `lightColorScheme` for A/C, `darkColorScheme` for B; explicitly override container/content/disabled colors on these widgets, do not rely on Material's generated alpha defaults or tonal elevation. Status roles stay explicit. Shared header/tab/locale usages need owner-coordinated migration too; this document does not authorize edits there.

## 2. Programmatic WCAG 2.1 contrast audit

Formula: linearize each sRGB component, calculate `L = 0.2126 R + 0.7152 G + 0.0722 B`, then `(Llighter + 0.05)/(Ldarker + 0.05)`. These are computed values rounded to **six decimal places**, not estimates; assertions use unrounded values. Primary, sentence, emergency, Speak and tracked-status text meet **7:1** (AAA normal text); secondary/rank/button-disabled labels meet **4.5:1** (AA normal text). The specification deliberately does not use the lower large-text thresholds. Focus/boundary indicators meet **3:1** on their specified adjacent surfaces. This is a color-pair audit, not a claim of full WCAG conformance for the Android app.

| Foreground / background | Option A | Option B | Option C | Required minimum |
|---|---|---|---|---|
| `PrimaryText` / `Surface` | 12.586190:1 | 16.106651:1 | 12.503880:1 | 7:1 |
| `PrimaryText` / `SolidPanel` | 13.969999:1 | 13.745931:1 | 14.066580:1 | 7:1 |
| `PrimaryText` / `ClayCardDefault` | 12.081616:1 | 11.872100:1 | 11.943179:1 | 7:1 |
| `PrimaryText` / `ClayCardTop1` | 11.266135:1 | 10.378771:1 | 11.140837:1 | 7:1 |
| `SecondaryText` / `Surface` | 6.400480:1 | 10.433267:1 | 6.357869:1 | 4.5:1 |
| `SecondaryText` / `SolidPanel` | 7.104191:1 | 8.904084:1 | 7.152458:1 | 4.5:1 |
| `SecondaryText` / `ClayCardDefault` | 6.143888:1 | 7.690288:1 | 6.072768:1 | 4.5:1 |
| `SecondaryText` / `ClayCardTop1` | 5.729190:1 | 6.722967:1 | 5.664800:1 | 4.5:1 |
| `SpeakLabel` / `ClaySpeakButton` | 9.552711:1 | 11.414516:1 | 10.172515:1 | 7:1 |
| `SosText` / `SosContainer` | 9.336907:1 | 11.350619:1 | 8.755241:1 | 7:1 |
| `StatusLockedText` / `StatusLockedBg` | 7.825612:1 | 9.899562:1 | 8.046606:1 | 7:1 |
| `PrimaryText` / `SosContainer` | 11.768351:1 | 12.328090:1 | 11.730223:1 | 7:1 |
| `PrimaryText` / `StatusLockedBg` | 11.653926:1 | 10.950198:1 | 11.617842:1 | 7:1 |
| `FocusRing` / `Surface` | 6.766545:1 | 11.414516:1 | 7.841943:1 | 3:1 |
| `FocusRing` / `SolidPanel` | 7.510504:1 | 9.741513:1 | 8.822007:1 | 3:1 |
| `FocusRing` / `ClayCardDefault` | 6.495278:1 | 8.413560:1 | 7.490293:1 | 3:1 |
| `FocusRing` / `ClayCardTop1` | 6.056862:1 | 7.355263:1 | 6.987096:1 | 3:1 |

Across the audited 7:1 text rows the minima are **A 7.825612:1; B 9.899562:1; C 8.046606:1**. Secondary minima are **A 5.729190:1; B 6.722967:1; C 5.664800:1**. No transparency, gradients, ripple, blur or elevation tint may sit between the label and its audited solid backing. SecondaryText is not permitted on SOS or locked-status fills: use their dedicated foregrounds. `PrimaryText` is not permitted on `ClaySpeakButton`: use `SpeakLabel`.

Sources: [WCAG 2.1 contrast minimum, SC 1.4.3](https://www.w3.org/TR/WCAG21/#contrast-minimum), [enhanced contrast, SC 1.4.6](https://www.w3.org/TR/WCAG21/#contrast-enhanced), [non-text contrast, SC 1.4.11](https://www.w3.org/TR/WCAG21/#non-text-contrast), [use of color, SC 1.4.1](https://www.w3.org/TR/WCAG21/#use-of-color). These calculations do not measure glare, visual acuity, anti-aliased glyph rendering or patient outcomes.

### Reproducible inline Python verifier

Run from the checkout root, with no external dependencies. It reads the palette and ratio tables above, checks all 51 ratios and their printed rounding, checks the three copyable declaration blocks against the table, and exercises the documented geometry counterexample. It does not touch an Android device or write files.

<!-- contrast-verifier -->
```python
from pathlib import Path
import re

text = Path('docs/ui-mockups/ACCESSIBILITY_AND_TOKENS.md').read_text(encoding='utf-8')
palettes = [dict() for _ in range(3)]
for token, a, b, c in re.findall(r'^\| `([A-Za-z0-9]+)` \| `#([A-F0-9]{6,8})` \| `#([A-F0-9]{6,8})` \| `#([A-F0-9]{6,8})` \|$', text, re.M):
    for palette, value in zip(palettes, (a, b, c)):
        palette[token] = value
assert all(len(p) == 16 for p in palettes)
blocks = re.findall(r'```kotlin\n(.*?)```', text, re.S)[:3]
assert len(blocks) == 3
for palette, block in zip(palettes, blocks):
    declarations = dict(re.findall(r'val (\w+) = Color\(0x([A-F0-9]{8})\)', block))
    assert declarations == {k: ('FF' + v if len(v) == 6 else v) for k, v in palette.items()}

def luminance(value):
    assert len(value) == 6, 'Only opaque audited text surfaces are allowed'
    channels = [int(value[i:i+2], 16) / 255 for i in (0, 2, 4)]
    linear = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in channels]
    return sum(w * c for w, c in zip((0.2126, 0.7152, 0.0722), linear))

audit = re.findall(r'^\| `(\w+)` / `(\w+)` \| ([0-9.]+):1 \| ([0-9.]+):1 \| ([0-9.]+):1 \| ([0-9.]+):1 \|$', text, re.M)
assert len(audit) == 17
minima = [{7.0: [], 4.5: [], 3.0: []} for _ in palettes]
for foreground, background, a, b, c, limit in audit:
    for option, palette, printed, values in zip('ABC', palettes, (a, b, c), minima):
        lo, hi = sorted((luminance(palette[foreground]), luminance(palette[background])))
        ratio = (hi + 0.05) / (lo + 0.05)
        assert ratio >= float(limit), (option, foreground, background, ratio)
        assert f'{ratio:.6f}' == printed, (option, foreground, background, ratio, printed)
        values[float(limit)].append(ratio)
        print(f'{option} {foreground}/{background} = {ratio:.6f}:1 PASS >= {limit}:1')
for option, values in zip('ABC', minima):
    print(option, 'minima:', ', '.join(f'{limit:g}:1 group = {min(ratios):.6f}:1' for limit, ratios in values.items()))
hero = (152 + 8 + 64) + 150 + 100 + 16
available = (2400 / 3 - (64 + 64 + 24)) * (1.28 / (0.72 + 1.28))
assert hero == 490 and available < hero
required_body = hero / 0.64 + 152
assert abs(required_body - 917.625) < 1e-9
print(f'GEOMETRY: {hero}dp needed > {available:.2f}dp available even without chrome; minimum body {required_body:.3f}dp')
print('PASS: 51 contrast checks, 48 declarations, density-3 geometry counterexample; no phone/Compose rendering claimed')
```

Exact command used to run that inline block (Bash heredoc; `python` is Python 3):

```bash
python - <<'PY'
from pathlib import Path
text = Path('docs/ui-mockups/ACCESSIBILITY_AND_TOKENS.md').read_text(encoding='utf-8')
code = text.split('<!-- contrast-verifier -->', 1)[1].split('```python\n', 1)[1].split('\n```', 1)[0]
exec(compile(code, '<inline-contrast-verifier>', 'exec'))
PY
```

## 3. Typography and hit targets — identical for A, B and C

Use Compose `sp` without overriding `LocalDensity.fontScale`; use the default platform sans-serif and locale fallback (including Devanagari/Kannada glyphs). Explicit `lineHeight`, not the theme's current unconfigured `Typography()`, controls the budget. Weights below are Compose `FontWeight`; letter spacing is `0.sp` throughout, no all-caps phrase copy. Preserve the exact existing smoke-visible strings and full accessibility labels.

| Role | fontSize / lineHeight | Weight | Hit target / geometry |
|---|---|---|---|
| Body, candidates Top-2/Top-3 | 18sp / 24sp | Medium / Bold | Candidate entire card clickable; each card min height 152dp, equal existing weights |
| Top-1 candidate word | 22sp / 28sp | Bold | Same card bounds as other candidates; allow natural equal-height row growth |
| Rank labels `Top-1/2/3`, status, retry and arming cue | 18sp / 22sp | SemiBold | Retry min height 64dp, width at least 64dp; cue can wrap without changing its meaning |
| `Your sentence` label | 18sp / 22sp | Medium | SolidPanel |
| Sentence / empty-state sentence / localized sentence preview | 22sp / 28sp | SemiBold | Wrap, no horizontal marquee, no clipped clinical content |
| Speak / Speaking… / Stop / gaze-Speak | 20sp / 26sp | Bold | Min height 64dp, width at least 64dp; Speak remains full width |
| SOS · Call nurse | 20sp / 26sp | Bold | `fillMaxWidth().heightIn(min = 64.dp)`; 24dp emergency icon + 8dp gap |
| Emergency phrase main text | 18sp / 24sp | Bold | Two-column grid retained; card `heightIn(min = 160.dp)`, not fixed 126dp |
| Emergency trigger, translated supporting text, gaze slot phrase, page action | 18sp / 24sp | SemiBold / Medium | Phrase wraps; no ellipsis on the actionable phrase; gaze controls min 64dp |
| Emergency title | 22sp / 28sp | Bold | Preserve text `Emergency Phrases` |
| Learning title / status | 18sp / 24sp | Bold / Medium | Min 100dp panel; sparkline 20dp with textual learned-count equivalent |
| Permission explanation, no-enrollment, Not sure, voice readiness/error, camera telemetry | 18sp / 24sp | Medium | SolidPanel; camera telemetry overlays stay within camera bounds |
| All other clickable controls (Undo, Dismiss, Save Crop, permission, diagnostics, mode tabs, locale chips) | Text 18sp / 24sp; icons 24dp | SemiBold | Each independent target at least 64×64dp; never overlapping expanded targets |

Candidate content padding: 8dp; vertical content gaps: 6dp; retain 8dp between cards. Reserve the existing 28dp dwell ring slot in every card. Keep gaze arming cues at 18sp and permit row growth. Side candidates can wrap; the safe target is at least two lines, but do not truncate a word if platform glyph metrics need more. The grid/emergency minimum is not a maximum: long translated phrases must grow naturally. Emergency padding is 12dp; header icon is 24dp inside a 32dp tile. Its header, two phrase lines, supporting translation and padding consume at least 136dp before any additional wrap. Minimum 160dp gives space but is not a guarantee for arbitrary font scaling.

Sentence panel padding: 12dp; outer gap 8dp; inner label-to-sentence gap 4dp. In the empty EN state: label 22 + gap 4 + sentence 28 + gap 8 + Speak 64 + padding 24 = **150dp**. A nonempty sentence adds at least 72dp for the gaze-Speak control and its gap; a translated preview adds at least another 32dp. Undo is 64×64dp and may increase the text row height. Learning: padding 24 + title 24 + gap 4 + status 24 + gap 4 + sparkline 20 = **100dp**. These are sizing targets, not assertions that the current layout fits them.

### Above-the-fold constraint and escalation (do not skip)

**The requested zero-layout-change / 1080×2400 / all-smoke-labels-visible combination cannot be certified.** Preserve the existing structure unless Vivek approves an exception: outer camera/status/scrolling Hero/SOS Column, camera `.weight(0.72f).heightIn(min = 176.dp)`, Hero `.weight(1.28f).verticalScroll(...)`, candidate row, sentence panel, learning card, fixed two-column Emergency grid. No hidden/collapsed controls, merged hit targets, semantic-only off-screen duplicates, text autoshrink, modified smoke assertions, or forced smaller font scale.

Concrete counterexample, even with only one-line EN candidate words and no banners:

| Word Mode minimum budget at fontScale=1 | dp |
|---|---:|
| Candidate cards + gap + Retry | 152 + 8 + 64 = 224 |
| Empty sentence panel including Speak | 150 |
| Learning panel including title/status/sparkline | 100 |
| Two gaps between these three sections | 16 |
| Hero scroll content needed | **490** |
| Status row + SOS + three outer gaps | **64 + 64 + 24 = 152** |

At density 3, 1080×2400 is 360×800dp. Even granting WordModeScreen the **entire 800dp** (zero system insets, zero header, zero tabs, zero root padding), the remaining weighted space is `800 - 152 = 648dp`; Hero gets `648 × 1.28 / 2 = 414.72dp`, less than 490dp. Camera gets 233.28dp, so its 176dp minimum is not the cause of this counterexample. Keeping the current weights requires at least `490 / 0.64 + 152 = 917.625dp` of **WordModeScreen alone** for the empty state. In reality MainActivity also reserves safeDrawing insets, 20dp vertical padding, two 10dp gaps, the top bar and tabs. Populated/translated sentences, arming cues, no-enrollment and rejection banners increase the requirement further.

There is also a width gate: at density 3 the parent's 16dp side padding leaves 328dp. Three independent 64dp locale targets plus their existing padding/gaps need 202dp by themselves. The same status row must still hold Lips/Eyes text and Hold Mouth. The existing shared header's 36dp tabs and 44dp diagnostics target also fail the 64dp target requirement and are outside the four immediate restyle files. Do not silently exempt these controls or shrink their labels to claim compliance.

**Request to Vivek/neon:** supply measured density/fontScale/safeDrawing bounds and choose whether to authorize responsive reflow/space redistribution (including shared header/locale controls) or a scroll-aware smoke requirement. This document proposes neither exception as approved. Palette adoption is separable from this decision; claiming a five-minute complete accessibility rollout or guaranteed fold fit is not justified. No device smoke or visual rendering was run for this documentation task.

### Existing smoke surface to preserve after a later implementation

`smoke_e2e_core.py` never swipes to find these labels; `expect()` matches exact node `text` or `content-desc`, and `tap()` needs enabled, nonzero bounds. Preserve actual visible controls, not synthetic accessibility nodes:

- Emergency mode: `Emergency Phrases`; `Emergency`; `Hands-Free Gaze` / `Open diagnostics` / `Diagnostics`; language controls `EN`, `हिंदी`, `ಕನ್ನಡ`; visible, tappable P02 `I need water.`, `मुझे पानी चाहिए।`, `ನನಗೆ ನೀರು ಬೇಕು.`. Keep P02's existing vocabulary order, immediate speech behavior and offline clip handling.
- Word mode: `Word Mode`, `EN`, `Open diagnostics`, `Top-1`, `Top-2`, `Top-3`, `Your sentence`, `Mouth a word to begin`, `Speak`, `Learning your lips`, `SOS · Call nurse`.
- Keep SOS content description `SOS Call nurse` as well as its visible middle-dot label; preserve Hold-to-Mouth descriptions, gaze-slot/page descriptions, progress semantics and disabled semantics.
- Integration owner must inspect the real 1080×2400 surface and run the actual existing smoke command on a connected authorized device **after** the layout decision and implementation. Exercise empty/populated/translated sentences, no enrollment, rejection, centre unarmed/armed, speech ready/error/speaking and maximum user font size. Do not label this future gate as already passed.

## 4. Soft clay depth and frosted glass — identical rules for A/B/C

### Exact shapes and elevations

| Element | Shape | Resting shadowElevation | Pressed / disabled |
|---|---|---:|---:|
| Top-2 / Top-3 clay card | `RoundedCornerShape(18.dp)` | 2dp | 1dp / 0dp |
| Top-1 clay card | `RoundedCornerShape(18.dp)` | 4dp | 1dp / 0dp |
| Speak button | `RoundedCornerShape(20.dp)` | 4dp | 1dp / 0dp |
| Solid sentence / learning panel | `RoundedCornerShape(20.dp)` | 0dp | 0dp |
| SOS / Emergency phrase card | `RoundedCornerShape(16.dp)` / `RoundedCornerShape(18.dp)` | 0dp | 0dp |

For the three candidates and Speak, use **two inset decorative borders**, not a translucent/gradient fill: outer 1dp highlight/shadow rim and inner 1dp reverse rim inset 2dp. A/C highlight/shadow alpha = **0.50 / 0.16**; B = **0.35 / 0.45**. Top-left to bottom-right light direction is fixed; inner stroke reverses it. Tonal elevation is **0dp** in every state so the audited container remains exact. Elevation never carries meaning alone.

Copyable modifier recipe for the existing clickable Material Surface; apply BEFORE content, not over it. Required imports for this documentation snippet: `foundation.border`, `foundation.shape.RoundedCornerShape`, `ui.Modifier`, `ui.draw.clip`, `ui.draw.drawWithCache`, `ui.graphics.Brush`, `ui.graphics.Color`, `ui.graphics.drawscope.Stroke`, `ui.geometry.CornerRadius`, `ui.geometry.Offset`, `ui.geometry.Size`, `ui.unit.Dp`, `ui.unit.dp`. Parameter `darkOption` is true only for B. Declare the helper alongside the eventual widget code, not inside `LazarusColors`.

```kotlin
private fun Modifier.clayRims(
    radius: Dp,
    darkOption: Boolean,
): Modifier = drawWithCache {
    val light = LazarusColors.ClayHighlight.copy(alpha = if (darkOption) 0.35f else 0.50f)
    val shade = LazarusColors.ClayShadow.copy(alpha = if (darkOption) 0.45f else 0.16f)
    val outer = Brush.linearGradient(listOf(light, shade), Offset.Zero, Offset(size.width, size.height))
    val inner = Brush.linearGradient(listOf(shade, light), Offset.Zero, Offset(size.width, size.height))
    val stroke = 1.dp.toPx()
    val outerInset = stroke / 2f
    val innerInset = 2.dp.toPx() + stroke / 2f
    val corner = radius.toPx()
    onDrawWithContent {
        drawRoundRect(
            brush = outer,
            topLeft = Offset(outerInset, outerInset),
            size = Size(size.width - 2 * outerInset, size.height - 2 * outerInset),
            cornerRadius = CornerRadius(corner - outerInset, corner - outerInset),
            style = Stroke(stroke),
        )
        drawRoundRect(
            brush = inner,
            topLeft = Offset(innerInset, innerInset),
            size = Size(size.width - 2 * innerInset, size.height - 2 * innerInset),
            cornerRadius = CornerRadius(corner - innerInset, corner - innerInset),
            style = Stroke(stroke),
        )
        drawContent()
    }
}
```

Use `Surface(onClick = existingCallback, enabled = existingEnabled, shape = RoundedCornerShape(radius), color = exactContainer, contentColor = exactForeground, tonalElevation = 0.dp, shadowElevation = elevationFromTable)` and attach `.clip(RoundedCornerShape(radius)).clayRims(radius, darkOption)` to an inner content wrapper with at least 8dp padding. The Surface casts the shadow before the inner clip; do not clip the Surface's shadow in an outer wrapper. The opaque fill is the Surface's background. Drawing the rims before `drawContent()` keeps labels/progress on top; padding keeps their solid backing unmodified. Use only one shadow source; do not add `Modifier.shadow` as well. Cache brushes with `drawWithCache`; do not blur/allocate images per frame. Preserve ripple/pressed semantics, but keep a solid label capsule behind text if a transient interaction indication would tint the audited text backing.

### Essential boundary and focus frame (not clay decoration)

Clay's subtle rims intentionally have no contrast guarantee. Every clickable card/button also gets a **1dp opaque `FocusRing` outline** on an always-reserved **5dp `SolidPanel` edge band** drawn inside its existing bounds, outside the padded text area. The outline's immediate surroundings are SolidPanel, including on mint Speak in B and on SOS. Use `.border(1.dp, FocusRing, shape)` on the inset band; the band is not an extra layout node that changes target positions.

For keyboard/accessibility focus or active gaze, increase this outline to **3dp** in the same 5dp band; keep a **1dp SolidPanel separator on both sides** of the stroke. For dark/light buttons and urgent fills alike, the indicator is judged against SolidPanel, not against a potentially identical fill. Use the audited FocusRing/SolidPanel pair. Preserve the candidate's fixed 28dp ring slot: 3dp arc `FocusRing`, opaque `SolidPanel` track disk; expose progress semantics. Gaze Speak/emergency progress track similarly uses SolidPanel with FocusRing progress. No opacity reduction, pulsing, flashing or animated breathing elevation. A text label and icon still identify status when progress is zero or colors are indistinguishable.

### Frosted-glass rule

- Frost appears **only behind outer decoration**, never as a text/card backing: start with `Surface`, draw a noninteractive decorative layer, optionally blur **that layer only** at `12.dp`, then cover that layer with `FrostedBackdropOverlay` at its encoded CC alpha. Keep the camera preview sharp and unblurred.
- Put all text, essential icons, indicators and hit targets above this decoration on opaque SolidPanel / exact clay / SOS / status fills. Do not apply `Modifier.blur` to a parent containing live video, text or controls; do not reuse the translucent overlay as a Surface color.
- Blur is optional decoration. On Android 28–30 retain the tinted decorative layer without blur; no behavior or legibility depends on platform blur support. No bitmap snapshots of the face and no backdrop-capture implementation are required for this effect. This is frosted-looking decoration, not a claim that Compose automatically implements live backdrop blur.
- Set panel alpha to 1f and tonal elevation to 0dp. All labels in the live-camera region get opaque SolidPanel capsules. No text directly on video, changing gradients, semi-transparent navy, or the frosted overlay; therefore no unknown alpha-composited text pair is included in the audit.

## 5. Never colour alone — implementation checklist

- [ ] Lips/Eyes tracked: check/tracking icon + `Lips ✓` / `Eyes ✓` text + StatusLocked colors; unavailable: search/warning icon + explicit tracking-not-ready text/semantics on SolidPanel. A dot or a tint change is insufficient.
- [ ] Capturing/idle/disabled Hold Mouth: capture/microphone or pause icon + `Capturing…` / `Hold Mouth` and disabled semantics; keep 64dp bounds. Diagnostics telemetry truth is unchanged.
- [ ] Top-1/2/3: retain visible rank words; left/centre/right positions never swap. Gaze focus: visible outline + progress arc + confirmation label/semantics. Centre waiting: explicit `Hold or glance to arm` cue, not a muted color alone.
- [ ] Retry/rejection/no enrollment: retry/warning icon + existing clear action text; error wording remains honest. Buttons remain touch-operable with 64dp targets.
- [ ] Speak/speaking/stop: volume/stop icon + `Speak`, `Speaking…`, `Stop`; gaze-Speak has explicit text and accessible progress. Empty sentence has a disabled state, not just pale styling.
- [ ] SOS: emergency icon + visible `SOS · Call nurse`; whole bar opens the menu, does not imply that a call was sent.
- [ ] Every urgent phrase (P01/P04/P05): existing meaningful phrase icon + trigger/phrase text + explicit urgent state in visible text and semantics; retain urgency even while speaking. Do not replace the actionable phrase's exact smoke-visible text with an urgency-only label.
- [ ] Non-urgent emergency cards: meaningful water/bed/family/etc. icon + complete phrase. Gaze slots: direction icon/cue + left/centre/right label + complete phrase; next page: arrow + explicit page count.
- [ ] Offline voice ready/loading/unavailable/error: check/hourglass/warning icon + explicit locale and readiness/error text. Never turn a WAV fallback into an unqualified TTS-ready claim; retain per-language truth.
- [ ] Learning history: title + actual words-learned status and accessible chart description, not only colored sparkline segments. No synthetic progress or recognition metrics.
- [ ] Selected locale/mode: selected semantics + visible outline/weight distinction + retained text, not fill alone; shared controls require integration-owner work.

## Handoff status

All three color options, text-pair audits, copyable token values and common depth rules are specified. The inline Python verifier is the documentation check; Kotlin snippets were not compiled and no phone/UI smoke was executed. The explicit unresolved item is approval of an achievable layout/smoke contract for the requested large text and independent 64dp controls; neither token choice nor color contrast can resolve it. Until Vivek selects an option and resolves that constraint, keep the app unchanged.
