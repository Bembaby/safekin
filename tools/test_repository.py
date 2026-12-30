"""Check that generated health files stay outside source review and fingerprints."""

import subprocess
import unittest
from unittest.mock import patch

import verify_repository as repo


class ReportGuardTest(unittest.TestCase):
    examples = (
        "visit.pdf", "reports/summary-LETTER.PDF", "reports/full-A4.pdf",
        "examples/daily.csv", "private/archive/evidence.csv", "details.CsV",
        "journal.TSV", "logs/device.zip", "copy.dump", "copy.DB",
        "copy.db-wal", "copy.db-shm", "copy.db-journal", "state.sQLite",
        "state.sqlite3", "state.sqlite3-wal", "state.sqlite-shm", "trial.healthdata",
    )

    def test_git_ignores_exports_in_nested_folders_but_keeps_the_research_ledger(self):
        names = [*self.examples, repo.EVIDENCE, "android/.editorconfig", "Example.kt"]
        results = subprocess.check_output(
            ["git", "-c", "core.ignorecase=false", "check-ignore", "--no-index", "-z", "--stdin"],
            input="\0".join(names).encode("utf-8") + b"\0",
            cwd=repo.ROOT,
        )
        self.assertEqual(set(results.decode().strip("\0").split("\0")), set(self.examples))

    def test_indexed_exports_cannot_be_scanned_as_source_or_print_their_names(self):
        forced = [*self.examples, "outside/fictional record.csv", "reports/evidence.CSV"]
        listing = "\0".join([*forced, repo.EVIDENCE, "README.md", ""]).encode("utf-8")
        with patch.object(repo.subprocess, "check_output", return_value=listing), \
                patch.object(repo, "ERRORS", []) as errors:
            included = repo.source_paths()
            self.assertEqual(set(included), {repo.EVIDENCE, "README.md"})
            self.assertEqual(len(errors), len(forced))
            self.assertEqual(len(set(errors)), 1)
            self.assertTrue(all(name not in errors[0] for name in forced))

    def test_invalid_inventory_stops_before_reading_source_or_scanning_history(self):
        with patch.object(repo, "ERRORS", []), \
                patch.object(repo.subprocess, "check_output", return_value=b"private.pdf\0"), \
                patch.object(repo, "check_files") as files, \
                patch.object(repo, "check_secrets") as scanner, \
                patch.object(repo.sys, "argv", ["verify", "--gitleaks", "unused"]), \
                patch.object(repo.sys, "stderr"), \
                self.assertRaises(SystemExit) as stopped:
            repo.main()
        self.assertEqual(stopped.exception.code, 1)
        files.assert_not_called()
        scanner.assert_not_called()


class CommitCreditTest(unittest.TestCase):
    def reported(self, *messages):
        log = "\0".join(f"abc{i}\n{text}\n" for i, text in enumerate(messages))
        with patch.object(repo.subprocess, "check_output", return_value=log.encode("utf-8")), \
                patch.object(repo, "ERRORS", []) as errors:
            repo.check_commit_credit()
            return [error.rsplit(" ", 1)[1] for error in errors]

    def test_co_authors_and_tool_credit_name_only_the_commit(self):
        credit = (
            "Fix sync\n\nCo-Authored-By: Example Tool <tool@example.com>",
            "Fix sync\n\nco-authored-by: Sam Example <sam@example.com>",
            "Fix sync\n\n\U0001f916 Generated with [Claude Code](https://example.com)",
            "Fix sync\n\nAssisted-by: Copilot",
        )
        self.assertEqual(self.reported("Add a page", *credit), ["abc1", "abc2", "abc3", "abc4"])

    def test_ordinary_messages_pass(self):
        self.assertEqual(self.reported(
            "Reject Co-authored-by trailers in commit messages",
            "Update types\n\nGenerated with openapi-typescript from the contract.",
            "Move the cursor to the first invalid field",
        ), [])


if __name__ == "__main__":
    unittest.main()
