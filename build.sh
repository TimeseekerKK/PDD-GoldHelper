#!/bin/sh
# Build the LibXposed API 102 module without Gradle.
set -e
cd "$(dirname "$0")"
ANDROID_JAR=${ANDROID_JAR:-${ANDROID_HOME:?Set ANDROID_HOME or ANDROID_JAR}/platforms/android-35/android.jar}
AAPT_JAR=${AAPT_JAR:-$ANDROID_JAR}
: "${LIBXPOSED_JAR:?Set LIBXPOSED_JAR to the API 102 classes.jar}"
: "${D8:?Set D8 to the path of r8.jar or d8.jar}"
for file in "$ANDROID_JAR" "$AAPT_JAR" "$LIBXPOSED_JAR" "$D8"; do
  if [ ! -f "$file" ]; then
    echo "Missing build dependency: $file" >&2
    exit 1
  fi
done
debug_signing=false
if [ -n "${KEYSTORE:-}" ]; then
  [ -f "$KEYSTORE" ] || { echo "Missing keystore: $KEYSTORE" >&2; exit 1; }
  : "${KEY_ALIAS:?Set KEY_ALIAS}" "${STORE_PASSWORD:?Set STORE_PASSWORD}"
  KEY_PASSWORD=${KEY_PASSWORD:-$STORE_PASSWORD}
else
  if [ -n "${KEY_ALIAS:-}${STORE_PASSWORD:-}${KEY_PASSWORD:-}" ]; then
    echo "Set KEYSTORE for custom signing" >&2
    exit 1
  fi
  echo "Using local debug signing only" >&2
  debug_signing=true
  KEYSTORE=build/pddtask.keystore
  KEY_ALIAS=pddtask
  STORE_PASSWORD=android
  KEY_PASSWORD=$STORE_PASSWORD
fi
NAME=${1:-pdd-coin-task-v1.1.2}
rm -rf build/classes build/dex build/gen build/base.apk build/unsigned.apk build/aligned.apk build/classes.jar
mkdir -p build/classes build/dex build/gen
javac --release 17 -Xlint:-options -cp "$ANDROID_JAR:$LIBXPOSED_JAR" -d build/classes src/com/pdd/task/*.java
jar cf build/classes.jar -C build/classes .
java -cp "$D8" com.android.tools.r8.D8 --release --min-api 26 --lib "$AAPT_JAR" --lib "$LIBXPOSED_JAR" --output build/dex build/classes.jar
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$AAPT_JAR" -F build/base.apk
python3 - <<'PY'
import zipfile, os
base = zipfile.ZipFile('build/base.apk')
out = zipfile.ZipFile('build/unsigned.apk', 'w')
for item in base.infolist():
    out.writestr(item, base.read(item.filename))
out.write('build/dex/classes.dex', 'classes.dex', compress_type=zipfile.ZIP_STORED)
for root, dirs, files in os.walk('meta'):
    for f in files:
        p = os.path.join(root, f)
        out.write(p, os.path.relpath(p, 'meta'), compress_type=zipfile.ZIP_DEFLATED)
out.close()
PY
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
export STORE_PASSWORD KEY_PASSWORD
if [ "$debug_signing" = true ] && [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -storepass:env STORE_PASSWORD -keypass:env KEY_PASSWORD -dname "CN=PDDTask,O=Local,C=CN"
fi
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:STORE_PASSWORD --key-pass env:KEY_PASSWORD --out "build/$NAME.apk" build/aligned.apk
apksigner verify "build/$NAME.apk"
echo "built build/$NAME.apk"
