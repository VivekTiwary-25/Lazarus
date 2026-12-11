import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import types
import unittest
from unittest import mock

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_android_parity as parity
from eval_suite import preprocess_a as real_preprocess_a


class ClipParityTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.clip = Path(self.temp.name)
        self.meta = {'frame_count': 3, 'roi_size': 96, 'articulatory_dim': 128}
        self.save_meta()
        crops = np.arange(3 * 96 * 96, dtype=np.uint32).astype(np.uint8)
        crops.tofile(self.clip / 'crops96.bin')
        art = np.zeros((3, 128), dtype='<f4')
        art[:, 0] = 1
        art.tofile(self.clip / 'art128.bin')
        self.embedding = np.full((1, 768), 1 / np.sqrt(768), dtype=np.float32)
        self.outputs = {'int8': self.embedding, 'fp32': self.embedding.copy()}
        outputs = self.outputs

        class Session:
            def __init__(self, path, providers):
                self.path = path

            def get_inputs(self):
                return [types.SimpleNamespace(name='video')]

            def run(self, names, feed):
                self_input = feed['video']
                if self_input.shape != (1, 1, 29, 88, 88):
                    raise AssertionError('bad model input')
                return [outputs[self.path]]

        self.runtime = mock.patch.dict(sys.modules, {'onnxruntime': types.SimpleNamespace(InferenceSession=Session)})
        self.runtime.start()
        self.addCleanup(self.runtime.stop)

    def save_meta(self):
        (self.clip / 'meta.json').write_text(json.dumps(self.meta), encoding='utf-8')

    def run_check(self, fp32=True):
        args = ['--clip-dir', str(self.clip), '--onnx-int8', 'int8']
        if fp32:
            args += ['--onnx-fp32', 'fp32']
        with contextlib.redirect_stdout(io.StringIO()) as output:
            code = parity.main(args)
        return code, output.getvalue()

    def test_valid_and_single_model(self):
        for fp32 in (False, True):
            with self.subTest(fp32=fp32):
                code, text = self.run_check(fp32)
                self.assertEqual(code, 0, text)
                self.assertIn('PASS', text)

    def test_omitted_roi_size_loads_default_crops(self):
        del self.meta['roi_size']
        self.save_meta()

        with mock.patch.object(parity, 'preprocess_a', wraps=parity.preprocess_a) as preprocess:
            code, text = self.run_check()

        self.assertEqual(code, 0, text)
        self.assertIn('PASS', text)
        crops = preprocess.call_args.args[0]
        self.assertEqual(crops.shape, (3, 96, 96))
        expected = np.arange(3 * 96 * 96, dtype=np.uint32).astype(np.uint8).reshape(3, 96, 96)
        np.testing.assert_array_equal(crops, expected)

    def test_blank_and_constant(self):
        for value in (0, 42):
            with self.subTest(value=value):
                np.full(3 * 96 * 96, value, dtype=np.uint8).tofile(self.clip / 'crops96.bin')
                self.assertIn('FAIL', self.run_check()[1])

    def test_bad_metadata(self):
        for key, value in [('frame_count', 0), ('frame_count', True), ('roi_size', 88), ('articulatory_dim', 127)]:
            with self.subTest(key=key, value=value):
                old = self.meta[key]
                self.meta[key] = value
                self.save_meta()
                self.assertEqual(self.run_check()[0], 1)
                self.meta[key] = old

    def test_corrupt_file_sizes(self):
        for name in ('crops96.bin', 'art128.bin'):
            with self.subTest(name=name):
                path = self.clip / name
                original = path.read_bytes()
                path.write_bytes(original + b'\x00')
                self.assertEqual(self.run_check()[0], 1)
                path.write_bytes(original)

    def test_invalid_articulatory_frames(self):
        for value in (0.0, 0.97, 1.03, float('nan'), float('inf')):
            with self.subTest(value=value):
                art = np.zeros((3, 128), dtype='<f4')
                art[:, 0] = 1
                art[1, 0] = value
                art.tofile(self.clip / 'art128.bin')
                self.assertEqual(self.run_check()[0], 1)

    def test_invalid_model_output(self):
        for output in (np.ones((1, 2)), np.zeros((1, 768)), np.full((1, 768), np.nan)):
            with self.subTest(output=output.shape):
                self.outputs['int8'] = output
                self.assertEqual(self.run_check()[0], 1)

    def test_parity_drift(self):
        # One case violates max difference, the other violates cosine similarity.
        for vector in (np.r_[0.03, np.zeros(767)], np.r_[np.full(50, 0.015), np.full(50, -0.015), np.zeros(668)]):
            with self.subTest(vector=vector[0]):
                changed = self.embedding.astype(np.float64).ravel() + vector
                changed /= np.linalg.norm(changed)
                self.outputs['fp32'] = changed.reshape(1, 768)
                code, text = self.run_check()
                self.assertEqual(code, 1, text)
                self.assertIn('parity thresholds', text)

    def write_low_crops(self, high=200):
        crops = np.random.default_rng(9).integers(0, high, size=(3, 96, 96), dtype=np.uint8)
        crops.tofile(self.clip / 'crops96.bin')
        return crops

    def test_reference_matches_eval_suite_bit_for_bit(self):
        rng = np.random.default_rng(4)
        for frames in (1, 2, 15, 29, 57):
            with self.subTest(frames=frames):
                crops = rng.integers(0, 256, size=(frames, 96, 96), dtype=np.uint8)
                reference = parity.reference_pack_tensor(crops)
                self.assertEqual(reference.shape, (1, 1, 29, 88, 88))
                self.assertEqual(reference.dtype, np.float32)
                np.testing.assert_array_equal(reference, parity.preprocess_a(crops))

    def test_reference_is_per_clip_mean_shifted_and_ignores_border(self):
        crops = np.random.default_rng(6).integers(0, 256, size=(10, 96, 96), dtype=np.uint8)
        reference = parity.reference_pack_tensor(crops)
        self.assertLess(abs(float(reference.astype(np.float64).mean())), 1e-5)
        altered = crops.copy()
        altered[:, :4, :] = 0
        altered[:, 92:, :] = 255
        altered[:, :, :4] = 0
        altered[:, :, 92:] = 255
        np.testing.assert_array_equal(parity.reference_pack_tensor(altered), reference)
        np.testing.assert_allclose(parity.reference_pack_tensor(np.full((4, 96, 96), 77, dtype=np.uint8)), 0, atol=1e-6)

    def test_brightness_shift_invariance_in_clip_check(self):
        crops = self.write_low_crops()
        self.assertEqual(parity.check_brightness_invariance(crops), 20)
        np.testing.assert_allclose(parity.preprocess_a(crops + np.uint8(20)), parity.preprocess_a(crops), atol=1e-5, rtol=0)
        code, text = self.run_check()
        self.assertEqual(code, 0, text)
        self.assertIn('Brightness shift invariance: shift +20 ok', text)

    def test_brightness_check_handles_saturated_clips(self):
        crops = np.random.default_rng(8).integers(5, 255, size=(3, 96, 96), dtype=np.uint8)
        crops[0, 0, 0] = 255
        crops[0, 0, 1] = 5
        self.assertEqual(parity.check_brightness_invariance(crops), -5)  # limited by darkest pixel
        crops[0, 0, 1] = 0
        crops.tofile(self.clip / 'crops96.bin')
        self.assertEqual(parity.check_brightness_invariance(crops), 0)  # nowhere to shift
        self.assertIn('skipped', self.run_check()[1])

    def test_fixed_mean_preprocessing_is_rejected(self):
        crops = self.write_low_crops()
        legacy = lambda value: real_preprocess_a(value, 'fixed_0421')
        with self.assertRaisesRegex(ValueError, 'brightness shift'):
            with mock.patch.object(parity, 'preprocess_a', side_effect=legacy):
                parity.check_brightness_invariance(crops)
        with mock.patch.object(parity, 'preprocess_a', side_effect=legacy):
            code, text = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn('preprocessing mismatch', text)

    def test_preprocessing_mismatch(self):
        with mock.patch.object(parity, 'preprocess_a', return_value=np.zeros((1, 1, 29, 88, 88), dtype=np.float32)):
            self.assertIn('preprocessing mismatch', self.run_check()[1])


if __name__ == '__main__':
    unittest.main()
