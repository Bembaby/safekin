"""The sender network file must match exactly, whichever line endings the build tools print."""

import unittest

from verify_android import SENDER_POLICY, require_sender_policy


class SenderPolicyTest(unittest.TestCase):
    def setUp(self):
        lines = SENDER_POLICY.splitlines()
        self.tree = "\r\n".join(
            f"{line} (line={number})" if "E: " in line else line for number, line in enumerate(lines, 1)
        ) + "\r\n"

    def test_loopback_policy_is_accepted(self):
        require_sender_policy(self.tree)

    def test_any_wider_or_unreadable_policy_is_rejected(self):
        extra = "        E: domain (line=6)\r\n          A: includeSubdomains=false\r\n            T: 'example.com'\r\n"
        for tree in (
            self.tree + extra,
            self.tree.replace("'localhost'", "'example.com'"),
            self.tree.replace("includeSubdomains=false", "includeSubdomains=true", 1),
            self.tree.replace("cleartextTrafficPermitted=false", "cleartextTrafficPermitted=true"),
            self.tree.replace("            T: 'localhost'\r\n", ""),
            "",
        ):
            with self.subTest(tree=tree), self.assertRaisesRegex(ValueError, "loopback"):
                require_sender_policy(tree)


if __name__ == "__main__":
    unittest.main()
