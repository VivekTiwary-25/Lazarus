#!/usr/bin/env python3
"""
Generate mono 16-bit PCM offline WAV clips for Lazarus Emergency Phrases using
sherpa-onnx + Itantra's Piper/MMS voices (adapted from CPR-Coach/tools/clipgen).

Usage:
    python generate_emergency_clips.py --models <path-to-Itantra-assets> --lang kn
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import sys
import unicodedata
import wave
from array import array
from pathlib import Path

PIPER = {
    "en": ("vits-piper-en_US-ryan-medium", "en_US-ryan-medium.onnx", "en-IN"),
    "hi": ("vits-piper-hi_IN-pratham-medium", "hi_IN-pratham-medium.onnx", "hi-IN"),
}
MMS = {
    "kn": ("vits-mms-kan", "kn-IN"),
}
PEAK = 10 ** (-3 / 20)
TRIM_THRESHOLD = 0.001


def mms_characters(tokens_path: Path) -> set[str]:
    chars = set()
    for line in tokens_path.read_text(encoding="utf-8").splitlines():
        if not line:
            continue
        token, sep, idx = line.rpartition(" ")
        if sep and idx.isdigit() and len(token) == 1:
            chars.add(token)
    return chars


def normalize_pcm16(samples) -> array:
    values = array("f", samples)
    if not values or any(not math.isfinite(v) for v in values):
        raise ValueError("TTS returned empty or non-finite audio")
    first, last = 0, len(values)
    while first < last and abs(values[first]) < TRIM_THRESHOLD:
        first += 1
    while last > first and abs(values[last - 1]) < TRIM_THRESHOLD:
        last -= 1
    values = values[first:last]
    peak = max((abs(v) for v in values), default=0.0)
    if peak == 0.0:
        raise ValueError("TTS returned silence")
    gain = PEAK / peak
    return array("h", (round(max(-1.0, min(1.0, v * gain)) * 32767) for v in values))


def write_wav(path: Path, pcm: array, sample_rate: int) -> float:
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(sample_rate)
        wav.writeframes(pcm.tobytes())
    return len(pcm) / sample_rate


def load_voice(lang: str, models_dir: Path):
    import sherpa_onnx

    if lang in PIPER:
        folder, onnx_name, locale_key = PIPER[lang]
        vdir = models_dir / folder
        vits = sherpa_onnx.OfflineTtsVitsModelConfig(
            model=str(vdir / onnx_name),
            tokens=str(vdir / "tokens.txt"),
            data_dir=str(vdir / "espeak-ng-data"),
        )
        tts = sherpa_onnx.OfflineTts(
            sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(vits=vits))
        )
        return tts, None, locale_key

    folder, locale_key = MMS[lang]
    vdir = models_dir / folder
    tokens = vdir / "tokens.txt"
    vits = sherpa_onnx.OfflineTtsVitsModelConfig(
        model=str(vdir / "model.onnx"),
        tokens=str(tokens),
    )
    tts = sherpa_onnx.OfflineTts(
        sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(vits=vits))
    )
    return tts, mms_characters(tokens), locale_key


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--models", required=True, type=Path)
    parser.add_argument(
        "--vocab",
        type=Path,
        default=Path(__file__).resolve().parents[1] / "android/app/src/main/assets/icu_vocab_v1.json",
    )
    parser.add_argument(
        "--out",
        type=Path,
        default=Path(__file__).resolve().parents[1] / "android/app/src/main/assets/clips",
    )
    parser.add_argument("--lang", default="kn", help="Comma-separated subset of en,hi,kn")
    args = parser.parse_args()

    vocab = json.loads(args.vocab.read_text(encoding="utf-8"))
    phrases = vocab["emergency_phrases"]
    langs = [c.strip() for c in args.lang.split(",") if c.strip()]

    for lang in langs:
        tts, allowed, locale_key = load_voice(lang, args.models)
        manifest = []
        print(f"Generating {lang} ({locale_key}) emergency clips:")
        for p in phrases:
            pid = p["id"]
            text = unicodedata.normalize("NFC", p[locale_key])
            if allowed is not None:
                kept = "".join(ch for ch in text if ch in allowed).strip()
                dropped = "".join(ch for ch in text if ch not in allowed)
                if dropped:
                    print(f"  [{pid}] dropped non-vocab chars: {dropped!r}")
                synth_text = kept
            else:
                synth_text = text
            audio = tts.generate(synth_text)
            pcm = normalize_pcm16(audio.samples)
            out_path = args.out / lang / f"{pid}.wav"
            dur = write_wav(out_path, pcm, int(audio.sample_rate))
            print(f"  {out_path.name}: {dur:.2f}s @ {audio.sample_rate}Hz ({out_path.stat().st_size:,} B)")
            manifest.append(
                {
                    "id": pid,
                    "lang": lang,
                    "text": text,
                    "sha256": hashlib.sha256(text.encode("utf-8")).hexdigest(),
                }
            )
        (args.out / lang / "manifest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
