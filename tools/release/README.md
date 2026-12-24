# Release Qualification & Distribution Verification

## 1. Local Unsigned Release Qualification (CI / Engineering)

Build optimized Release APKs (R8 minification + resource shrinking) without accessing production signing credentials:

```bash
export JAVA_HOME=/opt/android-studio/jbr
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleRelease \
  -Phybridnest.allowUnsignedRelease=true \
  --offline --rerun-tasks --no-build-cache --console=plain
```

Outputs under `app/build/outputs/apk/release/` are explicitly **unsigned** (`*-release-unsigned.apk`) and are **NOT installable or distributable**.

Verify all five unsigned outputs (manifest, permissions, Geo/flag assets, DEX JNI callbacks, 16 KB ELF layout, ABI-to-Universal parity, ZIP CRC, and `zipalign`):

```bash
export ANDROID_NDK="$HOME/Android/Sdk/ndk/26.3.11579264"
export BUILD_TOOLS="$HOME/Android/Sdk/build-tools/36.0.0"
apks=app/build/outputs/apk/release
python3 tools/release/verify_release.py \
  --mode unsigned-qualification \
  --ndk "$ANDROID_NDK" \
  --build-tools "$BUILD_TOOLS" \
  --expected-version-name 1.4 \
  --expected-version-code 5 \
  --universal "$apks/app-universal-release-unsigned.apk" \
  "$apks"/app-{arm64-v8a,armeabi-v7a,x86,x86_64}-release-unsigned.apk
```

## 2. Owner-Controlled Production Signing & Distribution Verification

1. Ensure `keystore.properties` (root directory, gitignored) specifies `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` for the owner's production release keystore.
   - Public v1.3 historical certificate SHA-256 (verified from GitHub Releases `v1.3`):
     `11e2b7456e6f4c3404e42521f1938846b1db91c1e5525d5c0d593dcce99b7c18`
   - Signing with this same key preserves in-place upgrade compatibility from v1.3.
2. Build signed Release APKs without `-Phybridnest.allowUnsignedRelease=true`:

```bash
export JAVA_HOME=/opt/android-studio/jbr
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleRelease --offline --console=plain
```

3. Verify the five signed Release APKs against the expected public certificate SHA-256 (never trusting the artifact's own certificate blindly, and rejecting any debug-signed output):

```bash
apks=app/build/outputs/apk/release
python3 tools/release/verify_release.py \
  --mode signed-distribution \
  --ndk "$ANDROID_NDK" \
  --build-tools "$BUILD_TOOLS" \
  --expected-version-name 1.4 \
  --expected-version-code 5 \
  --expected-cert-sha256 11e2b7456e6f4c3404e42521f1938846b1db91c1e5525d5c0d593dcce99b7c18 \
  --universal "$apks/app-universal-release.apk" \
  "$apks"/app-{arm64-v8a,armeabi-v7a,x86,x86_64}-release.apk
```

4. Generate `SHA256SUMS.txt` alongside the renamed GitHub Release assets before publishing.

## 3. Verifier & Signing Regression Tests

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tools/native -v
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tools/release -v
```
