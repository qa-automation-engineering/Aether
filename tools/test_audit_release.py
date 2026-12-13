"""Rejection tests on copies of real release evidence. Run after collecting the Windows series."""
import json
from pathlib import Path
import shutil
import tempfile
import unittest
from unittest.mock import patch

import audit_release as checks


class EvidenceRejectionTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name) / "services"
        shutil.copytree(checks.BASE, self.base)
        base_patch = patch.object(checks, "BASE", self.base)
        base_patch.start()
        self.addCleanup(base_patch.stop)

    def change(self, file, mutate):
        path = self.base / file
        data = json.loads(path.read_text(encoding="utf-8"))
        mutate(data)
        path.write_text(json.dumps(data), encoding="utf-8")
        with self.assertRaises((ValueError, KeyError)):
            checks.audit()

    def test_missing_xml(self):
        (self.base / "windows/catalog-baseline.xml").unlink()
        with self.assertRaises((FileNotFoundError, ValueError)):
            checks.audit()

    def test_duplicate_run(self):
        def duplicate(packet):
            runs = packet["series"][0]["runs"]
            runs[1]["runId"] = runs[0]["runId"]
        self.change("windows/catalog-40.json", duplicate)

    def test_changed_business_value(self):
        def change_value(packet):
            packet["series"][0]["runs"][0]["events"][-1]["observed"]["actual"] = "unrelated mismatch"
        self.change("windows/document-40.json", change_value)

    def test_changed_fixture_sha(self):
        self.change("windows/document-40.json", lambda p: p["files"].update({"fixture/adapter.jar":"0"*64}))

    def test_incomplete_budget(self):
        self.change("windows/budget.json", lambda b: b.update(stop="inconclusive-or-failure"))


if __name__ == "__main__":
    unittest.main()
