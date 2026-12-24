# HybridNest 1.4 third-party distribution inventory

This inventory covers the v1.4 Android configuration and the qualified native artifacts for arm64-v8a, armeabi-v7a, x86 and x86_64. The application license and the upstream component licenses apply to their respective material. The local package described below is preparation for a distribution review.

## Native libraries in the APK

| Component and version | Source terms and attribution | Use in HybridNest |
| --- | --- | --- |
| OpenConnect 9.21 | LGPL-2.1 library source headers and `COPYING.LGPL`. Preserve the bundled JSON parser's separate `json/LICENSE`. | `libopenconnect.so`, called by `libhybridvpn.so`. Dynamically requires `libstoken.so` and Android system libraries including zlib. |
| stoken 0.93 | LGPL-2.1-or-later source headers, `COPYING.LIB`. | Separate `libstoken.so` with PIC Nettle/Hogweed and GMP code. |
| GnuTLS 3.8.14 | LGPL-2.1-or-later library code. The source archive includes GPL-licensed tooling and other notices. Preserve `COPYING.LESSERv2`, `COPYING` and the notices on the included GNU libunistring source files. | Static PIC build linked into OpenConnect. The recipe disables the tools and uses the included libunistring. |
| Nettle 4.0 | Dual LGPL-3.0-or-later or GPL-2.0-or-later, with source-file exceptions or notices where indicated. Preserve `COPYING.LESSERv3`, `COPYINGv2`, `COPYINGv3`. | Nettle/Hogweed statically linked into the native crypto consumers. |
| GMP 6.3.0 | Dual LGPL-3.0-or-later or GPL-2.0-or-later for the library, with separately licensed files as identified upstream. Preserve `COPYING.LESSERv3`, `COPYINGv2`, `COPYINGv3` and `COPYING`. | PIC arithmetic code used by Nettle/Hogweed, assembly disabled. |
| GNU Libtasn1 4.21.0 | LGPL-2.1-or-later library source. Preserve `COPYING.LESSERv2` and the archive's `COPYING` for the separately licensed material. | Static PIC dependency of GnuTLS. |
| libxml2 2.15.4 | MIT-style terms and file-specific notices, `Copyright`. | PIC XML code linked into OpenConnect. |
| liblz4 1.10.0 | BSD-2-Clause library, `lib/LICENSE`. The source archive includes separately licensed command-line programs. | Static PIC library linked into OpenConnect. |
| AndroidLibXrayLite v26.12.11, wrapper ABI version 40 | LGPL-3.0 license text at the signed upstream revision `2588aa7d8eb8879a05ba98f263d13faf4facdaf1`. | Rebuilt via `tools/xray/` using pinned upstream source, Go 1.27.5, NDK `26.3.11579264`, and pinned `golang.org/x/mobile` tooling. Gomobile Java stubs invoke the bundled `libgojni.so`. |
| Xray-core 26.11.9 | MPL-2.0 at signed revision `676eaf66f8f05d4d558ee7a74b4736623d3feeb9`. Preserve the separate license for `transport/internet/masque/connectip`. | Statically compiled into `libgojni.so`. HybridNest passes configurations over the binding. |
| WireGuard Go `v0.0.0-20261024220952-b3bc704ef0ee` | MIT in the verified Go module ZIP. | Xray userspace WireGuard outbound. No separate APK library and no kernel module. The Windows and Wintun modules in the upstream module graph are absent from the shipped Android ELF module inventory. |
| Go 1.27.5, gomobile module `v0.0.0-20261117202452-47699113848a`, and the other linked Go modules | Go and x/mobile use BSD-style licenses and accompanying patent files. Associated modules vary. The package checks each module's Go `h1` digest and extracts its license, patent and notice files when provided. | The embedded runtime and Go dependencies are compiled into the four `libgojni.so` binaries. |
| AndroidX Graphics Path 1.0.1 | Apache-2.0 per AndroidX dependency metadata. | `libandroidx.graphics.path.so`, via AndroidX Compose graphics. |
| ML Kit Barcode Scanning 17.3.0 and Play Services ML Kit Barcode Scanning 18.3.1 | ML Kit Terms of Service and the applicable Google API/SDK terms per artifact metadata. The scanner's bundled model and Google binaries have separate terms from AndroidX. | Used for QR code import. The APK contains `libbarhopper_v3.so`. Keep the resolved Google companion artifacts in the inventory. |

The OpenConnect/stoken source authentication and API 24 recipe are in [Native build and verification](README.md) and [the native archive lock](sources.tsv). The four local changes are the two unversioned Android SONAME patches, the stoken Android export-map patch and the stoken Nettle 4 compatibility patch. The patches apply to the pinned upstream archives before the build. The qualified JNI bridge source and header are included in the package recipe. The build reproduces PIC inputs to the two shared libraries and uses explicit 16 KB linker flags. Application configuration and JNI code are authored in HybridNest. The integrated `app/libs/libv2ray.aar` (`fba0b5f8e31a12f74e98672faa144ee1db1067d0a79e8df67f0d711708416a93`) is reproducibly rebuilt from the unmodified upstream `AndroidLibXrayLite` revision `2588aa7d8eb8879a05ba98f263d13faf4facdaf1` (`v26.12.11`) via `tools/xray/` using Go 1.27.5, Android NDK `26.3.11579264`, explicit 16 KB linker alignment, pinned `golang.org/x/mobile` (`v0.0.0-20261117202452-47699113848a`), and the exact preserved Geo datasets. [AndroidLibXrayLite release](https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.12.11)

## Data and managed Android dependencies

| Material | Evidence and applicable notices |
| --- | --- |
| `geoip.dat` and `geosite.dat` | Shipped SHA-256 values match Loyalsoldier release `202612102204`. The package includes its GPL-3.0 recipe at `9a1fbf47e0a1f673eac87ebe90178db5ecd7d21c`, and the actual bytes extracted from the qualified AAR. Its recipe combines externally maintained inputs. Preserve provider-specific notices for MaxMind GeoLite2 and the domain and network lists as applicable. [Matching upstream release](https://github.com/Loyalsoldier/v2ray-rules-dat/releases/tag/202612102204) |
| `geoip-only-cn-private.dat` | Exact shipped SHA-256 is locked. The binding fetched it from Loyalsoldier/geoip's moving `release` branch. The current branch's blob differs, so the exact historical generator input revision remains unresolved. Upstream describes CC BY-SA 4.0 and GPL-3.0 terms and MaxMind attribution. [Upstream project and notices](https://github.com/Loyalsoldier/geoip) |
| Country flags and Iran flag | Existing public-domain attribution for the country-flags SVG set and the separately sourced Wikimedia Iran SVG is retained. The app converts those inputs to 1280-pixel lossless WebP. Exact historical SVG commit and conversion tooling are unrecorded. [Bundled notice](../../app/src/main/assets/flags/LICENSE.txt) |
| Sora | Eight Sora fonts, SIL OFL 1.1. Includes the copyright/terms published by Sora via Google Fonts. Exact static font distribution revision is unrecorded. [Sora OFL](https://github.com/google/fonts/blob/main/ofl/sora/OFL.txt) |
| AndroidX, Kotlin, Coil, and supporting managed libraries | Version inventory in [android-runtime.txt](../third_party/android-runtime.txt). The AndroidX libraries, Kotlin, kotlinx, Coil, OkHttp/Okio, Accompanist, JSpecify, JetBrains annotations, JSR-330, Firebase components/encoders and Android Data Transport publish Apache-2.0 terms. The Guava ListenableFuture interface is captured in the graph and its attribution should accompany the retained library. Keep upstream per-component copyright/notice content, including the OkHttp Public Suffix List's separate MPL notice present in the APK. Build and JVM test-only dependencies such as AGP, KSP, JUnit and JVM org.json are outside this APK runtime inventory. [Apache-2.0 text](../third_party/notices/Apache-2.0.txt) |
| Google Android dependencies | ML Kit and Play Services ML Kit barcode scanning publish ML Kit Terms. Play Services base, basement, tasks and ODML image publish Android SDK terms. Review distribution of Google binaries/models separately. [ML Kit terms](https://developers.google.com/ml-kit/terms), [Android SDK terms](https://developer.android.com/studio/terms) |

## Repeatable local source and notice package

Run from the checkout with Python 3.11+ and, if fetching missing entries, curl. Use a disposable cache and new output path outside the checkout. The existing native build cache can supply the eight locked files named in `sources.tsv`. The workflow enables public upstream fetches only on explicit request. The module ZIP names in the cache use `go-` plus SHA-256 of `module@version` and end in `.zip`.

```bash
third_party_work=$(mktemp -d)
python3 tools/third_party/package_sources.py \
  --cache "$third_party_work/cache" \
  --output "$third_party_work/hybridnest-1.4-sources-and-notices.zip" \
  --download
unzip -t "$third_party_work/hybridnest-1.4-sources-and-notices.zip"
unzip -p "$third_party_work/hybridnest-1.4-sources-and-notices.zip" INVENTORY.txt
```

Omit `--download` for an offline repeat with the same cache. The packager reads explicit paths, checks every input against an archive SHA-256 or the linked Go module hash, extracts notice files from authenticated archives, and writes a sorted inventory with fixed ZIP metadata. It tests ZIP CRCs before atomically publishing a new file. `--allow-incomplete` is available for internal review when listed supplemental sources are unavailable. Such a ZIP identifies missing items in `SOURCE-GAPS.txt`. A corrupt source input fails package creation. The script reads only the known AAR entries, exact build inputs, and listed notices from the checkout. It never consults local app data or signing configuration.

For OpenConnect/stoken, reproduce the patched source and PIC libraries with `tools/native/build_openconnect.sh` in an external workspace, using the included source lock and the Android API 24 NDK recipe. The provided CMake recipe identifies the JNI linking inputs. For Go, [the supplemental source lock](../third_party/sources.tsv) contains the repository snapshot of the Go 1.27.5 source tag, the two binding/core checkouts, and the matching Geo rule generator, with release provenance, and `tools/xray/` reproduces the 4-ABI Go mobile AAR. [The linked module lock](../third_party/go-modules.txt) is derived from the Android `libgojni.so` build metadata and contains effective shipped versions, rather than host-only dependencies.

## Distribution review still required

- Determine distribution and relinking materials for the actual combined native artifacts under the governing license options, including the statically linked Nettle/GMP/GnuTLS stack and LGPL Gomobile wrapper. The package contains source, patches and recipes. An independent recipient-side relink of the whole signed application with substituted native or Go components has not been demonstrated. Signing and release distribution remain with the owner.
- Resolve the historical generator commit for `geoip-only-cn-private.dat`, the exact third-party data snapshots feeding the matched rules release, and downstream input notices and conditions. The source recipe downloads moving inputs. Exact Geo data bytes and generator source alone do not reconstruct every input.
- Check every required notice alongside the actual binary distribution. The Android runtime list describes the resolved input classpath. R8 can discard parts. Verify Google terms for intended distribution channels and how notices for managed Android dependencies will accompany the APKs.
- Record archive/source provenance for the exact distributed Sora binaries and historical flag inputs where obtainable. Check the planned notice placement for the fonts and existing flag and Public Suffix List attribution.
- The reproducible `tools/xray/` workflow pins `gobind`/`gomobile` (`golang.org/x/mobile@v0.0.0-20261117202452-47699113848a`) and preserves `go.mod`/`go.sum` with `GOTOOLCHAIN=local` (no `go mod tidy` or `go get`). Because `app/libs/libv2ray.aar` was rebuilt locally with Go 1.27.5 and NDK `26.3.11579264`, its byte hash (`fba0b5f8e31a12f74e98672faa144ee1db1067d0a79e8df67f0d711708416a93`) differs from the upstream Go 1.27.4 / NDK 29 release (`228e169a49c44a7f49474c8eff900201c035f2e1abe16088dfeeaee491544d20`).

## AnyConnect Android trust integration

The pinned GnuTLS build has no compiled default CA file, directory or PKCS#11 trust store. HybridNest exports the public accepted CA certificates from Android's default X.509 trust manager to an app-private PEM bundle. The JNI bridge configures that bundle through OpenConnect's public CA-file API. OpenConnect and GnuTLS validate the chain, certificate dates and intended hostname. The bridge rejects the validation-failure callback and stops the affected authentication flow.

The host regression fixture uses OpenConnect 9.21 and synthetic certificates served only on loopback. Run it with a C++ compiler, OpenSSL and the OpenConnect development package using `python3 tools/native/test_anyconnect_tls.py`. Android platform trust provisioning and the native connection path still require a device test.

## AnyConnect TUN descriptor handoff

The service owns the original Android tunnel descriptor and transfers a duplicate to the JNI worker. OpenConnect 9.21 borrows the duplicate while no vpnc script is configured, and the worker closes it after freeing the OpenConnect instance. The JNI callback carries the owning VPN session identifier.

## Xray and WireGuard TUN descriptor handoff

The Android service owns the original `ParcelFileDescriptor` and retains an independently duplicated `ParcelFileDescriptor` (`ParcelFileDescriptor.dup`) verified to have `O_NONBLOCK` set before handing its descriptor number to Xray (`tun-in` / WireGuard userspace outbound). Xray duplicates the borrowed input via `F_DUPFD_CLOEXEC` and closes its own copy on `StopLoop()`, while the service closes the original TUN first to unblock reads and closes its retained duplicate only after Xray teardown completes. The Go controller invokes `startup()` after installing the running instance, and `XraySessionQueue` serializes native start/stop operations and retains the borrowed descriptor if shutdown times out. Core startup readiness does not verify a WireGuard peer handshake.
