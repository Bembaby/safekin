#!/usr/bin/env bash
# Use a fresh Linux hosted runner, including a private AVD directory and a single test device.
set -euo pipefail
: "$ANDROID_HOME" "$RUNNER_TEMP"
if [[ "$GITHUB_ACTIONS" != true || "$RUNNER_OS" != Linux || "$SAFEKIN_RUNNER_ENVIRONMENT" != github-hosted ]]; then
  echo 'Run through the hosted Linux verification job.' >&2
  exit 1
fi

export ANDROID_AVD_HOME="$RUNNER_TEMP/safekin-avds"
mkdir -p "$ANDROID_AVD_HOME"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
adb start-server

# Linux announces a KVM change whenever a virtual machine starts or stops. udev then restores the
# device permissions, so a one-time grant is lost before the second emulator. Use a rule instead.
function allow_kvm() {
  echo "KERNEL==\"kvm\", OWNER=\"$(id -un)\", MODE=\"0660\"" |
    sudo -n tee /etc/udev/rules.d/99-safekin-kvm.rules > /dev/null
  sudo -n udevadm control --reload-rules
  sudo -n udevadm trigger --action=change --name-match=kvm
  sudo -n udevadm settle --timeout=20
  if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    ls -l /dev/kvm >&2
    echo 'The runner cannot use KVM.' >&2
    exit 1
  fi
}
allow_kvm

function install_apk() {
  adb -s "$serial" install -t "$1"
}

function check_suite() {
  local log app minimum found
  app="$1"
  minimum="$2"
  log="$RUNNER_TEMP/$device-$app.results"
  timeout 5m adb -s "$serial" shell am instrument -w -r \
    "$app.test/androidx.test.runner.AndroidJUnitRunner" > "$log"
  found="$(sed -nE 's/.*OK \(([0-9]+) tests?\).*/\1/p' "$log")"
  if ! grep -q 'INSTRUMENTATION_CODE: -1' "$log" ||
     grep -Eq 'INSTRUMENTATION_STATUS_CODE: -[1-4]|INSTRUMENTATION_(FAILED|ABORTED)|FAILURES!!!' "$log" ||
     [[ ! "$found" =~ ^[0-9]+$ ]] || (( found < minimum )); then
    echo "Missing, skipped or failed instrumentation in $app on $device." >&2
    exit 1
  fi
  echo "$device $app passed $found tests."
}

function stop_device() {
  if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
    timeout 20s adb -s "$serial" emu kill >/dev/null 2>&1 || kill "$pid" || true
    # The console can accept the request without closing a stuck guest.
    timeout 30s tail --pid="$pid" -f /dev/null || kill -9 "$pid" 2>/dev/null || true
    wait "$pid" || true
  fi
  pid=''
}

function wait_for_boot() {
  local deadline=$((SECONDS + 300))
  while ((SECONDS < deadline)); do
    kill -0 "$pid" 2>/dev/null || return 1
    # The guest can finish booting while adb still lists it as offline.
    if [[ "$(timeout 10s adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
      return 0
    fi
    sleep 2
  done
  return 1
}

function start_device() {
  device="$1"
  serial="emulator-$2"
  echo no | avdmanager create avd --name "$device" --package "$3" --device "$4"
  echo "Starting $device."
  emulator -avd "$device" -port "$2" -no-window -gpu software -no-snapshot -no-audio \
    -no-boot-anim -no-metrics -accel on -cores 2 -memory 2048 > "$RUNNER_TEMP/$device.log" 2>&1 &
  pid="$!"
  if ! wait_for_boot; then
    echo "$device did not become ready. Device list and emulator log follow." >&2
    timeout 10s adb devices >&2 || true
    ls -l /dev/kvm >&2
    tail -n 60 "$RUNNER_TEMP/$device.log" >&2
    exit 1
  fi
  adb -s "$serial" shell svc power stayon true
  adb -s "$serial" shell input keyevent KEYCODE_WAKEUP
  adb -s "$serial" shell wm dismiss-keyguard
}

pid=''
trap stop_device EXIT
start_device SafeKinCheckPhone 5572 'system-images;android-36;google_apis;x86_64' pixel_6
install_apk android/core/database/build/outputs/apk/androidTest/debug/database-debug-androidTest.apk
check_suite dev.safekin.database 12
install_apk android/core/data/build/outputs/apk/androidTest/debug/data-debug-androidTest.apk
check_suite dev.safekin.data 16
install_apk android/core/security/build/outputs/apk/androidTest/debug/security-debug-androidTest.apk
check_suite dev.safekin.security 3
install_apk android/core/link/build/outputs/apk/androidTest/debug/link-debug-androidTest.apk
check_suite dev.safekin.link 2
install_apk android/phone/build/outputs/apk/lab/debug/phone-lab-debug.apk
install_apk android/phone/build/outputs/apk/androidTest/lab/debug/phone-lab-debug-androidTest.apk
check_suite dev.safekin.trial 10
install_apk android/phone/build/outputs/apk/device/debug/phone-device-debug.apk
install_apk android/phone/build/outputs/apk/androidTest/device/debug/phone-device-debug-androidTest.apk
check_suite dev.safekin.local 1
install_apk android/phone/build/outputs/apk/paired/debug/phone-paired-debug.apk
install_apk android/phone/build/outputs/apk/androidTest/paired/debug/phone-paired-debug-androidTest.apk
check_suite dev.safekin.local.paircheck 4
install_apk android/publisher/build/outputs/apk/debug/publisher-debug.apk
install_apk android/publisher/build/outputs/apk/androidTest/debug/publisher-debug-androidTest.apk
check_suite dev.safekin.publisher 10
install_apk android/publisher/build/outputs/apk/health/publisher-health.apk
install_apk android/publisher/build/outputs/apk/androidTest/health/publisher-health-androidTest.apk
check_suite dev.safekin.publisher.health 16
stop_device
start_device SafeKinCheckWear 5574 'system-images;android-36;android-wear-signed;x86_64' wearos_large_round
adb -s "$serial" emu power ac off
install_apk android/wear/build/outputs/apk/debug/wear-debug.apk
install_apk android/wear/build/outputs/apk/androidTest/debug/wear-debug-androidTest.apk
check_suite dev.safekin.trial 10
