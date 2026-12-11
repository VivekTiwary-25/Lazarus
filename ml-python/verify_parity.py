#!/usr/bin/env python3
"""
Verify numerical parity between PyTorch FP32, ONNX FP32, and ONNX INT8
on 20 clips using exact doc-03 preprocessing: (uint8 / 255.0 - 0.421) / 0.165.

Usage:
    python3 verify_parity.py
"""
from __future__ import annotations

from pathlib import Path
import numpy as np
import onnxruntime as ort
import torch

from export_encoder_onnx import MODELS_DIR, build_encoder


def cosine_sim(a: np.ndarray, b: np.ndarray) -> float:
    return float(np.dot(a, b) / (np.linalg.norm(a) * np.linalg.norm(b)))


def main() -> None:
    fp32_path = MODELS_DIR / "vsr_encoder_fp32.onnx"
    int8_path = MODELS_DIR / "vsr_encoder_int8.onnx"
    if not fp32_path.exists() or not int8_path.exists():
        raise FileNotFoundError("Run export_encoder_onnx.py first to generate ONNX models.")

    encoder = build_encoder()
    sess_fp32 = ort.InferenceSession(str(fp32_path), providers=["CPUExecutionProvider"])
    sess_int8 = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])

    diffs_fp, cos_fp = [], []
    diffs_q8, cos_q8 = [], []

    for seed in range(20):
        rng = np.random.default_rng(seed)
        raw_u8 = rng.integers(0, 256, size=(1, 1, 29, 88, 88), dtype=np.uint8)
        inp_np = ((raw_u8.astype(np.float32) / 255.0) - 0.421) / 0.165

        with torch.no_grad():
            pt = encoder(torch.from_numpy(inp_np)).numpy()[0]
        fp = sess_fp32.run(None, {"video": inp_np})[0][0]
        q8 = sess_int8.run(None, {"video": inp_np})[0][0]

        diffs_fp.append(float(np.max(np.abs(pt - fp))))
        cos_fp.append(cosine_sim(pt, fp))
        diffs_q8.append(float(np.max(np.abs(pt - q8))))
        cos_q8.append(cosine_sim(pt, q8))

    print("=== Parity Results (20 clips, shape [1, 1, 29, 88, 88], 768-D L2-norm output) ===")
    print(f"PyTorch vs ONNX FP32: max_abs_diff={max(diffs_fp):.6e}, min_cos={min(cos_fp):.6f}, mean_cos={np.mean(cos_fp):.6f}")
    print(f"PyTorch vs ONNX INT8: max_abs_diff={max(diffs_q8):.6f}, min_cos={min(cos_q8):.6f}, mean_cos={np.mean(cos_q8):.6f}")

    assert max(diffs_fp) < 1e-4, f"FP32 diff too large: {max(diffs_fp)}"
    assert max(diffs_q8) < 0.02, f"INT8 diff >= 0.02: {max(diffs_q8)}"
    assert min(cos_q8) >= 0.995, f"INT8 cosine < 0.995: {min(cos_q8)}"
    print("PASS: All parity thresholds (<0.02 max diff, >=0.995 cosine) satisfied.")


if __name__ == "__main__":
    main()
