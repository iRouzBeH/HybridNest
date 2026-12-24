import contextlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import warnings
from zipfile import ZipFile

from verify_apk import JNI_EXPORTS, Segment, elf_contract, inspect_apk, page_failures

ARM64_HEADER = """ Class: ELF64
 Machine: AArch64
 Type: DYN (Shared object file)
"""


class NativeVerifierTest(unittest.TestCase):
    def test_aligned_loads_and_relro_separated_from_writable_data(self):
        loads = [
            Segment(0, 0, 0x3000, 0x3000, "RE", 0x4000),
            Segment(0x3000, 0x7000, 0x800, 0x900, "RW", 0x4000),
            Segment(0x4000, 0xC000, 0x400, 0x400, "RW", 0x4000),
        ]
        self.assertEqual([], page_failures(loads, [Segment(0x3000, 0x7000, 0x800, 0x1000, "R", 1)]))

    def test_4kb_load_flag_offset_and_relro_overlap_fail(self):
        loads = [
            Segment(0x3000, 0x4000, 0x800, 0x900, "RW", 0x1000),
            Segment(0x4000, 0x6000, 0x300, 0x400, "RW", 0x1000),
        ]
        failures = page_failures(loads, [Segment(0x3000, 0x4000, 0x800, 0x1000, "R", 1)])
        self.assertEqual(3, len(failures))
        self.assertIn("overlaps another writable LOAD", failures[-1])

    def test_matching_architecture_soname_closure_and_jni_pass(self):
        dynamic = "(SONAME) [libhybridvpn.so]\n(NEEDED) [liblog.so]"
        needed, soname, failures = elf_contract(
            ARM64_HEADER, dynamic, JNI_EXPORTS, "arm64-v8a", "libhybridvpn.so", {"liblog.so"}
        )
        self.assertEqual((["liblog.so"], ["libhybridvpn.so"], []), (needed, soname, failures))

    def test_missing_ensure_nonblocking_fd_export_fails(self):
        dynamic = "(SONAME) [libhybridvpn.so]\n(NEEDED) [liblog.so]"
        missing = set(JNI_EXPORTS) - {
            "Java_dev_rouzbeh_hybridvpn_service_HybridVpnService_ensureNonblockingFdNative"
        }
        _, _, failures = elf_contract(
            ARM64_HEADER, dynamic, missing, "arm64-v8a", "libhybridvpn.so", {"liblog.so"}
        )
        self.assertEqual(1, len(failures))
        self.assertIn("ensureNonblockingFdNative", failures[0])

    def test_bad_architecture_soname_closure_and_exports_fail(self):
        dynamic = "(SONAME) [wrong.so]\n(NEEDED) [libssl.so.3]\n(FLAGS) TEXTREL"
        _, _, failures = elf_contract(
            ARM64_HEADER, dynamic, set(), "x86_64", "libhybridvpn.so", set()
        )
        self.assertEqual(5, len(failures))

    def test_archive_detects_duplicate_native_entry_and_missing_abis(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "sample.apk"
            with warnings.catch_warnings(), ZipFile(apk, "w") as archive:
                warnings.simplefilter("ignore", UserWarning)
                archive.writestr("lib/x86/libhybridvpn.so", b"a")
                archive.writestr("lib/x86/libhybridvpn.so", b"b")
            with (patch("verify_apk.verify_elf", return_value=[]),
                  patch("verify_apk.subprocess.run", return_value=type("Result", (), {"returncode": 0})()),
                  contextlib.redirect_stdout(io.StringIO())):
                failures, _ = inspect_apk(apk, Path(directory), Path("zipalign"), universal=True)
            self.assertIn("duplicate native entry lib/x86/libhybridvpn.so", failures)
            self.assertIn("missing x86_64/libhybridvpn.so", failures)
