#!/bin/bash
set -e
ROOT=/home/user/Doubao/chats/38460887727548418/cxfilemanager
BT=$HOME/android-sdk/build-tools/34.0.0
PLAT=$HOME/android-sdk/platforms/android-34/android.jar
JDK=$HOME/jdk17
cd "$ROOT"
rm -rf build/compiled build/gen build/classes build/dex build/proto.apk build/base.apk build/aligned.apk build/unsigned.apk
mkdir -p build/compiled build/gen build/classes build/dex build/native
echo "== unpack LibVLC native libs"
unzip -q -o libs/libvlc-all-3.7.8.aar 'jni/arm64-v8a/*' 'jni/armeabi-v7a/*' 'jni/x86_64/*' -d build/native

echo "== aapt2 compile"
$BT/aapt2 compile --dir res -o build/compiled/res.zip

echo "== aapt2 link"
$BT/aapt2 link -o build/proto.apk -I "$PLAT" --manifest AndroidManifest.xml --java build/gen --min-sdk-version 26 --target-sdk-version 34 build/compiled/res.zip

echo "== javac"
CP=$(ls libs/*.jar | tr '\n' ':')
$JDK/bin/javac -source 8 -target 8 -encoding UTF-8 -nowarn -bootclasspath "$PLAT" -cp "$CP" -d build/classes $(find src build/gen -name '*.java') 2> build/javac.log || { grep -v 'bootstrap class path\|source value 8\|target value 8\|warning' build/javac.log | head -60; echo "JAVAC FAILED"; exit 1; }
echo "javac ok"

echo "== d8"
D8JAR="$ROOT/tools/r8-9.6.3.jar"
if [ ! -f "$D8JAR" ]; then D8JAR="$BT/lib/d8.jar"; fi
$JDK/bin/java -Xmx2g -cp "$D8JAR" com.android.tools.r8.D8 --min-api 26 --lib "$PLAT" --output build/dex $(find build/classes -name '*.class') libs/*.jar

echo "== package"
python3 - <<'EOF'
import zipfile, os, shutil
root='/home/user/Doubao/chats/38460887727548418/cxfilemanager'
base=os.path.join(root,'build/proto.apk')
out=os.path.join(root,'build/unsigned.apk')
zin=zipfile.ZipFile(base,'r')
zout=zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED)
for item in zin.infolist():
    data=zin.read(item.filename)
    if item.filename.startswith('META-INF/') and (item.filename.endswith('.SF') or item.filename.endswith('.RSA') or item.filename.endswith('.MF')):
        continue
    zout.writestr(item, data)
dexdir=os.path.join(root,'build/dex')
for f in sorted(os.listdir(dexdir)):
    if f.endswith('.dex'):
        zout.write(os.path.join(dexdir,f), f, zipfile.ZIP_DEFLATED)
natdir=os.path.join(root,'build/native/jni')
for abi in ['arm64-v8a','armeabi-v7a','x86_64']:
    d=os.path.join(natdir,abi)
    if not os.path.isdir(d):
        continue
    for f in sorted(os.listdir(d)):
        if f.endswith('.so'):
            zout.write(os.path.join(d,f), 'lib/%s/%s' % (abi,f), zipfile.ZIP_DEFLATED)
zout.close(); zin.close()
print('packaged', os.path.getsize(out))
EOF

echo "== zipalign"
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk

echo "== sign"
KS=$ROOT/cxfilemanager.keystore
if [ ! -f "$KS" ]; then
  $JDK/bin/keytool -genkeypair -keystore "$KS" -alias cx -keyalg RSA -keysize 2048 -validity 10000 -storepass 123456 -keypass 123456 -dname "CN=CX File Manager, O=CX, C=CN" >/dev/null 2>&1
fi
$BT/apksigner sign --ks "$KS" --ks-pass pass:123456 --key-pass pass:123456 --ks-key-alias cx --out build/agmanager-v1.9.40.apk build/aligned.apk
$BT/apksigner verify --print-certs build/agmanager-v1.9.40.apk | head -5
ls -la build/agmanager-v1.9.40.apk