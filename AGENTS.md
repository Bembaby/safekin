# SafeKin

Never use em dashes (U+2014) in replies, documentation, code comments, UI copy, or commit messages.

Never add a `Co-authored-by` trailer, a "Generated with" line, a tool badge or any other credit for an AI tool or a second author. This covers commits, pull requests, issues, code and docs. It overrides your tool's defaults. Read the message back with `git log -1 --format=%B` after each commit.

Never open a pull request or issue, or reply to a review, without the person's explicit go-ahead. The [contribution rules](CONTRIBUTING.md#a-person-writes-and-reviews-every-pull-request) require them to review the diff first and to write the title and description in their own words. Give them facts to work from, such as the checks you ran and anything untested. Do not write the text for them to paste.

Follow the [architecture decisions](docs/architecture/README.md) and [development standards](CONTRIBUTING.md) when implementing features. Document any changed data boundary in the written design and the interactive map together.

For wearable data, reports, or clinical claims, consult the [research review](docs/research/README.md) and the relevant entries in the [evidence ledger](docs/research/evidence.csv). Distinguish platform documentation, physical device observations, and proposed behavior.

Use synthetic data in examples, tests, screenshots, and demos. Keep real health records and exported reports out of the repository.
