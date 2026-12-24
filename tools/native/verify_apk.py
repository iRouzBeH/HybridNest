#!/usr/bin/env python3
"""Verify HybridNest's packaged native code using the NDK and Android Build Tools."""

import argparse
from collections import Counter
from dataclasses import dataclass
import hashlib
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import BadZipFile, ZipFile

PAGE_SIZE = 16384
ABIS = {
    "arm64-v8a": ("ELF64", "AArch64", "aarch64-linux-android"),
    "armeabi-v7a": ("ELF32", "ARM", "arm-linux-androideabi"),
    "x86": ("ELF32", "Intel 80386", "i686-linux-android"),
    "x86_64": ("ELF64", "Advanced Micro Devices X86-64", "x86_64-linux-android"),
}
REQUIRED = {
    "libhybridvpn.so", "libopenconnect.so", "libstoken.so", "libgojni.so",
    "libbarhopper_v3.so", "libandroidx.graphics.path.so",
}
SERVICE = "Java_dev_rouzbeh_hybridvpn_service_HybridVpnService_"
MANAGER = "Java_dev_rouzbeh_hybridvpn_core_vpn_OpenConnectManager_"
ACTIVE_JNI_EXPORTS = {"JNI_OnLoad"} | {
    SERVICE + suffix for suffix in (
        "ensureNonblockingFdNative",
        "configureOpenConnectNative",
        "startOpenConnectNative",
        "interruptOpenConnectNative",
        "stopOpenConnectNative",
    )
}
LEGACY_JNI_EXPORTS = {MANAGER + "startTunnel", MANAGER + "stopTunnel"}
JNI_EXPORTS = ACTIVE_JNI_EXPORTS | LEGACY_JNI_EXPORTS


@dataclass(frozen=True)
class Segment:
    offset: int
    address: int
    file_size: int
    memory_size: int
    flags: str
    alignment: int

    @property
    def end(self):
        return self.address + self.memory_size


def segments(program_headers, name):
    return [
        Segment(int(fields[1], 16), int(fields[2], 16), int(fields[4], 16),
                int(fields[5], 16), "".join(fields[6:-1]), int(fields[-1], 16))
        for line in program_headers.splitlines()
        if (fields := line.split()) and fields[0] == name
    ]


def page_failures(loads, relros):
    failures = []
    if not loads or any(segment.alignment < PAGE_SIZE for segment in loads):
        failures.append("PT_LOAD alignment below 16 KB or missing")
    if any((segment.address - segment.offset) % PAGE_SIZE for segment in loads):
        failures.append("PT_LOAD offsets and virtual addresses are incongruent at 16 KB")
    for relro in relros:
        end = (relro.end + PAGE_SIZE - 1) & -PAGE_SIZE
        start = relro.address & -PAGE_SIZE
        containers = [
            segment for segment in loads if "W" in segment.flags
            and segment.address <= relro.address < segment.end
        ]
        if len(containers) != 1 or relro.address + relro.file_size > containers[0].end:
            failures.append("GNU_RELRO lacks a containing writable LOAD")
            continue
        container = containers[0]
        if container.end > relro.end and min(container.end, end) > relro.end:
            failures.append("16 KB-rounded GNU_RELRO intersects writable data in its LOAD")
        if any(segment != container and "W" in segment.flags
               and start < segment.end and segment.address < end for segment in loads):
            failures.append("16 KB-rounded GNU_RELRO overlaps another writable LOAD")
    return failures


def tool_output(*command):
    return subprocess.check_output(command, text=True, stderr=subprocess.STDOUT)


def elf_identity(header):
    return tuple(
        match[1].strip() if (match := re.search(rf"^\s*{field}:\s*(.+)$", header, re.M)) else "unknown"
        for field in ("Class", "Machine")
    )


def elf_contract(header, dynamic, exports, abi, name, available):
    expected_class, expected_machine, _ = ABIS[abi]
    elf_class, machine = elf_identity(header)
    failures = []
    if elf_class != expected_class:
        failures.append(f"expected {expected_class}, found {elf_class}")
    if machine != expected_machine:
        failures.append(f"expected {expected_machine}, found {machine}")
    if not re.search(r"^\s*Type:\s*DYN\b", header, re.M):
        failures.append("expected an ELF shared object")
    sonames = re.findall(r"\(SONAME\).*?\[([^]]+)\]", dynamic)
    if sonames != [name] and (sonames or name != "libgojni.so"):
        failures.append(f"unexpected SONAME {sonames!r}")
    needed = re.findall(r"\(NEEDED\).*?\[([^]]+)\]", dynamic)
    missing = set(needed) - available
    if missing:
        failures.append(f"unresolved DT_NEEDED {', '.join(sorted(missing))}")
    if re.search(r"\bTEXTREL\b", dynamic):
        failures.append("text relocations")
    if name == "libhybridvpn.so" and (missing_jni := JNI_EXPORTS - exports):
        failures.append(f"missing JNI exports {', '.join(sorted(missing_jni))}")
    return needed, sonames, failures


def verify_elf(path, abi, name, ndk_bin, available):
    reader = ndk_bin / "llvm-readelf"
    header = tool_output(reader, "-hW", path)
    dynamic = tool_output(reader, "-dW", path)
    program = tool_output(reader, "-lW", path)
    loads, relros = segments(program, "LOAD"), segments(program, "GNU_RELRO")
    exports = set()
    if name == "libhybridvpn.so":
        exports = {line.split()[-1].split("@")[0] for line in
                   tool_output(ndk_bin / "llvm-nm", "-D", "--defined-only", path).splitlines()
                   if line.split()}
    needed, sonames, failures = elf_contract(header, dynamic, exports, abi, name, available)
    if ABIS[abi][0] == "ELF64":
        failures.extend(page_failures(loads, relros))
    if not loads:
        failures.append("missing PT_LOAD")
    alignments = ", ".join(hex(segment.alignment) for segment in loads)
    deltas = ", ".join(hex((segment.address - segment.offset) % PAGE_SIZE) for segment in loads)
    ranges = ", ".join(f"{r.address:#x}–{r.end:#x} (offset {r.offset:#x}, align {r.alignment:#x})" for r in relros)
    elf_class, machine = elf_identity(header)
    print(f"    {elf_class} / {machine}  PT_LOAD [{alignments}] Δ16KB [{deltas}]")
    print(f"    GNU_RELRO [{ranges}]  writable LOADs "
          f"{[hex(s.address) + '–' + hex(s.end) for s in loads if 'W' in s.flags]}")
    print(f"    SONAME {sonames or 'absent'}  NEEDED {needed}")
    if name == "libhybridvpn.so":
        active_present = len(ACTIVE_JNI_EXPORTS & exports)
        legacy_present = len(LEGACY_JNI_EXPORTS & exports)
        print(
            f"    JNI exports present {len(JNI_EXPORTS & exports)}/{len(JNI_EXPORTS)} "
            f"({active_present}/{len(ACTIVE_JNI_EXPORTS)} active + {legacy_present}/{len(LEGACY_JNI_EXPORTS)} legacy)"
        )
    return failures


def inspect_apk(apk, ndk_bin, zipalign, universal):
    with apk.open("rb") as stream:
        print(f"{apk.name}  SHA-256 {hashlib.file_digest(stream, 'sha256').hexdigest()}")
    failures, hashes = [], {}
    sysroot = ndk_bin.parent / "sysroot" / "usr" / "lib"
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory(prefix="hybridnest-elf-") as directory:
        broken = archive.testzip()
        print(f"  ZIP CRC {'FAIL' if broken else 'PASS'}")
        if broken:
            failures.append(f"invalid ZIP CRC {broken}")
        entries = [item.filename for item in archive.infolist()
                   if item.filename.startswith("lib/") and item.filename.endswith(".so")]
        duplicates = [name for name, count in Counter(entries).items() if count > 1]
        failures.extend(f"duplicate native entry {name}" for name in duplicates)
        inventory = {}
        for entry in sorted(set(entries)):
            parts = entry.split("/")
            if len(parts) != 3 or parts[1] not in ABIS:
                failures.append(f"unexpected native entry {entry}")
                continue
            inventory.setdefault(parts[1], set()).add(parts[2])
        print(f"  ABI inventory {', '.join(inventory) or 'empty'}")
        expected = set(ABIS) if universal else set(inventory)
        if not universal:
            named_abi = next((abi for abi in ABIS if apk.name.startswith(f"app-{abi}-")), None)
            if named_abi and expected != {named_abi}:
                failures.append(f"expected only the ABI named by the APK ({named_abi})")
                expected.add(named_abi)
            elif len(expected) != 1:
                failures.append("expected exactly one ABI for the ABI-specific APK")
        for abi in sorted(expected | set(inventory)):
            libraries = inventory.get(abi, set())
            missing = REQUIRED - libraries
            abi_failures = [f"missing {abi}/{name}" for name in sorted(missing)]
            platform = sysroot / ABIS[abi][2] / "24"
            if not platform.is_dir():
                abi_failures.append(f"API 24 platform stubs missing at {platform}")
            available = libraries | {path.name for path in platform.glob("*.so")}
            for name in sorted(libraries):
                data = archive.read(f"lib/{abi}/{name}")
                hashes[abi, name] = digest = hashlib.sha256(data).hexdigest()
                print(f"  {abi}/{name}  SHA-256 {digest}")
                path = Path(directory) / "library.so"
                path.write_bytes(data)
                try:
                    findings = verify_elf(path, abi, name, ndk_bin, available)
                except subprocess.CalledProcessError:
                    findings = ["could not read ELF"]
                abi_failures.extend(f"{abi}/{name}: {finding}" for finding in findings)
            abi_failed = abi_failures or any(name.startswith(f"lib/{abi}/") for name in duplicates)
            print(f"  {abi} {'FAIL' if abi_failed else 'PASS'}")
            failures.extend(abi_failures)
    result = subprocess.run([zipalign, "-c", "-P", "16", "-v", "4", apk],
                            text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    print(f"  zipalign {'FAIL' if result.returncode else 'PASS'}")
    if result.returncode:
        failures.append(result.stdout.rstrip())
    for failure in failures:
        print(f"  FAIL {failure}")
    print(f"  APK verdict {'FAIL' if failures else 'PASS'}")
    return failures, hashes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", required=True, type=Path)
    parser.add_argument("--zipalign", required=True, type=Path)
    parser.add_argument("--universal", type=Path, help="Four-ABI APK and comparison reference")
    parser.add_argument("apks", nargs="*", type=Path, help="ABI-specific APKs")
    args = parser.parse_args()
    if not (args.apks or args.universal):
        parser.error("provide at least one APK")
    ndk_bin = args.ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
    reference = {}
    failed = False
    try:
        if args.universal:
            failures, reference = inspect_apk(args.universal, ndk_bin, args.zipalign, True)
            failed |= bool(failures)
        for apk in args.apks:
            failures, hashes = inspect_apk(apk, ndk_bin, args.zipalign, False)
            failed |= bool(failures)
            if args.universal:
                abis = {abi for abi, _ in hashes}
                matching = {key: value for key, value in reference.items() if key[0] in abis}
                if hashes != matching:
                    print(f"FAIL {apk.name}: native payload differs from Universal")
                    failed = True
                else:
                    print(f"PASS {apk.name}: native payload matches Universal")
    except (BadZipFile, OSError) as exc:
        print(f"FAIL {exc}")
        failed = True
    print(f"Overall verdict {'FAIL' if failed else 'PASS'}")
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())
