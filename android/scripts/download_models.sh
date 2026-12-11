#!/usr/bin/env bash
# Downloads verified model assets for Lazarus Android (and optionally Laptop Advanced Mode).
# Usage:
#   ./scripts/download_models.sh                  # Downloads Android MediaPipe face_landmarker.task
#   ./scripts/download_models.sh --laptop-avsr    # Also downloads Laptop Auto-AVSR INT8 ONNX (~194 MiB)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
MODELS_DIR="${ANDROID_DIR}/app/src/main/assets/models"
mkdir -p "${MODELS_DIR}"

FACE_LANDMARKER_URL="https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task"
FACE_LANDMARKER_DEST="${MODELS_DIR}/face_landmarker.task"

echo "Downloading MediaPipe Face Landmarker (float16, ~3.58 MiB)..."
curl -fSL "${FACE_LANDMARKER_URL}" -o "${FACE_LANDMARKER_DEST}"
SIZE=$(wc -c < "${FACE_LANDMARKER_DEST}")
echo "Saved: ${FACE_LANDMARKER_DEST} (${SIZE} bytes)"

echo ""
echo "Note: For Engine A (on-device pretrained VSR), export vsr_encoder_int8.onnx via Track B"
echo "(ml-python/export_snv1x_onnx.py) and copy it to:"
echo "  ${MODELS_DIR}/vsr_encoder_int8.onnx"

if [[ "${1:-}" == "--laptop-avsr" ]]; then
    LAPTOP_DIR="${ANDROID_DIR}/../laptop-server/models"
    mkdir -p "${LAPTOP_DIR}"
    echo ""
    echo "Downloading Auto-AVSR INT8 ONNX (~194 MiB) + tokens.json for Laptop Advanced Mode..."
    curl -fSL "https://huggingface.co/eschmechel/auto-avsr-lrs3-vsr-int8-onnx/resolve/main/lipread_ctc.int8.onnx" \
        -o "${LAPTOP_DIR}/lipread_ctc.int8.onnx"
    curl -fSL "https://huggingface.co/eschmechel/auto-avsr-lrs3-vsr-int8-onnx/resolve/main/tokens.json" \
        -o "${LAPTOP_DIR}/tokens.json"
    echo "Saved Laptop Auto-AVSR models in ${LAPTOP_DIR}"
fi
