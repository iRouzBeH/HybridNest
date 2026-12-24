#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
MANIFEST="$SCRIPT_DIR/manifest.json"
GEO_MANIFEST="$REPO_ROOT/tools/third_party/geo-assets.sha256"

GO_VERSION="1.27.5"
WORK_DIR=""
CACHE_DIR=""
OUT_AAR=""
GEO_SOURCE="$REPO_ROOT/app/libs/libv2ray.aar"
ANDROID_SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
NDK_DIR=""
JAVA_DIR="${JAVA_HOME:-/opt/android-studio/jbr}"

usage() {
    cat <<EOF
Usage: $(basename "$0") --work-dir <external-dir> --cache-dir <external-dir> --out-aar <external-path> [options]

Options:
  --go-version <1.27.5|1.27.4>  Pinned Go toolchain version (default: 1.27.5)
  --work-dir <dir>              Isolated build workspace outside the repository
  --cache-dir <dir>             External archive cache outside the repository
  --out-aar <path>              Output AAR path outside the repository
  --geo-source <aar-path>       Existing AAR supplying pinned Geo assets (default: app/libs/libv2ray.aar)
  --android-sdk <dir>           Android SDK root (default: \$ANDROID_HOME or ~/Android/Sdk)
  --ndk <dir>                   Android NDK root (default: <sdk>/ndk/26.3.11579264)
  --java-home <dir>             JDK root for gobind/javac (default: /opt/android-studio/jbr)
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --go-version) GO_VERSION="$2"; shift 2 ;;
        --work-dir) WORK_DIR="$2"; shift 2 ;;
        --cache-dir) CACHE_DIR="$2"; shift 2 ;;
        --out-aar) OUT_AAR="$2"; shift 2 ;;
        --geo-source) GEO_SOURCE="$2"; shift 2 ;;
        --android-sdk) ANDROID_SDK="$2"; shift 2 ;;
        --ndk) NDK_DIR="$2"; shift 2 ;;
        --java-home) JAVA_DIR="$2"; shift 2 ;;
        -h|--help) usage; exit 0 ;;
        *) echo "Unknown argument: $1" >&2; usage >&2; exit 2 ;;
    esac
done

if [[ -z "$WORK_DIR" || -z "$CACHE_DIR" || -z "$OUT_AAR" ]]; then
    usage >&2
    exit 2
fi

if [[ "$(uname -m)" != "x86_64" ]]; then
    echo "Unsupported host architecture: $(uname -m) (manifest pins linux-amd64 Go archives)" >&2
    exit 1
fi

mkdir -p "$WORK_DIR" "$CACHE_DIR" "$(dirname -- "$OUT_AAR")"
WORK_DIR="$(cd -- "$WORK_DIR" && pwd)"
CACHE_DIR="$(cd -- "$CACHE_DIR" && pwd)"
OUT_DIR="$(cd -- "$(dirname -- "$OUT_AAR")" && pwd)"
OUT_AAR="$OUT_DIR/$(basename -- "$OUT_AAR")"

for p in "$WORK_DIR" "$CACHE_DIR" "$OUT_AAR"; do
    case "$p" in
        "$REPO_ROOT"|"$REPO_ROOT"/*)
            echo "Refusing path inside Git repository: $p" >&2
            exit 1
            ;;
    esac
done

if [[ -z "$NDK_DIR" ]]; then
    NDK_VERSION="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["build"]["ndk_version"])' "$MANIFEST")"
    NDK_DIR="$ANDROID_SDK/ndk/$NDK_VERSION"
fi

if [[ ! -d "$NDK_DIR" ]]; then
    echo "Android NDK not found: $NDK_DIR" >&2
    exit 1
fi
if [[ ! -x "$JAVA_DIR/bin/javac" ]]; then
    echo "JDK javac not found under: $JAVA_DIR" >&2
    exit 1
fi
if [[ ! -f "$GEO_SOURCE" ]]; then
    echo "Geo asset source AAR not found: $GEO_SOURCE" >&2
    exit 1
fi

eval "$(python3 - "$MANIFEST" "$GO_VERSION" <<'PY'
import json, shlex, sys
m = json.load(open(sys.argv[1]))
gv = sys.argv[2]
if gv not in m["go_toolchains"]:
    raise SystemExit(f"Unsupported go version {gv!r}")
go = m["go_toolchains"][gv]
src = m["android_lib_xray_lite"]
gm = m["gomobile"]
bld = m["build"]
vals = {
    "GO_ARCHIVE": go["archive_name"],
    "GO_URL": go["url"],
    "GO_SHA256": go["sha256"],
    "SRC_ARCHIVE": src["archive_name"],
    "SRC_URL": src["url"],
    "SRC_SHA256": src["sha256"],
    "SRC_DIRNAME": src["source_dir"],
    "GOMOBILE_MOD": gm["module"],
    "GOMOBILE_VER": gm["version"],
    "ANDROID_API": str(bld["android_api"]),
    "GO_LDFLAGS": bld["go_ldflags"],
    "CGO_LDFLAGS_16K": bld["cgo_ldflags_16k"],
}
for k, v in vals.items():
    print(f"{k}={shlex.quote(v)}")
PY
)"

fetch_and_verify() {
    local archive_name="$1"
    local url="$2"
    local expected_sha="$3"
    local dest="$CACHE_DIR/$archive_name"

    if [[ ! -f "$dest" ]]; then
        local tmp="$CACHE_DIR/.download-$archive_name.$$"
        echo "Downloading $url ..."
        if ! curl --fail --silent --show-error --location \
            --proto '=https' --proto-redir '=https' \
            --connect-timeout 15 --max-time 600 -C - \
            --output "$tmp" "$url"; then
            echo "Retrying $url over IPv4..."
            curl -4 --fail --silent --show-error --location \
                --proto '=https' --proto-redir '=https' \
                --connect-timeout 20 --max-time 600 -C - \
                --output "$tmp" "$url"
        fi
        mv -f "$tmp" "$dest"
    fi
    local actual_sha
    actual_sha="$(sha256sum "$dest" | awk '{print $1}')"
    if [[ "$actual_sha" != "$expected_sha" ]]; then
        echo "SHA-256 mismatch for $dest: got $actual_sha, expected $expected_sha" >&2
        exit 1
    fi
    echo "Verified $archive_name ($actual_sha)"
}

fetch_and_verify "$GO_ARCHIVE" "$GO_URL" "$GO_SHA256"
fetch_and_verify "$SRC_ARCHIVE" "$SRC_URL" "$SRC_SHA256"

BUILD_ROOT="$WORK_DIR/build-$GO_VERSION"
if [[ -d "$BUILD_ROOT" ]]; then
    chmod -R u+w "$BUILD_ROOT" 2>/dev/null || true
    rm -rf "$BUILD_ROOT"
fi
mkdir -p "$BUILD_ROOT/goroot" "$BUILD_ROOT/gopath" "$BUILD_ROOT/gocache" "$BUILD_ROOT/gomodcache" "$BUILD_ROOT/src" "$BUILD_ROOT/init" "$BUILD_ROOT/tmp"

tar -xzf "$CACHE_DIR/$GO_ARCHIVE" -C "$BUILD_ROOT/goroot"
tar -xzf "$CACHE_DIR/$SRC_ARCHIVE" -C "$BUILD_ROOT/src"
SRC_PATH="$BUILD_ROOT/src/$SRC_DIRNAME"

if [[ ! -f "$SRC_PATH/go.mod" || ! -f "$SRC_PATH/go.sum" ]]; then
    echo "Extracted source tree missing go.mod/go.sum: $SRC_PATH" >&2
    exit 1
fi

export GOROOT="$BUILD_ROOT/goroot/go"
export GOPATH="$BUILD_ROOT/gopath"
export GOCACHE="$BUILD_ROOT/gocache"
export GOMODCACHE="$BUILD_ROOT/gomodcache"
export TMPDIR="$BUILD_ROOT/tmp"
export GOTOOLCHAIN="local"
export ANDROID_HOME="$ANDROID_SDK"
export ANDROID_NDK_HOME="$NDK_DIR"
export JAVA_HOME="$JAVA_DIR"
export PATH="$GOROOT/bin:$GOPATH/bin:$JAVA_HOME/bin:$PATH"

ACTUAL_GO_VER="$(go version)"
echo "Using isolated toolchain: $ACTUAL_GO_VER"
if [[ "$ACTUAL_GO_VER" != *"go$GO_VERSION "* ]]; then
    echo "Unexpected Go version output: $ACTUAL_GO_VER" >&2
    exit 1
fi

# Extract and verify exact pinned Geo datasets from the baseline AAR.
rm -rf "$SRC_PATH/assets"
mkdir -p "$SRC_PATH/assets"
python3 - "$GEO_SOURCE" "$GEO_MANIFEST" "$SRC_PATH/assets" <<'PY'
import hashlib, sys, zipfile
from pathlib import Path

aar_path = Path(sys.argv[1])
manifest_path = Path(sys.argv[2])
out_dir = Path(sys.argv[3])

expected = {}
for line in manifest_path.read_text().splitlines():
    if line.strip() and not line.startswith("#"):
        sha, name = line.split()
        expected[name] = sha

with zipfile.ZipFile(aar_path) as zf:
    for name, exp_sha in expected.items():
        data = zf.read(f"assets/{name}")
        actual_sha = hashlib.sha256(data).hexdigest()
        if actual_sha != exp_sha:
            raise SystemExit(f"Geo asset {name} SHA-256 mismatch: {actual_sha} != {exp_sha}")
        (out_dir / name).write_bytes(data)
        print(f"Staged Geo asset {name} ({len(data)} bytes, {actual_sha})")
PY

GO_MOD_SHA_BEFORE="$(sha256sum "$SRC_PATH/go.mod" | awk '{print $1}')"
GO_SUM_SHA_BEFORE="$(sha256sum "$SRC_PATH/go.sum" | awk '{print $1}')"

echo "Installing pinned gobind/gomobile ($GOMOBILE_MOD@$GOMOBILE_VER)..."
(
    cd "$SRC_PATH"
    go mod download "$GOMOBILE_MOD"
)
XMOBILE_CACHE="$GOMODCACHE/$GOMOBILE_MOD@$GOMOBILE_VER"
if [[ ! -d "$XMOBILE_CACHE" ]]; then
    echo "Cached $GOMOBILE_MOD@$GOMOBILE_VER not found at $XMOBILE_CACHE" >&2
    exit 1
fi
mkdir -p "$BUILD_ROOT/xmobile-src"
cp -R "$XMOBILE_CACHE/." "$BUILD_ROOT/xmobile-src/"
chmod -R u+w "$BUILD_ROOT/xmobile-src"
(
    cd "$BUILD_ROOT/xmobile-src"
    go install -mod=readonly ./cmd/gobind ./cmd/gomobile
)
(
    cd "$BUILD_ROOT/init"
    gomobile init
)

echo "Building $OUT_AAR with Go $GO_VERSION, NDK $NDK_DIR, API $ANDROID_API..."
(
    cd "$SRC_PATH"
    CGO_LDFLAGS="$CGO_LDFLAGS_16K" gomobile bind -v -target=android -androidapi "$ANDROID_API" -trimpath \
        -ldflags="$GO_LDFLAGS" \
        -o "$OUT_AAR" ./
)

GO_MOD_SHA_AFTER="$(sha256sum "$SRC_PATH/go.mod" | awk '{print $1}')"
GO_SUM_SHA_AFTER="$(sha256sum "$SRC_PATH/go.sum" | awk '{print $1}')"
if [[ "$GO_MOD_SHA_BEFORE" != "$GO_MOD_SHA_AFTER" || "$GO_SUM_SHA_BEFORE" != "$GO_SUM_SHA_AFTER" ]]; then
    echo "ERROR: Build mutated go.mod or go.sum unexpectedly!" >&2
    exit 1
fi

OUT_SHA="$(sha256sum "$OUT_AAR" | awk '{print $1}')"
OUT_SIZE="$(stat -c%s "$OUT_AAR")"
echo "Built candidate AAR: $OUT_AAR ($OUT_SIZE bytes, SHA-256 $OUT_SHA)"
