#!/usr/bin/env python3
"""Qualify a rebuilt libv2ray.aar candidate against the checked-in baseline AAR."""

import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile

REPO_ROOT = Path(__file__).resolve().parents[2]
NATIVE_DIR = REPO_ROOT / "tools" / "native"
if str(NATIVE_DIR) not in sys.path:
    sys.path.insert(0, str(NATIVE_DIR))

from verify_apk import ABIS, elf_contract, page_failures, segments, tool_output  # noqa: E402

EXPECTED_ARCHIVE_ENTRIES = {
    "AndroidManifest.xml",
    "proguard.txt",
    "classes.jar",
    "R.txt",
    "res/",
    "assets/geoip.dat",
    "assets/geosite.dat",
    "assets/geoip-only-cn-private.dat",
    "jni/armeabi-v7a/libgojni.so",
    "jni/arm64-v8a/libgojni.so",
    "jni/x86/libgojni.so",
    "jni/x86_64/libgojni.so",
}

REQUIRED_CALLBACK_CLASSES = (
    "libv2ray.Libv2ray",
    "libv2ray.CoreController",
    "libv2ray.CoreCallbackHandler",
    "libv2ray.ProcessFinder",
    "go.Seq",
)


def load_geo_manifest(path: Path) -> dict[str, str]:
    expected = {}
    for line in path.read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            sha, name = line.split()
            expected[f"assets/{name}"] = sha
    return expected


def load_modules_manifest(path: Path) -> dict[str, tuple[str, str]]:
    expected = {}
    for line in path.read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            mod, ver, h1 = line.split()
            expected[mod] = (ver, h1)
    return expected


def parse_go_version_m(output: str) -> tuple[str | None, dict[str, tuple[str, str]]]:
    lines = output.splitlines()
    go_ver = None
    if lines:
        m = re.search(r":\s+(go\S+)", lines[0])
        if m:
            go_ver = m.group(1)
    deps: dict[str, tuple[str, str]] = {}
    for line in lines[1:]:
        parts = line.strip().split()
        if len(parts) >= 4 and parts[0] == "dep":
            deps[parts[1]] = (parts[2], parts[3])
    return go_ver, deps


def inspect_classes_jar(jar_bytes: bytes, javap: Path, work_dir: Path, tag: str) -> tuple[set[str], dict[str, str]]:
    jar_path = work_dir / f"{tag}-classes.jar"
    jar_path.write_bytes(jar_bytes)
    with ZipFile(jar_path) as jz:
        classes = sorted(n[:-6].replace("/", ".") for n in jz.namelist() if n.endswith(".class"))
    signatures: dict[str, str] = {}
    for cls in classes:
        out = tool_output(javap, "-s", "-p", "-cp", str(jar_path), cls)
        # Normalize out "Compiled from ..." line differences if any, keep declarations + descriptors.
        lines = [ln for ln in out.splitlines() if not ln.startswith("Compiled from ")]
        signatures[cls] = "\n".join(lines)
    return set(classes), signatures


def exported_jni_symbols(nm_bin: Path, so_path: Path) -> set[str]:
    exports = set()
    for line in tool_output(nm_bin, "-D", "--defined-only", so_path).splitlines():
        parts = line.split()
        if parts:
            sym = parts[-1].split("@")[0]
            if sym.startswith(("Java_", "JNI_")):
                exports.add(sym)
    return exports


def verify_aar_pair(
    baseline_aar: Path,
    candidate_aar: Path,
    ndk: Path,
    javap: Path,
    go_bin: Path,
    expected_go_version: str,
    geo_manifest: Path,
    modules_manifest: Path,
) -> list[str]:
    failures: list[str] = []
    ndk_bin = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
    readelf = ndk_bin / "llvm-readelf"
    nm_bin = ndk_bin / "llvm-nm"
    sysroot = ndk_bin.parent / "sysroot" / "usr" / "lib"

    expected_geo = load_geo_manifest(geo_manifest)
    expected_mods = load_modules_manifest(modules_manifest)
    expected_go_tag = expected_go_version if expected_go_version.startswith("go") else f"go{expected_go_version}"

    try:
        base_zip = ZipFile(baseline_aar)
        cand_zip = ZipFile(candidate_aar)
    except (BadZipFile, OSError) as exc:
        return [f"cannot open AAR: {exc}"]

    with base_zip, cand_zip, tempfile.TemporaryDirectory(prefix="qualify-aar-") as tmp:
        work = Path(tmp)
        for label, zf in (("baseline", base_zip), ("candidate", cand_zip)):
            if broken := zf.testzip():
                failures.append(f"{label} AAR corrupt ZIP entry: {broken}")

        base_names = set(base_zip.namelist())
        cand_names = set(cand_zip.namelist())
        if len(cand_zip.namelist()) != len(cand_names):
            failures.append("candidate AAR contains duplicate ZIP entries")
        if cand_names != EXPECTED_ARCHIVE_ENTRIES:
            missing = sorted(EXPECTED_ARCHIVE_ENTRIES - cand_names)
            extra = sorted(cand_names - EXPECTED_ARCHIVE_ENTRIES)
            if missing:
                failures.append(f"candidate AAR missing entries: {missing}")
            if extra:
                failures.append(f"candidate AAR unexpected entries: {extra}")
        if base_names != cand_names:
            failures.append(f"AAR archive inventory differs: missing={sorted(base_names - cand_names)}, extra={sorted(cand_names - base_names)}")

        # Manifest and proguard rules
        cand_manifest = cand_zip.read("AndroidManifest.xml").decode("utf-8", errors="replace")
        if 'android:minSdkVersion="24"' not in cand_manifest:
            failures.append(f"candidate AndroidManifest.xml missing minSdkVersion=24: {cand_manifest.strip()}")
        if 'package="go.libv2ray.gojni"' not in cand_manifest:
            failures.append(f"candidate AndroidManifest.xml unexpected package: {cand_manifest.strip()}")
        if cand_zip.read("proguard.txt") != base_zip.read("proguard.txt"):
            failures.append("candidate proguard.txt differs from baseline")

        # classes.jar JVM API parity
        base_classes, base_sigs = inspect_classes_jar(base_zip.read("classes.jar"), javap, work, "base")
        cand_classes, cand_sigs = inspect_classes_jar(cand_zip.read("classes.jar"), javap, work, "cand")
        if base_classes != cand_classes:
            failures.append(
                f"classes.jar class set mismatch: missing={sorted(base_classes - cand_classes)}, extra={sorted(cand_classes - base_classes)}"
            )
        for req_cls in REQUIRED_CALLBACK_CLASSES:
            if req_cls not in cand_classes:
                failures.append(f"candidate classes.jar missing required class {req_cls}")
        for cls in sorted(base_classes & cand_classes):
            if base_sigs[cls] != cand_sigs[cls]:
                failures.append(f"classes.jar JVM signature mismatch in {cls}")

        # Geo asset parity
        print("=== Geo Asset Parity ===")
        for entry, exp_sha in sorted(expected_geo.items()):
            cand_data = cand_zip.read(entry)
            base_data = base_zip.read(entry)
            cand_sha = hashlib.sha256(cand_data).hexdigest()
            base_sha = hashlib.sha256(base_data).hexdigest()
            match = cand_sha == base_sha == exp_sha
            print(f"  {entry}: {len(cand_data):,} bytes  cand={cand_sha[:16]}..  {'MATCH' if match else 'MISMATCH'}")
            if not match:
                failures.append(f"Geo mismatch for {entry}: cand={cand_sha}, base={base_sha}, manifest={exp_sha}")

        # Four-ABI native ELF, Go toolchain, and module parity
        print("=== ABI Native Payload & Go Module Qualification ===")
        for abi in sorted(ABIS):
            entry = f"jni/{abi}/libgojni.so"
            base_so = work / f"base-{abi}.so"
            cand_so = work / f"cand-{abi}.so"
            base_so.write_bytes(base_zip.read(entry))
            cand_so.write_bytes(cand_zip.read(entry))

            base_sha = hashlib.sha256(base_so.read_bytes()).hexdigest()
            cand_sha = hashlib.sha256(cand_so.read_bytes()).hexdigest()

            header = tool_output(readelf, "-hW", cand_so)
            dynamic = tool_output(readelf, "-dW", cand_so)
            program = tool_output(readelf, "-lW", cand_so)
            loads = segments(program, "LOAD")
            relros = segments(program, "GNU_RELRO")

            platform = sysroot / ABIS[abi][2] / "24"
            available = {"libgojni.so"} | {p.name for p in platform.glob("*.so")}
            _, _, contract_failures = elf_contract(header, dynamic, set(), abi, "libgojni.so", available)
            abi_failures = list(contract_failures)
            if ABIS[abi][0] == "ELF64":
                abi_failures.extend(page_failures(loads, relros))

            base_jni = exported_jni_symbols(nm_bin, base_so)
            cand_jni = exported_jni_symbols(nm_bin, cand_so)
            if base_jni != cand_jni:
                abi_failures.append(
                    f"JNI symbol mismatch: missing={sorted(base_jni - cand_jni)}, extra={sorted(cand_jni - base_jni)}"
                )

            go_ver_out = tool_output(go_bin, "version", "-m", cand_so)
            actual_go_ver, actual_mods = parse_go_version_m(go_ver_out)
            if actual_go_ver != expected_go_tag:
                abi_failures.append(f"expected Go compiler {expected_go_tag}, got {actual_go_ver!r}")
            if actual_mods != expected_mods:
                missing_mods = sorted(set(expected_mods) - set(actual_mods))
                extra_mods = sorted(set(actual_mods) - set(expected_mods))
                changed_mods = sorted(
                    m for m in (set(expected_mods) & set(actual_mods))
                    if expected_mods[m] != actual_mods[m]
                )
                abi_failures.append(
                    f"Go module mismatch: missing={missing_mods}, extra={extra_mods}, changed={changed_mods}"
                )

            print(
                f"  {abi}: go={actual_go_ver} mods={len(actual_mods)} jni={len(cand_jni)} "
                f"base_size={base_so.stat().st_size:,} cand_size={cand_so.stat().st_size:,} "
                f"cand_sha={cand_sha[:16]}.. {'FAIL' if abi_failures else 'PASS'}"
            )
            failures.extend(f"{abi}: {f}" for f in abi_failures)

    print(
        f"Archive sizes: baseline={baseline_aar.stat().st_size:,} bytes, "
        f"candidate={candidate_aar.stat().st_size:,} bytes"
    )
    return failures


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", required=True, type=Path)
    parser.add_argument("--candidate", required=True, type=Path)
    parser.add_argument("--ndk", required=True, type=Path)
    parser.add_argument("--javap", required=True, type=Path)
    parser.add_argument("--go-bin", required=True, type=Path)
    parser.add_argument("--expected-go-version", required=True)
    parser.add_argument("--geo-manifest", default=REPO_ROOT / "tools/third_party/geo-assets.sha256", type=Path)
    parser.add_argument("--modules-manifest", default=REPO_ROOT / "tools/third_party/go-modules.txt", type=Path)
    args = parser.parse_args(argv)

    failures = verify_aar_pair(
        baseline_aar=args.baseline,
        candidate_aar=args.candidate,
        ndk=args.ndk,
        javap=args.javap,
        go_bin=args.go_bin,
        expected_go_version=args.expected_go_version,
        geo_manifest=args.geo_manifest,
        modules_manifest=args.modules_manifest,
    )
    for f in failures:
        print(f"FAIL {f}")
    print(f"AAR qualification verdict: {'FAIL' if failures else 'PASS'}")
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
