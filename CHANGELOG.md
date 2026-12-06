# Changelog

All notable changes to **HybridNest** (`dev.rouzbeh.hybridvpn`) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.2] - 2026-12-06

`versionCode 3` · 335 unit tests

### Added
- **`CUSTOM` Xray JSON subscriptions:** full Xray JSON configs from subscription URLs are imported as `CUSTOM` profiles and keep their own routing rules.
- **Subscription headers:** parsing of `Subscription-Userinfo` (traffic / expiry) and `Profile-Title` (plain and `base64:`), shown in a redesigned subscription info card.
- **In-Session Kill-Switch:** when the underlying network is lost mid-session, the TUN interface is kept open so tunneled traffic cannot leak; the dashboard shows an amber *Kill-Switch Active • Waiting for network* state and the tunnel auto-reconnects when the network returns.
- **Frozen / resumed uptime:** session uptime pauses while the kill-switch is waiting and resumes after reconnection; ping testing is disabled in that state.
- **Network recovery:** offline-to-online detection restores the reload control and auto-refreshes data once connectivity is back.
- **Adaptive responsive Dashboard** for 3-button navigation bars and large system font scaling.
- **Semantic, colorized Live Logs.**

### Changed
- Stable, persisted subscription tab order.
- Redesigned update diagnostics screen and subscription sync overlay animation.
- Unified, polished server cards with auto-fit single-line server names and a refined connected-state border.
- Smooth disconnect transition on the dashboard.
- Cleaned up ping and split-tunneling controls; aligned the single-links card; the drawer now shows the app version dynamically.
- Build: Android Gradle Plugin `9.5.1` → `9.5.3`.

### Fixed
- Removed the ~3-second `v2rayNG` teardown delay that could deadlock disconnects.
- `DownLink` / `UpLink` traffic counters now reliably reset on disconnect.

## [1.1] - 2026-11-24

`versionCode 2`

### Added
- **Multi-provider GeoIP:** parallel HTTPS lookups (`ipinfo.io`, `ipwho.is`) with consensus, plus a last-resort `ip-api.com` (HTTP) fallback.
- **On-demand GitHub update checker:** *Check for Update* queries GitHub Releases only when tapped; no background polling.
- **Split-tunneling UI:** app search, *All* / *Selected* quick filters, and a *System* apps toggle.
- **Protocol switching:** remembers the last active server per protocol; persistent `v2rayNG` tab order.
- **Subscription update overlay** with full-screen locking feedback, and latency tests with instant cancellation.
- **Unsaved-changes guard** in Settings.
- `.ir` domain bypass enabled by default (editable / removable), with domain normalization.
- GPL-3.0 `LICENSE`.

### Changed
- Profile export is plaintext JSON copied to the clipboard behind an explicit warning dialog, flagged `ClipDescription.EXTRA_IS_SENSITIVE` on Android 13+.
- Locale-safe string handling (`Locale.ROOT`) for case conversions.

### Security
- `android:allowBackup="false"` with explicit `backup_rules.xml` / `data_extraction_rules.xml` exclusions.
- Documented known limitations: profiles and credentials are stored in plaintext in private app storage.

## [1.0] - 2026-11-18

`versionCode 1` · Initial public release

### Added
- **Cisco AnyConnect** via native `libopenconnect.so` + `libstoken.so` (C++ JNI): `CSTP` + `DTLS`, XML form authentication, configurable MTU and DPD.
- **WireGuard** in user space via Xray-core's gVisor netstack outbound (`noKernelTun`): `.conf` / `.zip` / QR / `wireguard://` import, pure-Kotlin RFC 7748 Curve25519 key generation, DNS bootstrap pinning.
- **v2rayNG / Xray-core** via `libv2ray.aar`: VLESS, VMess, Trojan, Reality over WebSocket, gRPC, and XHTTP / SplitHTTP.
- Fail-closed per-app split tunneling (*Allow* / *Bypass*) — see [`docs/PER_APP_CONTRACT.md`](docs/PER_APP_CONTRACT.md).
- `.ir` domain bypass and custom domain routing rules for Xray-powered tunnels.
- Opt-in Hotspot / LAN proxy sharing (SOCKS5 `10808`, HTTP `10809`, off by default) without root.
- Profile backup and restore, and live diagnostic logs with producer-side `LogRedactor` (on by default, can be turned off in Settings).
- 16 KB page-size aligned native libraries (`-Wl,-z,max-page-size=16384`) and ABI-split APKs (`arm64-v8a`, `armeabi-v7a`, `universal`).

[1.2]: https://github.com/iRouzBeH/HybridNest/compare/v1.1...v1.2
[1.1]: https://github.com/iRouzBeH/HybridNest/compare/v1.0...v1.1
[1.0]: https://github.com/iRouzBeH/HybridNest/releases/tag/v1.0
