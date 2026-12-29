import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path
from zipfile import ZipFile
from check_artifacts import (central_report, compare, inspect, reject_media, PORTABLE_REQUIRED,
                             CENTRAL_CLASS_PREFIX, CENTRAL_METADATA_RESERVE)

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

    def central_fixture(self, root):
        for module in ("parser", "bom", "core", "cli", "service"):
            directory = root if module == "parser" else root / f"extractpdf4j-{module}"
            directory.mkdir(exist_ok=True)
            (directory / "pom.xml").write_text(f"<project><artifactId>extractpdf4j-{module}</artifactId></project>")
            if module not in CENTRAL_CLASS_PREFIX:
                continue
            target = directory / "target"
            target.mkdir()
            for suffix, entry in (("", CENTRAL_CLASS_PREFIX[module] + "Main.class"),
                                  ("-sources", CENTRAL_CLASS_PREFIX[module] + "Main.java"),
                                  ("-javadoc", "index.html")):
                with ZipFile(target / f"extractpdf4j-{module}-2.4.1{suffix}.jar", "w") as z:
                    z.writestr(entry, "sample")

    def test_thin_central_complete_and_size_budget(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.central_fixture(root)
            report = central_report(root, "2.4.1")
            self.assertEqual(len(report["artifacts"]), 14)
            self.assertEqual(report["estimated_max_bytes"], report["artifact_bytes"] + CENTRAL_METADATA_RESERVE)
            with patch("check_artifacts.CENTRAL_BUDGET", CENTRAL_METADATA_RESERVE + 1):
                with self.assertRaisesRegex(ValueError, "exceeds"):
                    central_report(root, "2.4.1")
            with self.assertRaisesRegex(ValueError, "Missing GPG signature"):
                central_report(root, "2.4.1", require_signatures=True)
            (root / "extractpdf4j-core/target/extractpdf4j-core-2.4.1-sources.jar").unlink()
            with self.assertRaises(OSError):
                central_report(root, "2.4.1")

    def test_central_rejects_classifier_and_shaded_dependencies(self):
        for entry in ("org/bytedeco/native.dll", "org/apache/pdfbox/PDF.class",
                      "BOOT-INF/classes/Main.class", "lib/model.onnx", "assets/video.mp4"):
            with self.subTest(entry=entry), tempfile.TemporaryDirectory() as d:
                root = Path(d)
                self.central_fixture(root)
                jar = root / "extractpdf4j-cli/target/extractpdf4j-cli-2.4.1.jar"
                with ZipFile(jar, "a") as z:
                    z.writestr(entry, "not project code")
                with self.assertRaises(ValueError):
                    central_report(root, "2.4.1")
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.central_fixture(root)
            (root / "extractpdf4j-cli/target/extractpdf4j-cli-2.4.1-portable.jar").touch()
            with self.assertRaisesRegex(ValueError, "Unexpected Central JARs"):
                central_report(root, "2.4.1")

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
