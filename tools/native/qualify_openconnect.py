#!/usr/bin/env python3
"""Qualify isolated OpenConnect Android libraries and compile the existing JNI bridge."""

import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import tempfile

from verify_apk import ABIS, JNI_EXPORTS, segments, tool_output, verify_elf

CLANG_TARGETS = {"armeabi-v7a": "armv7a-linux-androideabi"}
OPENCONNECT_APIS = {
    "openconnect_disable_dtls", "openconnect_get_ip_info", "openconnect_mainloop",
    "openconnect_make_cstp_connection", "openconnect_obtain_cookie", "openconnect_parse_url",
    "openconnect_set_dpd", "openconnect_set_option_value", "openconnect_set_protect_socket_handler",
    "openconnect_setup_cmd_pipe", "openconnect_setup_dtls", "openconnect_setup_tun_fd",
    "openconnect_vpninfo_free", "openconnect_vpninfo_new",
}
STOKEN_APIS = {"stoken_new", "stoken_import_string", "stoken_compute_tokencode", "stoken_destroy"}
FEATURES = {"OPENCONNECT_GNUTLS", "HAVE_DTLS", "HAVE_ESP", "HAVE_LZ4",
            "HAVE_LIBSTOKEN", "HAVE_GNUTLS_SYSTEM_KEYS"}
ALIGN = "-Wl,-z,max-page-size=16384,-z,common-page-size=16384"


def symbols(reader, elf):
    exports, imports = set(), set()
    for line in tool_output(reader, "--dyn-syms", "-W", elf).splitlines():
        fields = line.split()
        if len(fields) < 8 or not re.fullmatch(r"\d+:", fields[0]):
            continue
        name = fields[7].replace("@@", "@")
        if fields[6] != "UND" and fields[4] in {"GLOBAL", "WEAK", "UNIQUE"} and fields[5] != "HIDDEN":
            exports.add(name)
            if "@@" in fields[7]:
                exports.add(name.split("@")[0])
        if fields[6] == "UND" and fields[4] == "GLOBAL":
            imports.add(name)
    return exports, imports


def verify_candidate(elf, reader, providers, ndk_bin, abi, required_exports):
    failures = verify_elf(elf, abi, elf.name, ndk_bin, set(providers))
    program = tool_output(reader, "-lW", elf)
    dynamic = tool_output(reader, "-dW", elf)
    notes = tool_output(reader, "-nW", elf)
    api = re.search(r"NT_ANDROID_TYPE_IDENT\s+description data: ((?:[0-9a-f]{2} ){3}[0-9a-f]{2})", notes)
    if not api or int.from_bytes(bytes.fromhex(api[1]), "little") != 24:
        failures.append("missing Android API 24 ELF build note")
    stacks = segments(program, "GNU_STACK")
    if len(stacks) != 1 or "E" in stacks[0].flags:
        failures.append("missing non-executable GNU_STACK")
    if not segments(program, "GNU_RELRO") or not re.search(r"\b(BIND_NOW|NOW)\b", dynamic):
        failures.append("missing full RELRO or immediate binding")
    if any("W" in segment.flags and "E" in segment.flags for segment in segments(program, "LOAD")):
        failures.append("writable executable PT_LOAD")
    exports, imports = symbols(reader, elf)
    missing_exports = required_exports - {name.split("@")[0] for name in exports}
    if missing_exports:
        failures.append(f"missing exports {sorted(missing_exports)}")

    needed = re.findall(r"\(NEEDED\).*?\[([^]]+)\]", dynamic)
    if elf.name == "libopenconnect.so":
        if "v9.21" not in tool_output(ndk_bin / "llvm-strings", "-a", elf).splitlines():
            failures.append("missing OpenConnect v9.21 release version string")
        if "libstoken.so" not in needed:
            failures.append("OpenConnect is missing its dynamic RSA SecurID provider")
        imported_names = {name.split("@")[0] for name in imports}
        exported_names = {name.split("@")[0] for name in exports}
        if not STOKEN_APIS <= imported_names or STOKEN_APIS & exported_names:
            failures.append("OpenConnect must import the stoken APIs from its shared provider")
    available_symbols = set()
    for dependency in needed:
        if dependency in providers:
            available_symbols.update(symbols(reader, providers[dependency])[0])
    if unresolved := imports - available_symbols:
        failures.append(f"strong imports absent from API 24 dependencies: {sorted(unresolved)}")
    if failures:
        raise ValueError(f"{abi}/{elf.name}: " + "; ".join(failures))
    with elf.open("rb") as stream:
        print(f"PASS {abi}/{elf.name} SHA-256 {hashlib.file_digest(stream, 'sha256').hexdigest()}")


def qualify(abi, out, ndk_bin, source):
    config = (out.parent / "openconnect-9.21/config.h").read_text()
    enabled = set(re.findall(r"^#define (\w+) (?:1|/\*\*/)$", config, re.M))
    if missing := FEATURES - enabled:
        raise ValueError(f"{abi}: missing OpenConnect build features {sorted(missing)}")
    triplet = ABIS[abi][2]
    platform = ndk_bin.parent / "sysroot" / "usr" / "lib" / triplet / "24"
    providers = {path.name: path for path in platform.glob("*.so")}
    providers.update({name: out / name for name in ("libopenconnect.so", "libstoken.so")})
    reader = ndk_bin / "llvm-readelf"
    for name, required in (("libstoken.so", STOKEN_APIS), ("libopenconnect.so", OPENCONNECT_APIS)):
        verify_candidate(providers[name], reader, providers, ndk_bin, abi, required)
    with tempfile.TemporaryDirectory(prefix="hybridnest-candidate-") as work:
        bridge = Path(work) / "libhybridvpn.so"
        target = CLANG_TARGETS.get(abi, triplet)
        subprocess.run(
            [ndk_bin / f"{target}24-clang++", "-shared", "-fPIC", "-static-libstdc++",
             "-fstack-protector-strong", ALIGN, "-Wl,-z,relro,-z,now,-z,noexecstack,-z,defs",
             "-Wl,-soname,libhybridvpn.so", "-Wl,--no-as-needed",
             "-I", out, source, "-L", out, "-lopenconnect", "-lstoken", "-llog", "-o", bridge],
            check=True,
        )
        verify_candidate(bridge, reader, providers, ndk_bin, abi, JNI_EXPORTS)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", required=True, type=Path)
    parser.add_argument("candidates", nargs="+", metavar="ABI=OUT")
    args = parser.parse_args()
    ndk_bin = args.ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
    source = Path(__file__).resolve().parents[2] / "app/src/main/cpp/native-lib.cpp"
    for candidate in args.candidates:
        abi, separator, path = candidate.partition("=")
        if separator != "=" or abi not in ABIS or not Path(path).is_dir():
            parser.error(f"invalid candidate {candidate}")
        qualify(abi, Path(path).resolve(), ndk_bin, source)


if __name__ == "__main__":
    main()
