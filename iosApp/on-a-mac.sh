#!/bin/bash
# On a Mac of GitHub: builds the app, opens it in the iPhone simulator and uses it. What it saw is in $OUT.
# usage: on-a-mac.sh build | use | clean      `use` needs CRM_DEMO_LINK, the way into the demo: a secret, in nothing that leaves the machine.
set -uo pipefail
cd "$(dirname "$0")/.."; OUT=${OUT:-/tmp/said}; mkdir -p "$OUT"; t0=$(date +%s); red=0
part() { local n=$1; shift; if "$@" > "$OUT/$n.log" 2>&1; then echo "PASS $n $(( $(date +%s)-t0 )) s"; else red=1; echo "FAIL $n $(( $(date +%s)-t0 )) s"; grep -E '(^|[^a-z])e: |error:|Undefined|went wrong|FAILED|\*\* ' "$OUT/$n.log" | sort -u | head -20 | cut -c1-300; false; fi | tee -a "$OUT/result.txt"; [ "${PIPESTATUS[0]}" = 0 ] || red=1; }
clean() { python3 -c 'import glob,sys; sys.path.insert(0,"tools/e2e"); from other import clean
for f in glob.glob(sys.argv[1]+"/*.log")+glob.glob(sys.argv[1]+"/*.txt"): said=open(f,errors="replace").read(); open(f,"w").write(clean(said))' "$OUT"; }
[ "${1:-use}" != clean ] || { clean; exit; }
end() { clean || rm -f "$OUT"/*.log; [ $red = 0 ] && find "$OUT" -name '*.log' -delete || for l in "$OUT"/*.log; do tail -c 60000 "$l" > "$l.x"; mv "$l.x" "$l"; done; exit $red; }
part framework ./gradlew --no-daemon -q :ui:linkDebugFrameworkIosSimulatorArm64; [ $red = 0 ] || end
part tools env HOMEBREW_NO_AUTO_UPDATE=1 brew install -q xcodegen
(cd iosApp && xcodegen generate -q) || { red=1; end; }
x() { xcodebuild -project iosApp/Savy.xcodeproj -scheme Savy -derivedDataPath build/xcode "$@"; }
enter() {
  [[ "${CRM_DEMO_LINK:-}" == https://demo-cs.savy.im/* ]] || { echo "error: CRM_DEMO_LINK is not there"; return 1; }
  # A phone just started opens nothing for a while.
  local n=0; until xcrun simctl openurl "$phone" "$CRM_DEMO_LINK" > /dev/null 2>&1; do n=$((n+1)); [ $n -lt 12 ] || { echo "error: the demo was not opened"; return 1; }; sleep 10; done; echo "opened after $n refusals"
  # The keyboard's own welcome would take the first letters.
  for d in com.apple.keyboard.preferences com.apple.Preferences; do xcrun simctl spawn "$phone" defaults write $d DidShowContinuousPathIntroduction -bool true; done; sleep 20
}
if [ "${1:-use}" = build ]; then part app x build -destination "generic/platform=iOS Simulator" ARCHS=arm64; end; fi
phone=$(xcrun simctl list devices available -j | python3 -c 'import json,sys; d=[x for k,v in sorted(json.load(sys.stdin)["devices"].items()) if "iOS-" in k for x in v if x["name"].startswith("iPhone")]; print(d[-1]["udid"], d[-1]["name"])')
echo "$phone, $(xcodebuild -version | tr '\n' ' ')" | tee -a "$OUT/result.txt"; phone=${phone%% *}
defaults write com.apple.iphonesimulator ConnectHardwareKeyboard -bool false
part simulator xcrun simctl bootstatus "$phone" -b
part app x build-for-testing -destination "id=$phone"; [ $red = 0 ] || end
# Safari is let into the demo once; the window the app signs in with has Safari's cookies. No picture is taken of it.
part demo enter; [ $red = 0 ] || end
part use x test-without-building -destination "id=$phone" -test-timeouts-enabled YES -default-test-execution-time-allowance 420
grep -aE "Test Case .*(passed|failed)|error: -" "$OUT/use.log" | cut -c1-300 >> "$OUT/result.txt"
end
