<div align="center">

<img src="docs/banner.png" alt="HybridNest Banner" width="100%" />

<h1>HybridNest</h1>

<p><strong>Three VPN engines. One unified Android core. Zero telemetry.</strong></p>

<p>
  <a href="https://github.com/iRouzBeH/HybridNest/releases/latest"><img src="https://img.shields.io/badge/Release-v1.2-00D8E6?style=for-the-badge&labelColor=0B1324&logo=github&logoColor=00D8E6" alt="Release v1.2" /></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-00D8E6?style=for-the-badge&labelColor=0B1324&logo=android&logoColor=00D8E6" alt="Android 7.0+ (API 24)" />
  <img src="https://img.shields.io/badge/16KB-Page%20Aligned-00D8E6?style=for-the-badge&labelColor=0B1324" alt="16KB Page Aligned" />
  <img src="https://img.shields.io/badge/Unit%20Tests-335-00D8E6?style=for-the-badge&labelColor=0B1324" alt="335 Unit Tests" />
  <img src="https://img.shields.io/badge/Telemetry-Zero-00D8E6?style=for-the-badge&labelColor=0B1324" alt="Zero Telemetry" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-00D8E6?style=for-the-badge&labelColor=0B1324" alt="License GPL-3.0" /></a>
</p>

<p>
  <a href="#whats-new-in-v12"><strong>What's New in v1.2</strong></a> &nbsp;•&nbsp;
  <a href="#three-engines-one-app"><strong>Engines</strong></a> &nbsp;•&nbsp;
  <a href="#key-features"><strong>Features</strong></a> &nbsp;•&nbsp;
  <a href="#architecture"><strong>Architecture</strong></a> &nbsp;•&nbsp;
  <a href="#download"><strong>Download</strong></a> &nbsp;•&nbsp;
  <a href="#security--privacy"><strong>Security &amp; Privacy</strong></a> &nbsp;•&nbsp;
  <a href="#build-from-source"><strong>Build</strong></a>
</p>

</div>

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

**HybridNest** (`dev.rouzbeh.hybridvpn`) is an Android VPN client written in Kotlin and Jetpack Compose that runs **Cisco AnyConnect** (native OpenConnect), **WireGuard** (user-space), and **v2rayNG / Xray-core** behind a single `VpnService` and a single connection state machine. No root required, no analytics, no ads.

## What's New in v1.2

- **`CUSTOM` Xray JSON subscriptions** — full Xray JSON configs are imported as-is, alongside `Subscription-Userinfo` (traffic / expiry) and `Profile-Title` header support and a stable, persisted subscription tab order.
- **In-Session Kill-Switch** — when the underlying network drops mid-session, the TUN interface is kept open so tunneled traffic cannot leak, the dashboard switches to an amber *Kill-Switch Active • Waiting for network* state, and the tunnel auto-reconnects when connectivity returns. Session uptime freezes while waiting and resumes afterwards.
- **Faster, cleaner disconnects** — removed the 3-second `v2rayNG` teardown deadlock, added a smooth disconnect transition, and `DownLink` / `UpLink` traffic counters now reliably reset on disconnect.
- **Adaptive responsive Dashboard** — layout adapts to 3-button navigation bars and large system font scaling.
- **Semantic, colorized Live Logs** plus redesigned update diagnostics and subscription sync animation.
- **Unified server cards** with auto-fit single-line server names.
- **Offline → online recovery** — the reload control is restored when offline, and data auto-refreshes once the device is back online.

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

## Three Engines, One App

| | **Cisco AnyConnect** | **WireGuard** | **v2rayNG / Xray** |
|:---|:---|:---|:---|
| **Engine** | Native `libopenconnect.so` + `libstoken.so` via a C++ JNI bridge | Xray-core gVisor netstack outbound, fully in user space (`noKernelTun = true`) | `libv2ray.aar` (Go Xray-core) |
| **Protocols & transports** | SSL/TLS `CSTP` + toggleable UDP `DTLS`, XML form authentication | WireGuard (UDP) | VLESS, VMess, Trojan, Reality · WebSocket, gRPC, XHTTP / SplitHTTP |
| **Tuning** | Configurable MTU (`1280–1500`) and DPD (`30–600 s`) | DNS bootstrap pinning of the peer endpoint; built-in `.ir` domain bypass via Xray routing | Built-in `.ir` domain bypass (editable); `CUSTOM` JSON keeps its own routing rules |
| **Import & setup** | In-app profile editor | `.conf`, `.zip`, QR code, `wireguard://` URI · pure-Kotlin RFC 7748 Curve25519 (X25519) key generation | Share links, subscription URLs (incl. `CUSTOM` Xray JSON) |
| **Android integration** | Transport sockets `protect()`ed through `VpnService`; TUN FD handed to the native core | TUN FD handed to Xray-core | TUN FD handed to Xray-core |

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

## Key Features

**Unified VPN lifecycle & kill-switch**
- One `HybridVpnService` + `VpnStateManager` drive all three engines with a monotonic `sessionId`, so late callbacks from a previous session are ignored instead of overwriting the current one.
- In-session kill-switch with automatic reconnect and frozen/resumed uptime (see [What's New](#whats-new-in-v12)).
- Remembers the last active server per protocol; switch servers within the same protocol while connected.

**Smart subscriptions & `CUSTOM` JSON**
- Subscription parsing for share-link lists and `CUSTOM` Xray JSON configs.
- `Subscription-Userinfo` and `Profile-Title` headers surfaced in a redesigned info card; stable tab order.
- Batch and single-server latency tests with instant cancellation.

**Fail-closed per-app split tunneling**
- *Allow* and *Bypass* modes with app search, *All* / *Selected* quick filters, and a *System* apps toggle.
- Fail-closed by design: uninstalled selections never widen the policy, and an empty *Allow* list refuses to connect instead of silently going global. Full contract: [`docs/PER_APP_CONTRACT.md`](docs/PER_APP_CONTRACT.md).

**`.ir` domain bypass & Hotspot / LAN relay** *(Xray-powered tunnels only)*
- **`.ir` domain bypass** — enabled by default and fully editable or removable. Applied by Xray-core to `v2rayNG` URI profiles and `WireGuard`; not available for OpenConnect, and `CUSTOM` Xray JSON profiles keep their own routing rules.
- **Hotspot / LAN proxy sharing** — opt-in (off by default), no root. Binds SOCKS5 on `0.0.0.0:10808` and HTTP on `0.0.0.0:10809` and auto-detects your LAN / hotspot IP. Works with `v2rayNG` (URI and `CUSTOM` JSON) and `WireGuard`; not with OpenConnect.

**Adaptive cyberpunk UI & semantic Live Logs**
- Neon-cyan dark-glass Compose UI that adapts to navigation mode and font scaling.
- Semantic, colorized live diagnostic logs for each engine (OpenConnect / WireGuard / v2rayNG).
- Multi-provider GeoIP exit-IP detection.

**Backup / restore & on-demand updates**
- Full profile JSON backup and restore via clipboard, guarded by an explicit warning dialog.
- *Check for Update* queries GitHub Releases **only when you tap it** — zero background polling.

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

## Architecture

<p align="center"><img src="docs/assets/architecture-neon.svg" width="100%" alt="HybridNest Architecture" /></p>

- **UI & control plane** — Compose screens, the subscription / `CUSTOM` JSON parser, live logs, and the per-app routing policy are resolved before a session starts.
- **Unified service** — `HybridVpnService` owns the single TUN interface and session lifecycle (monotonic `sessionId`, kill-switch, reconnect, uptime), then hands the TUN file descriptor to exactly one engine.
- **Native engines** — all native libraries are built with `-Wl,-z,max-page-size=16384` for Android 15+ 16 KB page-size devices. Routing and DNS rules per engine are documented in [`docs/PER_APP_CONTRACT.md`](docs/PER_APP_CONTRACT.md).

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

## Download

Get the signed APKs from **[GitHub Releases](https://github.com/iRouzBeH/HybridNest/releases/latest)**:

| APK | ABI | Best for |
|:---|:---:|:---|
| **`HybridNest-v1.2-arm64-v8a.apk`** ⭐ | `arm64-v8a` | **Recommended** — modern 64-bit ARM phones. Smallest download. |
| `HybridNest-v1.2-armeabi-v7a.apk` | `armeabi-v7a` | Older 32-bit ARM phones, budget tablets, and 32-bit Android TV boxes. |
| `HybridNest-v1.2-universal.apk` | `arm64-v8a` + `armeabi-v7a` | Unsure of your device ABI — contains both. |

Verify file integrity with the `SHA256SUMS.txt` published alongside each release:

```bash
# Run in the folder containing the downloaded APK(s) and SHA256SUMS.txt
sha256sum -c SHA256SUMS.txt --ignore-missing
```

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

## Security & Privacy

**Protections**

| Area | What HybridNest does |
|:---|:---|
| Tracking | Zero analytics, telemetry, or advertising SDKs. The only Google library is ML Kit Barcode Scanning (`com.google.mlkit:barcode-scanning:17.2.0`), bundled and used on-device for QR scanning. |
| Backups | `android:allowBackup="false"` plus explicit `backup_rules.xml` / `data_extraction_rules.xml` exclusions for the `cybernest_database` and SharedPreferences (no cloud backup, no device transfer). |
| Logs | Producer-side `LogRedactor` scrubs passwords, tokens, and keys before log lines are stored (enabled by default, can be turned off in Settings). The native C++ `on_progress` callback **always** masks OpenConnect auth headers and cookies in place, regardless of that setting. |
| Clipboard export | Profile export shows an explicit plaintext warning dialog first, and the clipboard entry is flagged `ClipDescription.EXTRA_IS_SENSITIVE` on Android 13+. |
| Update checks | GitHub Releases is contacted only when you tap *Check for Update* — no background polling. |
| Split tunneling | Per-app routing is fail-closed ([contract](docs/PER_APP_CONTRACT.md)). |

> [!WARNING]
> **Transparent trade-offs — please read before use**
> - **Plaintext local storage:** saved profiles and credentials (e.g. OpenConnect passwords, WireGuard private keys) are stored **unencrypted** in the local Room database and SharedPreferences inside Android's private app storage.
> - **OpenConnect accepts any server certificate:** the OpenConnect engine currently **auto-accepts untrusted / self-signed peer TLS certificates** (`on_validate_peer_cert` returns `0`) for compatibility with private servers. It does not protect you against a man-in-the-middle on the AnyConnect control channel.
> - **Cleartext HTTP is allowed:** `android:usesCleartextTraffic="true"` is enabled for HTTP 204 ping probes, plain-HTTP subscription URLs, and the last-resort GeoIP fallback (`ip-api.com`). The primary GeoIP providers (`ipinfo.io`, `ipwho.is`) are queried in parallel over HTTPS.
> - **LAN relay is unauthenticated:** while Hotspot / LAN sharing is enabled, any device on the same local network can use the SOCKS5 / HTTP proxy. It is off by default.

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

## Build from Source

<details>
<summary><strong>Toolchain & build commands</strong></summary>

<br />

| Component | Version |
|:---|:---|
| JDK | **17+** to run Gradle / AGP `9.5.3` (Android Studio's bundled JBR works); sources compile to **Java 11** |
| Kotlin / KSP | `2.2.10` / `2.3.6` |
| Compose BOM | `2026.02.01` |
| Compile SDK / Target SDK / Min SDK | `37` / `36` / `24` |
| Android NDK | `26.3.11579264` |
| CMake | `3.22.1` |

```bash
# Linux — use Android Studio's bundled JBR if `java` is not on PATH
export JAVA_HOME="/opt/android-studio/jbr"

git clone https://github.com/iRouzBeH/HybridNest.git
cd HybridNest

# Run the unit test suite
./gradlew testDebugUnitTest

# Debug build
./gradlew assembleDebug

# Release build — requires your own signing config in keystore.properties
./gradlew assembleRelease
```

Release builds produce ABI-split APKs in `app/build/outputs/apk/release/` named `app-arm64-v8a-release.apk`, `app-armeabi-v7a-release.apk`, and `app-universal-release.apk`. They are renamed to `HybridNest-v1.2-*.apk` only when published as release assets.

</details>

<p align="center"><img src="docs/assets/divider-neon.svg" width="100%" alt="" /></p>

<div align="center">

**HybridNest** is free software licensed under the [GNU General Public License v3.0](LICENSE).

[Report an Issue](https://github.com/iRouzBeH/HybridNest/issues) &nbsp;•&nbsp; [Releases](https://github.com/iRouzBeH/HybridNest/releases) &nbsp;•&nbsp; [Changelog](CHANGELOG.md)

</div>
