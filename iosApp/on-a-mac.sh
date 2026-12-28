#!/bin/bash
# On a Mac of GitHub: builds the app, opens it in the iPhone simulator and uses it. What it saw is in $OUT.
# usage: on-a-mac.sh build | use
set -uo pipefail
cd "$(dirname "$0")/.."; OUT=${OUT:-/tmp/said/ios}; mkdir -p "$OUT"; t0=$(date +%s); red=0
part() { local n=$1; shift; if "$@" > "$OUT/$n.log" 2>&1; then echo "PASS $n $(( $(date +%s)-t0 )) s"; else red=1; echo "FAIL $n $(( $(date +%s)-t0 )) s"; grep -E '(^|[^a-z])e: |error:|Undefined|went wrong|FAILED|\*\* ' "$OUT/$n.log" | sort -u | head -20 | cut -c1-300; false; fi | tee -a "$OUT/result.txt"; [ "${PIPESTATUS[0]}" = 0 ] || red=1; }
end() { [ $red = 0 ] && find "$OUT" -name '*.log' -delete || for l in "$OUT"/*.log; do tail -c 60000 "$l" > "$l.x"; mv "$l.x" "$l"; done; exit $red; }
part framework ./gradlew --no-daemon -q :ui:linkDebugFrameworkIosSimulatorArm64; [ $red = 0 ] || end
part tools env HOMEBREW_NO_AUTO_UPDATE=1 brew install -q xcodegen
(cd iosApp && xcodegen generate -q) || { red=1; end; }
x() { xcodebuild -project iosApp/Savy.xcodeproj -scheme Savy -derivedDataPath build/xcode "$@"; }
if [ "${1:-use}" = build ]; then part app x build -destination "generic/platform=iOS Simulator" ARCHS=arm64; end; fi
phone=$(xcrun simctl list devices available -j | python3 -c 'import json,sys; d=[x for k,v in sorted(json.load(sys.stdin)["devices"].items()) if "iOS-" in k for x in v if x["name"].startswith("iPhone")]; print(d[-1]["udid"], d[-1]["name"])')
echo "$phone, $(xcodebuild -version | tr '\n' ' ')" | tee -a "$OUT/result.txt"; phone=${phone%% *}
defaults write com.apple.iphonesimulator ConnectHardwareKeyboard -bool false
part simulator xcrun simctl bootstatus "$phone" -b
part app x build-for-testing -destination "id=$phone"; [ $red = 0 ] || end
part use x test-without-building -destination "id=$phone" -test-timeouts-enabled YES -default-test-execution-time-allowance 240
end
