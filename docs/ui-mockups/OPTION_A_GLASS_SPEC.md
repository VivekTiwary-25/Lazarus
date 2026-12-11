# Option A — "Warm Linen & Calm Teal" Real Glass & Clay Specification

**Target:** Lazarus Android Compose UI (`:app`) — Word Mode (Task 1) and Emergency Menu (Task 2)  
**Theme:** Option A (*Warm Linen & Calm Teal*) — Daylight ICU bedside readability  
**Real Glass Engine:** Chris Banes **Haze `1.7.0`** (`dev.chrisbanes.haze:haze:1.7.0`, **Apache-2.0**, Kotlin `2.2.x` metadata compatible — Haze `2.1.0` requires Kotlin `2.4.x` metadata which conflicts with our pinned Kotlin `2.2.10`)  
**Platform Guard:** Real GPU blur active on **Android 12+ (API 31+ / `Build.VERSION_CODES.S`)**; **API 28–30** cleanly degrades to opaque/high-alpha warm cream panels (`SolidPanel` / `FrostedBackdropOverlay.copy(alpha = 0.96f)`) with hairline warm bevel border — zero crash, zero invisible chrome.

---

## 1. Canonical Color Palette & WCAG AAA Contrast Guarantees

All 16 canonical tokens from `docs/ui-mockups/ACCESSIBILITY_AND_TOKENS.md` are declared on `LazarusColors` (alongside warm backdrop blob hues and backward-compatible legacy aliases mapped harmoniously to Option A).

### 1.1 Exact Option A Semantic Tokens

| Token (`LazarusColors.*`) | Hex | Compose `Color` | Role |
|---|---|---|---|
| `Surface` | `#F4F0E7` | `Color(0xFFF4F0E7)` | Root warm linen background |
| `SolidPanel` | `#FFFCF5` | `Color(0xFFFFFCF5)` | Opaque warm cream for text-heavy panels & camera telemetry capsules |
| `ClayCardDefault` | `#F2EBDF` | `Color(0xFFF2EBDF)` | Soft clay Left (Top-2) & Right (Top-3) candidate cards, disabled controls |
| `ClayCardTop1` | `#D8E8DF` | `Color(0xFFD8E8DF)` | Soft sage-mint Centre (Top-1) candidate card & gaze-Speak chip |
| `ClaySpeakButton` | `#124C45` | `Color(0xFF124C45)` | Deep calm teal primary Speak action button |
| `FrostedBackdropOverlay` | `#CCFFF9EE` | `Color(0xCCFFF9EE)` | Translucent warm cream glass tint (204/255 alpha) over static blurred backdrop |
| `PrimaryText` | `#1F2D2A` | `Color(0xFF1F2D2A)` | Primary ink (words, sentence, headings, telemetry labels) |
| `SecondaryText` | `#465B54` | `Color(0xFF465B54)` | Secondary ink (ranks, hints, subtle metadata) |
| `FocusRing` | `#155D55` | `Color(0xFF155D55)` | High-contrast gaze/keyboard focus outline, dwell progress arc, active tab accent |
| `SosContainer` | `#FBE4DF` | `Color(0xFFFBE4DF)` | Calm rose SOS bar & urgent Emergency phrase backing |
| `SosText` | `#6D1D22` | `Color(0xFF6D1D22)` | Deep clinical burgundy SOS label, icon, and urgent border |
| `StatusLockedBg` | `#E0EBDD` | `Color(0xFFE0EBDD)` | Tracked / Offline-ready status pill fill |
| `StatusLockedText` | `#224D37` | `Color(0xFF224D37)` | Tracked / Offline-ready icon + label ink |
| `SpeakLabel` | `#FFFCF5` | `Color(0xFFFFFCF5)` | High-contrast warm white text & icon on `ClaySpeakButton` |
| `ClayHighlight` | `#FFFFFF` | `Color(0xFFFFFFFF)` | Decorative top-left clay bevel rim (50% alpha) |
| `ClayShadow` | `#2B4038` | `Color(0xFF2B4038)` | Decorative warm shadow & bottom-right clay bevel rim (16% alpha) |

### 1.2 Static Warm Glass Backdrop Blobs (Non-Interactive Decoration Only)

Used strictly inside `LazarusWarmBackdropBox` / `LazarusGlassBar` behind frosted chrome — **never** behind live text without an opaque/frosted backing and **never** behind `FrontCameraView`:

- `WarmBackdropTop = Color(0xFFF6F2E8)`
- `WarmBackdropBottom = Color(0xFFEBE3D3)`
- `WarmBlobTeal = Color(0xFFBEDFD5)`
- `WarmBlobCream = Color(0xFFF3DEC0)`
- `WarmBlobSage = Color(0xFFD5E6DC)`

### 1.3 Verified Contrast Guarantees (sRGB, from `ACCESSIBILITY_AND_TOKENS.md`)

- **Primary / Action / Status Text (`>= 7.0:1` WCAG AAA):**
  - `PrimaryText` on `SolidPanel`: **13.97:1**
  - `PrimaryText` on `Surface`: **12.59:1**
  - `PrimaryText` on `ClayCardDefault`: **12.08:1**
  - `PrimaryText` on `ClayCardTop1`: **11.27:1**
  - `SpeakLabel` on `ClaySpeakButton`: **9.55:1**
  - `SosText` on `SosContainer`: **9.34:1**
  - `StatusLockedText` on `StatusLockedBg`: **7.83:1** *(minimum across all AAA rows)*
- **Secondary Labels (`>= 4.5:1` WCAG AA):** `SecondaryText` on `SolidPanel` (**7.10:1**), `ClayCardDefault` (**6.14:1**), `ClayCardTop1` (**5.73:1**).
- **Focus & Dwell Indicators (`>= 3.0:1` WCAG 1.4.11):** `FocusRing` on `SolidPanel` (**7.51:1**), `ClayCardDefault` (**6.50:1**), `ClayCardTop1` (**6.06:1**).
- **Never colour alone:** Every state pairs distinct colour + icon + explicit text (`Lips ✓` / `Eyes ✓`, `Offline`, `Hold or glance to arm`, `Armed`, `Speak` / `Speaking…`, `SOS · Call nurse`).

---

## 2. Glass vs. Solid vs. Clay Surface Map

| Surface Class | Components | Visual Treatment | Performance / Safety Rule |
|---|---|---|---|
| **Real Frosted Glass** (`API 31+` Haze GPU blur; `API 28–30` solid warm fallback) | `LazarusTopBar`, `ModeTabRow`, `NotSureRejectionBanner`, floating status/enrollment strip, `GazeCalibrationOverlay` container, Task 2 Emergency gaze/locale chrome | Static warm linen linear gradient + 2–3 soft blurred teal/cream/sage blobs inside a local `hazeSource`, sampled through `hazeEffect` (`18.dp`, `16–20.dp` range) + `FrostedBackdropOverlay` (`#CCFFF9EE`) tint + `1.dp` top-left `#FFFFFF` (65% alpha) hairline rim. | **NEVER glass over `FrontCameraView`!** Live camera `PreviewView` stays `SurfaceView` / `PERFORMANCE` mode in its own rounded container so MediaPipe stays `>= 24 fps` on `RMX5108` / `RMX3392`. |
| **Solid Warm Cream (`SolidPanel #FFFCF5`)** | `HeroSentenceBar`, `LearningLipsMeterCard`, camera permission prompt card, camera telemetry overlay capsules (`GPU fps`, `Save Crop`, `VAD` / `FACE LOCKED`) | Opaque `SolidPanel` (`alpha = 1f`, `tonalElevation = 0.dp`) with crisp `1.dp` warm border (`#D7CFC0`). | Maximum legibility for dense reading copy; zero translucent patches over video pixels. |
| **Soft Tactile Clay** (`LazarusClayCard`) | Top-1 Centre card (`ClayCardTop1`), Top-2 Left & Top-3 Right cards (`ClayCardDefault`), primary `Speak` button (`ClaySpeakButton`), `SOS · Call nurse` bar (`SosContainer`) | Opaque audited fill + `0.dp` tonal elevation + warm soft `shadowElevation` (`2–4.dp`, `1.dp` pressed, `0.dp` disabled) + dual inset bevel rims (`1.dp` outer `#FFFFFF` 50% -> `#2B4038` 16%, `1.dp` inner reversed rim) + crisp `FocusRing` border (`1.dp` resting on Top-1 / `2.5–3.dp` active gaze). | Zero per-frame bitmap allocations (`drawWithCache` brushes). Top-2 Left / Top-1 Centre / Top-3 Right order is locked. |

---

## 3. Blur Budget, Geometry, Elevations & Typography

- **Blur Radius Budget:** `18.dp` default (`16.dp` compact pills/tabs, `18.dp` header & overlays, `20.dp` max full-screen calibration backdrop). Static backdrop layers only (never live camera video) so GPU cost stays negligible and camera preview maintains `>= 24 fps` on `RMX5108`.
- **Corner Radii:**
  - Top bar & Mode tab bar: `18.dp` outer glass container, `12.dp` active tab pill
  - Camera preview frame: `20.dp`
  - Top-1 / Top-2 / Top-3 clay candidate cards: `18.dp`
  - Sentence bar & Learning card: `20.dp`
  - Primary `Speak` clay button: `18.dp`
  - `SOS · Call nurse` bar: `16.dp`
  - Status & telemetry capsules: `CircleShape` / `10.dp`
- **Shadow Elevations (`tonalElevation = 0.dp` everywhere):**
  - Top-1 Centre card: `4.dp` resting / `1.dp` pressed / `0.dp` disabled
  - Top-2 & Top-3 cards: `2.dp` resting / `1.dp` pressed / `0.dp` disabled
  - `Speak` button: `4.dp` resting / `1.dp` pressed / `0.dp` disabled
  - `SolidPanel` cards & SOS bar: `0.dp` (clean crisp border separation)
- **Typography & Vertical Budget (1080×2400 compact-safe, `18.sp+` primary copy):**
  - App brand (`Lazarus`): `22.sp` Bold (`PrimaryText`)
  - Candidate words: Top-1 `22.sp` Bold, Top-2 / Top-3 `20.sp` Bold (`PrimaryText`)
  - Sentence text: `20.sp` SemiBold (`PrimaryText`); localized preview `18.sp` Medium (`FocusRing`)
  - `Speak` / `Speaking…` label: `19.sp` Bold (`SpeakLabel`)
  - `SOS · Call nurse` label: `18.sp` Bold (`SosText`)
  - Supporting cues (`Top-1/2/3`, `Your sentence`, `Look ↑ to retry`, `Learning your lips`, status pills): `12–16.sp` SemiBold/Bold sized so all locked `smoke_e2e_core.py` labels fit cleanly above the fold on `1080×2400` without hiding camera or SOS.

---

## 4. Post-Confirm Motion & Reduced-Motion Degradation

**Hard Safety Rule:** **ZERO idle looping animation** anywhere near the 3 candidate cards, and **ZERO motion while choosing**. Every motion below is strictly **post-confirm** or **active-TTS** driven, and degrades cleanly when `rememberReducedMotionEnabled()` is true (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`).

| Trigger | Motion Specification | Reduced-Motion Behavior |
|---|---|---|
| **1. Clay press-in & spring-back** | Tap OR gaze-confirm on any candidate card (or Speak button): press-in `scale = 0.95f` (`70 ms`), spring rebound back to `1.0f` (`dampingRatio = 0.55f`, `stiffness = Spring.StiffnessMediumLow`, `~240 ms` settle). | Instant state change (`scale = 1f`, no spring). |
| **2. Confirmed word fly-in to sentence bar** | Only when `sentenceWords.size` increments by `+1` (never on Undo/Clear): newest word pill glides upward `translationY: 36.dp -> 0.dp`, `scale: 0.85f -> 1.0f`, `alpha: 0f -> 1f` (`~280 ms` critically/lightly damped spring). | Immediate appearance in sentence bar (`0 ms`). |
| **3. `"Learning your lips"` notch fill + glow + `"+1"`** | Only when `learningStats.totalConfirmedWords` increases: progress notch fills smoothly (`360 ms`), one-shot warm calm-teal/gold border glow fades out over `650 ms`, and a crisp `"+1"` badge floats upward (`-22.dp`) and fades out over `750 ms`. Strictly one-shot, zero looping. | Progress bar snaps to new fill; no glow or floating badge. |
| **4. Soft Speak ripple while TTS plays** | Only while `isSpeaking == true`: gentle expanding concentric calm-teal ring (`1.0x -> 1.18x`, alpha `0.38 -> 0.0`, `900 ms` per ring) inside/around the Speak clay button; stops immediately when `isSpeaking == false`. | Static icon + `"Speaking…"` label only; zero ripple. |

---

## 5. Shared Glass Primitives (`LazarusGlassSurface.kt`)

Exported for both **Task 1 (Word Mode)** and **Task 2 (`EmergencyMenuScreen.kt`)**:
- `rememberReducedMotionEnabled(): Boolean`
- `LazarusWarmBackdropBox(modifier, shape, content: @Composable BoxScope.(glassEnabled: Boolean, hazeState: HazeState) -> Unit)`
- `LazarusGlassBar(modifier, shape, blurRadius = 18.dp, tint = LazarusColors.FrostedBackdropOverlay, borderColor, content)`
- `LazarusGlassOverlay(modifier, hazeState, shape, blurRadius = 18.dp, tint = LazarusColors.FrostedBackdropOverlay, borderColor, content)`
- `LazarusClayCard(modifier, containerColor, contentColor, shape, border, pressed, enabled, shadowElevation, onClick, content)`
