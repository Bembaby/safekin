"""Small manifest fixtures for the private phone policy. The APK check runs separately."""

import unittest
from xml.etree import ElementTree as ET

from verify_android import (
    HEALTH, NS, PAIR_PHONE, PILOT, private_phone_permissions, verify_private_components,
)


class PrivatePhonePolicyTest(unittest.TestCase):
    def setUp(self):
        self.manifest = ET.fromstring("""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                      android:versionName="0.2.0-pilot">
                <permission android:name="dev.safekin.local.pilot.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
                            android:protectionLevel="0x2" />
                <application android:name="dev.safekin.phone.SafeKin">
                    <activity-alias android:name="dev.safekin.phone.HealthPermissionUsage"
                                    android:targetActivity="dev.safekin.phone.HealthPrivacyActivity" />
                    <provider android:name="androidx.startup.InitializationProvider"
                              android:exported="false"
                              android:authorities="dev.safekin.local.pilot.androidx-startup" />
                </application>
            </manifest>
        """)
        self.app = self.manifest.find("application")

    def test_compiled_signature_permission_and_private_startup(self):
        verify_private_components(self.manifest, self.app)

    def test_previous_phone_is_recognized_only_for_existing_files_with_its_exact_permissions(self):
        for key, code, track in ((PILOT, "3", "0.2"), (PAIR_PHONE, "4", "0.3")):
            manifest = self.manifest
            manifest.set(NS + "versionCode", code)
            manifest.set(NS + "versionName", track + ".0-pilot")
            with self.assertRaisesRegex(ValueError, "release"):
                private_phone_permissions(key, manifest)
            previous = private_phone_permissions(key, manifest, allow_previous=True)
            self.assertEqual(5, sum(p.startswith(HEALTH) for p in previous))
            manifest.set(NS + "versionName", track + ".1-pilot")
            current = private_phone_permissions(key, manifest)
            self.assertEqual(28, sum(p.startswith(HEALTH) for p in current))
            self.assertEqual(current, private_phone_permissions(key, manifest, allow_previous=True))
            self.assertLess(previous, current)
            manifest.set(NS + "versionCode", "5")
            with self.assertRaisesRegex(ValueError, "role"):
                private_phone_permissions(key, manifest, allow_previous=True)

    def test_receiver_requires_its_own_signature_permission(self):
        permission = self.manifest.find("permission")
        for level in ("normal", "0x0", "0x1", "0x12", "signatureOrSystem"):
            with self.subTest(level=level), self.assertRaisesRegex(ValueError, "signature-level"):
                permission.set(NS + "protectionLevel", level)
                verify_private_components(self.manifest, self.app)
        permission.set(NS + "protectionLevel", "signature")
        permission.set(NS + "name", "example.other")
        with self.assertRaisesRegex(ValueError, "signature-level"):
            verify_private_components(self.manifest, self.app)

    def test_startup_provider_cannot_delegate_uri_access(self):
        provider = self.app.find("provider")
        for attribute, value in (("authorities", "example.other"), ("grantUriPermissions", "true"),
                                 ("exported", "true")):
            with self.subTest(attribute=attribute), self.assertRaisesRegex(ValueError, "private provider"):
                previous = dict(provider.attrib)
                try:
                    provider.set(NS + attribute, value)
                    verify_private_components(self.manifest, self.app)
                finally:
                    provider.attrib = previous
        ET.SubElement(provider, "grant-uri-permission", {NS + "pathPrefix": "/"})
        with self.assertRaisesRegex(ValueError, "private provider"):
            verify_private_components(self.manifest, self.app)

    def test_settings_cannot_open_the_health_history(self):
        self.app.find("activity-alias").set(NS + "targetActivity", "dev.safekin.phone.MainActivity")
        with self.assertRaisesRegex(ValueError, "privacy notice"):
            verify_private_components(self.manifest, self.app)

    def test_shared_uid_and_debug_access_are_rejected(self):
        self.manifest.set(NS + "sharedUserId", "example.shared")
        with self.assertRaisesRegex(ValueError, "identity"):
            verify_private_components(self.manifest, self.app)
        self.manifest.attrib.pop(NS + "sharedUserId")
        self.app.set(NS + "debuggable", "true")
        with self.assertRaisesRegex(ValueError, "Debugging"):
            verify_private_components(self.manifest, self.app)
