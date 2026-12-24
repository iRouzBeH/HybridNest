#!/usr/bin/env python3
"""Verify HybridNest release APKs in unsigned-qualification or signed-distribution mode."""

import argparse
from dataclasses import dataclass
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile

REPO_ROOT = Path(__file__).resolve().parents[2]
NATIVE_VERIFIER = REPO_ROOT / "tools" / "native" / "verify_apk.py"

DEBUG_CERT_SHA256 = "e50035fc51631449035def9c00d556e04844e74a34457e6187c20fe8a71ce971"
EXPECTED_ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
REQUIRED_GEO_ASSETS = (
    "assets/geoip.dat",
    "assets/geosite.dat",
    "assets/geoip-only-cn-private.dat",
)
MIN_FLAG_ASSETS = 250
REQUIRED_PERMISSIONS = (
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.QUERY_ALL_PACKAGES",
)
FORBIDDEN_PERMISSIONS = (
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
)
REQUIRED_DEX_METHODS = (
    ("Ldev/rouzbeh/hybridvpn/service/VpnStateManager;", "updateStateFromNative", "(I)V"),
    ("Ldev/rouzbeh/hybridvpn/service/VpnStateManager;", "updateStateFromNativeForSession", "(IJ)V"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "protectSocket", "(I)V"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "establishTunNative", "(Ljava/lang/String;Ljava/lang/String;J)I"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "ensureNonblockingFdNative", "(I)Z"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "configureOpenConnectNative", "(ZI)V"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "startOpenConnectNative", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)Z"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "interruptOpenConnectNative", "(J)V"),
    ("Ldev/rouzbeh/hybridvpn/service/HybridVpnService;", "stopOpenConnectNative", "(J)Z"),
)
GO_CALLBACK = "Llibv2ray/CoreCallbackHandler;"
GO_CALLBACK_METHODS = (
    ("startup", "()J"),
    ("shutdown", "()J"),
    ("onEmitStatus", "(JLjava/lang/String;)J"),
)


@dataclass(frozen=True)
class ReleaseExpectation:
    mode: str
    app_id: str
    version_name: str
    version_code: int
    min_sdk: int
    target_sdk: int
    expected_cert_sha256: str | None = None


def run_tool(*command: str | Path, check: bool = True) -> subprocess.CompletedProcess[str]:
    env = os.environ.copy()
    java_home = env.get("JAVA_HOME")
    if java_home:
        env["PATH"] = f"{java_home}/bin:{env.get('PATH', '')}"
    return subprocess.run(
        [str(c) for c in command],
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        check=check,
        env=env,
    )


def normalize_sha256(raw: str) -> str:
    cleaned = raw.strip().lower().replace(":", "")
    if not re.fullmatch(r"[0-9a-f]{64}", cleaned):
        raise ValueError(f"Invalid SHA-256 fingerprint format: {raw!r}")
    return cleaned


def has_apk_signing_block(apk_path: Path) -> bool:
    data = apk_path.read_bytes()
    return b"APK Sig Block 42" in data[-min(len(data), 1024 * 1024):]


def inspect_archive_contents(apk_path: Path) -> tuple[list[str], int, str]:
    failures: list[str] = []
    with apk_path.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    size = apk_path.stat().st_size

    with ZipFile(apk_path) as zf:
        broken = zf.testzip()
        if broken:
            failures.append(f"invalid ZIP CRC entry: {broken}")
        infos = {info.filename: info for info in zf.infolist()}
        for required_asset in REQUIRED_GEO_ASSETS:
            info = infos.get(required_asset)
            if info is None or info.file_size <= 0:
                failures.append(f"missing or empty required asset: {required_asset}")
        flags = [
            name for name, info in infos.items()
            if name.startswith("assets/flags/") and name.endswith(".webp") and info.file_size > 0
        ]
        if len(flags) < MIN_FLAG_ASSETS:
            failures.append(f"expected at least {MIN_FLAG_ASSETS} flag assets, found {len(flags)}")
        if "classes.dex" not in infos or infos["classes.dex"].file_size <= 0:
            failures.append("missing or empty classes.dex")
        if "resources.arsc" not in infos or infos["resources.arsc"].file_size <= 0:
            failures.append("missing or empty resources.arsc")
    return failures, size, digest


def verify_manifest_and_badging(
    apk_path: Path,
    aapt2: Path,
    expectation: ReleaseExpectation,
) -> tuple[list[str], set[str]]:
    failures: list[str] = []
    badging = run_tool(aapt2, "dump", "badging", apk_path, check=True).stdout
    xmltree = run_tool(aapt2, "dump", "xmltree", apk_path, "--file", "AndroidManifest.xml", check=True).stdout

    pkg_match = re.search(
        r"^package:\s+name='([^']+)'\s+versionCode='(\d+)'\s+versionName='([^']+)'",
        badging,
        re.M,
    )
    if not pkg_match:
        failures.append("could not parse package badging line")
    else:
        app_id, ver_code_str, ver_name = pkg_match.groups()
        if app_id != expectation.app_id:
            failures.append(f"unexpected applicationId {app_id!r}, expected {expectation.app_id!r}")
        if int(ver_code_str) != expectation.version_code:
            failures.append(f"unexpected versionCode {ver_code_str}, expected {expectation.version_code}")
        if ver_name != expectation.version_name:
            failures.append(f"unexpected versionName {ver_name!r}, expected {expectation.version_name!r}")

    min_match = re.search(r"^minSdkVersion:'(\d+)'|^sdkVersion:'(\d+)'", badging, re.M)
    min_sdk = int(min_match.group(1) or min_match.group(2)) if min_match else None
    if min_sdk != expectation.min_sdk:
        failures.append(f"unexpected minSdkVersion {min_sdk}, expected {expectation.min_sdk}")

    target_match = re.search(r"^targetSdkVersion:'(\d+)'", badging, re.M)
    target_sdk = int(target_match.group(1)) if target_match else None
    if target_sdk != expectation.target_sdk:
        failures.append(f"unexpected targetSdkVersion {target_sdk}, expected {expectation.target_sdk}")

    if re.search(r"^application-debuggable\b", badging, re.M) or re.search(
        r"android:debuggable.*=(?:\(type 0x12\)0xffffffff|true)", xmltree
    ):
        failures.append("APK is debuggable (release APK must be non-debuggable)")

    for perm in REQUIRED_PERMISSIONS:
        if f"uses-permission: name='{perm}'" not in badging:
            failures.append(f"missing required permission: {perm}")
    for perm in FORBIDDEN_PERMISSIONS:
        if f"uses-permission: name='{perm}'" in badging:
            failures.append(f"forbidden permission present: {perm}")

    if "dev.rouzbeh.hybridvpn.service.HybridVpnService" not in xmltree:
        failures.append("missing HybridVpnService declaration in AndroidManifest.xml")
    if "android.permission.BIND_VPN_SERVICE" not in xmltree:
        failures.append("missing BIND_VPN_SERVICE permission on HybridVpnService")
    if "android.net.VpnService" not in xmltree:
        failures.append("missing android.net.VpnService intent-filter")

    native_match = re.search(r"^native-code:\s*(.+)$", badging, re.M)
    abis = set(re.findall(r"'([^']+)'", native_match.group(1))) if native_match else set()
    return failures, abis


def verify_dex_contracts(apk_path: Path, dexdump: Path) -> list[str]:
    failures: list[str] = []
    with ZipFile(apk_path) as zf, tempfile.TemporaryDirectory(prefix="hybridnest-dex-") as tmp:
        dex_entries = sorted(n for n in zf.namelist() if re.fullmatch(r"classes\d*\.dex", n))
        if not dex_entries:
            return ["no classes*.dex found in APK"]
        dumps = []
        for entry in dex_entries:
            dex_path = Path(tmp) / entry
            dex_path.write_bytes(zf.read(entry))
            dumps.append(run_tool(dexdump, dex_path, check=True).stdout)
        text = "\n".join(dumps)

    def defines_method(dump: str, owner: str, name: str, descriptor: str) -> bool:
        pattern = (
            rf"\(in {re.escape(owner)}\)\s+"
            rf"name\s*:\s*'{re.escape(name)}'\s+"
            rf"type\s*:\s*'{re.escape(descriptor)}'"
        )
        return re.search(pattern, dump) is not None

    for class_desc, method_name, method_type in REQUIRED_DEX_METHODS + tuple(
        (GO_CALLBACK, name, descriptor) for name, descriptor in GO_CALLBACK_METHODS
    ):
        if class_desc not in text:
            failures.append(f"missing DEX class {class_desc}")
            continue
        if not defines_method(text, class_desc, method_name, method_type):
            failures.append(f"missing DEX method {class_desc}->{method_name}{method_type}")

    for block in re.split(r"^Class #\d+\s+-", text, flags=re.M):
        owner = re.search(r"^  Class descriptor\s*:\s*'([^']+)'", block, re.M)
        if not owner or owner[1].startswith(("Llibv2ray/", "Lgo/")):
            continue
        interfaces = block.partition("  Interfaces")[2].partition("  Static fields")[0]
        if f"'{GO_CALLBACK}'" not in interfaces:
            continue
        if all(defines_method(block, owner[1], name, descriptor) for name, descriptor in GO_CALLBACK_METHODS):
            break
    else:
        failures.append("missing app implementation of the libv2ray lifecycle callback")
    return failures


def verify_signing_state(
    apk_path: Path,
    apksigner: Path,
    expectation: ReleaseExpectation,
) -> tuple[list[str], str]:
    failures: list[str] = []
    res = run_tool(apksigner, "verify", "--verbose", "--print-certs", apk_path, check=False)
    output = res.stdout

    with ZipFile(apk_path) as zf:
        jar_sig_files = [
            n for n in zf.namelist()
            if n.startswith("META-INF/") and n.upper().endswith((".RSA", ".DSA", ".EC", ".SF"))
        ]
    sig_block_present = has_apk_signing_block(apk_path)

    if expectation.mode == "unsigned-qualification":
        if res.returncode == 0 or jar_sig_files or sig_block_present:
            failures.append(
                "unsigned-qualification mode requires an unsigned APK, but signing artifacts/signatures were found"
            )
            return failures, "UNEXPECTEDLY_SIGNED"
        return failures, "UNSIGNED (qualification only — NOT installable or distributable)"

    # signed-distribution mode
    if not expectation.expected_cert_sha256:
        failures.append("signed-distribution mode requires --expected-cert-sha256")
        return failures, "UNVERIFIED"
    if expectation.expected_cert_sha256 == DEBUG_CERT_SHA256:
        failures.append("refusing debug certificate fingerprint as expected release signer")
        return failures, "REJECTED_DEBUG_CERT"

    if res.returncode != 0 or not re.search(r"^Verifies$", output, re.M):
        failures.append("APK signature verification failed or APK is unsigned")
        return failures, "UNSIGNED_OR_INVALID"

    v2_ok = "Verified using v2 scheme (APK Signature Scheme v2): true" in output
    v3_ok = "Verified using v3 scheme (APK Signature Scheme v3): true" in output
    if not (v2_ok or v3_ok):
        failures.append("APK must verify with APK Signature Scheme v2 or v3")

    signers_match = re.search(r"^Number of signers:\s*(\d+)$", output, re.M)
    if not signers_match or int(signers_match.group(1)) != 1:
        failures.append("APK must have exactly 1 signer")

    cert_match = re.search(r"^Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)$", output, re.M)
    if not cert_match:
        failures.append("could not extract Signer #1 SHA-256 certificate digest")
        return failures, "MISSING_CERT_DIGEST"

    actual_cert = cert_match.group(1).lower()
    if actual_cert == DEBUG_CERT_SHA256:
        failures.append(f"APK is signed with DEBUG certificate ({actual_cert})")
    elif actual_cert != expectation.expected_cert_sha256:
        failures.append(
            f"signing certificate mismatch: got {actual_cert}, expected {expectation.expected_cert_sha256}"
        )

    return failures, f"SIGNED (cert sha256: {actual_cert})"


def verify_release_set(
    universal_apk: Path,
    split_apks: list[Path],
    ndk: Path,
    build_tools: Path,
    expectation: ReleaseExpectation,
) -> int:
    aapt2 = build_tools / "aapt2"
    apksigner = build_tools / "apksigner"
    zipalign = build_tools / "zipalign"
    dexdump = build_tools / "dexdump"

    all_apks = [universal_apk, *split_apks]
    overall_failed = False
    seen_split_abis: set[str] = set()

    for idx, apk in enumerate(all_apks):
        is_universal = idx == 0
        print(f"=== Verifying {apk.name} ({'universal' if is_universal else 'abi-split'}) ===")
        apk_failures: list[str] = []
        if not apk.is_file():
            print(f"  FAIL file not found: {apk}")
            overall_failed = True
            continue
        try:
            archive_failures, size, digest = inspect_archive_contents(apk)
            apk_failures.extend(archive_failures)
            print(f"  Size: {size:,} bytes  SHA-256: {digest}")

            manifest_failures, abis = verify_manifest_and_badging(apk, aapt2, expectation)
            apk_failures.extend(manifest_failures)
            if is_universal:
                if abis != EXPECTED_ABIS:
                    apk_failures.append(f"universal native-code {sorted(abis)} != {sorted(EXPECTED_ABIS)}")
            else:
                if len(abis) != 1 or not abis.issubset(EXPECTED_ABIS):
                    apk_failures.append(f"split APK native-code {sorted(abis)} invalid")
                else:
                    seen_split_abis.update(abis)

            apk_failures.extend(verify_dex_contracts(apk, dexdump))
            sign_failures, sign_summary = verify_signing_state(apk, apksigner, expectation)
            apk_failures.extend(sign_failures)
            print(f"  Signing state: {sign_summary}")
        except (BadZipFile, OSError, subprocess.CalledProcessError, ValueError) as exc:
            apk_failures.append(f"inspection error: {exc}")

        if apk_failures:
            overall_failed = True
            for f in apk_failures:
                print(f"  FAIL {f}")
        else:
            print("  PASS manifest/assets/DEX/signing")

    if seen_split_abis != EXPECTED_ABIS:
        print(
            f"FAIL split APK ABI coverage {sorted(seen_split_abis)} != expected {sorted(EXPECTED_ABIS)}"
        )
        overall_failed = True

    print("=== Running native 16 KB + JNI + zipalign verifier ===")
    native_res = run_tool(
        sys.executable,
        NATIVE_VERIFIER,
        "--ndk",
        ndk,
        "--zipalign",
        zipalign,
        "--universal",
        universal_apk,
        *split_apks,
        check=False,
    )
    print(native_res.stdout.rstrip())
    if native_res.returncode != 0:
        overall_failed = True

    verdict = "FAIL" if overall_failed else "PASS"
    print(f"Release verification verdict ({expectation.mode}): {verdict}")
    return 1 if overall_failed else 0


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--mode",
        required=True,
        choices=("unsigned-qualification", "signed-distribution"),
    )
    parser.add_argument("--ndk", required=True, type=Path)
    parser.add_argument("--build-tools", required=True, type=Path)
    parser.add_argument("--expected-app-id", default="dev.rouzbeh.hybridvpn")
    parser.add_argument("--expected-version-name", required=True)
    parser.add_argument("--expected-version-code", required=True, type=int)
    parser.add_argument("--expected-min-sdk", default=24, type=int)
    parser.add_argument("--expected-target-sdk", default=36, type=int)
    parser.add_argument("--expected-cert-sha256", default=None)
    parser.add_argument("--universal", required=True, type=Path)
    parser.add_argument("apks", nargs="+", type=Path)
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    cert_sha256 = None
    if args.mode == "signed-distribution":
        if not args.expected_cert_sha256:
            print("FAIL --expected-cert-sha256 is required in signed-distribution mode", file=sys.stderr)
            return 2
        try:
            cert_sha256 = normalize_sha256(args.expected_cert_sha256)
        except ValueError as exc:
            print(f"FAIL {exc}", file=sys.stderr)
            return 2
        if cert_sha256 == DEBUG_CERT_SHA256:
            print("FAIL refusing debug certificate fingerprint in signed-distribution mode", file=sys.stderr)
            return 2
    elif args.expected_cert_sha256 is not None:
        print("FAIL --expected-cert-sha256 must not be used in unsigned-qualification mode", file=sys.stderr)
        return 2

    expectation = ReleaseExpectation(
        mode=args.mode,
        app_id=args.expected_app_id,
        version_name=args.expected_version_name,
        version_code=args.expected_version_code,
        min_sdk=args.expected_min_sdk,
        target_sdk=args.expected_target_sdk,
        expected_cert_sha256=cert_sha256,
    )
    return verify_release_set(args.universal, args.apks, args.ndk, args.build_tools, expectation)


if __name__ == "__main__":
    raise SystemExit(main())
