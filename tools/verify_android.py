"""Inspect debug packages and unsigned or locally signed private phone and Wear APKs."""

import argparse
import os
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1] / "android"
NS = "{http://schemas.android.com/apk/res/android}"
DUMP = "android.permission.DUMP"
HEALTH = "android.permission.health."
WORK = {"android.permission." + name for name in (
    "WAKE_LOCK", "ACCESS_NETWORK_STATE", "RECEIVE_BOOT_COMPLETED", "FOREGROUND_SERVICE"
)}
ORIGINAL_READS = {HEALTH + "READ_" + name for name in (
    "STEPS", "HEART_RATE", "SLEEP", "HEALTH_DATA_HISTORY", "HEALTH_DATA_IN_BACKGROUND",
)}
READ = ORIGINAL_READS | {HEALTH + "READ_" + name for name in (
    "ACTIVE_CALORIES_BURNED", "BASAL_METABOLIC_RATE", "BLOOD_PRESSURE", "BODY_FAT",
    "BODY_TEMPERATURE", "BODY_WATER_MASS", "BONE_MASS", "DISTANCE",
    "ELEVATION_GAINED", "EXERCISE", "FLOORS_CLIMBED", "HEART_RATE_VARIABILITY",
    "LEAN_BODY_MASS", "OXYGEN_SATURATION", "POWER", "RESPIRATORY_RATE",
    "RESTING_HEART_RATE", "SKIN_TEMPERATURE", "SPEED", "TOTAL_CALORIES_BURNED",
    "VO2_MAX", "WEIGHT", "WHEELCHAIR_PUSHES"
)}
WRITE = {HEALTH + "WRITE_" + name for name in ("STEPS", "HEART_RATE", "SLEEP")}
LAB = "dev.safekin.trial"
PILOT = "phone:pilot"
PAIR_PHONE = "phone:paired-pilot"
PAIR_WATCH = "wear:pilot"
PRIVATE_ID = "dev.safekin.local.pilot"
PRIVATE_JOBS = {"android.permission.WAKE_LOCK", "android.permission.RECEIVE_BOOT_COMPLETED"}
BIOMETRIC = {"android.permission.USE_BIOMETRIC"}
SENDER = "publisher"
HEALTH_SENDER = "publisher:health"
SENDER_ENTRY = "dev.safekin.publisher.MainActivity"
# The second sender is a build type, so its file name has no debug suffix.
BUILD_TYPE_APKS = {HEALTH_SENDER: "publisher/build/outputs/apk/health/publisher-health.apk"}
PRIVATE_APKS = {
    PILOT: "phone/build/outputs/apk/device/pilot/phone-device-pilot-unsigned.apk",
    PAIR_PHONE: "phone/build/outputs/apk/paired/pilot/phone-paired-pilot-unsigned.apk",
    PAIR_WATCH: "wear/build/outputs/apk/pilot/wear-pilot-unsigned.apk",
}
PHONE = "dev.safekin.phone."
WEAR = "dev.safekin.wear."
FILE_PROVIDER = "dev.safekin.security.VisitProvider"
PACKAGES = {
    "phone:device": ("dev.safekin.local", WORK | READ, PHONE + "MainActivity"),
    PILOT: (PRIVATE_ID, READ | PRIVATE_JOBS, PHONE + "MainActivity"),
    PAIR_PHONE: (PRIVATE_ID, READ | PRIVATE_JOBS | BIOMETRIC, PHONE + "MainActivity"),
    PAIR_WATCH: (PRIVATE_ID, PRIVATE_JOBS, WEAR + "MainActivity"),
    "phone:paired": ("dev.safekin.local.paircheck", WORK | READ | BIOMETRIC, PHONE + "MainActivity"),
    "phone:lab": (LAB, WORK | {"android.permission.USE_BIOMETRIC"}, PHONE + "MainActivity"),
    "wear": (LAB, WORK, WEAR + "MainActivity"),
    "test-writer": ("dev.safekin.testwriter", WRITE, "dev.safekin.testwriter.WriterActivity"),
    SENDER: ("dev.safekin.publisher", {"android.permission.INTERNET"}, SENDER_ENTRY),
    HEALTH_SENDER: ("dev.safekin.publisher.health",
                    {"android.permission.INTERNET", HEALTH + "READ_STEPS", HEALTH + "READ_SLEEP"},
                    SENDER_ENTRY),
}
RECEIVER = (PHONE + "WatchMessages", "REQUEST_RECEIVED", "/safekin/checkin/v1")
AVAILABLE = (WEAR + "PhoneAvailable", "CAPABILITY_CHANGED", "/safekin_receiver_v1")
ROUTES = {key: RECEIVER for key in ("phone:lab", "phone:paired", PAIR_PHONE)}
ROUTES.update({key: AVAILABLE for key in ("wear", PAIR_WATCH)})


def require(value, message):
    if not value:
        raise ValueError(message)


def xml(apk, resource=None, resource_id=None):
    tool = "apkanalyzer.bat" if os.name == "nt" else "apkanalyzer"
    reader = Path(os.environ["ANDROID_HOME"]) / "cmdline-tools/latest/bin" / tool
    command = ["manifest", "print"]
    if resource is not None:
        path = f"res/xml/{resource}.xml"
        if resource_id:
            # Release resource optimization can rename res/xml/extraction_rules.xml.
            aapt = "aapt2.exe" if os.name == "nt" else "aapt2"
            tool = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0" / aapt
            table = subprocess.check_output([str(tool), "dump", "resources", str(apk)], timeout=90)
            rid = resource_id.removeprefix("@ref/")
            require(re.fullmatch(r"0x[0-9a-fA-F]+", rid), "Invalid resource ID")
            match = re.search(
                rf"resource {rid} xml/{resource}\s+\(\) \(file\) (res/[\w/.-]+\.xml)",
                table.decode("utf-8", errors="replace"),
            )
            require(match, "Packaged extraction rules do not match the manifest")
            path = match.group(1)
        command = ["resources", "xml", "--file", path]
    return ET.fromstring(subprocess.check_output([str(reader), *command, str(apk)], timeout=90))


# Plain HTTP reaches the loopback trial only. Compare the whole packaged file.
SENDER_POLICY = """\
E: network-security-config
    E: base-config
      A: cleartextTrafficPermitted=false
    E: domain-config
      A: cleartextTrafficPermitted=true
        E: domain
          A: includeSubdomains=false
            T: 'localhost'
        E: domain
          A: includeSubdomains=false
            T: '127.0.0.1'"""


def require_sender_policy(tree):
    lines = [re.sub(r" \(line=\d+\)$", "", line.rstrip()) for line in tree.splitlines()]
    require("\n".join(lines).rstrip() == SENDER_POLICY, "Sender loopback scope")


def exported_for(key, entry):
    expected = {
        entry: ("activity", None),
        "androidx.profileinstaller.ProfileInstallReceiver": ("receiver", DUMP),
    }
    if key.startswith("phone:") or key in ("wear", PAIR_WATCH):
        expected.update({
            "androidx.work.impl.background.systemjob.SystemJobService":
                ("service", "android.permission.BIND_JOB_SERVICE"),
            "androidx.work.impl.diagnostics.DiagnosticsReceiver": ("receiver", DUMP),
        })
    if key in PRIVATE_APKS:
        del expected["androidx.work.impl.diagnostics.DiagnosticsReceiver"]
    if key in ("phone:device", "phone:paired", PILOT, PAIR_PHONE, "test-writer"):
        prefix = PHONE if key.startswith("phone:") else "dev.safekin.testwriter."
        expected.update({
            prefix + "HealthPrivacyActivity": ("activity", None),
            prefix + "HealthPermissionUsage":
                ("activity-alias", "android.permission.START_VIEW_PERMISSION_USAGE"),
            "androidx.health.platform.client.impl.sdkservice.HealthDataSdkService": ("service", None),
        })
    if key == HEALTH_SENDER:
        expected.update({
            "dev.safekin.publisher.HealthNoticeActivity": ("activity", None),
            "dev.safekin.publisher.HealthPermissionUsage":
                ("activity-alias", "android.permission.START_VIEW_PERMISSION_USAGE"),
            "androidx.health.platform.client.impl.sdkservice.HealthDataSdkService": ("service", None),
        })
    if key in ROUTES:
        expected[ROUTES[key][0]] = ("service", None)
    return expected


def verify_sender_code(key, dex):
    # Only the separately installed health build may reach phone records. Neither sender carries
    # the offline phone screens, report export or the watch link.
    records = (b"Ldev/safekin/healthconnect/HealthConnectPort;", b"Ldev/safekin/data/HistoryRepository;",
               b"Ldev/safekin/publisher/PhoneStore;", b"Landroidx/health/connect/client/")
    for token in records:
        require((token in dex) == (key == HEALTH_SENDER), f"{key} phone record access differs")
    unrelated = (b"Ldev/safekin/phone/", b"Ldev/safekin/reports/", b"Ldev/safekin/link/",
                 b"Ldev/safekin/security/VisitProvider;", b"Landroidx/work/")
    require(not any(token in dex for token in unrelated), f"{key} unrelated phone code")
    require(b"Ldev/safekin/client/TrialSender;" in dex, f"{key} missing sender")


def private_phone_permissions(key, manifest, allow_previous=False):
    code, current, previous = {
        PILOT: ("3", "0.2.1-pilot", "0.2.0-pilot"),
        PAIR_PHONE: ("4", "0.3.1-pilot", "0.3.0-pilot"),
    }[key]
    require(manifest.get(NS + "versionCode") == code, "Wrong private phone role")
    version = manifest.get(NS + "versionName")
    allowed = PACKAGES[key][1]
    if allow_previous and version == previous:
        return (allowed - READ) | ORIGINAL_READS
    require(version == current, "Wrong private phone release")
    return allowed


def verify_private_components(manifest, app, key=PILOT):
    package = PACKAGES[key][0]
    watch = key == PAIR_WATCH
    require(manifest.get(NS + "sharedUserId") is None, "Shared private app identity")
    require(manifest.get(NS + "versionName", "").endswith("-pilot"), "Missing pilot version")
    require(app.get(NS + "name") == (WEAR + "WatchApp" if watch else PHONE + "SafeKin"),
            "Unexpected application")
    if watch:
        require(manifest.get(NS + "versionCode") == "5" and
                manifest.get(NS + "versionName") == "0.3.0-pilot", "Wrong companion release")
    require(app.get(NS + "debuggable", "false") == "false" and app.find("profileable") is None
            and manifest.find("instrumentation") is None, "Debugging, profiling or instrumentation enabled")

    # apkanalyzer prints the compiled PROTECTION_SIGNATURE value as 0x2.
    declared = manifest.findall("permission")
    require(len(declared) == 1 and
            declared[0].get(NS + "name") == package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
            and declared[0].get(NS + "protectionLevel") in {"signature", "0x2", "0x00000002", "2"},
            "Expected only the signature-level receiver permission")
    providers = app.findall("provider")
    require(len(providers) == 1 and
            providers[0].get(NS + "name") == "androidx.startup.InitializationProvider" and
            providers[0].get(NS + "authorities") == package + ".androidx-startup" and
            providers[0].get(NS + "exported") == "false" and
            providers[0].get(NS + "grantUriPermissions", "false") == "false" and
            providers[0].find("grant-uri-permission") is None, "Unexpected private provider or URI grant")
    aliases = app.findall("activity-alias")
    if watch:
        require(not aliases, "Watch must not contain a health settings alias")
        return
    require(len(aliases) == 1 and aliases[0].get(NS + "name") == PHONE + "HealthPermissionUsage" and
            aliases[0].get(NS + "targetActivity") == PHONE + "HealthPrivacyActivity",
            "Health permission usage must open the privacy notice")


def verify_listener(key, app):
    service, action, route = ROUTES[key]
    listeners = [n for n in app.findall("service") if n.get(NS + "name") == service]
    require(len(listeners) == 1, f"{key} expected one Wear listener")
    listener = listeners[0]
    filters = listener.findall("intent-filter")
    require(listener.get(NS + "exported") == "true" and
            listener.get(NS + "enabled", "true") == "true" and
            listener.get(NS + "directBootAware", "false") == "false" and
            listener.get(NS + "permission") is None and len(filters) == 1 and len(filters[0]) == 2,
            f"{key} Wear listener exposure or filter count")
    actions = [a.get(NS + "name") for a in listener.findall("intent-filter/action")]
    endpoints = [e.attrib for e in listener.findall("intent-filter/data")]
    require(actions == ["com.google.android.gms.wearable." + action] and
            endpoints == [{NS + "scheme": "wear", NS + "host": "*", NS + "path": route}],
            f"{key} Wear listener filter")


def verify_capability(table):
    arrays = re.findall(
        r"(?ms)^\s*resource \S+ array/android_wear_capabilities\s+(.*?)(?=^\s*(?:resource|type) |\Z)",
        table)
    require(len(arrays) == 1 and re.fullmatch(
        r'\(\) \(array\) size=1\s+\["safekin_receiver_v1"\]\s*', arrays[0]),
        "Expected only the phone check-in capability")


def verify_watch(key, manifest, app):
    features = [f for f in manifest.findall("uses-feature")
                if f.get(NS + "name") == "android.hardware.type.watch"]
    mode = [m for m in app.findall("meta-data")
            if m.get(NS + "name") == "com.google.android.wearable.standalone"]
    watch = key in ("wear", PAIR_WATCH)
    if not watch:
        require(not features and not mode, f"{key} declared as a watch")
        return
    require(len(features) == 1 and features[0].get(NS + "required", "true") == "true" and
            len(mode) == 1 and mode[0].get(NS + "value") == "false",
            f"{key} watch must require its companion")
    launcher = [a for a in app.findall("activity") if a.get(NS + "name") == WEAR + "MainActivity"]
    require(len(launcher) == 1 and launcher[0].get(NS + "taskAffinity") == PACKAGES[key][0] + ".wear",
            f"{key} watch task identity")


def verify_private_code(key, dex):
    # Regression checks for accidentally packaging another source set. Manifest checks are separate.
    forbidden = (b"Ldev/safekin/phone/FixturePort;", b"Ldev/safekin/link/LabRoutes;",
                 b"safekin.trial.checkin", b"Landroid/net/LocalServerSocket;",
                 b"Codes match on emulator", b"Fictional times only", b"skips phone authentication")
    require(not any(token in dex for token in forbidden), f"{key} lab-only code or instructions")
    require((b"Ldev/safekin/link/DataLayerRoutes;" in dex) == (key != PILOT),
            f"{key} unexpected Data Layer implementation")
    require((b"Ldev/safekin/phone/WatchMessages;" in dex) == (key == PAIR_PHONE) and
            (b"Ldev/safekin/wear/PhoneAvailable;" in dex) == (key == PAIR_WATCH),
            f"{key} wrong listener code")
    if key == PAIR_PHONE:
        require(b"Landroid/hardware/biometrics/BiometricPrompt;" in dex and
                b"Ldev/safekin/healthconnect/HealthConnectPort;" in dex,
                "Missing phone verification or read-only import")
    if key == PAIR_WATCH:
        require(b"Ldev/safekin/wear/QueueStore;" in dex and
                not any(p in dex for p in (b"Ldev/safekin/phone/", b"Ldev/safekin/database/",
                                          b"Ldev/safekin/healthconnect/")), "Unexpected watch code")


def verify(key, signed_pilot=None, allow_previous=False):
    module, _, variant = key.partition(":")
    package, allowed, entry = PACKAGES[key]
    stem = "-".join(part for part in (module, variant, "debug") if part)
    apk = ROOT / module / "build/outputs/apk" / variant / "debug" / (stem + ".apk")
    if key in PRIVATE_APKS:
        apk = signed_pilot or ROOT / PRIVATE_APKS[key]
    if key in BUILD_TYPE_APKS:
        apk = ROOT / BUILD_TYPE_APKS[key]
    manifest = xml(apk)
    app = manifest.find("application")
    require(manifest.get("package") == package, f"{key} application ID")
    require(manifest.find("uses-sdk").get(NS + "targetSdkVersion") == "37", f"{key} target SDK")
    grants = {p.get(NS + "name") for p in manifest if p.tag.startswith("uses-permission")}
    if key in (PILOT, PAIR_PHONE):
        allowed = private_phone_permissions(key, manifest, allow_previous)
    expected = allowed | {package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}
    require(grants == expected, f"{key} permission difference {grants ^ expected}")
    for flag in ("allowBackup", "usesCleartextTraffic", "fullBackupContent"):
        require(app.get(NS + flag) == "false", f"{key} {flag}")
    require(app.get(NS + "dataExtractionRules"), f"{key} missing transfer rules")
    require((app.get(NS + "testOnly") == "true") == (key == "test-writer"), f"{key} test marker")
    verify_watch(key, manifest, app)
    if key in PRIVATE_APKS:
        verify_private_components(manifest, app, key)
    transfer = xml(apk, "extraction_rules", app.get(NS + "dataExtractionRules") if key in PRIVATE_APKS else None)
    require(transfer.find(".//include") is None, f"{key} unexpected backup include")
    for sink in ("cloud-backup", "device-transfer"):
        scopes = {node.get("domain") for node in transfer.findall(sink + "/exclude")
                  if node.get("path") == "."}
        require(scopes == {"root", "database", "file", "sharedpref", "external",
                           "device_root", "device_database", "device_file", "device_sharedpref"},
                f"{key} {sink} exclusions")

    exported = {node.get(NS + "name"): (node.tag, node.get(NS + "permission"))
                for node in app if node.get(NS + "exported") == "true"}
    require(exported == exported_for(key, entry), f"{key} exported component or permission changed")
    require(all(node.get(NS + "exported") == "false" for node in app.findall("provider")),
            f"{key} exported provider")
    copies = [node for node in app.findall("provider") if node.get(NS + "name") == FILE_PROVIDER]
    require(len(copies) == int(key == "phone:lab"), f"{key} report sharing provider")
    if copies:
        require(copies[0].get(NS + "grantUriPermissions") == "true" and
                copies[0].get(NS + "authorities") == LAB + ".visit", "Visit URI grants")
        paths = xml(apk, "visit_paths")
        require(len(paths) == 1 and paths[0].tag == "cache-path"
                and paths[0].get("path") == "visit-grants/", "Visit provider scope")
    if key in ROUTES:
        verify_listener(key, app)
        if ROUTES[key] == RECEIVER:
            tool = "aapt2.exe" if os.name == "nt" else "aapt2"
            aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0" / tool
            table = subprocess.check_output([str(aapt), "dump", "resources", str(apk)], timeout=90)
            verify_capability(table.decode("utf-8", errors="replace"))
    senders = (SENDER, HEALTH_SENDER)
    require(bool(app.get(NS + "networkSecurityConfig")) == (key in senders),
            f"{key} network exception")
    if key in senders:
        # Older apkanalyzer releases drop element text. Use the pinned build tools instead.
        tool = "aapt2.exe" if os.name == "nt" else "aapt2"
        aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0" / tool
        tree = subprocess.check_output(
            [str(aapt), "dump", "xmltree", "--file", "res/xml/trial_traffic.xml", str(apk)], timeout=90)
        require_sender_policy(tree.decode("utf-8"))
    with zipfile.ZipFile(apk) as archive:
        require(("assets/visit.json" in archive.namelist()) == (key == "phone:lab"),
                f"{key} bundled visit assets")
        if key in senders:
            verify_sender_code(key, b"".join(archive.read(name) for name in archive.namelist()
                                            if re.fullmatch(r"classes\d*\.dex", name)))
        if key in PRIVATE_APKS:
            require(("lib/arm64-v8a/libsqlcipher.so" in archive.namelist()) == (key != PAIR_WATCH),
                    "Unexpected ARM64 SQLCipher packaging")
            verify_private_code(key, b"".join(archive.read(name) for name in archive.namelist()
                                             if re.fullmatch(r"classes\d*\.dex", name)))
            require(all(re.fullmatch(r"assets/dexopt/baseline\.profm?", name)
                        for name in archive.namelist() if name.startswith("assets/")),
                    "Unexpected private app assets")
    print(f"{key} passed. Verified {len(grants)} permissions and {len(exported)} exported components.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    selected = parser.add_mutually_exclusive_group()
    selected.add_argument("--pilot", type=Path, help="Inspect the standalone private phone APK")
    selected.add_argument("--paired-phone", type=Path, help="Inspect the paired private phone APK")
    selected.add_argument("--paired-watch", type=Path, help="Inspect the private Wear APK")
    parser.add_argument("--allow-previous-phone", action="store_true",
                        help="Also recognize the earlier five-read phone when checking an existing signed file")
    options = parser.parse_args()
    if options.pilot:
        verify(PILOT, options.pilot, options.allow_previous_phone)
    elif options.paired_phone:
        verify(PAIR_PHONE, options.paired_phone, options.allow_previous_phone)
    elif options.paired_watch:
        verify(PAIR_WATCH, options.paired_watch)
    else:
        for package_key in PACKAGES:
            verify(package_key)
