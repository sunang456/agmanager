#!/bin/bash
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
BUILD_TOOLS_VERSION="${BUILD_TOOLS_VERSION:-34.0.0}"
BT="$SDK/build-tools/$BUILD_TOOLS_VERSION"
PLAT="$SDK/platforms/android-34/android.jar"
JDK="${JAVA_HOME:-$HOME/jdk17}"

cd "$ROOT"

if [ ! -x "$BT/aapt2" ] || [ ! -f "$PLAT" ] || [ ! -x "$JDK/bin/javac" ]; then
  echo "缺少构建工具：请设置 ANDROID_HOME（需 build-tools/$BUILD_TOOLS_VERSION、platforms/android-34）与 JAVA_HOME（JDK 17）" >&2
  exit 1
fi

VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
[ -n "$VERSION" ] || VERSION="1.9.12"
OUT_APK="$ROOT/build/agmanager-v$VERSION.apk"

rm -rf build/compiled build/gen build/classes build/dex build/proto.apk build/base.apk build/aligned.apk build/unsigned.apk
mkdir -p build/compiled build/gen build/classes build/dex build/native

echo "== unpack LibVLC native libs"
unzip -q -o libs/libvlc-all-3.7.8.aar 'jni/arm64-v8a/*' 'jni/armeabi-v7a/*' 'jni/x86_64/*' -d build/native

echo "== aapt2 compile"
"$BT/aapt2" compile --dir res -o build/compiled/res.zip

echo "== aapt2 link"
"$BT/aapt2" link -o build/proto.apk -I "$PLAT" --manifest AndroidManifest.xml --java build/gen --min-sdk-version 26 --target-sdk-version 34 build/compiled/res.zip

echo "== javac"
CP=$(ls libs/*.jar | tr '\n' ':')
"$JDK/bin/javac" -source 8 -target 8 -encoding UTF-8 -nowarn -bootclasspath "$PLAT" -cp "$CP" -d build/classes $(find src build/gen -name '*.java') 2> build/javac.log || { grep -v 'bootstrap class path\|source value 8\|target value 8\|warning' build/javac.log | head -60; echo "JAVAC FAILED"; exit 1; }
echo "javac ok"

echo "== d8"
D8JAR="$ROOT/tools/r8-9.6.3.jar"
if [ ! -f "$D8JAR" ]; then D8JAR="$BT/lib/d8.jar"; fi
"$JDK/bin/java" -Xmx2g -cp "$D8JAR" com.android.tools.r8.D8 --min-api 26 --lib "$PLAT" --output build/dex $(find build/classes -name '*.class') libs/*.jar

echo "== package"
ROOT="$ROOT" python3 - <<'PY'
import zipfile, os
root = os.environ['ROOT']
base = os.path.join(root, 'build/proto.apk')
out = os.path.join(root, 'build/unsigned.apk')
zin = zipfile.ZipFile(base, 'r')
zout = zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED)
for item in zin.infolist():
    data = zin.read(item.filename)
    if item.filename.startswith('META-INF/') and (item.filename.endswith('.SF') or item.filename.endswith('.RSA') or item.filename.endswith('.MF')):
        continue
    zout.writestr(item, data)
dexdir = os.path.join(root, 'build/dex')
for f in sorted(os.listdir(dexdir)):
    if f.endswith('.dex'):
        zout.write(os.path.join(dexdir, f), f, zipfile.ZIP_DEFLATED)
natdir = os.path.join(root, 'build/native/jni')
for abi in ['arm64-v8a', 'armeabi-v7a', 'x86_64']:
    d = os.path.join(natdir, abi)
    if not os.path.isdir(d):
        continue
    for f in sorted(os.listdir(d)):
        if f.endswith('.so'):
            zout.write(os.path.join(d, f), 'lib/%s/%s' % (abi, f), zipfile.ZIP_DEFLATED)
zout.close()
zin.close()
print('packaged', os.path.getsize(out))
PY

echo "== zipalign"
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

echo "== sign"
KS="${KEYSTORE:-$ROOT/agmanager.keystore}"
KEY_ALIAS="${KEY_ALIAS:-agmanager}"
KEYSTORE_PASS="${KEYSTORE_PASS:-123456}"
KEY_PASS="${KEY_PASS:-123456}"
if [ ! -f "$KS" ]; then
  echo "未找到 keystore，生成用于本地测试的自签名密钥：$KS"
  "$JDK/bin/keytool" -genkeypair -keystore "$KS" -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -storepass "$KEYSTORE_PASS" -keypass "$KEY_PASS" -dname "CN=AG Manager, O=AG, C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KEYSTORE_PASS" --key-pass "pass:$KEY_PASS" --ks-key-alias "$KEY_ALIAS" --out "$OUT_APK" build/aligned.apk
"$BT/apksigner" verify --print-certs "$OUT_APK" | head -5
ls -la "$OUT_APK"