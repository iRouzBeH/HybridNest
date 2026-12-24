#!/usr/bin/env python3
"""Unit tests for AndroidLibXrayLite AAR qualification checks."""

import contextlib
import hashlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

from qualify_aar import (
    EXPECTED_ARCHIVE_ENTRIES,
    parse_go_version_m,
    verify_aar_pair,
)
from verify_apk import Segment


SAMPLE_GO_VERSION_M = """\t/tmp/libgojni.so:\tgo1.27.5
\tpath\tgithub.com/2dust/AndroidLibXrayLite
\tmod\tgithub.com/2dust/AndroidLibXrayLite\t(devel)\t
\tdep\tgithub.com/xtls/xray-core\tv1.260327.1-0.20261109052709-676eaf66f8f0\th1:p2uoadP+ulClbJ9dn+QioF2SfBqRly6VoKJosHqwcRo=
\tdep\tgolang.zx2c4.com/wireguard\tv0.0.0-20261024220952-b3bc704ef0ee\th1:hByBPN/P/BVzJ591rJfvNhdoL94vmBtRbnVw77QJL20=
"""


def write_synthetic_aar(path: Path, *, geo_bytes: bytes = b"geo", manifest_sdk: str = "24") -> None:
    with ZipFile(path, "w") as zf:
        zf.writestr("AndroidManifest.xml", f'<manifest package="go.libv2ray.gojni"><uses-sdk android:minSdkVersion="{manifest_sdk}"/></manifest>')
        zf.writestr("proguard.txt", "-keep class go.** { *; }\n-keep class libv2ray.** { *; }\n")
        zf.writestr("classes.jar", b"jar")
        zf.writestr("R.txt", b"")
        zf.writestr("res/", b"")
        for name in ("assets/geoip.dat", "assets/geosite.dat", "assets/geoip-only-cn-private.dat"):
            zf.writestr(name, geo_bytes)
        for abi in ("armeabi-v7a", "arm64-v8a", "x86", "x86_64"):
            zf.writestr(f"jni/{abi}/libgojni.so", b"elf")


class QualifyAarTest(unittest.TestCase):
    def test_parse_go_version_m_extracts_compiler_and_deps(self):
        go_ver, deps = parse_go_version_m(SAMPLE_GO_VERSION_M)
        self.assertEqual("go1.27.5", go_ver)
        self.assertEqual(
            ("v1.260327.1-0.20261109052709-676eaf66f8f0", "h1:p2uoadP+ulClbJ9dn+QioF2SfBqRly6VoKJosHqwcRo="),
            deps["github.com/xtls/xray-core"],
        )
        self.assertEqual(
            ("v0.0.0-20261024220952-b3bc704ef0ee", "h1:hByBPN/P/BVzJ591rJfvNhdoL94vmBtRbnVw77QJL20="),
            deps["golang.zx2c4.com/wireguard"],
        )

    def test_verify_aar_pair_passes_on_matching_synthetic_inputs_and_rejects_regressions(self):
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            geo_sha = hashlib.sha256(b"geo").hexdigest()
            geo_manifest = work / "geo.sha256"
            geo_manifest.write_text(
                f"{geo_sha}  geoip.dat\n{geo_sha}  geosite.dat\n{geo_sha}  geoip-only-cn-private.dat\n"
            )
            mod_manifest = work / "mods.txt"
            mod_manifest.write_text(
                "github.com/xtls/xray-core v1.260327.1-0.20261109052709-676eaf66f8f0 h1:p2uoadP+ulClbJ9dn+QioF2SfBqRly6VoKJosHqwcRo=\n"
                "golang.zx2c4.com/wireguard v0.0.0-20261024220952-b3bc704ef0ee h1:hByBPN/P/BVzJ591rJfvNhdoL94vmBtRbnVw77QJL20=\n"
            )

            base_aar = work / "base.aar"
            cand_aar = work / "cand.aar"
            write_synthetic_aar(base_aar)
            write_synthetic_aar(cand_aar)

            classes = {
                "libv2ray.Libv2ray",
                "libv2ray.CoreController",
                "libv2ray.CoreCallbackHandler",
                "libv2ray.ProcessFinder",
                "go.Seq",
            }
            sigs = {c: f"public class {c}" for c in classes}
            aligned_loads = [Segment(0, 0, 0x3000, 0x3000, "RE", 0x4000)]

            def run_with_patches(*, go_out=SAMPLE_GO_VERSION_M, cand_sigs=None, loads=aligned_loads):
                with (
                    patch("qualify_aar.inspect_classes_jar", side_effect=[(classes, sigs), (classes, cand_sigs or sigs)]),
                    patch("qualify_aar.elf_contract", side_effect=lambda *_a, **_k: (["libc.so"], [], [])),
                    patch("qualify_aar.segments", side_effect=lambda _p, kind: loads if kind == "LOAD" else []),
                    patch("qualify_aar.exported_jni_symbols", return_value={"Java_libv2ray_Libv2ray_initCoreEnv"}),
                    patch("qualify_aar.tool_output", side_effect=lambda *cmd: go_out if "version" in cmd else ""),
                    contextlib.redirect_stdout(io.StringIO()),
                ):
                    return verify_aar_pair(
                        baseline_aar=base_aar,
                        candidate_aar=cand_aar,
                        ndk=work,
                        javap=Path("javap"),
                        go_bin=Path("go"),
                        expected_go_version="1.27.5",
                        geo_manifest=geo_manifest,
                        modules_manifest=mod_manifest,
                    )

            self.assertEqual([], run_with_patches())

            # Wrong Go compiler version must fail across all 4 ABIs.
            wrong_go = run_with_patches(go_out=SAMPLE_GO_VERSION_M.replace("go1.27.5", "go1.27.4"))
            self.assertEqual(4, len(wrong_go))
            self.assertTrue(all("go1.27.5" in f for f in wrong_go))

            # Altered JVM signature must fail.
            bad_sigs = dict(sigs)
            bad_sigs["libv2ray.CoreController"] = "mutated"
            self.assertTrue(any("CoreController" in f for f in run_with_patches(cand_sigs=bad_sigs)))

            # 4 KB alignment on 64-bit ABIs must fail.
            unaligned = [Segment(0, 0, 0x3000, 0x3000, "RE", 0x1000)]
            page_fails = run_with_patches(loads=unaligned)
            self.assertTrue(any("16 KB" in f for f in page_fails))

            # Geo mismatch must fail.
            bad_geo = work / "bad-geo.aar"
            write_synthetic_aar(bad_geo, geo_bytes=b"mutated-geo")
            with (
                patch("qualify_aar.inspect_classes_jar", return_value=(classes, sigs)),
                patch("qualify_aar.elf_contract", return_value=(["libc.so"], [], [])),
                patch("qualify_aar.segments", side_effect=lambda _p, kind: aligned_loads if kind == "LOAD" else []),
                patch("qualify_aar.exported_jni_symbols", return_value={"Java_libv2ray_Libv2ray_initCoreEnv"}),
                patch("qualify_aar.tool_output", side_effect=lambda *cmd: SAMPLE_GO_VERSION_M if "version" in cmd else ""),
                contextlib.redirect_stdout(io.StringIO()),
            ):
                geo_fails = verify_aar_pair(
                    baseline_aar=base_aar,
                    candidate_aar=bad_geo,
                    ndk=work,
                    javap=Path("javap"),
                    go_bin=Path("go"),
                    expected_go_version="1.27.5",
                    geo_manifest=geo_manifest,
                    modules_manifest=mod_manifest,
                )
            self.assertEqual(3, len(geo_fails))
            self.assertTrue(all("Geo mismatch" in f for f in geo_fails))


if __name__ == "__main__":
    unittest.main()
