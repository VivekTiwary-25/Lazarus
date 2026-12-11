#!/usr/bin/env python3
"""
Download mpc001's snv1x_dsmstcn3x checkpoint + model code, strip the 500-class
LRW classification head, and export a 768-D L2-normalized embedding encoder to
opset-17 FP32 and dynamic-INT8 ONNX (fixed T=29).

Usage:
    python3 export_encoder_onnx.py
"""
from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import gdown
import onnx
import torch
import torch.nn as nn
import torch.nn.functional as F
from onnxruntime.quantization import QuantType, quantize_dynamic

ROOT = Path(__file__).resolve().parent
CACHE_DIR = ROOT / ".cache"
REPO_DIR = CACHE_DIR / "mpc001"
CKPT_PATH = CACHE_DIR / "snv1x_dsmstcn3x.pth"
MODELS_DIR = ROOT / "models"

SNV1X_GDRIVE_ID = "1gUsKdcUSni1xxYEbQOXFNXtpfnRHTmk_"
MPC001_GIT_URL = "https://github.com/mpc001/Lipreading_using_Temporal_Convolutional_Networks.git"


class Snv1xEmbeddingEncoder(nn.Module):
    """Strips tcn.tcn_output (Linear 768 -> 500) and L2-normalizes the 768-D clip embedding."""

    def __init__(self, lipreading_model: nn.Module):
        super().__init__()
        self.frontend3D = lipreading_model.frontend3D
        self.trunk = lipreading_model.trunk
        self.mb_ms_tcn = lipreading_model.tcn.mb_ms_tcn

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        # x: [1, 1, 29, 88, 88]
        b, _, _, _, _ = x.shape
        x = self.frontend3D(x)
        t_new = x.shape[2]
        x = x.transpose(1, 2).reshape(b * t_new, x.shape[1], x.shape[3], x.shape[4])
        x = self.trunk(x)
        x = x.reshape(b, t_new, -1)
        x = self.mb_ms_tcn(x.transpose(1, 2))  # [B, 768, T]
        emb = x.mean(dim=-1)                    # [B, 768]
        return F.normalize(emb, p=2, dim=-1)


def ensure_assets() -> None:
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    MODELS_DIR.mkdir(parents=True, exist_ok=True)

    if not REPO_DIR.exists():
        print(f"Cloning {MPC001_GIT_URL} ...")
        subprocess.run(
            ["git", "clone", "--depth", "1", MPC001_GIT_URL, str(REPO_DIR)],
            check=True,
        )

    if not CKPT_PATH.exists():
        print(f"Downloading snv1x_dsmstcn3x checkpoint (Google Drive ID: {SNV1X_GDRIVE_ID}) ...")
        gdown.download(id=SNV1X_GDRIVE_ID, output=str(CKPT_PATH), quiet=False)


def build_encoder() -> Snv1xEmbeddingEncoder:
    ensure_assets()
    sys.path.insert(0, str(REPO_DIR))
    from lipreading.model import Lipreading  # noqa: E402

    cfg = json.loads((REPO_DIR / "configs/lrw_snv1x_dsmstcn3x.json").read_text())
    tcn_options = {
        "num_layers": cfg["tcn_num_layers"],
        "kernel_size": cfg["tcn_kernel_size"],
        "dropout": cfg["tcn_dropout"],
        "dwpw": cfg["tcn_dwpw"],
        "width_mult": cfg["tcn_width_mult"],
    }
    base = Lipreading(
        modality="video",
        num_classes=500,
        tcn_options=tcn_options,
        backbone_type=cfg["backbone_type"],
        relu_type=cfg["relu_type"],
        width_mult=cfg["width_mult"],
        extract_feats=False,
    )
    ckpt = torch.load(CKPT_PATH, map_location="cpu", weights_only=False)
    base.load_state_dict(ckpt["model_state_dict"], strict=True)
    base.eval()
    return Snv1xEmbeddingEncoder(base).eval()


def main() -> None:
    encoder = build_encoder()
    fp32_path = MODELS_DIR / "vsr_encoder_fp32.onnx"
    int8_path = MODELS_DIR / "vsr_encoder_int8.onnx"

    dummy = torch.randn(1, 1, 29, 88, 88)
    print(f"Exporting FP32 ONNX (opset 17, fixed T=29) -> {fp32_path}")
    torch.onnx.export(
        encoder,
        dummy,
        str(fp32_path),
        opset_version=17,
        input_names=["video"],
        output_names=["embedding"],
        do_constant_folding=True,
    )
    onnx.checker.check_model(str(fp32_path))

    print(f"Quantizing to INT8 (QUInt8) -> {int8_path}")
    quantize_dynamic(
        model_input=str(fp32_path),
        model_output=str(int8_path),
        weight_type=QuantType.QUInt8,
    )

    print(f"Done: FP32={fp32_path.stat().st_size:,} bytes | INT8={int8_path.stat().st_size:,} bytes")


if __name__ == "__main__":
    main()
