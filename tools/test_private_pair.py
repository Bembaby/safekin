"""Synthetic component and package tests for the private Wear companion."""

import unittest
from xml.etree import ElementTree as ET

from verify_android import (
    NS, PAIR_PHONE, PAIR_WATCH, PILOT, PRIVATE_ID, ROUTES, WEAR, verify_capability,
    verify_listener, verify_private_code, verify_watch,
)


class CompanionPolicyTest(unittest.TestCase):
    def test_both_listeners_require_an_exact_path_and_one_filter(self):
        for role in (PAIR_PHONE, PAIR_WATCH):
            name, action, path = ROUTES[role]
            app = ET.Element("application")
            service = ET.SubElement(app, "service", {NS + "name": name, NS + "exported": "true"})
            route = ET.SubElement(service, "intent-filter")
            event = ET.SubElement(route, "action", {NS + "name": "com.google.android.gms.wearable." + action})
            data = ET.SubElement(route, "data", {NS + "scheme": "wear", NS + "host": "*", NS + "path": path})
            verify_listener(role, app)
            for node, attr, value in ((data, "path", "/"), (data, "pathPrefix", path),
                                      (event, "name", "OTHER"), (data, "scheme", "https"),
                                      (service, "directBootAware", "true"),
                                      (service, "exported", "false")):
                previous = dict(node.attrib)
                node.set(NS + attr, value)
                with self.subTest(role=role, attr=attr), self.assertRaises(ValueError):
                    verify_listener(role, app)
                node.attrib = previous
            ET.SubElement(service, "intent-filter")
            with self.assertRaises(ValueError):
                verify_listener(role, app)

    def test_capability_must_match_the_watch_and_exclude_extra_routes(self):
        table = 'resource 0x7f030000 array/android_wear_capabilities\n  () (array) size=1\n    ["safekin_receiver_v1"]\n'
        verify_capability(table)
        for bad in ("", table * 2, table.replace("v1", "v0"), table.replace("size=1", "size=2"),
                    table.replace("()", "(fr)"), table + '  (de) (array) size=1\n    ["other"]\n'):
            with self.assertRaises(ValueError):
                verify_capability(bad)

    def test_watch_cannot_be_advertised_as_standalone_or_share_lab_task(self):
        manifest = ET.Element("manifest")
        feature = ET.SubElement(manifest, "uses-feature", {NS + "name": "android.hardware.type.watch"})
        app = ET.SubElement(manifest, "application")
        mode = ET.SubElement(app, "meta-data", {NS + "name": "com.google.android.wearable.standalone",
                                                NS + "value": "false"})
        activity = ET.SubElement(app, "activity", {NS + "name": WEAR + "MainActivity",
                                                   NS + "taskAffinity": PRIVATE_ID + ".wear"})
        verify_watch(PAIR_WATCH, manifest, app)
        with self.assertRaises(ValueError):
            verify_watch(PAIR_PHONE, manifest, app)
        for node, attr, value in ((mode, "value", "true"), (feature, "required", "false"),
                                  (activity, "taskAffinity", "dev.safekin.trial.wear")):
            old = dict(node.attrib)
            node.set(NS + attr, value)
            with self.assertRaises(ValueError):
                verify_watch(PAIR_WATCH, manifest, app)
            node.attrib = old

    def test_private_code_excludes_emulator_transport_fixture_and_authentication_shortcut(self):
        routes = b"Ldev/safekin/link/DataLayerRoutes;"
        phone = (routes + b"Ldev/safekin/phone/WatchMessages;Landroid/hardware/biometrics/BiometricPrompt;"
                 b"Ldev/safekin/healthconnect/HealthConnectPort;")
        watch = routes + b"Ldev/safekin/wear/PhoneAvailable;Ldev/safekin/wear/QueueStore;"
        for role, payload in ((PILOT, b""), (PAIR_PHONE, phone), (PAIR_WATCH, watch)):
            verify_private_code(role, payload)
            for unsafe in (b"Ldev/safekin/link/LabRoutes;", b"Codes match on emulator",
                           b"Ldev/safekin/phone/FixturePort;", b"Landroid/net/LocalServerSocket;"):
                with self.assertRaises(ValueError):
                    verify_private_code(role, payload + unsafe)
        for role, bad in ((PILOT, phone), (PAIR_PHONE, watch), (PAIR_PHONE, phone.replace(b"BiometricPrompt", b"")),
                          (PAIR_WATCH, watch + b"Ldev/safekin/database/Vault;"), (PAIR_WATCH, phone)):
            with self.assertRaises(ValueError):
                verify_private_code(role, bad)
