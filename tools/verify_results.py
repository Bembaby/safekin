"""Fail checks when a required test suite is absent, empty, skipped or unsuccessful."""

import argparse
import json
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path
from uuid import UUID

ROOT = Path(__file__).resolve().parents[1]
# Keys are the suite's fully qualified name below dev.safekin. Keep minimums under review.
GRADLE = {
    "backend": {
        "backend:test": {"lab.LoopbackFilterTest": 1},
        "backend:integrationTest": {"lab.LabTests": 5},
        "backend/host:test": {
            "service.BoundariesTest": 2, "service.identity.BudgetTest": 1,
            "service.IdentityBoundaryTest": 6, "service.RequestSignalsTest": 4,
            "service.DeploymentTest": 8, "service.history.AuthenticityTest": 1,
            "service.ProviderLogoutTest": 3,
        },
        "backend/publisher:test": {"publisher.SenderPanelTest": 1, "publisher.TrialBrowserTest": 2},
        "tools/family-client/build/safekin-local:test": {
            "client.LoginTest": 2, "client.WithdrawalResponseTest": 3, "client.WithdrawalJournalTest": 3,
            "client.BatchReceiptTest": 3, "client.DeliveryCheckpointTest": 6,
            "client.DailySourceTest": 7, "client.PairingCodeTest": 1,
        },
        "backend/trial:integrationTest": {
            "client.FamilyFlowTest": 8, "client.RecoveryFlowTest": 1,
            "trial.FamilyDatabaseTest": 6, "trial.TrialDatabaseTest": 1,
            "trial.StagingDeploymentTest": 9, "trial.PackagedHostTest": 1, "client.LoopbackDeploymentTest": 2,
        },
    },
    "android": {
        "android/checkin-contract:test": {"checkin.OutboxTest": 3},
        "android/core/domain:test": {
            "domain.JournalTests": 2, "domain.ComparisonTests": 2, "domain.DailyRuleTests": 7, "domain.VisitDisclosureTests": 5,
            "domain.WearableTests": 7,
        },
        "android/core/healthconnect:testDebugUnitTest": {"healthconnect.WearableRecordTest": 2},
        "android/core/link:testDebugUnitTest": {"link.RequestBoundaryTest": 2},
        "android/phone:testDeviceDebugUnitTest": {"phone.PrivatePhoneTest": 2, "phone.JournalTimeTest": 2},
        "android/phone:testLabDebugUnitTest": {"phone.PrivatePhoneTest": 2, "phone.JournalTimeTest": 2},
        "android/phone:testPairedDebugUnitTest": {"phone.PrivatePhoneTest": 2, "phone.JournalTimeTest": 2},
        "android/wear:testPilotUnitTest": {"wear.MarkTimeTest": 2},
        "android/feature/reports:test": {
            "reports.CsvTests": 4, "reports.PdfTests": 8, "reports.WearableReportTests": 7,
        },
    },
}
COVERAGE = {
    "backend": ("backend/build/reports/jacoco/springCoverage/springCoverage.xml", 80),
    "android": ("android/core/domain/build/reports/kover/report.xml", 85),
}


def require(value, message):
    if not value:
        raise ValueError(message)


def count(suite, minimum=1):
    name = suite.get("name", "Unnamed suite")
    cases = suite.findall("testcase")
    require(len(cases) == int(suite.get("tests", "-1")) and len(cases) >= minimum,
            f"{name} requires at least {minimum} tests and an accurate test count")
    for counter in ("failures", "errors", "skipped", "disabled"):
        require(int(suite.get(counter, "0")) == 0, f"{name} has {counter}")
    for element in ("failure", "error", "skipped"):
        require(suite.find(".//" + element) is None, f"{name} has {element}")
    return len(cases)


def verify_withdrawal_log(suite):
    """Check the final Logback output. Do not echo the payload on a failed check."""
    fields = {"time", "level", "environment", "operation", "requestId", "status", "durationMs", "errorCode"}
    ids = set()
    for line in suite.findtext("system-err", default="").splitlines():
        if not line.startswith('{"time":'):
            continue
        event = json.loads(line, object_pairs_hook=lambda pairs: pairs)
        require(len(event) == len(fields) and dict(event).keys() == fields,
                "Unexpected event fields in the withdrawal log")
        data = dict(event)
        require(data["operation"] == "revoke" and data["errorCode"] == "temporarily_unavailable"
                and data["status"] == 503 and data["level"] == "ERROR" and data["environment"] == "local",
                "Expected only synthetic withdrawal service errors")
        require(type(data["durationMs"]) is int and data["durationMs"] >= 0,
                "Invalid operation duration")
        require(datetime.fromisoformat(data["time"].replace("Z", "+00:00")).tzinfo == timezone.utc,
                "Expected a UTC event")
        request_id = UUID(data["requestId"])
        require(str(request_id) == data["requestId"] and request_id.version == 4 and request_id not in ids,
                "Request reference missing, reused or invalid")
        ids.add(request_id)
    require(len(ids) == 2, "Expected two independently referenced withdrawal failures")


def verify_jvm(area):
    total = 0
    for folder, expected in GRADLE[area].items():
        module, task = folder.split(":")
        outputs = ROOT / module if module.startswith("tools/") else ROOT / module / "build"
        reports = outputs / "test-results" / task
        seen = set()
        for report in reports.glob("TEST-*.xml"):
            suite = ET.parse(report).getroot()
            name = suite.get("name").removeprefix("dev.safekin.")
            require(name not in seen, f"Duplicate report {name}")
            total += count(suite, expected.get(name, 1))
            if name == "client.FamilyFlowTest":
                verify_withdrawal_log(suite)
            seen.add(name)
        require(expected.keys() <= seen, f"{folder} missing {expected.keys() - seen}")
    path, floor = COVERAGE[area]
    report = ET.parse(ROOT / path).getroot()
    line = report.find("./counter[@type='LINE']")
    covered = int(line.get("covered"))
    lines = covered + int(line.get("missed"))
    require(lines > 0 and 100 * covered >= floor * lines, f"{area} coverage below {floor}%")
    print(f"{area} passed {total} JVM tests. Covered {covered}/{lines} lines in the measured scope.")


def verify_web():
    root = ROOT / "web"
    for runner, pattern, minimum in (("vitest", "*.test.*", 105), ("playwright", "*.spec.ts", 15)):
        results = ET.parse(root / f"build/verification/{runner}.xml").getroot()
        suites = results.findall("testsuite")
        total = sum(count(s) for s in suites)
        names = {s.get("name").replace("\\", "/") for s in suites}
        discovered = {f.name for folder in ("src", "tests") for f in (root / folder).rglob(pattern)}
        missing = {name for name in discovered if not any(n.endswith(name) for n in names)}
        require(not missing, f"{runner} missing {missing}")
        require(total >= minimum, f"{runner} expected at least {minimum} tests")
        print(f"{runner} passed {total} tests across {len(suites)} suites.")
    report = json.loads((root / "coverage/coverage-summary.json").read_text("utf-8"))
    lines = report["total"]["lines"]
    require(lines["total"] > 0 and lines["pct"] >= 80, "Web logic line coverage below 80%")
    print(f"Web logic covered {lines['covered']}/{lines['total']} lines.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("areas", nargs="+", choices=["backend", "android", "web"])
    for component in parser.parse_args().areas:
        if component == "web":
            verify_web()
        else:
            verify_jvm(component)
