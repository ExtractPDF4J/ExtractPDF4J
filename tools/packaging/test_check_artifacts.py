import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile
from check_artifacts import compare, inspect, reject_media, PORTABLE_REQUIRED

class PackagingGateTest(unittest.TestCase):
    def test_block_demo_media(self):
        for path in ["docs/images/banner.png", "extractpdf4j-banner-motion.mp4", "lattice-parsing-demo.gif"]:
            with self.assertRaises(ValueError):
                reject_media([path])
        reject_media(["com/extractpdf4j/resource.png"])

    def test_thin_core(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "core.jar"
            with ZipFile(p, "w") as z:
                z.writestr("com/extractpdf4j/Test.class", b"class")
            self.assertEqual(inspect(p, "core")["native_platforms"], [])
            with ZipFile(p, "a") as z:
                z.writestr("org/bytedeco/opencv/linux-x86_64/lib.so", b"native")
            with self.assertRaises(ValueError):
                inspect(p, "core")

    def test_platform_selection_and_portability(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "cli.jar"
            with ZipFile(p, "w") as z:
                z.writestr("META-INF/MANIFEST.MF", "Main-Class: com.extractpdf4j.cli.Main\n")
                z.writestr("org/bytedeco/opencv/linux-x86_64/lib.so", b"native")
            self.assertEqual(inspect(p, "cli", "linux-x86_64")["native_platforms"], ["linux-x86_64"])
            with self.assertRaises(ValueError):
                inspect(p, "cli", "windows-x86_64")
            with self.assertRaises(ValueError):
                inspect(p, "cli")
            with ZipFile(p, "a") as z:
                for target in PORTABLE_REQUIRED - {"linux-x86_64"}:
                    z.writestr(f"org/bytedeco/opencv/{target}/lib", b"native")
            self.assertTrue(PORTABLE_REQUIRED.issubset(inspect(p, "cli")["native_platforms"]))
            with self.assertRaises(ValueError):
                inspect(p, "cli", "linux-x86_64")

    def test_size_reduction(self):
        baseline = {"artifacts": {m: {"bytes": 1000} for m in ("cli", "service")}}
        result = {m: {"bytes": 200} for m in ("cli", "service")}
        compare(result, baseline)
        self.assertEqual(result["cli"]["reduction_percent"], 80)
        result["service"]["bytes"] = 600
        with self.assertRaises(ValueError):
            compare(result, baseline)

if __name__ == "__main__":
    unittest.main()
