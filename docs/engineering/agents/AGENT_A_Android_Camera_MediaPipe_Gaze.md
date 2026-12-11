# AGENT BRIEF — TRACK A: Android Vision, MediaPipe, Mouth ROI & Eye-Gaze

**Owned Modules (EDIT ONLY THESE):** `android/core-vision/`, `android/core-gaze/`  
**Read-Only Reference:** `android/core-contracts/`, `03_ML_Pipeline_Models_and_Personalization.md`, `05_Interface_Contracts_and_Repo_Blueprint.md`

## 1. Mission
Build the single-pass, real-time (25–30 fps) front-camera vision and eye-gaze pipeline on Android using CameraX and MediaPipe Face Landmarker (`face_landmarker.task`, 3.76 MB FP16). One camera feed must produce:
1. Upright, un-mirrored `96×96` grayscale mouth ROI crops matching the exact bit-for-bit Python parity contract.
2. `128-D` Procrustes-normalized articulatory feature vectors (20 lip landmarks + 18 mouth/jaw blendshapes + 6 geometric ratios + 64 $\Delta$ velocities).
3. Visual Speech Activity Detection (V-VAD) with a **5-frame pre-roll circular buffer** that emits `CapturedClip` (`12..45` frames).
4. A calibrated, blink-gated Left / Centre / Right / Up-Retry eye-gaze selector (`GazeSelector`) with 750 ms dwell progress and 0 accidental triggers during natural reading/blinking.
5. 9 neutral-spot face-recognition overlay dots (kept OFF pupils and lips per UX spec) + face bounding box for Compose UI rendering.

## 2. Dependencies to Add
- `androidx.camera:camera-camera2:1.4.0`, `camera-lifecycle:1.4.0`, `camera-view:1.4.0`
- `com.google.mediapipe:tasks-vision:latest.release` (bundle `face_landmarker.task` in `app/src/main/assets/models/`)

## 3. Exact Implementation Requirements

### Module `:core-vision`
1. **CameraX Pipeline (`LazarusCameraPipeline.kt`):**
   - Front camera (`LENS_FACING_FRONT`), target resolution `640×480`, `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST`.
   - Convert `ImageProxy` to upright `Bitmap` using `imageInfo.rotationDegrees`. **Do NOT horizontally mirror** the analysis bitmap (keep canonical orientation matching Python/LRW/LRS3; only mirror the preview display if desired).
2. **MediaPipe Face Landmarker (`FaceTracker.kt`):**
   - `RunningMode.LIVE_STREAM`, `numFaces = 1`, `outputFaceBlendshapes = true`, `outputFacialTransformationMatrixes = true`, GPU delegate with automatic CPU fallback.
   - Extract 9 neutral-spot overlay dots (normalized `[0,1]`): forehead (`10`), glabella (`168`), outer-left eye (`127`), outer-right eye (`356`), left cheek (`50`), right cheek (`280`), left mouth corner (`61`), right mouth corner (`291`), chin (`152`).
3. **Exact `96×96` Mouth ROI Affine Warp (`MouthRoiExtractor.kt`):**
   - Left eye center = mean of landmarks `33, 133`; Right eye center = mean of `362, 263`; Mouth center = mean of `61, 291, 13, 14`.
   - Compute eye angle $\theta = \text{atan2}(y_R - y_L, x_R - x_L)$ and inter-ocular distance $d_{\text{eye}}$.
   - Scale $s = 48.0 / (0.55 \cdot d_{\text{eye}})$. Build Android `Matrix` rotating by $-\theta$ (degrees), scaling by $s$, translating Mouth Center to `(48f, 48f)`.
   - Draw into `96×96` `Bitmap` with `Paint(Paint.FILTER_BITMAP_FLAG)`. Convert RGB → uint8 grayscale via exact BT.601: `(0.299f * r + 0.587f * g + 0.114f * b).toInt().coerceIn(0, 255)`. Output `ByteArray(9216)`.
4. **`128-D` Articulatory Feature Extractor (`ArticulatoryExtractor.kt`):**
   - 20 lip landmarks (12 outer: `61,185,40,39,37,0,267,269,270,409,291,146`; 8 inner: `78,81,13,311,308,402,14,178`), subtract mouth centroid, rotate by $-\theta$, divide by $d_{\text{eye}}$ → 40 floats.
   - 18 mouth/jaw blendshapes (see Doc 03 §1) + 6 geometric ratios (outer MAR, inner MAR, lip area, upper/lower thickness, corner asymmetry) → 24 floats. Total static = 64 floats.
   - Compute $\Delta f_t = f_t - f_{t-1}$ (64 floats), concatenate to `128` floats, L2-normalize.
5. **Visual VAD (`VisualVad.kt`):**
   - Compute `lipMotionEnergy = l2Norm(delta_lip_coords) + 0.5f * abs(delta_MAR)`.
   - Keep a **5-frame circular pre-roll ring buffer**.
   - Start capture when `lipMotionEnergy > startThresh` for 3 consecutive frames; end when `< endThresh` for 7 consecutive frames or max 45 frames (1.8 s). Emit `CapturedClip` if `frames.size >= 10`.

### Module `:core-gaze`
1. **Fused Gaze Signal (`GazeFusion.kt`):**
   - Compute horizontal iris ratio for left eye (iris `468` between corners `33` & `133`) and right eye (iris `473` between `362` & `263`), averaged and scaled to `[-1, +1]`.
   - Fuse with MediaPipe blendshapes: `blendGaze = lookRightBlendshape - lookLeftBlendshape`.
   - Combined score: `g = 0.55f * irisRatio + 0.45f * blendGaze - 0.015f * headYawDeg`. Apply exponential smoothing ($\beta = 0.35$).
2. **5-Second Calibration (`GazeCalibrator.kt`):**
   - Collect 1.5 s each for Centre, Past-Left-Edge, Past-Right-Edge (ignoring frames where `blinkLeft > 0.45 || blinkRight > 0.45`).
   - Set `leftThreshold = centerMean + 0.55 * (leftMean - centerMean)` and `rightThreshold = centerMean + 0.55 * (rightMean - centerMean)`.
3. **Dwell & Blink State Machine (`GazeSelectorImpl.kt`):**
   - If `!selectionActive`, emit `GazeZone.NONE`, `dwellProgress = 0f`.
   - **Blink Gate:** If `blinkLeft > 0.5f || blinkRight > 0.5f`, **freeze** dwell accumulator (do not increment; reset if blink lasts > 450 ms).
   - Asymmetric dwell: increment zone counter by `dtMs` when in zone (with 15% hysteresis deadband), decay by `2 * dtMs` when outside. Confirm when `dwellMs >= 750L`, then enforce `600 ms` cooldown.
   - **Stretch Double-Blink:** Detect 2 distinct blink peaks (`> 0.65f` separated by eye-open `< 0.3f`) within `500 ms` window.

## 4. Acceptance Criteria
- Sustained ≥25 fps on physical Android device (`T_frame < 33 ms`).
- `ParityInstrumentedTest` passes: Android `88×88` float32 tensor matches Python `verify_parity.py` with `max_abs_diff < 0.02`.
- Gaze achieves ≥90% on 30 randomized L/C/R picks and **0 accidental picks** over 2 minutes of natural reading/blinking.
