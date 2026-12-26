#!/usr/bin/env bash
set -euo pipefail
mkdir -p android-evidence
adb shell getprop sys.boot_completed | tr -d '\r' | grep -qx 1
set +e
./gradlew :androidApp:connectedCiAndroidTest --console=plain 2>&1 | tee android-evidence/test.log
gradle_status=${PIPESTATUS[0]}
set -e
adb logcat -d -t 1000 > android-evidence/logcat.txt || true
adb pull /sdcard/Android/data/io.github.goumang.txtnote.ci/files/test-screenshots android-evidence/screenshots || true
if (( gradle_status != 0 )); then exit "$gradle_status"; fi
test -s android-evidence/screenshots/android-markdown-reading.png
test -s android-evidence/screenshots/android-markdown-editor.png
test -s android-evidence/screenshots/android-markdown-import.png
python3 - <<'PY'
import glob, xml.etree.ElementTree as ET
files = glob.glob("androidApp/build/outputs/androidTest-results/connected/**/*.xml", recursive=True)
assert files, "No instrumentation report"
cases = [case for f in files for case in ET.parse(f).getroot().iter("testcase")]
executed = [case for case in cases if case.find("skipped") is None and case.find("failure") is None and case.find("error") is None]
assert len({c.attrib.get("name", "") for c in executed}) >= 2, "Expected both real-device smoke tests"
assert all(c.find("failure") is None and c.find("error") is None and c.find("skipped") is None for c in cases)
print("Verified instrumented test report:", len(executed), "executed")
PY
