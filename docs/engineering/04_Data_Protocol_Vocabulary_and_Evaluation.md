# 04 — Data Requirements, Curated Vocabulary, Recording Protocol & Evaluation

## 1. Curated ICU Word Box (40 Core + 60 Extended = 100 Words)

Following the locked strategy (`04_Final_Product_Spec.md`), start with the **40-word Core** (which covers all demo sentences and emergency communication), validate Top-3 ≥ 85% on fresh recordings, and expand to the **100-word Full Box** only while accuracy holds. The machine-readable master file is `scripts/icu_vocab_v1.json`.

### Tier 1: Core 40 Words (Day-1 Mandatory Baseline)

| Category | Words |
|---|---|
| **Pronouns & Verbs (10)** | `i`, `you`, `need`, `want`, `feel`, `call`, `help`, `stop`, `wait`, `please` |
| **Critical Needs & Medical (14)** | `water`, `pain`, `nurse`, `doctor`, `family`, `medicine`, `breath`, `blanket`, `pillow`, `toilet`, `food`, `sleep`, `cough`, `suction` |
| **States & Modifiers (10)** | `yes`, `no`, `hot`, `cold`, `tired`, `better`, `worse`, `more`, `less`, `now` |
| **Body & Comfort (6)** | `head`, `chest`, `throat`, `stomach`, `light`, `music` |

### Tier 2: Extended 60 Words (Expand After Core Passes ≥85% Top-3)

| Category | Words |
|---|---|
| **Medical & Comfort (20)** | `oxygen`, `mouth`, `dry`, `itchy`, `dizzy`, `nausea`, `fever`, `bleeding`, `swollen`, `tight`, `tube`, `mask`, `bed`, `chair`, `up`, `down`, `left`, `right`, `sit`, `turn` |
| **People & Social (12)** | `mother`, `father`, `brother`, `sister`, `wife`, `husband`, `child`, `friend`, `thank`, `sorry`, `love`, `okay` |
| **Questions & Time (14)** | `what`, `where`, `when`, `who`, `why`, `how`, `time`, `today`, `morning`, `night`, `soon`, `later`, `again`, `done` |
| **Actions & Objects (14)** | `open`, `close`, `wash`, `wipe`, `drink`, `eat`, `read`, `phone`, `glasses`, `fan`, `window`, `quiet`, `loud`, `home` |

### Viseme-Collision Audit Findings (From VM Exp 6)

Programmatic viseme mapping identified **5 colliding pairs in the Core 40** (`need/less`, `want/wait`, `call/head`, `no/now`, `hot/cold`) and **13 collision groups in the Full 100** (e.g., `pain/bed`, `light/tight/night`, `want/wait/what/when/read`).

**Engineering Mitigation:**
- Never expect raw lip-reading alone to reach 100% Top-1 on colliding pairs.
- Verify that the **N-gram LM** (`I` → boosts `need/want`; `feel` → boosts `hot/cold/tired`) pushes the intended word to #1 or #2, and **Top-3 Gaze Confirmation** guarantees the user selects the exact intended word.
- Include colliding pairs explicitly in the Day-1 evaluation confusion matrix to verify honest reporting for judges.

---

## 2. Emergency Phrase Menu (8 Instant Phrases, Multilingual Offline)

All 8 phrases are pre-translated offline in English (`en-IN`), Hindi (`hi-IN`), and Kannada (`kn-IN`) inside `scripts/icu_vocab_v1.json` (extensible to Tamil, Telugu, Malayalam, Marathi, Bengali, Gujarati, Punjabi for the 10-language capability):

| ID | Trigger Word | English (`en-IN`) | Hindi (`hi-IN`) | Kannada (`kn-IN`) |
|---|---|---|---|---|
| `P01` | `pain` | I am in pain. | मुझे दर्द हो रहा है। | ನನಗೆ ನೋವಾಗುತ್ತಿದೆ. |
| `P02` | `water` | I need water. | मुझे पानी चाहिए। | ನನಗೆ ನೀರು ಬೇಕು. |
| `P03` | `nurse` | Please call the nurse. | कृपया नर्स को बुलाइए। | ದಯವಿಟ್ಟು ನರ್ಸ್ ಅವರನ್ನು ಕರೆಯಿರಿ. |
| `P04` | `help` | I need help right now. | मुझे अभी मदद चाहिए। | ನನಗೆ ಈಗಲೇ ಸಹಾಯ ಬೇಕು. |
| `P05` | `breath` | I cannot breathe properly. | मुझे सांस लेने में दिक्कत हो रही है। | ನನಗೆ ಸರಿಯಾಗಿ ಉಸಿರಾಡಲು ಆಗುತ್ತಿಲ್ಲ. |
| `P06` | `blanket` | I am cold, I need a blanket. | मुझे ठंड लग रही है, कंबल चाहिए। | ನನಗೆ ಚಳಿಯಾಗುತ್ತಿದೆ, ಕಂಬಳಿ ಬೇಕು. |
| `P07` | `toilet` | I need to use the toilet. | मुझे शौचालय जाना है। | ನನಗೆ ಶೌಚಾಲಯಕ್ಕೆ ಹೋಗಬೇಕು. |
| `P08` | `family` | Please call my family. | कृपया मेरे परिवार को बुलाइए। | ದಯವಿಟ್ಟು ನನ್ನ ಕುಟುಂಬದವರನ್ನು ಕರೆಯಿರಿ. |

*(For built sentences in Word Mode: English speaks directly via offline TTS; Hindi/Kannada phrase-template substitution handles common patterns like `"I need <X>"` → `"मुझे <X_hi> चाहिए"` / `"ನನಗೆ <X_kn> ಬೇಕು"` completely offline via a 100-word bilingual lookup table!)*

---

## 3. Silent-Speech Recording Protocol (Day 1 — Friday, Dec 11)

**Golden Rule:** Record **100% silently mouthed speech** (no vocalization, no whispering audio). Voiced recordings create a domain shift that degrades live silent performance.

### Hardware & Framing Setup
- **Device:** Primary demo Android phone mounted on a rigid phone stand/tripod (never handheld during enrollment).
- **Distance & Angle:** 55–70 cm from face, front camera at eye level (0°–10° pitch), matching `Lazarus_Hero.jpg`.
- **Lighting:** Even front/overhead indoor lighting; avoid strong backlighting (windows behind head). Record at least 1 test session under slightly different room lighting to verify cross-lighting robustness.
- **Format:** Record using our built-in **Lazarus Data Recorder screen** (inside the Android app!) so that every recorded clip saves **the exact same MediaPipe 478 landmarks, 52 blendshapes, and aligned `96×96` uint8 mouth crops** that live inference consumes. Zero video-codec mismatch!

### Recording Workload (Per Teammate)

| Dataset Split | Scope | Reps / Item | Total Clips | Est. Time | Purpose |
|---|---|---|---|---|---|
| **Core Train (Enrollment)** | 40 Core words | 5 silent reps | 200 clips | ~10 min | Build personal prototypes & DTW templates |
| **Core Test (Fresh Session)** | 40 Core words | 2 silent reps | 80 clips | ~4 min | **Separate session** (30+ min later or different lighting/seat) for honest Day-1 Go/No-Go |
| **OOV Rejection Set** | 15 out-of-box words (e.g., `elephant`, `computer`, `bangalore`, `umbrella`) + 10 non-speech motions (yawn, smile, swallow) | 2 reps | 50 clips | ~3 min | Calibrate $\tau_{\text{sim}}$ and $\tau_{\text{top3}}$ so "Not sure" triggers reliably |
| **Extended 60 (Conditional)** | 60 Extended words | 5 silent reps | 300 clips | ~15 min | Record **only after** Core 40 passes ≥85% Top-3 |
| **Advanced Sentences (Stretch)** | 15 full 3–5 word ICU sentences | 2 reps | 30 clips | ~4 min | Benchmark Auto-AVSR INT8 ONNX + Prefix-Trie CTC decoder |

### Clip Capture Discipline
- Show 1-second visual countdown (`3..2..1 -> MOUTH`) with a crisp progress bar (1.2 s window).
- Start and end each word with lips in a neutral closed/relaxed resting state (150 ms pre- and post-buffer).
- Mouth clearly at natural conversational speed (do not exaggerate artificially—natural silent mouthing generalizes better during live demo under stress).

---

## 4. Reproducible Evaluation Methodology & Go/No-Go Metrics

All metrics are computed strictly on the **Fresh Session Test Split** (never on training shots!) by `ml-python/eval_suite.py`:

| Metric | Definition | Day-1 Go Threshold | Reporting Rule for Judges |
|---|---|---|---|
| **Top-1 Accuracy** | Exact match at rank 1 (lip only vs. lip + LM) | ≥ 65% (40 words) | Report exact measured % on healthy teammates |
| **Top-3 Recall** | True word appears in top-3 gaze cards | **≥ 85%** (40 words) | Primary accuracy KPI from locked spec |
| **Online Learning Gain** | Top-1 accuracy on 10 initially hard words before vs. after 3 confirmed picks | **+10% to +20% absolute gain** | Drives the live "Learning Your Lips" demo |
| **OOV Rejection Rate** | % of OOV words & non-speech motions rejected as *"Not sure, try again"* | **≥ 85% rejected** (≤15% false accept) | Proves safety claim |
| **In-Vocab False Reject** | % of valid Core words wrongly rejected as "Not sure" | **≤ 10%** | Ensures smooth UX |
| **Gaze Pick Accuracy** | 30 randomized L/C/R targets per person | **≥ 90% correct** | Core hands-free usability gate |
| **Gaze False-Positive Rate** | 2 minutes natural reading + blinking + looking around | **0 accidental picks** | Mandatory Midas-touch safety gate |
| **End-to-End Word Latency** | Mouth-stop (VAD end) → Top-3 cards rendered on demo phone | **≤ 800 ms** (target <400 ms) | Measured via Android `SystemClock.elapsedRealtime()` |
