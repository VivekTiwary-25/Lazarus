"""Synthetic benchmark inputs only; these are not phone measurements."""
import contextlib
import io
import tempfile
import unittest
from pathlib import Path

from android.scripts.compare_onnx_bench import benchmark, main
from android.scripts.run_onnx_bench_adb import parse_bench_lines, render_markdown


def synthetic(model, median='201', p90='220', available='true', runs='20'):
    return (f'12-11 19:20:00.000 123 456 I LAZARUS_BENCH: LAZARUS_BENCH model={model} '
            f'available={available} runs={runs} meanMs=205 medianMs={median} '
            f'p90Ms={p90} minMs=1 maxMs=300 dim=768 norm=1.000000')


class CompareBenchTests(unittest.TestCase):
    def run_cli(self, args):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(0, main(args))
        return out.getvalue()

    def test_no_data(self):
        output = self.run_cli([])
        self.assertIn('| int8 | no data | no data |', output)
        self.assertIn('| fp32 | no data | no data |', output)
        self.assertIn('Cosine parity: no data', output)
        self.assertNotIn('Recommendation:', output)

    def test_synthetic_files_and_cosine(self):
        with tempfile.TemporaryDirectory() as directory:
            int8, fp32 = Path(directory) / 'int8.log', Path(directory) / 'fp32.log'
            int8.write_text(synthetic('int8'), encoding='utf-8')
            fp32.write_text(synthetic('fp32', '180', '190'), encoding='utf-8')
            output = self.run_cli(['--int8', str(int8), '--fp32', str(fp32), '--cosine', '0.99'])
        self.assertIn('| int8 | 201.000000 | 220.000000 |', output)
        self.assertIn('| fp32 | 180.000000 | 190.000000 |', output)
        self.assertIn('Cosine parity: 0.990000', output)
        self.assertIn('also test fp32', output)

    def test_threshold_and_missing_model(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / 'bench.log'
            file.write_text(synthetic('int8', '200'), encoding='utf-8')
            output = self.run_cli(['--int8', str(file), '--fp32', str(file)])
        self.assertNotIn('Recommendation:', output)
        self.assertIn('| fp32 | no data | no data |', output)

    def test_runner_stdout_table(self):
        results = parse_bench_lines(synthetic('int8'))
        table = render_markdown(results, device_model='synthetic', android_version='test', wait_time_ms=None)
        self.assertEqual((201.0, 220.0), benchmark(table, 'int8'))

    def test_latest_unavailable_or_invalid_result_is_no_data(self):
        for last in (synthetic('int8', available='false'), synthetic('int8', runs='0'),
                     synthetic('int8', median='-1'), synthetic('int8', median='1e999')):
            with self.subTest(last=last):
                self.assertIsNone(benchmark(synthetic('int8') + '\n' + last, 'int8'))

    def test_bad_cosine_rejected(self):
        for value in ('nan', '1.01', 'bad'):
            with self.subTest(value=value), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit):
                    main(['--cosine', value])


if __name__ == '__main__':
    unittest.main()
