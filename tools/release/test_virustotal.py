import hashlib
import io
import json
import os
import runpy
import sys
import tempfile
import unittest
import urllib.error
import zipfile
from pathlib import Path
from unittest.mock import patch


class VirusTotalTest(unittest.TestCase):
    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(patch.dict(os.environ, VT_API_KEY="test", VT_GAP="0", VT_API_URL="https://example.invalid"))
        self.enterContext(patch.object(sys, "argv", ["virustotal.py", str(self.folder)]))

    def report(self, request):
        output = io.TextIOWrapper(io.BytesIO())
        with patch("urllib.request.urlopen", request), patch.object(sys, "stdout", output), patch.object(sys, "stderr", io.StringIO()):
            runpy.run_path(str(Path(__file__).with_name("virustotal.py")))
            return output.buffer.getvalue().decode()

    def test_components_are_looked_up_once_and_never_uploaded(self):
        for arch in ("", "-arm64"):
            with zipfile.ZipFile(self.folder / f"app-windows{arch}-portable.zip", "w") as archive:
                archive.writestr("NetworkHelm/app/resources/luci/LuciWeb.exe", b"helper")
                archive.writestr("NetworkHelm/runtime/bin/jaas.dll", b"library")
        (self.folder / "app-windows-legacy-portable.zip").write_bytes(b"broken")
        queries = []

        def request(req, timeout):
            self.assertIsNone(req.data)
            digest = req.full_url.split("/")[-1]
            queries.append(digest)
            if digest == hashlib.sha256(b"library").hexdigest():
                raise urllib.error.HTTPError(req.full_url, 404, "unknown", {}, None)
            attrs = dict(last_analysis_stats=dict(undetected=40))
            if digest == hashlib.sha256(b"helper").hexdigest():
                attrs = dict(last_analysis_stats=dict(malicious=1, undetected=39),
                             last_analysis_results={"Engine": dict(category="malicious", result="A|B<tag>")})
            return io.BytesIO(json.dumps(dict(data=dict(attributes=attrs))).encode())

        report = self.report(request)
        self.assertEqual(queries.count(hashlib.sha256(b"helper").hexdigest()), 1)
        self.assertEqual(queries.count(hashlib.sha256(b"library").hexdigest()), 1)
        self.assertIn("0 of 3 files flagged", report)
        self.assertIn("Engine: A&#124;B&lt;tag&gt;", report)
        self.assertIn("1/40", report)
        self.assertIn("unknown", report)
        self.assertEqual(report.count("LuciWeb.exe"), 2)

    def test_new_release_uses_completed_analysis(self):
        (self.folder / "app.msi").write_bytes(b"installer")

        def request(req, timeout):
            if req.data:
                self.assertIn(b"app.msi", req.data)
                return io.BytesIO(b'{"data":{"id":"fixture"}}')
            if req.full_url.endswith("/analyses/fixture"):
                attrs = dict(status="completed", stats=dict(suspicious=1, harmless=20),
                             results={"Engine": dict(category="suspicious", result=None)})
                return io.BytesIO(json.dumps(dict(data=dict(attributes=attrs))).encode())
            raise urllib.error.HTTPError(req.full_url, 404, "unknown", {}, None)

        report = self.report(request)
        self.assertIn("1 of 1 files flagged", report)
        self.assertIn("Engine: suspicious", report)


if __name__ == "__main__":
    unittest.main()
