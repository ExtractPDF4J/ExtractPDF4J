from contextlib import redirect_stdout
from io import BytesIO, StringIO
import hashlib
import json
import os
import unittest
from unittest.mock import MagicMock, patch
from urllib.error import HTTPError
from zipfile import ZIP_DEFLATED, ZipFile

from central_bundle import audit_bundle, expected_files, publish_bundle, GROUP, MODULES
from check_artifacts import CENTRAL_CLASS_PREFIX

VERSION = "2.4.0"


def fixture_files(signed=True):
    files = {}
    for name, (module, kind) in expected_files(VERSION).items():
        if kind == "pom":
            parent = (f"<parent><groupId>{GROUP}</groupId><artifactId>extractpdf4j-parser</artifactId>"
                      f"<version>{VERSION}</version></parent>") if module != "parser" else ""
            files[name] = (f"<project>{parent}<groupId>{GROUP}</groupId><artifactId>extractpdf4j-{module}</artifactId>"
                           f"<version>{VERSION}</version><packaging>{'pom' if module in ('parser', 'bom') else 'jar'}</packaging></project>").encode()
        else:
            buf = BytesIO()
            with ZipFile(buf, "w") as jar:
                entry = {"main": CENTRAL_CLASS_PREFIX[module] + "Main.class",
                         "sources": CENTRAL_CLASS_PREFIX[module] + "Main.java",
                         "javadoc": "index.html"}[kind]
                jar.writestr(entry, b"fixture")
            files[name] = buf.getvalue()
        if signed:
            files[name + ".asc"] = b"-----BEGIN PGP SIGNATURE-----\nfixture\n-----END PGP SIGNATURE-----"
    for name, data in list(files.items()):
        for algorithm in ("md5", "sha1", "sha256", "sha512"):
            files[f"{name}.{algorithm}"] = hashlib.new(algorithm, data).hexdigest().encode()
    return files


def zip_bytes(files):
    buf = BytesIO()
    with ZipFile(buf, "w", ZIP_DEFLATED) as bundle:
        for name, data in files.items():
            bundle.writestr(name, data)
    return buf.getvalue()


class CentralBundleTest(unittest.TestCase):
    def test_complete_signed_bundle(self):
        result = audit_bundle(zip_bytes(fixture_files()), VERSION)
        self.assertTrue(result["signatures_present"])
        self.assertEqual(len(result["coordinates"]), 5)
        self.assertLess(result["uncompressed_bytes"], result["budget_bytes"])

    def test_unsigned_bundle_requires_explicit_development_mode(self):
        data = zip_bytes(fixture_files(False))
        self.assertFalse(audit_bundle(data, VERSION, False)["signatures_present"])
        with self.assertRaises(ValueError):
            audit_bundle(data, VERSION)
        with patch("central_bundle.build_opener") as opener:
            with self.assertRaises(ValueError):
                publish_bundle(data, VERSION)
            opener.assert_not_called()

    def test_fail_closed_for_extra_missing_tampered_and_oversized_files(self):
        fixture = fixture_files()
        primary = next(iter(expected_files(VERSION)))
        for files in [
            {**fixture, "unexpected/native.jar": b"native"},
            {k: v for k, v in fixture.items() if k != primary},
            {**fixture, primary + ".sha1": b"wrong"},
            {**fixture, primary: b"0" * 5_000_001},
        ]:
            with self.subTest(length=len(files)), self.assertRaises(ValueError):
                audit_bundle(zip_bytes(files), VERSION)

    def test_validates_pom_identity(self):
        files = fixture_files()
        primary = next(iter(expected_files(VERSION)))
        files[primary] = files[primary].replace(b"2.4.0", b"2.4.1")
        for algorithm in ("md5", "sha1", "sha256", "sha512"):
            files[f"{primary}.{algorithm}"] = hashlib.new(algorithm, files[primary]).hexdigest().encode()
        with self.assertRaisesRegex(ValueError, "Unexpected POM"):
            audit_bundle(zip_bytes(files), VERSION)

    def test_uploads_same_audited_bytes_only_once(self):
        data = zip_bytes(fixture_files())
        api = MagicMock()
        upload = MagicMock()
        upload.__enter__.return_value.read.return_value = b"28570f16-da32-4c14-bd2e-c1acc0782365"
        status = MagicMock()
        status.__enter__.return_value.read.return_value = json.dumps({"deploymentState": "PUBLISHED"})
        api.open.side_effect = [HTTPError("url", 404, "not found", {}, None) for _ in MODULES] + [upload, status]
        with patch.dict(os.environ, {"CENTRAL_USERNAME": "test", "CENTRAL_PASSWORD": "test"}), patch("central_bundle.build_opener", return_value=api):
            with redirect_stdout(StringIO()):
                publish_bundle(data, VERSION)
        self.assertEqual(api.open.call_count, len(MODULES) + 2)
        request = api.open.call_args_list[-2].args[0]
        self.assertIn("publishingType=AUTOMATIC", request.full_url)
        self.assertIn(data, request.data)
        self.assertEqual(request.get_method(), "POST")

    def test_existing_artifact_stops_upload(self):
        api = MagicMock()
        with patch.dict(os.environ, {"CENTRAL_USERNAME": "test", "CENTRAL_PASSWORD": "test"}), patch("central_bundle.build_opener", return_value=api):
            with self.assertRaisesRegex(ValueError, "already contains"):
                publish_bundle(zip_bytes(fixture_files()), VERSION)
        self.assertEqual(api.open.call_count, 1)


if __name__ == "__main__":
    unittest.main()
