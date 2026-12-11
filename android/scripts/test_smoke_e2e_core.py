import unittest
from pathlib import Path

from android.scripts import smoke_e2e_core


class SmokeE2eCoreTest(unittest.TestCase):
    def test_parse_nodes_filters_to_app_package(self):
        xml = '''<?xml version="1.0" encoding="UTF-8"?>
        <hierarchy><node package="com.lazarus.app" text="Speak" content-desc="" />
        <node package="android" text="System" content-desc="" /></hierarchy>'''

        self.assertEqual([{"package": "com.lazarus.app", "text": "Speak", "content-desc": ""}],
                         smoke_e2e_core.parse_nodes(xml))

    def test_app_health_errors_scopes_pid_and_package_crashes(self):
        logs = "\n".join((
            "12-11 20:00:00.000  111  222 E LAZARUS_VSR: app failure",
            "12-11 20:00:01.000  333  444 E System: unrelated system failure",
            "12-11 20:00:02.000  333  444 E ActivityManager: ANR in com.lazarus.app",
            "12-11 20:00:03.000  333  444 E ActivityManager: unrelated ANR in system.ui",
            "12-11 20:00:04.000  333  444 E AndroidRuntime: FATAL EXCEPTION: com.lazarus.app",
        ))

        self.assertEqual([
            "12-11 20:00:00.000  111  222 E LAZARUS_VSR: app failure",
            "12-11 20:00:02.000  333  444 E ActivityManager: ANR in com.lazarus.app",
            "12-11 20:00:04.000  333  444 E AndroidRuntime: FATAL EXCEPTION: com.lazarus.app",
        ], smoke_e2e_core.app_health_errors(logs, "111"))

    def test_parser_preserves_finish_line_cli_flags(self):
        args = smoke_e2e_core.build_parser().parse_args([
            "--runs", "3",
            "--adb-host", "100.68.32.39",
            "--adb-port", "5037",
            "--serial", "VCU4AAP7KVN7FQGQ",
            "--out", "C:/Temp/lazarus-smoke",
        ])

        self.assertEqual(3, args.runs)
        self.assertEqual("100.68.32.39", args.adb_host)
        self.assertEqual(5037, args.adb_port)
        self.assertEqual("VCU4AAP7KVN7FQGQ", args.serial)
        self.assertEqual(Path("C:/Temp/lazarus-smoke"), args.out)


if __name__ == "__main__":
    unittest.main()
