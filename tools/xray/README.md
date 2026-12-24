# HybridNest Reproducible `libv2ray.aar` Build & Qualification

This directory pins and reproduces the `AndroidLibXrayLite` Go mobile AAR build (`libv2ray.aar`) outside the repository without mutating upstream `go.mod`/`go.sum` or regenerating unpinned Geo datasets.

## Pinned Inputs (`manifest.json`)

- **Source**: `github.com/2dust/AndroidLibXrayLite` tag `v26.12.11`, commit `2588aa7d8eb8879a05ba98f263d13faf4facdaf1`
  - Archive SHA-256: `bd521a2a762a9d69a1257328c1c16b45594b2fa483ad64e678c6ae1ddbc8d638`
- **Core Go modules** (preserved via `go.mod`/`go.sum` with `GOTOOLCHAIN=local` and no `go mod tidy` / `go get`):
  - `github.com/xtls/xray-core` `v1.260327.1-0.20261109052709-676eaf66f8f0`
  - `golang.zx2c4.com/wireguard` `v0.0.0-20261024220952-b3bc704ef0ee`
  - `golang.org/x/mobile` (`gomobile` / `gobind`) `v0.0.0-20261117202452-47699113848a`
- **Go toolchains (`linux-amd64`)**:
  - Candidate `go1.27.5.linux-amd64.tar.gz` SHA-256: `174b28eaedab04ef98bf14ee72d24122d14f66fcde618c76028b61d9f88fff91`
  - Control `go1.27.4.linux-amd64.tar.gz` SHA-256: `7226736c2339719cda28fbf3a54d71aa63bcefe376e98cef00034268dab24840`
- **Geo datasets**: Exact bytes from `tools/third_party/geo-assets.sha256` (`geoip.dat`, `geosite.dat`, `geoip-only-cn-private.dat`).
- **Android NDK**: Uses locally installed NDK `26.3.11579264` (upstream CI used NDK `29.0.14206865`), Android API `24`, all 4 ABIs (`armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`), with explicit `CGO_LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"` to enforce 16 KB `PT_LOAD` and `GNU_RELRO` alignment on 64-bit ELFs.

## Usage

```bash
bash tools/xray/build_libv2ray.sh \
  --go-version 1.27.5 \
  --work-dir /tmp/hn-xray-build/work \
  --cache-dir /tmp/hn-xray-build/cache \
  --out-aar /tmp/hn-xray-build/out/libv2ray-go1.27.5.aar

python3 tools/xray/qualify_aar.py \
  --baseline app/libs/libv2ray.aar \
  --candidate /tmp/hn-xray-build/out/libv2ray-go1.27.5.aar \
  --ndk "$HOME/Android/Sdk/ndk/26.3.11579264" \
  --javap /opt/android-studio/jbr/bin/javap \
  --go-bin /tmp/hn-xray-build/work/build-1.27.5/goroot/go/bin/go \
  --expected-go-version 1.27.5
```
