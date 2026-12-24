<div align="center">

<img src="docs/banner.png" alt="HybridNest" width="100%" />

<br />

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

<p align="center">
  <a href="https://github.com/iRouzBeH/HybridNest/releases/latest"><img src="https://img.shields.io/github/v/release/iRouzBeH/HybridNest?style=flat&label=Release&labelColor=0d1b2a&color=0891b2&logo=github&logoColor=28f0ff" alt="Latest Release" height="26" /></a>&nbsp;
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-0891b2?style=flat&labelColor=0d1b2a&logo=android&logoColor=28f0ff" alt="Android 7.0+ (API 24)" height="26" />&nbsp;
  <img src="https://img.shields.io/badge/16KB-Page%20Aligned-0891b2?style=flat&labelColor=0d1b2a" alt="16KB Page Aligned" height="26" />&nbsp;
  <img src="https://img.shields.io/badge/Telemetry-Zero-0891b2?style=flat&labelColor=0d1b2a" alt="Telemetry Zero" height="26" />&nbsp;
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-0891b2?style=flat&labelColor=0d1b2a&logo=gnu&logoColor=28f0ff" alt="License GPL-3.0" height="26" /></a>
</p>

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

</div>

<details>
<summary><strong>Protocols</strong></summary>

| Protocol | Engine | Transports & Features | Per-Protocol Tuning |
|:---|:---|:---|:---|
| **AnyConnect (OpenConnect)** | Native `libopenconnect.so` (OpenConnect `9.21`, GnuTLS `3.8.14`) + `libstoken.so` `0.93` (C++ JNI) | SSL/TLS `CSTP` + toggleable UDP `DTLS`, Android platform X.509 certificate chain & hostname verification, XML form auth, `protect()`ed sockets | Configurable MTU (`1280–1500`) & DPD (`30–600 s`) |
| **WireGuard** | Xray-core `26.11.9` user-space WireGuard Go (`noKernelTun`) | Rootless UDP tunnel, `.conf` / `.zip` / QR / `wireguard://` import, RFC 7748 X25519 keygen | DNS bootstrap pinning, MTU / KeepAlive overrides, tunnel DNS wiring, `.ir` bypass |
| **v2rayNG (Xray-core)** | `libv2ray.aar` (`AndroidLibXrayLite v26.12.11`, Xray-core `26.11.9`, Go `1.27.5`) | VLESS, VMess, Trojan, Reality (TCP, WS, gRPC, HTTPUpgrade, XHTTP, mKCP) & `CUSTOM` JSON | Editable domain bypass (`.ir` default), configurable remote/domestic DNS (`8.8.8.8`), QUIC sniffing, UDP/443 reject, optional MUX |

</details>

<details>
<summary><strong>Highlights</strong></summary>

- **Unified `VpnService` & Kill Switch:** Single connection state machine with monotonic session IDs, smooth server switching (`Reconnecting`), and an in-session Kill Switch that holds the TUN interface on network loss and auto-reconnects when connectivity returns.
- **Fail-Closed Per-App & Domain Routing:** *Allow* / *Bypass* split tunneling with persistent Split Tunneling profiles, draft validation, and contextual header saving that never silently widens policy ([`docs/PER_APP_CONTRACT.md`](docs/PER_APP_CONTRACT.md)), paired with editable domain bypass (`.ir` default) for Xray and WireGuard tunnels.
- **Flexible Config & Subscription Management:** Import via URI, on-device ML Kit QR scanner, `.conf` / `.zip`, subscription URLs (`Subscription-Userinfo`, `Profile-Title`, cancelable 5-second updates), dedicated Subscription Management dialog (atomic group refresh, draft-on-save tab reordering), confirmed transactional failed-config cleanup, `CUSTOM` Xray JSON, and clipboard JSON backup/restore.
- **Live Logs, Latency & Diagnostics:** On-demand Log Viewer with redacted logs (`LogRedactor` + unconditional native C++ redaction), real-delay ping with failed-only retesting, bounded batch probing, and cancel/retry support, HTTPS-only multi-provider IPv4-preferred exit-IP/GeoIP verification, and proxied connectivity diagnostics.
- **Battery-First Engineering:** 0-FPS idle Compose rendering, screen-off paused notifications and traffic polling, Log Viewer-scoped `logcat`, and 16 KB page-aligned native libraries.
- **Opt-In LAN / Hotspot Proxy Relay:** Share Xray-powered tunnels (`v2rayNG` / `WireGuard`) over local SOCKS5 (`10808`) and HTTP (`10809`) without root (off by default).

</details>

<details>
<summary><strong>Download</strong></summary>

Download signed APKs from the **[Latest GitHub Release](https://github.com/iRouzBeH/HybridNest/releases/latest)** (full release notes in [GitHub Releases](https://github.com/iRouzBeH/HybridNest/releases)):

| ABI Variant | Best For |
|:---|:---|
| `arm64-v8a` | **Recommended** — modern 64-bit ARM devices (smallest download) |
| `armeabi-v7a` | Older 32-bit ARM phones, tablets, and TV boxes |
| `x86_64` | 64-bit Intel/AMD Android devices and emulators |
| `x86` | Older 32-bit Intel Android devices |
| `universal` | Contains all four ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86`) |

Verify downloaded APKs against the release `SHA256SUMS.txt`: `sha256sum -c SHA256SUMS.txt --ignore-missing`.

</details>

<details>
<summary><strong>Security & Privacy</strong></summary>

- **Protections:**
  - Zero analytics, telemetry, or ad SDKs (only Google dependency is on-device ML Kit Barcode Scanning `17.3.0` for QR import); GitHub Releases update checks run only on tap.
  - AnyConnect/GnuTLS validates server certificate chains, validity dates, and hostnames against Android's default X.509 trust store and rejects invalid certificates.
  - `android:allowBackup="false"` with explicit `backup_rules.xml` & `data_extraction_rules.xml` exclusions for the Room DB (`cybernest_database`) and SharedPreferences; fail-closed per-app routing.
  - Minimized configuration persistence (no plaintext runtime Xray config written to disk), producer-side Kotlin `LogRedactor` (enabled by default, toggleable) plus unconditional native C++ `redact_secrets_in_place`; clipboard exports and subscription URL copies warn where applicable and set `android.content.extra.IS_SENSITIVE` (`EXTRA_IS_SENSITIVE` preview hiding on Android 13+).
- **Transparent trade-offs:**
  - Local profiles and credentials are stored **unencrypted** in Room and SharedPreferences inside Android private app storage (no SQLCipher or `EncryptedSharedPreferences`).
  - `android:usesCleartextTraffic="true"` is enabled for plain-HTTP subscription URLs and optional HTTP ping probes (default ping URL is `https://www.google.com/generate_204`).
  - Optional LAN / Hotspot proxy relay is off by default and binds unauthenticated `0.0.0.0:10808` / `10809` when enabled.

</details>

<details>
<summary><strong>Architecture</strong></summary>

<p align="center"><img src="docs/assets/architecture-neon.svg" width="100%" alt="HybridNest Architecture" /></p>

See [`docs/PER_APP_CONTRACT.md`](docs/PER_APP_CONTRACT.md) for per-app split-tunneling invariants.

</details>

<details>
<summary><strong>Build from Source</strong></summary>

- **Toolchain:** JDK 17+ for Gradle / Java 11 source & target · Gradle `9.9.1` · AGP `9.5.3` · Kotlin `2.2.10` · KSP `2.3.6` · Compose BOM `2026.02.01` · Room `2.7.0-alpha11` · SDK `37`/`36`/`24` · NDK `26.3.11579264` · CMake `3.22.1` · 16 KB page alignment (`-Wl,-z,max-page-size=16384`).

```bash
export JAVA_HOME="/opt/android-studio/jbr"   # if java is not on PATH
./gradlew testDebugUnitTest                  # run JVM unit tests
./gradlew assembleDebug                      # build debug APK
```

See [`tools/release/README.md`](tools/release/README.md) for release signing and verification, and [`tools/native/THIRD_PARTY.md`](tools/native/THIRD_PARTY.md) for reproducible native/Xray builds and third-party notices.

</details>

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

<div align="center">
  <a href="https://t.me/MyRouzHub"><img src="docs/assets/myrouzhub-logo.png" alt="MyRouzHub" width="54" /></a>
  <br />
  <a href="https://t.me/MyRouzHub"><strong>@MyRouzHub</strong></a>
</div>
