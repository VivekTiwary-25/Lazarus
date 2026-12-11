# Lazarus HACK-Z 2026 Pitch Deck Visuals

> **Docs-only presentation asset pack (zero Kotlin/Android edits).** All four visuals are full-bleed **16:9 widescreen PNGs (`1344×756`)** styled in Lazarus's Warm Linen & Calm Teal clinical palette (`#F4F0E7`/`#F6F4EF` canvas, `#FFFCF5`/`#FFFFFF` high-contrast cards, `#102027`/`#18222F` deep-ink typography, `#145952`/`#124C45` calm clinical teal, `#DCECE7`/`#D8E8DF` soft-sage highlights, and `#A62632` crimson reserved strictly for error/SOS callouts). Zero real user photographs; zero cloud dependencies claimed.
>
> *Prototype tested on healthy volunteers — not a medical device.*

---

## 1. System Architecture — "100% Offline On-Device Pipeline"

![Lazarus 100% Offline On-Device Pipeline](./pitch_architecture_diagram.png)

- **File:** `docs/ui-mockups/pitch_architecture_diagram.png` (`1344×756`, 16:9 PNG)
- **What it shows:** End-to-end 4-stage offline pipeline running on a standard Android phone:
  1. **Lips Suggest:** Front camera (`MediaPipe GPU · 25–27 fps`) → `96×96` mouth crop + `128-D` lip features → `768-D` INT8 ONNX + DTW Hybrid (`317 ms`) → **Top-3 Words** (`79%` w/ lighting norm · `87%` w/ ICU LM).
  2. **Eyes Confirm:** 5-second gaze calibration → `Top-1` Centre · `Top-2` Left · `Top-3` Right · Blink-gated dwell + **Centre Re-Arm (`900 ms`)** · **Look Up = Retry**.
  3. **Phone Learns:** Confirmed pick updates local Room DB & ICU N-gram LM (`43% → 69%` Top-3 over 1–5 takes) · **Atomic Undo** rolls back both the word and the learning update.
  4. **Phone Speaks:** Explicit **Speak chip only** (Word Mode never auto-speaks) · **Offline EN / हिंदी / ಕನ್ನಡ** Emergency fallback · **Airplane Mode — Zero Cloud**.

### Slide Placement Tips
- **Deck slot:** Place directly after the Problem / Solution framing slide (around **Slide 4–5**, right before the live Airplane Mode phone demo).
- **Layout:** Drop in **full-bleed 16:9** (no extra slide title box or cluttered overlay text needed — the visual already carries the Lazarus header, Airplane Mode badge, and disclaimer footer).
- **20-second presenter cue:** Point left-to-right across the 4 cards: *"Lips suggest three candidates, eyes confirm the intended word, the phone adapts locally in Room DB without leaving the device, and speech triggers only when the user explicitly selects Speak — completely in Airplane Mode."*
- **Q&A backup anchor:** Keep this slide ready if judges ask about on-device latency (`317 ms` median on INT8 ONNX CPU EP), privacy (zero cloud, no raw video uploaded), or multilingual offline speech (`EN / हिंदी / ಕನ್ನಡ`).

---

## 2. Safety Storyboard — "Safety by Design: The Centre Re-Arm Rule"

![Lazarus Safety by Design: The Centre Re-Arm Rule](./pitch_centre_rearm_diagram.png)

- **File:** `docs/ui-mockups/pitch_centre_rearm_diagram.png` (`1344×756`, 16:9 PNG)
- **What it shows:** 3-panel storyboard illustrating how Lazarus prevents accidental gaze selections and unintended speech:
  1. **Problem:** Eyes rest naturally at the **Centre** while mouthing a word; a naive gaze UI immediately auto-confirms `Top-1` by mistake.
  2. **Centre Re-Arm Rule:** On entering Top-3 confirmation, `Top-1` Centre starts **LOCKED** (`"Hold 900 ms or glance away & back to arm"`), while the **Blink Gate** pauses dwell progress during natural blinks.
  3. **Intentional Speech Only:** The user deliberately arms and dwells to append `"blanket"` into `I → need → blanket`; Word Mode **never auto-speaks**, and only the explicit **Speak** chip speaks `"I need blanket"` offline.

### Slide Placement Tips
- **Deck slot:** Place immediately after the Architecture slide or right after the live demo as the **Human-Factors / Safety Deep-Dive slide** (around **Slide 6–7**).
- **Layout:** Drop in **full-bleed 16:9**; the red-to-teal visual progression naturally guides judges' eyes from the classic Midas-touch hazard on the left to intentional, zero-accidental-speech confirmation on the right.
- **20-second presenter cue:** Walk through the three panels: *"Placing Top-1 in the centre minimizes eye strain, but creates a Midas-touch trap because your eyes are already there when you finish mouthing. Our Centre Re-Arm Rule locks Top-1 until you hold steady for 900 milliseconds or glance away and back, pauses dwell whenever you blink, and keeps speech gated behind an explicit Speak action."*
- **Pairing note:** If showing a live UI mockup alongside the deck, pair these visuals with Option A (`docs/ui-mockups/option_a_word.png`) for an identical Warm Linen & Calm Teal visual system.

---

## 3. On-Device Few-Shot Learning Curve — "Learns Your Lips On-Device — Zero Cloud Training"

![Lazarus On-Device Few-Shot Learning Curve](./pitch_learning_curve_slide.png)

- **File:** `docs/ui-mockups/pitch_learning_curve_slide.png` (`1344×756`, 16:9 PNG, lossless)
- **What it shows:** Real 40-word personalization curve measured on Vivek's face on Realme `RMX3392` (`81` held-out clips, Engine A few-shot evaluation from `BUILD_LOG.md` §2B) paired with Lazarus's three on-device safety and adaptation primitives:
  - **Measured Few-Shot Top-3 Curve (Left Data Card):** `1 take: 43.2%` → `2 takes: 51.9%` → `3 takes: 60.5%` → `4 takes: 66.7%` → `5 takes: 69.1%` (**`+25.9 pts` in 5 takes · no backprop on phone**), plus the Hybrid (`ONNX + DTW`) context line (`74.1%` baseline · `75.3%–79.0%` with per-clip lighting norm).
  - **On-Device Adaptation & Safety Pillars (Right 3 Cards):**
    1. **Personal Prototype Update:** Confirmed picks update the local Room DB & 768-D prototype in milliseconds.
    2. **Atomic Undo:** Removes the word AND rolls back its learned exemplar + language-model count.
    3. **OOV Safety Gate:** Unknown words show `"Not sure, try again"` — nothing is spoken or learned.

### Slide Placement Tips
- **Deck slot:** Place right after the Safety / Centre Re-Arm slide as the **Evidence & On-Device Personalization slide** (around **Slide 8**, leading into Traction / Benchmarked Results).
- **Layout:** Drop in **full-bleed 16:9**; the left-to-right split lets judges scan the monotonic `+25.9 pts` curve immediately, then verify *how* personalization stays private, reversible, and OOV-safe on the right.
- **20-second presenter cue:** *"Every patient mouths words differently, especially when fatigued. On 81 held-out test clips from a 40-word vocabulary on a stock Android phone, Top-3 accuracy rises from 43.2% with a single take to 69.1% by take five — a 25.9-point jump with zero cloud training or on-device backprop. Pairing ONNX with DTW pushes baseline Top-3 to 74.1%, and Atomic Undo plus the OOV Safety Gate make sure mistakes are never learned."*
- **Q&A backup anchor:** Keep this slide handy if judges ask how the model adapts per speaker without gradient updates, how misrecognitions avoid poisoning the user's profile (Atomic Undo + OOV gate), or where the numbers come from (Realme `RMX3392`, 81 held-out clips, 40 canonical ICU words).

---

## 4. Elderly & Bedside ICU Ergonomics — "Designed for Fatigued Bedside Users"

![Lazarus Designed for Fatigued Bedside Users](./pitch_elderly_icu_ergonomics.png)

- **File:** `docs/ui-mockups/pitch_elderly_icu_ergonomics.png` (`1344×756`, 16:9 PNG, lossless)
- **What it shows:** 2×2 grid of Lazarus's four bedside human-factors pillars built for fatigued, low-mobility, or multilingual hospital users:
  1. **Large Legible Targets:** 18pt+ typography, generous touch & gaze zones, WCAG AAA solid text panels (`>= 7.8:1` contrast).
  2. **Never Colour Alone:** Every state pairs Colour + Icon + Plain Word (`Face Locked`, `Listening`, `Locked / Armed`, `SOS`).
  3. **Hands-Free + Touch Backup:** 5-second gaze calibration, blink-gated dwell, `Look Up = Retry`, plus instant tap fallback.
  4. **Offline Emergency in 3 Languages:** Bundled offline audio in `English · हिंदी · ಕನ್ನಡ` — instant playback in Airplane Mode.

### Slide Placement Tips
- **Deck slot:** Place directly after the Learning Curve slide or immediately before the Closing / Impact slide as the **Accessibility & Indian-Hospital Readiness slide** (around **Slide 9**).
- **Layout:** Drop in **full-bleed 16:9**; the 2×2 soft-clay card layout reads cleanly from the back of an auditorium and highlights multilingual `English · हिंदी · ಕನ್ನಡ` Emergency readiness at a glance.
- **20-second presenter cue:** *"Intubated and bedside users are often elderly, fatigued, and under harsh ward lighting. We built every screen around WCAG AAA legibility, redundant colour-plus-icon-plus-word states, hands-free gaze with instant touch fallback, and bundled offline Emergency speech in English, Hindi, and Kannada that plays immediately even in Airplane Mode."*
- **Pairing note:** Pairs seamlessly with Slide 2 (`pitch_centre_rearm_diagram.png`) and the Option A UI mockups (`docs/ui-mockups/option_a_word.png`, `option_a_emergency.png`) for a consistent Warm Linen & Calm Teal narrative.

---

## Verification Checklist
- [x] All four pitch visuals generated exclusively with Nano Banana (`image-generator`) and exported as valid lossless 16:9 PNGs (`1344×756`, `89 50 4E 47`, > 800 KB each).
- [x] Visually inspected via `read_file`: crisp spelling, exact measured learning-curve values (`43.2%`, `51.9%`, `60.5%`, `66.7%`, `69.1%`), all labels cleanly inside card margins, crisp `English · हिंदी · ಕನ್ನಡ` Devanagari & Kannada glyphs, clean custom teal vector icons (zero tofu boxes).
- [x] Zero real user photographs; zero Kotlin/Android/Python source files modified.
- [x] Zero banned hype terms or unverified point deltas (verified with case-insensitive regex check: 0 matches); explicit *"Prototype tested on healthy volunteers — not a medical device."* disclaimer present on all four slides and in this guide.
