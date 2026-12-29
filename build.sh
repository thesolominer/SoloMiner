#!/bin/sh
# Builds SoloMiner.apk without Gradle. Needs: JDK, clang+lld, aapt, dalvik-exchange (dx), zipalign, apksigner,
# and an android.jar (API 33+) passed as $ANDROID_JAR.
set -e
cd "$(dirname "$0")"
: "${ANDROID_JAR:?set ANDROID_JAR to an android.jar}"
rm -rf build && mkdir -p build/gen build/obj
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$ANDROID_JAR"
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -d build/obj \
  src/app/solominer/*.java build/gen/app/solominer/R.java
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/obj
aapt package -f -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F build/unaligned.apk
# native ARM64 engine (optional at run time: the app falls back to Java if it cannot be used)
mkdir -p build/lib/arm64-v8a
clang --target=aarch64-linux-android26 -O3 -march=armv8-a+crypto -fPIC -ffreestanding -fno-stack-protector \
  -fno-unwind-tables -fno-asynchronous-unwind-tables -fvisibility=hidden -nostdlib -shared -fuse-ld=lld \
  -Wl,-soname,libsolominer.so -Wl,--hash-style=both -Wl,-z,max-page-size=16384 -Wl,--no-undefined \
  native/solominer.c -o build/lib/arm64-v8a/libsolominer.so
(cd build && aapt add unaligned.apk classes.dex lib/arm64-v8a/libsolominer.so >/dev/null)
zipalign -f 4 build/unaligned.apk build/aligned.apk
# the keystore password comes from the environment, never from this file: KEYSTORE_PASS=... sh build.sh
: "${KEYSTORE_PASS:?set KEYSTORE_PASS to the signing keystore password}"
[ -f signing.jks ] || keytool -genkeypair -keystore signing.jks -storepass:env KEYSTORE_PASS -keypass:env KEYSTORE_PASS \
  -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SoloMiner" >/dev/null 2>&1
apksigner sign --ks signing.jks --ks-pass env:KEYSTORE_PASS --out SoloMiner.apk build/aligned.apk
apksigner verify --verbose SoloMiner.apk | head -4
