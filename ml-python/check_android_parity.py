"""Validate an Android recording and compare encoder outputs on its preprocessed crops."""
import argparse
import json
from pathlib import Path

import numpy as np

from eval_suite import preprocess_a


def reference_pack_tensor(crops):
    """Independent mirror of OnnxVisualPreprocessor.packTensor (not using eval_suite).

    Half-up frame indices, 88x88 centre crop ([4:92]), per-clip mean accumulated
    exactly (integer sum -> float64 divide -> float32), then (p / 255f - mean) / 0.165f.
    """
    n = len(crops)
    indices = [(2 * i * (n - 1) + 28) // 56 for i in range(29)]
    frames = [crops[index, 4:92, 4:92] for index in indices]
    pixel_sum = sum(int(frame.astype(np.int64).sum()) for frame in frames)
    clip_mean = np.float32(float(pixel_sum) / (29.0 * 88.0 * 88.0 * 255.0))
    tensor = np.stack([(frame.astype(np.float32) / np.float32(255.0) - clip_mean) / np.float32(0.165)
                       for frame in frames])
    return tensor[None, None]


def check_brightness_invariance(crops, tolerance=1e-5):
    """A uniform brightness shift must not change the packed tensor.

    Shifts by +20 when there is headroom (otherwise -20, clamped to the darkest
    pixel); returns the applied shift, or 0 when the clip is saturated at both ends.
    """
    low, high = int(crops.min()), int(crops.max())
    shift = 20 if high <= 235 else -min(20, low)
    if shift == 0:
        return 0
    shifted = (crops.astype(np.int16) + shift).astype(np.uint8)
    difference = float(np.max(np.abs(preprocess_a(shifted) - preprocess_a(crops))))
    if difference > tolerance:
        raise ValueError(f"brightness shift {shift:+d} changed Engine A tensor by {difference:.3g}")
    return shift


def check_clip(clip_dir, onnx_int8, onnx_fp32=None):
    clip_dir = Path(clip_dir)
    with (clip_dir / "meta.json").open(encoding="utf-8") as stream:
        meta = json.load(stream)
    n = meta.get("frame_count")
    if (type(n) is not int or n < 1 or meta.get("roi_size", 96) != 96
            or meta.get("articulatory_dim", 128) != 128):
        raise ValueError("invalid clip metadata")

    crop_path = clip_dir / "crops96.bin"
    art_path = clip_dir / "art128.bin"
    if crop_path.stat().st_size != n * 96 * 96:
        raise ValueError("invalid crops96.bin byte size")
    if art_path.stat().st_size != n * 128 * 4:
        raise ValueError("invalid art128.bin byte size")
    crops = np.fromfile(crop_path, dtype=np.uint8).reshape(n, 96, 96)
    print(f"Crops: min={crops.min()} max={crops.max()} std={crops.std():.3f}")
    if crops.min() == crops.max():
        raise ValueError("crops are blank or constant")
    art = np.fromfile(art_path, dtype='<f4').reshape(n, 128)
    if not np.isfinite(art).all():
        raise ValueError("articulatory features contain non-finite values")
    norms = np.linalg.norm(art.astype(np.float64), axis=1)
    if np.any((norms < 0.98) | (norms > 1.02)):
        raise ValueError(f"articulatory frame norms outside [0.98, 1.02]: min={norms.min():.6f} max={norms.max():.6f} (zero frames are invalid)")

    tensor = preprocess_a(crops)
    if tensor.shape != (1, 1, 29, 88, 88) or tensor.dtype != np.float32:
        raise ValueError("invalid Engine A preprocessing shape or dtype")
    # Independently check all samples (half-up temporal rounding, centre crop,
    # per-clip mean subtraction) bit-for-bit against the packTensor mirror.
    expected = reference_pack_tensor(crops)
    for i in range(29):
        if not np.array_equal(tensor[0, 0, i], expected[0, 0, i]):
            raise ValueError(f"Engine A preprocessing mismatch at frame {i}")
    shift = check_brightness_invariance(crops)
    print(f"Brightness shift invariance: {'shift %+d ok' % shift if shift else 'skipped (clip saturated)'}")

    import onnxruntime as ort

    def run_model(path):
        session = ort.InferenceSession(str(path), providers=['CPUExecutionProvider'])
        output = np.asarray(session.run(None, {session.get_inputs()[0].name: tensor})[0])
        if output.shape != (1, 768) or not np.isfinite(output).all():
            raise ValueError(f"{path}: invalid embedding shape or non-finite values")
        norm = float(np.linalg.norm(output.astype(np.float64)))
        if not 0.98 <= norm <= 1.02:
            raise ValueError(f"{path}: embedding norm {norm:.6f} outside [0.98, 1.02]")
        print(f"{path}: embedding norm={norm:.6f}")
        return output.astype(np.float64)

    int8 = run_model(onnx_int8)
    if onnx_fp32 is not None:
        fp32 = run_model(onnx_fp32)
        cosine = float(np.sum(int8 * fp32) / (np.linalg.norm(int8) * np.linalg.norm(fp32)))
        diff = float(np.max(np.abs(int8 - fp32)))
        print(f"FP32 vs INT8: cosine={cosine:.6f} max_abs_diff={diff:.6f}")
        if cosine < 0.995 or diff >= 0.02:
            raise ValueError("FP32 vs INT8 parity thresholds exceeded")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--clip-dir', type=Path, required=True)
    parser.add_argument('--onnx-int8', type=Path, required=True)
    parser.add_argument('--onnx-fp32', type=Path)
    args = parser.parse_args(argv)
    try:
        check_clip(args.clip_dir, args.onnx_int8, args.onnx_fp32)
    except (OSError, ValueError, KeyError, TypeError, ImportError, RuntimeError) as exc:
        print(f"FAIL: {exc}")
        return 1
    print("PASS: clip and encoder checks")
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
