#!/usr/bin/env python3
"""Stage and verify an expressly bounded HybridNest v1.4 source and notice ZIP."""

import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import tarfile
import tempfile
from zipfile import BadZipFile, ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

REPO = Path(__file__).resolve().parents[2]
NATIVE = PurePosixPath("tools/native")
DIST = PurePosixPath("tools/third_party")
AAR = PurePosixPath("app/libs/libv2ray.aar")
AAR_SHA256 = "fba0b5f8e31a12f74e98672faa144ee1db1067d0a79e8df67f0d711708416a93"

# Explicit package contents. Do not copy entire working directories or build output.
RECIPE = (
    "LICENSE",
    "tools/native/README.md",
    "tools/native/THIRD_PARTY.md",
    "tools/native/sources.tsv",
    "tools/native/build_openconnect.sh",
    "tools/native/qualify_openconnect.py",
    "tools/native/verify_apk.py",
    "tools/native/openconnect-soname.patch",
    "tools/native/stoken-soname.patch",
    "tools/native/stoken-android-exports.patch",
    "tools/native/stoken-nettle4.patch",
    "tools/native/test_stoken_nettle4.c",
    "tools/native/test_anyconnect_tls.py",
    "tools/native/qualified-artifacts.sha256",
    "tools/third_party/sources.tsv",
    "tools/third_party/go-modules.txt",
    "tools/third_party/android-runtime.txt",
    "tools/third_party/geo-assets.sha256",
    "tools/third_party/package_sources.py",
    "tools/xray/README.md",
    "tools/xray/manifest.json",
    "tools/xray/build_libv2ray.sh",
    "tools/xray/qualify_aar.py",
    "tools/xray/test_qualify_aar.py",
    "app/src/main/cpp/CMakeLists.txt",
    "app/src/main/cpp/native-lib.cpp",
    "app/src/main/cpp/include/anyconnect_trust.h",
    "app/src/main/cpp/include/owned_tun_descriptor.h",
    "tools/native/test_owned_tun.cpp",
    "app/src/main/java/dev/rouzbeh/hybridvpn/service/AnyConnectTrust.kt",
    "app/src/main/cpp/include/openconnect.h",
)
NOTICES = (
    "app/src/main/assets/flags/LICENSE.txt",
    "tools/third_party/notices/Sora-OFL.txt",
    "tools/third_party/notices/Loyalsoldier-geoip-LICENSE",
    "tools/third_party/notices/Apache-2.0.txt",
)
ARCHIVE_NOTICES = {
    "openconnect-9.21": ("COPYING.LGPL", "json/LICENSE"),
    "gmp-6.3.0": ("COPYING", "COPYING.LESSERv3", "COPYINGv2", "COPYINGv3"),
    "nettle-4.0": ("COPYING.LESSERv3", "COPYINGv2", "COPYINGv3"),
    "libtasn1-4.21.0": ("COPYING.LESSERv2", "COPYING"),
    "gnutls-3.8.14": ("COPYING.LESSERv2", "COPYING"),
    "libxml2-2.15.4": ("Copyright",),
    "stoken-0.93": ("COPYING.LIB",),
    "lz4-1.10.0": ("LICENSE", "lib/LICENSE"),
    "AndroidLibXrayLite-2588aa7d8eb8879a05ba98f263d13faf4facdaf1": ("LICENSE",),
    "Xray-core-676eaf66f8f05d4d558ee7a74b4736623d3feeb9": (
        "LICENSE", "transport/internet/masque/connectip/LICENSE"
    ),
    "v2ray-rules-dat-9a1fbf47e0a1f673eac87ebe90178db5ecd7d21c": ("LICENSE",),
    "go-go1.27.5": ("LICENSE", "PATENTS", "src/vendor/modules.txt"),
}


def rows(path):
    for line in (REPO / path).read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            yield line.split()


def digest(stream):
    return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_sha(path, expected):
    with path.open("rb") as stream:
        if digest(stream) != expected:
            raise ValueError(f"SHA-256 mismatch: {path.name}")


def go_escape(text):
    return re.sub(r"[A-Z]", lambda match: "!" + match[0].lower(), text)


def verify_go_zip(path, module, version, expected):
    """Implement golang.org/x/mod/sumdb/dirhash.HashZip without a Go toolchain."""
    prefix = f"{module}@{version}/"
    notices = {}
    manifest_hash = hashlib.sha256()
    with ZipFile(path) as archive:
        members = sorted(archive.namelist())
        if len(set(members)) != len(members) or not members:
            raise ValueError(f"Invalid Go ZIP inventory for {module}")
        for name in members:
            if not name.startswith(prefix) or ".." in PurePosixPath(name).parts or "\n" in name:
                raise ValueError(f"Invalid Go ZIP path for {module}")
            with archive.open(name) as stream:
                manifest_hash.update(f"{digest(stream)}  {name}\n".encode())
            relative = name.removeprefix(prefix)
            if "/" not in relative and relative.upper().startswith(("LICENSE", "COPYING", "NOTICE", "PATENTS")):
                notices[relative] = archive.read(name)
    checksum = "h1:" + base64.b64encode(manifest_hash.digest()).decode("ascii")
    if checksum != expected:
        raise ValueError(f"Go h1 mismatch for {module}@{version}")
    return notices


class MissingSource(Exception):
    """An input was unavailable, with a portable description for the inventory."""

def cached(cache, name, url, verify, download):
    candidate = cache / name
    if candidate.is_file():
        return candidate, verify(candidate)
    if not download:
        raise MissingSource(f"missing cache file {name}")
    with tempfile.NamedTemporaryFile(dir=cache, prefix=".download-", delete=False) as handle:
        staged = Path(handle.name)
    try:
        try:
            subprocess.run(
                ["curl", "--fail", "--silent", "--show-error", "--location",
                 "--proto", "=https", "--proto-redir", "=https", "--retry", "1",
                 "--connect-timeout", "10", "--max-time", "75", "--output", str(staged), url],
                check=True,
            )
        except subprocess.CalledProcessError as error:
            raise MissingSource(f"upstream download failed (curl exit {error.returncode})") from None
        checked = verify(staged)
        staged.replace(candidate)
        return candidate, checked
    finally:
        staged.unlink(missing_ok=True)


def zip_entry(name, executable=False, stored=False):
    entry = ZipInfo(str(name))
    entry.create_system = 3
    entry.external_attr = (0o100755 if executable else 0o100644) << 16
    entry.compress_type = ZIP_STORED if stored else ZIP_DEFLATED
    return entry


def write_path(archive, name, source, executable=False, stored=False):
    with source.open("rb") as original, archive.open(zip_entry(name, executable, stored), "w") as out:
        shutil.copyfileobj(original, out)


def add_tarballs(output, cache, download, source_locks, gaps):
    for manifest in source_locks:
        for sha, name, root, url in rows(manifest):
            try:
                source, _ = cached(cache, name, url, lambda p: verify_sha(p, sha), download)
            except MissingSource as error:
                if manifest == NATIVE / "sources.tsv":
                    raise
                gaps.append(f"{name}: {error}")
                continue
            with tarfile.open(source) as tar:
                for notice in ARCHIVE_NOTICES[root]:
                    filepath = f"{root}/{notice}"
                    if not tar.getmember(filepath).isfile():
                        raise ValueError(f"Invalid notice: {filepath}")
                    with tar.extractfile(filepath) as stream:
                        output.writestr(zip_entry(f"notices/{filepath}"), stream.read())
            write_path(output, f"source-archives/{name}", source, stored=True)


def add_modules(output, cache, download, gaps):
    def locate(row):
        module, version, expected = row
        escaped_path = go_escape(module)
        escaped_ver = go_escape(version)
        local_name = "go-" + hashlib.sha256(f"{module}@{version}".encode()).hexdigest() + ".zip"
        url = f"https://proxy.golang.org/{escaped_path}/@v/{escaped_ver}.zip"
        try:
            path, notices = cached(
                cache, local_name, url, lambda p: verify_go_zip(p, module, version, expected), download
            )
            return path, notices
        except MissingSource as error:
            return str(error)

    modules = list(rows(DIST / "go-modules.txt"))
    with ThreadPoolExecutor(max_workers=8) as pool:
        for (module, version, _), result in zip(modules, pool.map(locate, modules), strict=True):
            if isinstance(result, str):
                gaps.append(f"{module}@{version}: {result}")
                continue
            path, notices = result
            write_path(output, f"go-modules/{module}/@v/{version}.zip", path, stored=True)
            for name, contents in sorted(notices.items()):
                output.writestr(zip_entry(f"notices/go-modules/{module}@{version}/{name}"), contents)
            if not notices:
                gaps.append(f"{module}@{version}: no top-level license/notice found; see source ZIP")


def add_geo_assets(output):
    verify_sha(REPO / AAR, AAR_SHA256)
    with ZipFile(REPO / AAR) as aar:
        for expected, name in rows(DIST / "geo-assets.sha256"):
            data = aar.read(f"assets/{name}")
            if hashlib.sha256(data).hexdigest() != expected:
                raise ValueError(f"Bundled Geo content mismatch: {name}")
            output.writestr(zip_entry(f"geo-assets/{name}"), data)


def package(args):
    cache = args.cache.resolve()
    target = args.output.resolve()
    if any(path == REPO or path.is_relative_to(REPO) for path in (cache, target)):
        raise ValueError("Cache and output must be outside the repository")
    if target.exists():
        raise ValueError("Choose a new output file")
    cache.mkdir(parents=True, exist_ok=True)
    gaps = []
    with tempfile.TemporaryDirectory(prefix=".hybridnest-sources-", dir=target.parent) as tmp:
        staged = Path(tmp) / "sources.zip"
        with ZipFile(staged, "w") as output:
            for name in RECIPE:
                source = REPO / name
                write_path(output, f"recipe/{name}", source, bool(source.stat().st_mode & 0o100))
            for name in NOTICES:
                write_path(output, f"notices/{PurePosixPath(name).name}", REPO / name)
                write_path(output, f"recipe/{name}", REPO / name)
            add_tarballs(output, cache, args.download, (NATIVE / "sources.tsv", DIST / "sources.tsv"), gaps)
            add_modules(output, cache, args.download, gaps)
            add_geo_assets(output)
            output.writestr(zip_entry("SOURCE-GAPS.txt"), "".join(f"{line}\n" for line in gaps))
            output.writestr(zip_entry("INVENTORY.txt"), "\n".join(sorted(
                output.namelist() + ["INVENTORY.txt"]
            )) + "\n")
        if gaps and not args.allow_incomplete:
            raise ValueError("Source inputs incomplete:\n" + "\n".join(gaps))
        with ZipFile(staged) as output:
            names = output.namelist()
            if len(set(names)) != len(names) or output.testzip() is not None:
                raise ValueError("Final source ZIP failed integrity verification")
        # Hard-link publication is atomic and refuses to overwrite a concurrent output.
        target.hardlink_to(staged)
    with target.open("rb") as stream:
        print(f"{digest(stream)}  {target.name} ({len(names)} entries)")
    for gap in gaps:
        print(f"INCOMPLETE: {gap}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, required=True, help="external verified source cache")
    parser.add_argument("--output", type=Path, required=True, help="new ZIP in an external directory")
    parser.add_argument("--download", action="store_true", help="fetch missing locked inputs from upstream")
    parser.add_argument("--allow-incomplete", action="store_true", help="record missing supplemental inputs for local review")
    args = parser.parse_args()
    try:
        package(args)
    except (OSError, ValueError, tarfile.TarError, BadZipFile, MissingSource) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
