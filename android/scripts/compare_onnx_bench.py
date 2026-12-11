"""Compare phone benchmarks: --int8/--fp32 accept logcat or runner stdout files.

Use --cosine only when a separately measured cosine parity value is available.
When a file contains multiple results for a model, its latest result is shown.
"""
from __future__ import annotations

import argparse
import math
from pathlib import Path
from typing import Sequence

if __package__:
    from .run_onnx_bench_adb import parse_bench_lines
else:
    from run_onnx_bench_adb import parse_bench_lines


def benchmark(text: str, model: str) -> tuple[float, float] | None:
    """Return the latest available result for model from logcat or runner table."""
    latest = None
    for line in text.splitlines():
        results = parse_bench_lines(line)
        if results:
            row = results[0]
            if row['model'].lower() == model:
                latest = (row['medianMs'], row['p90Ms']) if row['available'] and row['runs'] > 0 else None
        elif line.lstrip().startswith('|'):
            fields = [field.strip() for field in line.strip().strip('|').split('|')]
            # render_markdown's columns: device, Android, model, available, runs, ...
            if len(fields) == 13 and fields[2].lower() == model:
                try:
                    latest = (float(fields[6]), float(fields[7])) if fields[3] == 'true' and int(fields[4]) > 0 else None
                except ValueError:
                    latest = None
        if latest is not None and not all(math.isfinite(x) and x >= 0 for x in latest):
            latest = None
    return latest


def cosine_value(value: str) -> float:
    try:
        number = float(value)
    except ValueError as error:
        raise argparse.ArgumentTypeError('cosine must be a number between -1 and 1') from error
    if not math.isfinite(number) or not -1 <= number <= 1:
        raise argparse.ArgumentTypeError('cosine must be a number between -1 and 1')
    return number


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--int8', type=Path, help='INT8 logcat or runner stdout file')
    parser.add_argument('--fp32', type=Path, help='FP32 logcat or runner stdout file')
    parser.add_argument('--cosine', type=cosine_value, help='independently measured cosine parity')
    args = parser.parse_args(argv)
    data = {}
    for model in ('int8', 'fp32'):
        path = getattr(args, model)
        try:
            data[model] = benchmark(path.read_text(encoding='utf-8'), model) if path else None
        except OSError as error:
            parser.exit(2, f'{parser.prog}: {error}\n')
    print('| Model | Median (ms) | P90 (ms) |')
    print('|---|---:|---:|')
    for model, values in data.items():
        median, p90 = (f'{x:.6f}' for x in values) if values else ('no data', 'no data')
        print(f'| {model} | {median} | {p90} |')
    print(f'Cosine parity: {args.cosine:.6f}' if args.cosine is not None else 'Cosine parity: no data')
    if data['int8'] and data['int8'][0] > 200:
        print('Recommendation: also test fp32 (int8 median exceeds 200 ms).')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
