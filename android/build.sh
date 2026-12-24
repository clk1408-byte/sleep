#!/bin/bash
# Builds SleepSounds.apk without Gradle. Needs Ubuntu packages:
#   aapt apksigner zipalign dalvik-exchange libandroid-23-java android-sdk-platform-23 openjdk
set -euo pipefail
cd "$(dirname "$0")"; unset JAVA_TOOL_OPTIONS
LIB=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}; B=$(mktemp -d); mkdir -p $B/{gen,cls,assets}
cp ../index.html $B/assets/
aapt package -f -m -J $B/gen -M AndroidManifest.xml -S res -A $B/assets -I "$LIB" -0 arsc -F $B/app.apk
javac -nowarn -source 8 -target 8 -bootclasspath "$LIB" -d $B/cls $(find src $B/gen -name '*.java') 2>&1 | grep -v '^warning\|^Note\|warnings$' || true
dalvik-exchange --dex --min-sdk-version=26 --output=$B/classes.dex $B/cls
(cd $B && unzip -qo app.apk AndroidManifest.xml && python3 "$OLDPWD/patch_manifest.py" AndroidManifest.xml && zip -q app.apk AndroidManifest.xml classes.dex)
zipalign -f 4 $B/app.apk $B/aligned.apk
# Throwaway sideload key. Keep it: a different key would not install over the existing app.
apksigner sign --ks sleep-sideload.p12 --ks-pass pass:sleep-sideload --out ../SleepSounds.apk $B/aligned.apk
rm -f ../SleepSounds.apk.idsig; apksigner verify --verbose ../SleepSounds.apk | head -5; ls -l ../SleepSounds.apk
