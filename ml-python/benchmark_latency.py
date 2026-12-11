#!/usr/bin/env python3
"""
Benchmark ONNX Runtime CPU latency for vsr_encoder_fp32.onnx and vsr_encoder_int8.onnx
at 1 thread and 4 threads (T=29), plus optional Auto-AVSR INT8 CTC greedy decode test.

Usage:
    python3 benchmark_latency.py
    python3 benchmark_latency.py --auto-avsr path/to/lipread_ctc.int8.onnx path/to/tokens.json
"""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path
import numpy as np
import onnxruntime as ort

ROOT = Path(__file__).resolve().parent
MODELS_DIR = ROOT / "models"


def bench_session(model_path: Path, threads: int, t_len: int = 29, warmup: int = 5, iters: int = 20):
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    so.inter_op_num_threads = 1
    sess = ort.InferenceSession(str(model_path), sess_options=so, providers=["CPUExecutionProvider"])
    in_name = sess.get_inputs()[0].name
    rng = np.random.default_rng(0)
    x = ((rng.integers(0, 256, size=(1, 1, t_len, 88, 88), dtype=np.uint8).astype(np.float32) / 255.0) - 0.421) / 0.165

    for _ in range(warmup):
        sess.run(None, {in_name: x})

    times = []
    for _ in range(iters):
        t0 = time.perf_counter()
        out = sess.run(None, {in_name: x})[0]
        times.append((time.perf_counter() - t0) * 1000.0)
    return float(np.mean(times)), float(np.median(times)), float(np.percentile(times, 95)), out


def ctc_greedy_decode(log_probs: np.ndarray, tokens: list[str]) -> str:
    if log_probs.ndim == 3:
        log_probs = log_probs[0]
    ids = np.argmax(log_probs, axis=-1).tolist()
    eos_id = len(tokens) - 1
    collapsed = []
    prev = None
    for idx in ids:
        if idx != 0 and idx != eos_id and idx != prev:
            collapsed.append(idx)
        prev = idx
    return "".join(tokens[i] for i in collapsed if i < len(tokens)).replace("\u2581", " ").strip()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--auto-avsr", nargs=2, metavar=("ONNX_PATH", "TOKENS_JSON"), default=None)
    args = parser.parse_args()

    print("=== Isolated-Word Encoder Latency (T=29, CPUExecutionProvider) ===")
    for label, p in [
        ("FP32", MODELS_DIR / "vsr_encoder_fp32.onnx"),
        ("INT8", MODELS_DIR / "vsr_encoder_int8.onnx"),
    ]:
        for threads in (1, 4):
            mean_ms, med_ms, p95_ms, _ = bench_session(p, threads=threads, t_len=29)
            print(f"  {label} (threads={threads}): mean={mean_ms:.2f} ms | median={med_ms:.2f} ms | p95={p95_ms:.2f} ms")

    if args.auto_avsr:
        avsr_path, tokens_path = Path(args.auto_avsr[0]), Path(args.auto_avsr[1])
        tokens = json.loads(tokens_path.read_text(encoding="utf-8"))
        print("\n=== Auto-AVSR INT8 Stretch Latency + CTC Greedy Decode ===")
        for t_len in (29, 75):
            mean_ms, med_ms, p95_ms, out = bench_session(avsr_path, threads=2, t_len=t_len, warmup=1, iters=3)
            text = ctc_greedy_decode(out, tokens)
            print(f"  T={t_len}: out_shape={out.shape}, mean={mean_ms:.1f} ms, greedy_decode={text!r}")


if __name__ == "__main__":
    main()
