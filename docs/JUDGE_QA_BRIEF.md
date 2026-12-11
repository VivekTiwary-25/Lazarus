# Lazarus — Judge Q&A Brief

**Stage disclosure:** Lazarus is a low-cost bedside communication aid prototype tested on healthy volunteers. It is **not a medical device** and has not been clinically validated on intubated ICU patients. Recorded-clip recognition results below are not live clinical performance.

## Safety & Clinical Boundaries

### 1. Would you put this in an ICU today?
**25-Second Spoken Answer:** Not as a clinical product. This is a low-cost bedside communication aid prototype tested on healthy volunteers, not a medical device. We have not clinically validated it with intubated ICU patients. It is a research demonstration; a clinical usability study and safety review come before any deployment.

**Evidence / Code Anchor:** `BUILD_LOG.md` §2; `docs/PITCH_CHEATSHEET.md` disclosure.

### 2. What stops an accidental look from making it speak, especially in an emergency?
**25-Second Spoken Answer:** In Word Mode, a word pick builds the sentence but never speaks it; the person must tap Speak or deliberately dwell on the Speak chip. Emergency cards are different: a tap or full dwell plays the phrase immediately, while the SOS bar only opens the menu. These are safeguards, not a guarantee against accidental activation. The live Midas Touch trial is still pending.

**Evidence / Code Anchor:** `android/core-contracts/src/main/kotlin/com/lazarus/contracts/StateContracts.kt` (`LazarusEvent`, mode rules); `BUILD_LOG.md` §§1–2. Two-minute Midas Touch trial: **[Pending 02:30 live benchmark]**.

### 3. What if someone mouths a word outside the vocabulary?
**25-Second Spoken Answer:** The gate can reject low-confidence or low-motion input with “Not sure, try again.” It is not foolproof: in recorded evaluation it rejected 45.0% of 40 out-of-vocabulary clips, while falsely rejecting 9.9% of in-vocabulary test clips. A miss can still produce a wrong candidate, which is why the person reviews and explicitly speaks.

**Evidence / Code Anchor:** `android/core-vsr/src/main/kotlin/com/lazarus/vsr/OovRejectionGate.kt` (`evaluate`); `BUILD_LOG.md` §2A, calibrated hybrid at threshold 0.868.

### 4. If it learns a wrong pick, does Undo actually correct the learning?
**25-Second Spoken Answer:** Undo removes the last selected word from the sentence and rolls back the exemplar and language-model count associated with that confirmation. The classifier recomputes the affected prototype from the remaining examples. It cannot take back audio already heard, so users should review before they choose Speak.

**Evidence / Code Anchor:** `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalizationRepository.kt` (`RoomPersonalizationRepository`); `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalClassifier.kt` (`removeExemplar`, `recomputePrototype`); `BUILD_LOG.md` §1.

## Visual Speech Recognition & Personalization

### 5. With modest accuracy, why would anyone use this?
**25-Second Spoken Answer:** On 81 held-out recordings from one speaker across 40 words, the hybrid put the right word in its top three 74.1% of the time, but top one was only 39.5%. We show three candidates for gaze or touch selection, and an ICU n-gram can use sentence context to rerank them. If the word is absent, retry; this is not unrestricted speech recognition.

**Evidence / Code Anchor:** `BUILD_LOG.md` §2A, 80/20 hybrid without language model; `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalClassifier.kt` (`score`). The separate language-model evaluation uses canonical seed sentences, not free speech.

### 6. Why use two recognition engines instead of one?
**25-Second Spoken Answer:** The visual encoder captures a learned representation of the mouth clip; the articulatory engine compares landmark motion over time. The hybrid combines their scores so each provides a different signal. On our recorded test the calibrated mix prioritizes the visual encoder, but the result is still imperfect and needs user confirmation.

**Evidence / Code Anchor:** `android/core-vsr/src/main/kotlin/com/lazarus/vsr/OnnxVisualEncoder.kt` (`OnnxVisualEncoder`, 768-D INT8); `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalClassifier.kt` (`score`, 80/20 fusion); `BUILD_LOG.md` §2A, 128-D DTW.

### 7. What happens when hospital lighting differs from your demo room?
**25-Second Spoken Answer:** The encoder subtracts each clip's average brightness before inference, which is intended to reduce sensitivity to uniform brightness shifts. That does not solve shadows, occlusion or every lighting change. We still need controlled testing across hospital and venue conditions before claiming robust performance.

**Evidence / Code Anchor:** `android/core-vsr/src/main/kotlin/com/lazarus/vsr/OnnxVisualEncoder.kt` (`OnnxVisualPreprocessor.packTensor`); `android/core-vsr/src/test/kotlin/com/lazarus/vsr/OnnxVisualPreprocessorTest.kt` (`constantBrightnessShiftsLeavePackedTensorUnchanged`). The supplied `BUILD_LOG.md` does not document a normalized 79.0% result or a +4.9 percentage-point gain; do not present either as verified.

### 8. Does personalizing mean training a neural network on the phone?
**25-Second Spoken Answer:** No backpropagation is needed on the phone. Confirmed examples are stored locally, and the classifier compares new clips with stored examples and an updated per-word prototype. In the recorded Engine A evaluation, top-three accuracy rose from 43.2% with one example per word to 69.1% with five, on the same 81 held-out clips.

**Evidence / Code Anchor:** `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalClassifier.kt` (`addExemplar`, `recomputePrototype`); `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalizationRepository.kt`; `BUILD_LOG.md` §2B, one speaker, 40 words.

## Gaze Tracking & Centre Re-Arm Rule

### 9. If my eyes rest on the middle option, won't it pick itself?
**25-Second Spoken Answer:** Centre starts unarmed when selection activates or after a pick. Looking away arms it; alternatively, a steady centre gaze arms it after a 900-millisecond settling grace, and then a dwell can confirm. This delays an accidental pick but does not prevent one if someone keeps staring at centre. Live accuracy and Midas Touch results are still pending.

**Evidence / Code Anchor:** `android/core-gaze/src/main/kotlin/com/lazarus/gaze/GazeSelectorImpl.kt` (`updateArming`, `processFrame`); `BUILD_LOG.md` §§1–2. Live 30-pick gaze accuracy and two-minute Midas Touch trial: **[Pending 02:30 live benchmark]**.

### 10. What about blinking, turning my head, or losing the camera view?
**25-Second Spoken Answer:** Blink frames do not advance dwell, and longer blinks clear dwell progress. The gaze signal includes a head-yaw correction; if the face is lost, the app resets gaze tracking and stops processing that frame. A head turn is not a guaranteed safety lockout, so positioning and live testing matter; touch remains a backup.

**Evidence / Code Anchor:** `android/core-gaze/src/main/kotlin/com/lazarus/gaze/GazeSelectorImpl.kt` (`processFrame`, `rawFusedGaze`, `onFaceLost`); `android/app/src/main/kotlin/com/lazarus/app/LazarusViewModel.kt` (`onTelemetry`).

### 11. Can an older or fatigued person actually operate it?
**25-Second Spoken Answer:** The roughly five-second calibration asks the user to look centre, left and right, and touch is available as a backup. The interface uses large text in key controls, calm colours, and icons with text rather than colour alone. These are accessibility design choices, not evidence of usability for older or ICU patients; that needs study.

**Evidence / Code Anchor:** `android/core-gaze/src/main/kotlin/com/lazarus/gaze/GazeSelectorImpl.kt` (`feedCalibrationFrame`); `android/app/src/main/kotlin/com/lazarus/app/ui/EmergencyMenuScreen.kt` and `android/app/src/main/kotlin/com/lazarus/app/ui/components/HeroWordModeWidgets.kt` (18sp and 20sp examples). No claim that every label meets an 18pt minimum.

## Offline Privacy & Edge Performance

### 12. Is it really private and usable with the network off?
**25-Second Spoken Answer:** The intended core workflow runs on the phone: local camera processing, local recognition, Room personalization and offline speech. The app manifest requests camera access, not internet, and disables backup. We have not yet signed off the complete Airplane Mode flow in three consecutive live runs. We also cannot claim app-level database encryption from the current Room setup.

**Evidence / Code Anchor:** `android/app/src/main/AndroidManifest.xml`; `android/core-vsr/src/main/kotlin/com/lazarus/vsr/db/LazarusDatabase.kt` (`build`, ordinary Room database); `BUILD_LOG.md` §§1–2. Three consecutive Airplane Mode Finish Line runs: **[Pending 02:30 live benchmark]**.

### 13. Why not use the faster accelerator provider?
**25-Second Spoken Answer:** We measured rather than assuming. On the Realme RMX3392 with four threads, the INT8 encoder's median was 317.3 milliseconds on the CPU provider versus 413.2 milliseconds with XNNPACK, so CPU is the default. The observed overhead is associated with this model's quantized operations; that result should not be generalized to every phone or model.

**Evidence / Code Anchor:** `BUILD_LOG.md` §2C, 20 runs per provider, Dimensity 920; `android/core-vsr/src/main/kotlin/com/lazarus/vsr/OnnxVisualEncoder.kt` (`useXnnpack`, QLinear/ConvInteger comment). This is encoder latency, not end-to-end response time.

### 14. Can English, Hindi and Kannada speech work without internet?
**25-Second Spoken Answer:** Emergency phrases use bundled audio in all three languages, so they do not need a network voice. The app also uses offline Android text-to-speech for built sentences where a suitable voice is available. Arbitrary Kannada Word Mode speech needs an offline Kannada pack whose availability on the demo phone is not yet verified.

**Evidence / Code Anchor:** `BUILD_LOG.md` §§1, 2C and 5: 24 bundled English, Hindi and Kannada WAVs; offline emergency playback checked for P02 in each language; English sentence TTS measured on RMX3392. Do not claim every clip or arbitrary Kannada sentence was played in that phone test.

## Limitations & Post-Hackathon Roadmap

### 15. Where does it fail, and how representative is your evidence?
**25-Second Spoken Answer:** Similar-looking lip movements can be confused, lighting and camera placement can change the input, and the rejection gate misses unfamiliar words. Our recognition numbers come from one healthy speaker's recorded clips, not intubated patients or a broad population. They do not establish clinical performance or a live success rate.

**Evidence / Code Anchor:** `BUILD_LOG.md` §2A: 321 clips from Vivek on RMX3392, split into 200 train, 81 test and 40 out-of-vocabulary clips; no-language-model hybrid and rejection results.

### 16. What would you do after the hackathon, and what hardware is needed?
**25-Second Spoken Answer:** The core prototype uses an Android phone with a front camera; a bedside mount could help keep the view stable. Next we would enroll and evaluate multiple speakers in varied conditions, then pursue an appropriately approved clinical usability study. External compute over a cable is an optional future direction, not a demonstrated core capability or a substitute for validation.

**Evidence / Code Anchor:** `BUILD_LOG.md` §§1–2, RMX3392 phone results; `docs/product/04_Final_Product_Spec.md` §§Modes and Stretch design notes (external compute proposed as stretch).
