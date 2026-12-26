#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$HOME/AppData/Local/Android/Sdk}"
tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-36/android.jar"
export JAVA_HOME="${ANDROID_JAVA_HOME:-/c/Program Files/Android/Android Studio/jbr}"
export PATH="$JAVA_HOME/bin:$PATH"
keys="$(cygpath -m "$HOME")/.phone-agent-keys"
if [ ! -f "$keys/prototype.jks" ]; then
  mkdir -p "$keys"
  (umask 077; openssl rand -hex 24 > "$keys/prototype.password")
  keytool -genkeypair -keystore "$keys/prototype.jks" -storepass:file "$keys/prototype.password" -alias prototype \
    -keyalg EC -groupname secp256r1 -validity 3650 -dname "CN=phone-agent prototype" 2>/dev/null
fi
rm -rf build
mkdir -p build/classes build/dex build/generated build/package
"$tools/aapt2.exe" compile --dir res -o build/resources.zip
"$tools/aapt2.exe" link ${DEBUG:+--debug-mode} -I "$platform" --manifest AndroidManifest.xml --java build/generated -o build/base.apk build/resources.zip
javac --release 17 -Xlint:all,-options,-serial -cp "$platform" -d build/classes $(find src build/generated -name '*.java')
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 34 --lib "$platform" --output build/dex $(find build/classes -name '*.class')
cp -r lib assets build/dex/classes.dex build/package/
(cd build/package && jar uf ../base.apk classes.dex lib assets)
"$tools/zipalign.exe" -f 4 build/base.apk build/aligned.apk
java -jar "$tools/lib/apksigner.jar" sign --ks "$keys/prototype.jks" --ks-pass "file:$keys/prototype.password" --out build/phone-agent.apk build/aligned.apk
java -jar "$tools/lib/apksigner.jar" verify build/phone-agent.apk
ls -l build/phone-agent.apk
