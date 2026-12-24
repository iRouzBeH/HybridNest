#!/usr/bin/env python3
"""Isolated regression tests for HybridNest release signing configuration and v1.4 metadata."""

from pathlib import Path
import re
import subprocess
import tempfile
import unittest

REPO_ROOT = Path(__file__).resolve().parents[2]
GRADLEW = REPO_ROOT / "gradlew"
APP_BUILD_GRADLE = REPO_ROOT / "app" / "build.gradle.kts"


def run_gradle(*args: str) -> subprocess.CompletedProcess[str]:
    env_command = [str(GRADLEW), *args, "--offline", "--no-configuration-cache", "--console=plain"]
    return subprocess.run(
        env_command,
        cwd=REPO_ROOT,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        timeout=180,
    )


class ReleaseSigningConfigTest(unittest.TestCase):
    def test_build_gradle_metadata_and_no_debug_fallback(self):
        content = APP_BUILD_GRADLE.read_text(encoding="utf-8")
        self.assertIn('applicationId = "dev.rouzbeh.hybridvpn"', content)
        self.assertIn("minSdk = 24", content)
        self.assertIn("targetSdk = 36", content)
        self.assertIn("compileSdk = 37", content)
        self.assertIn("versionCode = 5", content)
        self.assertIn('versionName = "1.4"', content)
        self.assertNotRegex(
            content,
            r'signingConfigs\.getByName\(\s*"debug"\s*\)',
            "Release build must never reference debug signingConfig",
        )

    def test_missing_keystore_properties_fails_closed_for_release(self):
        with tempfile.TemporaryDirectory(prefix="hybridnest-sign-missing-") as tmp:
            missing_props = Path(tmp) / "missing.properties"
            res = run_gradle(
                ":app:assembleRelease",
                f"-Phybridnest.keystorePropertiesFile={missing_props}",
            )
            self.assertNotEqual(0, res.returncode, res.stdout)
            self.assertIn("Release signing configuration missing", res.stdout)
            self.assertIn("Refusing to fall back to debug signing", res.stdout)

    def test_incomplete_keystore_properties_fails_without_leaking_secrets(self):
        with tempfile.TemporaryDirectory(prefix="hybridnest-sign-incomplete-") as tmp:
            props = Path(tmp) / "incomplete.properties"
            secret = "SYNTHETIC_SECRET_VALUE_DO_NOT_LEAK_9918"
            props.write_text(
                f"storeFile=fake.jks\nstorePassword={secret}\nkeyAlias=release\n",
                encoding="utf-8",
            )
            res = run_gradle(
                ":app:verifyReleaseSigningConfig",
                f"-Phybridnest.keystorePropertiesFile={props}",
            )
            self.assertNotEqual(0, res.returncode, res.stdout)
            self.assertIn("Release signing configuration incomplete", res.stdout)
            self.assertIn("keyPassword", res.stdout)
            self.assertNotIn(secret, res.stdout)

    def test_missing_keystore_file_fails_without_leaking_secrets(self):
        with tempfile.TemporaryDirectory(prefix="hybridnest-sign-nokey-") as tmp:
            props = Path(tmp) / "nokey.properties"
            secret_store = "SYNTHETIC_STORE_PASS_8812"
            secret_key = "SYNTHETIC_KEY_PASS_7741"
            props.write_text(
                f"storeFile=nonexistent-release.jks\n"
                f"storePassword={secret_store}\n"
                f"keyAlias=hybrid\n"
                f"keyPassword={secret_key}\n",
                encoding="utf-8",
            )
            res = run_gradle(
                ":app:verifyReleaseSigningConfig",
                f"-Phybridnest.keystorePropertiesFile={props}",
            )
            self.assertNotEqual(0, res.returncode, res.stdout)
            self.assertIn("Release keystore file", res.stdout)
            self.assertIn("does not exist", res.stdout)
            self.assertNotIn(secret_store, res.stdout)
            self.assertNotIn(secret_key, res.stdout)

    def test_explicit_unsigned_qualification_succeeds_without_properties(self):
        with tempfile.TemporaryDirectory(prefix="hybridnest-sign-unsigned-") as tmp:
            missing_props = Path(tmp) / "missing.properties"
            res = run_gradle(
                ":app:verifyReleaseSigningConfig",
                f"-Phybridnest.keystorePropertiesFile={missing_props}",
                "-Phybridnest.allowUnsignedRelease=true",
            )
            self.assertEqual(0, res.returncode, res.stdout)
            self.assertIn("UNSIGNED and NOT distributable", res.stdout)

    def test_debug_build_isolated_from_release_signing_verification(self):
        with tempfile.TemporaryDirectory(prefix="hybridnest-sign-debug-") as tmp:
            missing_props = Path(tmp) / "missing.properties"
            res = run_gradle(
                ":app:assembleDebug",
                "--dry-run",
                f"-Phybridnest.keystorePropertiesFile={missing_props}",
            )
            self.assertEqual(0, res.returncode, res.stdout)
            self.assertNotIn(":app:verifyReleaseSigningConfig", res.stdout)


if __name__ == "__main__":
    unittest.main()
