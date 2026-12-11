# Lazarus HACK-Z 2026 Pitch Deck Visuals

> **Docs-only presentation asset pack (zero Kotlin/Android edits).** Both visuals are full-bleed **16:9 widescreen PNGs (`1344×756`)** styled in Lazarus's Warm Linen & Calm Teal clinical palette (`#F4F0E7` canvas, `#FFFCF5` high-contrast cards, `#18222F` charcoal-navy typography, `#124C45` deep clinical teal, `#D8E8DF` sage-teal highlights, and `#A62632` crimson reserved strictly for the error callout). Zero real user photographs; zero cloud dependencies claimed.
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

## Verification Checklist
- [x] Both diagrams generated with Nano Banana (`image-generator`) and exported as valid lossless 16:9 PNGs (`1344×756`, > 950 KB each).
- [x] Visually inspected via `read_file`: crisp spelling, legible projector typography, accurate technical metrics, clean `EN / हिंदी / ಕನ್ನಡ` glyphs, zero garbled labels.
- [x] Zero real user photographs; zero Kotlin/Android source files modified.
- [x] Zero banned hype terms (verified with case-insensitive regex check); explicit *"Prototype tested on healthy volunteers — not a medical device."* disclaimer present on both slides and in this guide.
