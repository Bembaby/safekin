"""Use throwaway fixtures only. Never update the workstation's real verification record."""

import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

import verification_state as state


class LocalRecordTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.record = self.root / "summary.json"
        self.source = self.root / "fictional.txt"
        self.source.write_bytes(b"original example")
        self.paths = {self.source.name: self.source}
        self.before = state.fingerprint(self.paths)
        for name in (*state.PACKAGES, *(f"{state.INSTALL}/{jar}" for jar in state.REQUIRED),
                     "web/dist/index.html", "web/dist/family.html", "web/dist/assets/main.js"):
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"sample binary")
        self.build = state.artifacts(self.root)
        state.save(self.record, self.before, self.before, self.build)

    def test_only_digests_version_and_utc_are_written(self):
        data = json.loads(self.record.read_text("ascii"))
        self.assertEqual(set(data), {"utc", "source", "build", "version"})
        self.assertEqual((data["utc"], []), state.compare(self.record, self.before, self.build))

    def test_edits_during_a_run_cannot_replace_prior_evidence(self):
        previous = self.record.read_bytes()
        self.source.write_bytes(b"later example")
        current = state.fingerprint(self.paths)
        with self.assertRaises(ValueError):
            state.save(self.record, self.before, current, self.build)
        self.assertEqual(previous, self.record.read_bytes())
        self.assertEqual(["checkout"], state.compare(self.record, current, self.build)[1])

    def test_both_replaced_and_added_web_or_server_files_count(self):
        for suffix in ("web/dist/assets/main.js", "web/dist/extra.html", f"{state.INSTALL}/extra.jar",
                       state.PACKAGES[0], state.PACKAGES[-1]):
            path = self.root / suffix
            existed = path.is_file()
            path.write_bytes(b"replacement")
            self.assertEqual(["built files"], state.compare(
                self.record, self.before, state.artifacts(self.root))[1])
            if existed:
                path.write_bytes(b"sample binary")
            else:
                path.unlink()
            self.assertEqual(self.build, state.artifacts(self.root))

    def test_missing_or_empty_primary_output_refuses_a_match(self):
        path = self.root / state.PACKAGES[0]
        path.write_bytes(b"")
        with self.assertRaises(ValueError):
            state.artifacts(self.root)
        path.unlink()
        with self.assertRaises(ValueError):
            state.artifacts(self.root)

    def test_corrupt_or_unknown_record_cannot_appear_current(self):
        for invalid in (b"{", b"{}", b"x" * 1025, b"null"):
            self.record.write_bytes(invalid)
            with self.assertRaises(ValueError):
                state.compare(self.record, self.before, self.build)


if __name__ == "__main__":
    unittest.main()
