# Native APK verification

Run against the complete debug output set from the repository root. Set
`ANDROID_NDK` and `ZIPALIGN` to an installed Linux Android NDK and Build Tools
`zipalign` supporting `-P 16`.

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tools/native -v
apks=app/build/outputs/apk/debug
tools/native/verify_apk.py --ndk "$ANDROID_NDK" --zipalign "$ZIPALIGN" \
  --universal "$apks/app-universal-debug.apk" "$apks"/app-{arm64-v8a,armeabi-v7a,x86,x86_64}-debug.apk
```

The verifier reads actual ZIP entries and uses the API 24 NDK platform stubs to
check declared library dependencies. It reports per-library hashes and compares
the complete native payload of each ABI-specific APK with Universal. The
64-bit checks cover load alignment, congruent offsets, and RELRO page overlap.
APK zipalign is reported separately. A failure returns a nonzero exit code.
The Gomobile library is allowed to omit its SONAME. Verify Android loading and
protocol behavior separately on the supported devices.

## Android OpenConnect 9.21 source build

Use a shell without host cross-build overrides, Python 3.11+, GNU Make, GNU
Autotools (Autoconf, Automake, Libtool), `pkg-config`, gettext tools, GNU tar,
curl, and the Linux Android NDK. The build downloads and checks every archive
against [sources.tsv](sources.tsv) before extraction. It creates a fresh
source tree and dependency prefix per ABI and leaves the full logs there.
Use a workspace outside the repository. Patches apply only to the extracted sources.

```bash
export ANDROID_NDK="$HOME/Android/Sdk/ndk/26.3.11579264"
workspace=$(mktemp -d "$HOME/hybridnest-native.XXXXXXXX")
tools/native/build_openconnect.sh "$workspace" arm64-v8a armeabi-v7a x86 x86_64
# Substitute the exact paths reported by the build.
PYTHONDONTWRITEBYTECODE=1 tools/native/qualify_openconnect.py --ndk "$ANDROID_NDK" \
  "arm64-v8a=$workspace/arm64-v8a.EXAMPLE/out" \
  "armeabi-v7a=$workspace/armeabi-v7a.EXAMPLE/out" \
  "x86=$workspace/x86.EXAMPLE/out" \
  "x86_64=$workspace/x86_64.EXAMPLE/out"
```

Qualification independently links the existing JNI against the candidate header
and libraries. It checks API 24 notes, architectures, SONAMEs, exported APIs,
strong dynamic symbols against the API 24 stubs and direct dependencies,
non-executable stacks, full RELRO, absence of text relocations and 16 KB
segment layout. Real-device AnyConnect behavior is a separate qualification.

### Source authentication

The source lock is based on these checks in an isolated GnuPG home.

| Component | Evidence |
| --- | --- |
| OpenConnect 9.21 | [Detached release signature](https://www.infradead.org/openconnect/download/openconnect-9.21.tar.gz.asc), valid for [published fingerprint](https://www.infradead.org/openconnect/download.html) `BE07D9FD54809AB2C4B0FF5F63762CDA67E2F359`. |
| GnuTLS 3.8.14 | [Detached release signature](https://www.gnupg.org/ftp/gcrypt/gnutls/v3.8/gnutls-3.8.14.tar.xz.sig), valid for primary `E987AB7F7E89667776D05B3BB0E9DD20B29F1432`, signing subkey `A6AB53A01D237A94F9EEC4D0412748A40AFCC2FB`. [Maintainer’s announcement](https://www.openwall.com/lists/oss-security/2026/11/19/3). |
| GMP 6.3.0 and Nettle 4.0 | [GMP signature](https://ftp.gnu.org/gnu/gmp/gmp-6.3.0.tar.xz.sig) and [Nettle signature](https://ftp.gnu.org/gnu/nettle/nettle-4.0.tar.gz.sig), valid for GNU keyring primary `343C2FF0FBEE5EC2EDBEF399F3599FF828C67298`. |
| Libtasn1 4.21.0 | [Detached release signature](https://ftp.gnu.org/gnu/libtasn1/libtasn1-4.21.0.tar.gz.sig), valid for GNU keyring primary `B1D2BD1375BECB784CF4F8C4D73CF638C53C06BE`, signing subkey `A3CC9C870B9D310ABAD4CF2F51722B08FE4745A2`. |
| libxml2 2.15.4 | [GNOME published SHA-256](https://download.gnome.org/sources/libxml2/2.15/libxml2-2.15.4.sha256sum). |
| stoken 0.93 and LZ4 1.10.0 | Archive hashes match `STOKEN_SHA` and `LZ4_SHA` in the Android Makefile inside the signed OpenConnect release archive. |

When changing a pin, obtain the detached signature and public key from the
upstream release or maintainer sources. Run `gpg --homedir ISOLATED_KEYRING
--status-fd 1 --verify SIGNATURE ARCHIVE` and compare the `VALIDSIG` primary
fingerprint with the publisher’s fingerprint. Do not copy a checksum into the
lock merely because a download succeeded.

### Build decisions

The source build uses API 24 with the existing NDK r26d (Clang and LLD 17.0.2).
The official r30 archive was reachable, but the SDK did not record acceptance
of the exact license revision advertised for that package. r26d uses explicit
16 KB maximum and common page sizes on both 64-bit targets. Its API 24 Bionic
headers lack `timezone_t`, so the r27+ workaround from the upstream recipe
does not apply. If moving to a newer NDK, recheck the feature test for
`mktime_z` before carrying over that workaround.

GMP, Nettle, Libtasn1, GnuTLS, libxml2 and LZ4 are built as PIC archives;
OpenConnect and stoken are shared. OpenConnect and stoken use unversioned Android SONAMEs through Libtool.
The stoken Android export map omits two private fallback functions provided by
API 24 Bionic. The Nettle 4 adapter uses the split SHA headers, full-digest
signatures and the new Base64 destination-capacity argument. OpenConnect links
the separate stoken implementation for RSA SecurID.
The application supplies the JNI, socket protection, and TUN file descriptor.
The out-of-tree build keeps the signed tarball’s generated version source,
so the libraries identify as `v9.21`.

See [third-party notices](THIRD_PARTY.md) for the corresponding source licenses.

To verify the stoken adapter on a host with Nettle/Hogweed 4.0 and GMP, use the
patched stoken source directory from any completed target build.

```bash
host_test=$(mktemp -d)
touch "$host_test/config.h"
cc -I"$host_test" -I"$STOKEN_SOURCE/src" tools/native/test_stoken_nettle4.c \
  "$STOKEN_SOURCE/src/stc-nettle.c" $(pkg-config --cflags --libs nettle hogweed) \
  -lgmp -o "$host_test/test_stoken_nettle4"
"$host_test/test_stoken_nettle4"
```

[Qualified artifact hashes](qualified-artifacts.sha256) correspond to the API
24 r26d builds for all four ABIs. The ARM64 OpenConnect and stoken outputs also
matched after cleaning and rebuilding both final libraries from their source
against the same verified dependency builds. After integration, run
`sha256sum --check tools/native/qualified-artifacts.sha256` from the repository
root.
