#!/bin/bash
# Starts an Android with Google's services on a GitHub machine and waits until it can be used. usage: emulator.sh [api]
set -euo pipefail
image="system-images;android-${1:-34};google_apis;x86_64"; sdk=$ANDROID_HOME/cmdline-tools/latest/bin
export PATH=$ANDROID_HOME/platform-tools:$PATH; echo "$ANDROID_HOME/platform-tools" >> "${GITHUB_PATH:-/dev/null}"
# Otherwise the one tool writes the phone where the other does not look.
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p "$ANDROID_AVD_HOME"
log=${OUT:-/tmp}/phone.log
trap 'rc=$?; [ $rc = 0 ] || { echo "the emulator said:"; tail -40 "$log"; }' EXIT
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules >/dev/null
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
(yes || true) | "$sdk/sdkmanager" --install "$image" emulator platform-tools >/dev/null
echo no | "$sdk/avdmanager" create avd -f -n phone -k "$image" -d pixel_6 >/dev/null
# Sound stays on and gRPC is open: speech is injected into the microphone. An emulator that will not start so starts silent.
phone() { nohup "$ANDROID_HOME/emulator/emulator" -avd phone -no-window "$@" -grpc 8554 -no-boot-anim -no-snapshot -gpu swiftshader_indirect -camera-back none > "$log" 2>&1 & }
phone; sleep 15; kill -0 $! || { cat "$log"; phone -no-audio; sleep 8; kill -0 $!; }
timeout 240 adb wait-for-device
for _ in $(seq 200); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]
for what in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $what 0; done
adb shell getprop ro.build.fingerprint
