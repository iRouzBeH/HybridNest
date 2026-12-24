#!/usr/bin/env bash
# Cross-build verified Android DSOs without modifying the project or SDK.
set -euo pipefail

tools=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$tools/../.." && pwd)
if (($# < 2)); then
    echo "Usage: ANDROID_NDK=/path/to/ndk $0 WORKSPACE ABI [ABI ...]" >&2
    exit 2
fi
workspace=$(realpath -m "$1")
shift
if [[ "$workspace" == "$repo" || "$workspace" == "$repo/"* ]]; then
    echo "Use a build workspace outside the repository." >&2
    exit 2
fi
ndk=$(realpath "${ANDROID_NDK:?Set ANDROID_NDK to an installed or isolated NDK}")
llvm="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
archives="$workspace/archives"
mkdir -p "$archives"
while read -r sha archive directory url; do
    [[ "$sha" != \#* && -n "$sha" ]] || continue
    if [[ ! -f "$archives/$archive" ]]; then
        curl --fail --location --proto '=https' --retry 2 -o "$archives/$archive.part" "$url"
        mv "$archives/$archive.part" "$archives/$archive"
    fi
    printf '%s  %s\n' "$sha" "$archives/$archive" | sha256sum --check
done < "$tools/sources.tsv"

build_abi() (
    set -euo pipefail
    local abi=$1 triplet
    case "$abi" in
        arm64-v8a) triplet=aarch64-linux-android ;;
        armeabi-v7a) triplet=armv7a-linux-androideabi ;;
        x86) triplet=i686-linux-android ;;
        x86_64) triplet=x86_64-linux-android ;;
        *) echo "Unsupported ABI $abi" >&2; return 2 ;;
    esac
    local run prefix sources
    run=$(mktemp -d "$workspace/$abi.XXXXXXXX")
    prefix="$run/prefix"
    sources="$run/src"
    mkdir "$sources"
    printf 'Building %s, log %s\n' "$abi" "$run/build.log"
    exec > "$run/build.log" 2>&1
    while read -r sha archive directory url; do
        [[ "$sha" != \#* && -n "$sha" ]] || continue
        tar -xf "$archives/$archive" -C "$sources"
        test -d "$sources/$directory"
    done < "$tools/sources.tsv"

    unset CPATH C_INCLUDE_PATH CPLUS_INCLUDE_PATH LIBRARY_PATH PKG_CONFIG_PATH PKG_CONFIG_SYSROOT_DIR
    export LC_ALL=C TZ=UTC SOURCE_DATE_EPOCH=1781609589 CONFIG_SITE=/dev/null
    export CC="$llvm/${triplet}24-clang" CXX="$llvm/${triplet}24-clang++"
    export AR="$llvm/llvm-ar" RANLIB="$llvm/llvm-ranlib" NM="$llvm/llvm-nm" STRIP="$llvm/llvm-strip"
    export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig"
    export CPPFLAGS="-I$prefix/include"
    export CFLAGS="-O2 -fPIC -fstack-protector-strong -D_FORTIFY_SOURCE=2 -ffile-prefix-map=$run=."
    export LDFLAGS="-L$prefix/lib -Wl,-z,relro,-z,now,-z,noexecstack,-z,max-page-size=16384,-z,common-page-size=16384"
    local jobs=${JOBS:-2}
    local build
    build=$("$sources/gmp-6.3.0/config.guess")
    grep '^Pkg.Revision' "$ndk/source.properties"
    "$CC" --version
    common=(--build="$build" --host="$triplet" --prefix="$prefix" --libdir="$prefix/lib")
    static=(--disable-shared --enable-static --with-pic)
    package() {
        local source=$1
        shift
        mkdir "$run/$source"
        (
            cd "$run/$source"
            "$sources/$source/configure" "${common[@]}" "$@"
            if [[ "$source" == openconnect-9.21 ]]; then
                # Retain version.c from the signed release in the out-of-tree build.
                cp "$sources/$source/version.c" version.c
            fi
            make -j "$jobs"
            make install
        )
    }

    package gmp-6.3.0 "${static[@]}" --disable-assembly
    package nettle-4.0 "${static[@]}" --disable-assembler --disable-documentation
    package libtasn1-4.21.0 "${static[@]}" --disable-doc
    package libxml2-2.15.4 "${static[@]}" --without-python --without-iconv --without-lzma
    make -C "$sources/lz4-1.10.0/lib" -j "$jobs" BUILD_SHARED=no \
        PREFIX="$prefix" LIBDIR="$prefix/lib" INCLUDEDIR="$prefix/include" install
    package gnutls-3.8.14 "${static[@]}" --disable-doc --disable-tools --disable-tests \
        --disable-nls --without-p11-kit --disable-guile --with-included-unistring

    # Mobile loader names must match the APK entries. Keep upstream symbol export maps.
    patch -d "$sources/stoken-0.93" -p1 < "$tools/stoken-soname.patch"
    patch -d "$sources/stoken-0.93" -p1 < "$tools/stoken-nettle4.patch"
    patch -d "$sources/stoken-0.93" -p1 < "$tools/stoken-android-exports.patch"
    patch -d "$sources/openconnect-9.21" -p1 < "$tools/openconnect-soname.patch"
    (cd "$sources/stoken-0.93" && autoreconf -fi)
    (cd "$sources/openconnect-9.21" && autoreconf -fi)
    export LDFLAGS="$LDFLAGS -Wl,--exclude-libs,ALL,-z,defs"
    package stoken-0.93 --enable-shared --disable-static --without-gtk --with-nettle
    export GNUTLS_LIBS
    GNUTLS_LIBS=$(pkg-config --static --libs gnutls)
    package openconnect-9.21 --enable-shared --disable-static --disable-nls \
        --without-libproxy --without-gssapi --without-libpcsclite --without-libpskc \
        --with-vpnc-script=/etc/vpnc/vpnc-script
    local out="$run/out"
    mkdir "$out"
    for name in libopenconnect.so libstoken.so; do
        "$STRIP" --strip-unneeded -o "$out/$name" "$prefix/lib/$name"
    done
    cp "$prefix/include/openconnect.h" "$out/"
    (cd "$out" && sha256sum libopenconnect.so libstoken.so openconnect.h > SHA256SUMS)
    printf 'Candidates for %s in %s\n' "$abi" "$out" >&3
)

for abi in "$@"; do
    build_abi "$abi" 3>&1
done
