#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
node tests/portal-config.test.mjs
mkdir -p build/tests
jar=build/tests/android-json.jar
if [[ ! -f "$jar" ]]; then
  curl -fsSL https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar -o "$jar"
fi
echo "dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79  $jar" | sha256sum -c
javac --release 11 -encoding UTF-8 -d build/tests -cp "$jar" android/app/src/main/java/eg/suplus/admin/{Records,BrowserLogin,AdminSession,PinCode,PortalData,PortalFlow,ReadPlan}.java tests/*.java
if [[ -n "${SU_ADMIN_PIN:-}" ]]; then
  java scripts/GeneratePin.java build/tests/unlock.bin
  java -cp build/tests eg.suplus.admin.PinCodeTest build/tests/unlock.bin
fi
java -cp "build/tests:$jar" eg.suplus.admin.BrowserLoginTest
java -cp "build/tests:$jar" eg.suplus.admin.RecordsTest "$@"
java -cp "build/tests:$jar" eg.suplus.admin.PortalFlowTest
