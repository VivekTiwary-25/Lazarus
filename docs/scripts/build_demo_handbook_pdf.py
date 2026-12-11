from __future__ import annotations

from pathlib import Path
import re

import pymupdf

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs" / "LAZARUS_DEMO_PITCH_HANDBOOK.pdf"
PAGE_W, PAGE_H = 306, 544
MARGIN = 24
INK = (26 / 255, 35 / 255, 44 / 255)
TEAL = (31 / 255, 118 / 255, 120 / 255)
RED = (180 / 255, 35 / 255, 24 / 255)
PAPER = (250 / 255, 246 / 255, 240 / 255)
BODY = 14

SOURCES = (
    ROOT / "docs" / "DEMO_SCRIPT_3MIN.md",
    ROOT / "docs" / "PITCH_CHEATSHEET.md",
    ROOT / "docs" / "JUDGE_QA_BRIEF.md",
)

SECTIONS = [
    (
        "3-Minute Live Demo Script",
        "DEMO",
        [
            ("Disclosure", "Offline hackathon research prototype tested on healthy volunteers; not a medical device and not clinically validated on intubated ICU patients."),
            ("0:00–0:25  |  ICU hook + Airplane Mode", "Show Airplane Mode ON. Say: “An ordinary Android phone, with no network. The person can move their lips and eyes; this prototype offers a way to build and speak a short request.” Do not claim offline operation until Airplane Mode is visible."),
            ("0:25–0:50  |  Emergency English", "Tap SOS to open the menu, then tap an English phrase. Emergency cards play bundled audio on tap or full dwell; the SOS bar only opens the menu. If audio is silent, say playback is unverified and show the phrase."),
            ("0:50–1:10  |  Calibration", "Follow Centre → Left → Right for the short calibration. If gaze is unreliable, use touch and state that live gaze tuning is continuing at the venue. Do not quote a live gaze hit rate."),
            ("1:10–1:55  |  Word Mode — locked order", "1. Mouth “i feel pain”. Review three candidates and select by gaze or tap.\n2. Mouth “i want blanket”. Review and select.\n3. Mouth “call nurse please”. Review and select.\n4. Open Emergency menu; show EN, HI and KN choices.\nTop-1 is Centre, Top-2 Left, Top-3 Right; Look Up means Retry. Word Mode never speaks automatically: choose Speak explicitly."),
            ("Safety beat", "After a pick, keep eyes at Centre briefly: Centre Re-Arm uses a 900 ms settle grace or a glance away before re-arming. Blink gating is active. Tap-to-pick works as a fallback in Word Mode and Emergency Mode."),
            ("OOV safety beat", "Mouth a word outside the vocabulary if it happens naturally. The gate may say “Not sure, try again,” but it can miss unfamiliar words. Never stage a rejection or call a wrong candidate recognized. Use retry or touch."),
            ("Measured demo results", "With the ICU 3-gram language model (alpha=0.20): Word Top-3 87.7%, Word Top-1 80.0%, and 66.7% overall 3-word sentence pass (176/264). Each demo phrase passed 8/8: “i feel pain”, “i want blanket”, “call nurse please”. These are recorded-clip evaluations, not live results."),
            ("2:45–3:00  |  Emergency languages + close", "Show English, Hindi and Kannada emergency phrases. 24 offline EN/HI/KN emergency WAV clips were verified audible. Close: “This is an offline hackathon prototype tested on healthy volunteers, not a medical device.”"),
        ],
    ),
    (
        "Quick Pitch Cheatsheet",
        "PITCH",
        [
            ("30-second opening", "“Imagine waking in an ICU, awake but unable to speak or type. Lazarus is an offline Android communication prototype: lips suggest words, eyes or touch confirm them, and the person chooses when to speak. Emergency phrases are available in English, Hindi and Kannada. It has been tested on healthy volunteers; it is not a medical device.”"),
            ("Dataset and evaluation", "40 core ICU words; 240 Train clips, 81 held-out Test clips and 40 OOV clips recorded live on Vivek’s Realme RMX3392. Current release: brightness-normalized INT8 ONNX Engine A plus Engine B, fused 80/20. With ICU 3-gram LM alpha=0.20: 87.7% Word Top-3, 80.0% Word Top-1, 66.7% 3-word sentence pass (176/264)."),
            ("Standalone test, no LM", "On the 81-clip held-out Test: Hybrid Top-3 79.0%, Top-1 56.8%; Engine A Top-3 76.5%; Engine B Top-3 39.5%. OOV rejection: 47.5% full-gate with false reject at or below 10%. Evaluation is recorded clips from one healthy volunteer; it is not live clinical performance."),
            ("On-device speed", "RMX3392 measurements: MediaPipe FaceLandmarker GPU 24.9–27.6 fps (22–29 ms median); INT8 ONNX visual encoder 317.3 ms median, 395 ms p90 on CPU EP; cold launch about 2.3–2.5 s. 24 offline emergency WAV clips across EN/HI/KN verified audible."),
            ("Architecture", "Front camera → MediaPipe face and mouth tracking → 768-D INT8 ONNX visual encoder (Engine A) plus 128-D articulatory DTW (Engine B) → 80/20 hybrid ranking and ICU 3-gram language model → three candidate choices. Processing and phrase audio run on the phone; no network is required for the demo flow."),
            ("Safety locks and fallbacks", "Word Mode never auto-speaks; explicit Speak only. Centre Re-Arm Rule: 900 ms settle grace or glance-away re-arm, with blink gate. Emergency phrase cards speak on tap or full dwell; SOS opens the menu. Tap-to-pick is verified in Word and Emergency Modes. Live gaze threshold tuning continues at venue; do not claim untested gaze hit rates."),
            ("Honest boundaries", "Prototype tested on healthy volunteers, not a medical device. Recorded clips do not establish clinical performance. Do not claim unrestricted speech recognition, patient validation, or live gaze accuracy."),
        ],
    ),
    (
        "Judge Q&A Brief",
        "Q&A",
        [
            ("Would you put this in an ICU today?", "No. It is a research prototype tested on healthy volunteers, not a medical device. Clinical usability and safety work with the intended population would be required before deployment."),
            ("What prevents an accidental utterance?", "Word Mode only builds a sentence; a person explicitly chooses Speak. Emergency cards intentionally play on tap or full dwell. Centre Re-Arm, blink gating and touch fallback add safeguards, but do not guarantee against accidental activation."),
            ("How well does recognition work?", "On the 81 held-out clips, the no-LM hybrid scored 79.0% Top-3 and 56.8% Top-1. With the ICU 3-gram LM, reported Word Top-3 was 87.7%, and all three demo phrases passed 8/8. These are recorded evaluation results, not a live success rate."),
            ("What happens outside the vocabulary?", "The OOV gate can return “Not sure, try again.” On 40 OOV clips, full-gate rejection was 47.5%, with false reject at or below 10%. It is imperfect; wrong candidates remain possible, so the person reviews and explicitly speaks."),
            ("Does it learn from a wrong selection?", "Confirmed examples are stored for on-device personalization. Undo removes the last selection and rolls back its associated learning update. It cannot take back audio already heard; review before Speak."),
            ("Why combine two engines?", "The visual encoder and articulatory DTW provide different signals. Engine A is an INT8 ONNX visual model; Engine B compares mouth motion over time. An 80/20 fusion ranks candidates, with the language model using ICU context."),
            ("Will it work in different lighting?", "Per-clip brightness normalization is part of the current release. The reported scores are from this evaluation setup and do not prove robustness to harsh shadows, occlusion, or other speakers."),
            ("Is it private and offline?", "The demo workflow is designed to run on the phone, including recognition and bundled emergency audio. The reported emergency audio checks cover 24 EN/HI/KN clips. Avoid broader privacy or clinical guarantees beyond what was checked."),
            ("Can it speak all three languages?", "Bundled emergency phrases are available in English, Hindi and Kannada. Arbitrary Kannada Word Mode speech depends on a suitable offline speech pack and is not claimed here."),
            ("What is still being checked?", "Live gaze threshold tuning continues at the venue. Do not state a live gaze hit rate. The recognition figures in this handbook come from recorded clips, not live clinical use."),
        ],
    ),
]


def draw_page(page: pymupdf.Page) -> None:
    page.draw_rect(page.rect, color=None, fill=PAPER)
    page.draw_rect(pymupdf.Rect(0, 0, PAGE_W, 7), color=None, fill=TEAL)


def put(page, x, y, text, size, color=INK, font="helv"):
    page.insert_text((x, y), text, fontsize=size, fontname=font, color=color)


def wrapped(text, width, size, font="helv"):
    words = text.split()
    lines, line = [], ""
    for word in words:
        trial = f"{line} {word}".strip()
        if pymupdf.get_text_length(trial, fontname=font, fontsize=size) <= width:
            line = trial
        else:
            if line:
                lines.append(line)
            line = word
    if line:
        lines.append(line)
    return lines


def make_pdf():
    for source in SOURCES:
        if not source.is_file():
            raise FileNotFoundError(source)
    doc = pymupdf.open()
    page = doc.new_page(width=PAGE_W, height=PAGE_H)
    draw_page(page)
    put(page, MARGIN, 63, "LAZARUS", 12, TEAL, "hebo")
    put(page, MARGIN, 105, "Pitch & Demo", 25, INK, "hebo")
    put(page, MARGIN, 135, "Handbook", 25, INK, "hebo")
    put(page, MARGIN, 160, "PHONE EDITION  ·  HACK-Z 2026", 9, TEAL, "hebo")
    page.draw_line((MARGIN, 178), (PAGE_W - MARGIN, 178), color=TEAL, width=1)
    put(page, MARGIN, 205, "QUICK JUMP", 12, INK, "hebo")
    starts = {}
    y = 230
    for index, (title, tag, blocks) in enumerate(SECTIONS, 1):
        y += 42
        page.draw_rect(pymupdf.Rect(MARGIN, y - 24, PAGE_W - MARGIN, y + 17), color=None, fill=(1, 1, 1))
        put(page, MARGIN + 10, y - 2, f"{index:02d}  {title}", 13, INK, "hebo")
        starts[title] = None
    put(page, MARGIN, PAGE_H - 28, "Offline prototype · healthy volunteers · not a medical device", 8, INK)

    for title, tag, blocks in SECTIONS:
        page = doc.new_page(width=PAGE_W, height=PAGE_H)
        draw_page(page)
        starts[title] = doc.page_count
        put(page, MARGIN, 36, tag, 9, TEAL, "hebo")
        title_lines = wrapped(title, PAGE_W - 2 * MARGIN, 20, "hebo")
        y = 36
        for line in title_lines:
            y += 25
            put(page, MARGIN, y, line, 20, INK, "hebo")
        y += 18
        for heading, text in blocks:
            head_lines = wrapped(heading, PAGE_W - 2 * MARGIN - 18, 13, "hebo")
            body_lines = wrapped(text, PAGE_W - 2 * MARGIN - 22, BODY)
            needed = 10 + len(head_lines) * 16 + len(body_lines) * 18 + 12
            if y + needed > PAGE_H - 34:
                page = doc.new_page(width=PAGE_W, height=PAGE_H)
                draw_page(page)
                put(page, MARGIN, 35, tag + "  ·  CONTINUED", 9, TEAL, "hebo")
                y = 50
            card_height = 10 + len(head_lines) * 16 + len(body_lines) * 18 + 10
            card = pymupdf.Rect(MARGIN, y, PAGE_W - MARGIN, y + card_height)
            page.draw_rect(card, color=None, fill=(1, 1, 1))
            page.draw_rect(pymupdf.Rect(MARGIN, y, MARGIN + 3, y + card_height), color=None, fill=RED if "OOV" in heading else TEAL)
            cy = y + 20
            for line in head_lines:
                put(page, MARGIN + 12, cy, line, 13, INK, "hebo")
                cy += 16
            cy += 2
            for line in body_lines:
                put(page, MARGIN + 12, cy, line, BODY, INK)
                cy += 18
            y += card_height + 9
        put(page, MARGIN, PAGE_H - 16, f"LAZARUS  ·  {doc.page_count}", 8, TEAL)

    for title, page_number in starts.items():
        page = doc[0]
        ordinal = list(starts).index(title) + 1
        y = 230 + ordinal * 42
        put(page, PAGE_W - MARGIN - 20, y - 2, str(page_number), 13, TEAL, "hebo")
    doc.set_toc([[1, title, number] for title, number in starts.items()])
    OUT.parent.mkdir(parents=True, exist_ok=True)
    doc.save(OUT, garbage=4, deflate=True)
    doc.close()


if __name__ == "__main__":
    make_pdf()
