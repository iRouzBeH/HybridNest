#!/usr/bin/env python3
"""Unit tests for HybridNest release APK verification (positive and negative cases)."""

import contextlib
import io
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

from verify_release import (
    DEBUG_CERT_SHA256,
    MIN_FLAG_ASSETS,
    REQUIRED_GEO_ASSETS,
    ReleaseExpectation,
    main,
    inspect_archive_contents,
    verify_dex_contracts,
    verify_manifest_and_badging,
    verify_release_set,
    verify_signing_state,
)

PROD_CERT_SHA256 = "11e2b7456e6f4c3404e42521f1938846b1db91c1e5525d5c0d593dcce99b7c18"
OTHER_CERT_SHA256 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

VALID_BADGING_UNIVERSAL = """package: name='dev.rouzbeh.hybridvpn' versionCode='5' versionName='1.4'
sdkVersion:'24'
targetSdkVersion:'36'
uses-permission: name='android.permission.INTERNET'
uses-permission: name='android.permission.ACCESS_NETWORK_STATE'
uses-permission: name='android.permission.FOREGROUND_SERVICE'
uses-permission: name='android.permission.FOREGROUND_SERVICE_SPECIAL_USE'
uses-permission: name='android.permission.POST_NOTIFICATIONS'
uses-permission: name='android.permission.QUERY_ALL_PACKAGES'
native-code: 'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'
"""

VALID_XMLTREE = """N: android=http://schemas.android.com/apk/res/android
  E: application
    E: service
      A: android:name="dev.rouzbeh.hybridvpn.service.HybridVpnService"
      A: android:permission="android.permission.BIND_VPN_SERVICE"
      E: intent-filter
        E: action
          A: android:name="android.net.VpnService"
"""

VALID_DEXDUMP = """
  Class descriptor  : 'Ldev/rouzbeh/hybridvpn/service/VpnStateManager;'
    #0 : (in Ldev/rouzbeh/hybridvpn/service/VpnStateManager;)
      name          : 'updateStateFromNative'
      type          : '(I)V'
    #1 : (in Ldev/rouzbeh/hybridvpn/service/VpnStateManager;)
      name          : 'updateStateFromNativeForSession'
      type          : '(IJ)V'
  Class descriptor  : 'Ldev/rouzbeh/hybridvpn/service/HybridVpnService;'
    #0 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'protectSocket'
      type          : '(I)V'
    #1 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'establishTunNative'
      type          : '(Ljava/lang/String;Ljava/lang/String;J)I'
    #2 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'ensureNonblockingFdNative'
      type          : '(I)Z'
    #3 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'configureOpenConnectNative'
      type          : '(ZI)V'
    #4 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'startOpenConnectNative'
      type          : '(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)Z'
    #5 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'interruptOpenConnectNative'
      type          : '(J)V'
    #6 : (in Ldev/rouzbeh/hybridvpn/service/HybridVpnService;)
      name          : 'stopOpenConnectNative'
      type          : '(J)Z'
Class #7            -
  Class descriptor  : 'Llibv2ray/CoreCallbackHandler;'
  Interfaces        -
  Static fields     -
  Virtual methods   -
    #0              : (in Llibv2ray/CoreCallbackHandler;)
      name          : 'startup'
      type          : '()J'
    #1              : (in Llibv2ray/CoreCallbackHandler;)
      name          : 'shutdown'
      type          : '()J'
    #2              : (in Llibv2ray/CoreCallbackHandler;)
      name          : 'onEmitStatus'
      type          : '(JLjava/lang/String;)J'
Class #8            -
  Class descriptor  : 'LSyntheticCallback;'
  Interfaces        -
    #0              : 'Llibv2ray/CoreCallbackHandler;'
  Static fields     -
  Virtual methods   -
    #0              : (in LSyntheticCallback;)
      name          : 'startup'
      type          : '()J'
    #1              : (in LSyntheticCallback;)
      name          : 'shutdown'
      type          : '()J'
    #2              : (in LSyntheticCallback;)
      name          : 'onEmitStatus'
      type          : '(JLjava/lang/String;)J'
"""


def write_synthetic_apk(path: Path, *, include_jar_sig: bool = False, include_sig_block: bool = False):
    with ZipFile(path, "w") as zf:
        for asset in REQUIRED_GEO_ASSETS:
            zf.writestr(asset, b"geo")
        for i in range(MIN_FLAG_ASSETS):
            zf.writestr(f"assets/flags/f{i:03d}.webp", b"webp")
        zf.writestr("classes.dex", b"dex")
        zf.writestr("resources.arsc", b"arsc")
        if include_jar_sig:
            zf.writestr("META-INF/CERT.RSA", b"sig")
    if include_sig_block:
        with path.open("ab") as f:
            f.write(b"APK Sig Block 42")


def signed_apksigner_output(cert_sha256: str, *, verifies: bool = True, v2: bool = True) -> str:
    return "\n".join([
        "Verifies" if verifies else "DOES NOT VERIFY",
        "Verified using v1 scheme (JAR signing): false",
        f"Verified using v2 scheme (APK Signature Scheme v2): {'true' if v2 else 'false'}",
        "Verified using v3 scheme (APK Signature Scheme v3): false",
        "Number of signers: 1",
        f"Signer #1 certificate SHA-256 digest: {cert_sha256}",
    ])


class VerifyReleaseTest(unittest.TestCase):
    def test_archive_contents_pass_and_missing_geo_or_flags_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            good = Path(tmp) / "good.apk"
            write_synthetic_apk(good)
            failures, _, _ = inspect_archive_contents(good)
            self.assertEqual([], failures)

            bad = Path(tmp) / "bad.apk"
            with ZipFile(bad, "w") as zf:
                zf.writestr("classes.dex", b"dex")
            failures, _, _ = inspect_archive_contents(bad)
            self.assertTrue(any("geoip.dat" in f for f in failures))
            self.assertTrue(any("flag assets" in f for f in failures))

    def test_manifest_checks_reject_debuggable_wrong_version_and_missing_vpn_service(self):
        exp = ReleaseExpectation("unsigned-qualification", "dev.rouzbeh.hybridvpn", "1.4", 5, 24, 36)
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "u.apk"
            write_synthetic_apk(apk)

            def fake_run(*cmd, check=True):
                if "badging" in cmd:
                    return subprocess.CompletedProcess(cmd, 0, VALID_BADGING_UNIVERSAL)
                return subprocess.CompletedProcess(cmd, 0, VALID_XMLTREE)

            with patch("verify_release.run_tool", side_effect=fake_run):
                failures, abis = verify_manifest_and_badging(apk, Path("aapt2"), exp)
            self.assertEqual([], failures)
            self.assertEqual({"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}, abis)

            bad_badging = VALID_BADGING_UNIVERSAL.replace("versionCode='5'", "versionCode='4'") + "application-debuggable\n"
            def fake_bad(*cmd, check=True):
                if "badging" in cmd:
                    return subprocess.CompletedProcess(cmd, 0, bad_badging)
                return subprocess.CompletedProcess(cmd, 0, "<manifest/>")

            with patch("verify_release.run_tool", side_effect=fake_bad):
                failures, _ = verify_manifest_and_badging(apk, Path("aapt2"), exp)
            self.assertTrue(any("versionCode" in f for f in failures))
            self.assertTrue(any("debuggable" in f for f in failures))
            self.assertTrue(any("HybridVpnService" in f for f in failures))

    def test_dex_contract_check(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "u.apk"
            write_synthetic_apk(apk)
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, VALID_DEXDUMP)):
                self.assertEqual([], verify_dex_contracts(apk, Path("dexdump")))

            incomplete_dex = VALID_DEXDUMP.replace("protectSocket", "obfuscatedMethod")
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, incomplete_dex)):
                failures = verify_dex_contracts(apk, Path("dexdump"))
            self.assertTrue(any("protectSocket" in f for f in failures))

            bad_session_sig = VALID_DEXDUMP.replace(
                "name          : 'stopOpenConnectNative'\n      type          : '(J)Z'",
                "name          : 'stopOpenConnectNative'\n      type          : '()Z'",
            )
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, bad_session_sig)):
                failures = verify_dex_contracts(apk, Path("dexdump"))
            self.assertTrue(any("stopOpenConnectNative(J)Z" in f for f in failures))

            bad_return_type = VALID_DEXDUMP.replace(
                "name          : 'ensureNonblockingFdNative'\n      type          : '(I)Z'",
                "name          : 'ensureNonblockingFdNative'\n      type          : '(I)V'",
            )
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, bad_return_type)):
                failures = verify_dex_contracts(apk, Path("dexdump"))
            self.assertTrue(any("ensureNonblockingFdNative(I)Z" in f for f in failures))

            bad_establish_sig = VALID_DEXDUMP.replace(
                "name          : 'establishTunNative'\n      type          : '(Ljava/lang/String;Ljava/lang/String;J)I'",
                "name          : 'establishTunNative'\n      type          : '(Ljava/lang/String;Ljava/lang/String;)I'",
            )
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, bad_establish_sig)):
                failures = verify_dex_contracts(apk, Path("dexdump"))
            self.assertTrue(any("establishTunNative(Ljava/lang/String;Ljava/lang/String;J)I" in f for f in failures))

    def test_dex_contract_rejects_missing_go_callback_implementation(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "u.apk"
            write_synthetic_apk(apk)
            incomplete_dex = VALID_DEXDUMP.replace(
                "(in LSyntheticCallback;)\n      name          : 'startup'",
                "(in LSyntheticCallback;)\n      name          : 'other'",
            )
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, incomplete_dex)):
                failures = verify_dex_contracts(apk, Path("dexdump"))
            self.assertTrue(any("app implementation" in failure for failure in failures))

    def test_signed_distribution_rejects_unsigned_debug_and_wrong_cert_and_accepts_expected(self):
        exp = ReleaseExpectation(
            "signed-distribution", "dev.rouzbeh.hybridvpn", "1.4", 5, 24, 36, PROD_CERT_SHA256
        )
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "rel.apk"
            write_synthetic_apk(apk)

            # Unsigned rejected
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 1, "No JAR signatures")):
                failures, _ = verify_signing_state(apk, Path("apksigner"), exp)
            self.assertTrue(any("failed or APK is unsigned" in f for f in failures))

            # Debug cert rejected
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, signed_apksigner_output(DEBUG_CERT_SHA256))):
                failures, _ = verify_signing_state(apk, Path("apksigner"), exp)
            self.assertTrue(any("DEBUG certificate" in f for f in failures))

            # Unexpected cert rejected
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, signed_apksigner_output(OTHER_CERT_SHA256))):
                failures, _ = verify_signing_state(apk, Path("apksigner"), exp)
            self.assertTrue(any("mismatch" in f for f in failures))

            # Invalid signature rejected
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 1, signed_apksigner_output(PROD_CERT_SHA256, verifies=False))):
                failures, _ = verify_signing_state(apk, Path("apksigner"), exp)
            self.assertTrue(any("failed or APK is unsigned" in f for f in failures))

            # Valid matching cert passes
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, signed_apksigner_output(PROD_CERT_SHA256))):
                failures, summary = verify_signing_state(apk, Path("apksigner"), exp)
            self.assertEqual([], failures)
            self.assertIn(PROD_CERT_SHA256, summary)

    def test_unsigned_qualification_accepts_unsigned_and_rejects_signed(self):
        exp = ReleaseExpectation("unsigned-qualification", "dev.rouzbeh.hybridvpn", "1.4", 5, 24, 36)
        with tempfile.TemporaryDirectory() as tmp:
            unsigned_apk = Path(tmp) / "unsigned.apk"
            write_synthetic_apk(unsigned_apk)
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 1, "Failed to load signer")):
                failures, summary = verify_signing_state(unsigned_apk, Path("apksigner"), exp)
            self.assertEqual([], failures)
            self.assertIn("UNSIGNED", summary)

            signed_apk = Path(tmp) / "signed.apk"
            write_synthetic_apk(signed_apk, include_sig_block=True)
            with patch("verify_release.run_tool", return_value=subprocess.CompletedProcess([], 0, signed_apksigner_output(PROD_CERT_SHA256))):
                failures, _ = verify_signing_state(signed_apk, Path("apksigner"), exp)
            self.assertTrue(any("requires an unsigned APK" in f for f in failures))

    def test_cli_rejects_missing_or_debug_expected_cert_in_signed_mode(self):
        with contextlib.redirect_stderr(io.StringIO()):
            rc_missing = main([
                "--mode", "signed-distribution",
                "--ndk", "/tmp/ndk",
                "--build-tools", "/tmp/bt",
                "--expected-version-name", "1.4",
                "--expected-version-code", "5",
                "--universal", "u.apk",
                "a.apk",
            ])
            rc_debug = main([
                "--mode", "signed-distribution",
                "--ndk", "/tmp/ndk",
                "--build-tools", "/tmp/bt",
                "--expected-version-name", "1.4",
                "--expected-version-code", "5",
                "--expected-cert-sha256", DEBUG_CERT_SHA256,
                "--universal", "u.apk",
                "a.apk",
            ])
        self.assertEqual(2, rc_missing)
        self.assertEqual(2, rc_debug)

    def test_release_set_propagates_native_verifier_failure(self):
        exp = ReleaseExpectation("unsigned-qualification", "dev.rouzbeh.hybridvpn", "1.4", 5, 24, 36)
        with tempfile.TemporaryDirectory() as tmp:
            abis = ["arm64-v8a", "armeabi-v7a", "x86", "x86_64"]
            uni = Path(tmp) / "app-universal-release-unsigned.apk"
            write_synthetic_apk(uni)
            splits = []
            for abi in abis:
                p = Path(tmp) / f"app-{abi}-release-unsigned.apk"
                write_synthetic_apk(p)
                splits.append(p)

            def fake_run(*cmd, check=True):
                cmd_str = " ".join(str(c) for c in cmd)
                if "verify_apk.py" in cmd_str:
                    return subprocess.CompletedProcess(cmd, 1, "Overall verdict FAIL")
                if "badging" in cmd_str:
                    for abi in abis:
                        if f"app-{abi}-" in cmd_str:
                            return subprocess.CompletedProcess(
                                cmd, 0, VALID_BADGING_UNIVERSAL.replace("'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'", f"'{abi}'")
                            )
                    return subprocess.CompletedProcess(cmd, 0, VALID_BADGING_UNIVERSAL)
                if "xmltree" in cmd_str:
                    return subprocess.CompletedProcess(cmd, 0, VALID_XMLTREE)
                if "dexdump" in cmd_str:
                    return subprocess.CompletedProcess(cmd, 0, VALID_DEXDUMP)
                if "apksigner" in cmd_str:
                    return subprocess.CompletedProcess(cmd, 1, "unsigned")
                raise AssertionError(cmd_str)

            with patch("verify_release.run_tool", side_effect=fake_run), contextlib.redirect_stdout(io.StringIO()):
                rc = verify_release_set(uni, splits, Path("/tmp/ndk"), Path("/tmp/bt"), exp)
            self.assertEqual(1, rc)


if __name__ == "__main__":
    unittest.main()
