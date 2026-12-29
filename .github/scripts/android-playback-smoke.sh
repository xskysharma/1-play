#!/usr/bin/env bash
# Runs on a fresh CI emulator only. No production signer or external media is used.
set -euo pipefail
mode=${1:?prepare or exercise}
device=${2:?phone or tv}
case "$device" in
  phone) task=Phone; package=app.bbmtube.player ;;
  tv) task=Tv; package=app.bbmtube.tv ;;
  *) echo "Unknown device flavor" >&2; exit 2 ;;
esac
: "${RUNNER_TEMP:?GitHub runner temp is required}"
work="$RUNNER_TEMP/oneplay-smoke-$device"
if [[ "$mode" == prepare ]]; then
  mkdir -p "$work"
  # This release-mode build explicitly bypasses the production signing config.
  bash gradlew --no-daemon --max-workers=2 -Pabi=x86_64 -PunsignedForOfflineSigning ":app:assemble${task}Release"
  tools="${ANDROID_HOME:?}/build-tools/37.0.0"
  unsigned="app/build/outputs/apk/$device/release/app-$device-release-unsigned.apk"
  test -s "$unsigned"
  "$tools/zipalign" -P 16 -f 4 "$unsigned" "$work/aligned.apk"
  # Disposable key is generated inside the runner, never uploaded or reused.
  keytool -genkeypair -keystore "$work/smoke.jks" -storepass smoke-only -keypass smoke-only \
    -alias smoke -keyalg RSA -keysize 2048 -validity 1 -dname 'CN=Disposable smoke test'
  "$tools/apksigner" sign --ks "$work/smoke.jks" --ks-pass pass:smoke-only --key-pass pass:smoke-only \
    --ks-key-alias smoke --out "$work/test.apk" "$work/aligned.apk"
  rm -f "$work/smoke.jks" "$work/aligned.apk"
  "$tools/apksigner" verify "$work/test.apk"
  "$tools/zipalign" -c -P 16 4 "$work/test.apk"
  "$tools/aapt" dump badging "$work/test.apk" > "$work/badging.txt"
  grep -F "package: name='$package'" "$work/badging.txt"
  grep -F "'x86_64'" "$work/badging.txt"
  ! grep -q application-debuggable "$work/badging.txt"
  python3 .github/scripts/check-release-dex.py "$work/test.apk"
  exit 0
fi
[[ "$mode" == exercise ]]
expected_sdk=${3:?Expected Android API level}
[[ "$expected_sdk" =~ ^[0-9]+$ ]]
: "${ANDROID_SERIAL:?Emulator action must supply an emulator serial}"
[[ "$ANDROID_SERIAL" == emulator-* ]]
cd "$(git rev-parse --show-toplevel)"
checker=.github/scripts/check-playback-ui.py
actual_sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$actual_sdk" == "$expected_sdk" ]] || { echo "Expected API $expected_sdk, got $actual_sdk" >&2; exit 1; }
echo "Emulator API $actual_sdk, Android $(adb shell getprop ro.build.version.release | tr -d '\r')"
pid_of() { adb shell pidof "$package" | tr -d '\r' | xargs; }
assert_pid() {
  local seen
  seen=$(pid_of) || true
  if [[ "$seen" != "$pid" ]]; then echo "App process changed (expected $pid, saw $seen)" >&2; return 1; fi
}
assert_no_crash() {
  local crashlog="$work/crash.txt" events="$work/events.txt"
  adb logcat -b crash -d -v brief > "$crashlog"
  adb logcat -b events -d -v brief > "$events"
  # A fresh emulator has no user data. Filter the events to this app.
  if adb logcat -d --pid="$pid" -v brief | grep -Ei 'java\.lang\.VerifyError|Verifier rejected class' > "$work/verifier.txt"; then
    cat "$work/verifier.txt" >&2; return 1
  fi
  if grep -Fq "$package" "$crashlog" || grep -E 'am_crash|am_anr' "$events" | grep -Fq "$package"; then
    echo "App crash/ANR recorded" >&2; return 1
  fi
}
diagnostics() {
  local code=$?
  trap - EXIT
  if (( code != 0 )); then
    echo 'Smoke route failed; emulator diagnostics follow.' >&2
    adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' || true
    adb logcat -b crash -d -v threadtime | tail -n 150 || true
    adb logcat -b events -d -v brief | grep -E 'am_crash|am_anr|am_proc_died' | tail -n 100 || true
    if [[ -s "$work/ui.xml" ]]; then python3 "$checker" "$work/ui.xml" "$package" "$device" labels || true; fi
  fi
  exit "$code"
}
trap diagnostics EXIT
adb install -r "$work/test.apk"
# On the disposable phone emulator only, grant the app's known first-player
# notification permission. Do not grant all permissions or change real devices.
if [[ "$device" == phone && "$actual_sdk" -ge 33 ]]; then
  adb shell pm grant "$package" android.permission.POST_NOTIFICATIONS
  adb shell dumpsys package "$package" | grep -F 'android.permission.POST_NOTIFICATIONS: granted=true'
fi
# Keep this a missing-media route smoke: isolate the app BEFORE starting it.
# Fail closed rather than following a synthetic ID to any real remote video.
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
assert_tv_network_denied() {
  [[ "$device" == tv ]] || return 0
  # Android 16's ConnectivityService queries confirm BOTH the active BPF
  # OEM deny chain and the package's explicit deny rule, not just set-command success.
  timeout 10 adb shell cmd connectivity get-chain3-enabled | tr -d '\r' | grep -qx 'chain:enabled'
  timeout 10 adb shell cmd connectivity get-package-networking-enabled "$package" | tr -d '\r' | grep -Fxq "$package:deny"
}
if [[ "$device" == phone ]]; then
  adb shell svc data disable
  sleep 3
  for _ in $(seq 1 20); do
    timeout 10 adb shell dumpsys connectivity | tr -d '\r' > "$work/connectivity.txt"
    if grep -Eiq 'Active default network: (none|null)[[:space:]]*$' "$work/connectivity.txt"; then break; fi
    sleep 1
  done
  if ! grep -Eiq 'Active default network: (none|null)[[:space:]]*$' "$work/connectivity.txt"; then
    echo 'Could not verify emulator has no active network; refusing to open synthetic media URI' >&2
    grep -Ei 'Active default network|TRANSPORT_ETHERNET|Transports:.*ETHERNET' "$work/connectivity.txt" | head -n 30 || true
    timeout 10 adb shell ip -o link show || true
    timeout 10 adb shell ip route show || true
    exit 1
  fi
else
  # Android TV production images cannot adb root and airplane mode does not
  # disable Ethernet. Use Android's system-enforced UID firewall, available to
  # adb shell with NETWORK_SETTINGS, on this disposable emulator only:
  # Android 16 AOSP ConnectivityService, ShellCmd and setPackageFirewallRule:
  # https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/android16-release/service/src/com/android/server/ConnectivityService.java
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
  timeout 10 adb shell cmd connectivity set-package-networking-enabled false "$package"
  timeout 10 adb shell cmd connectivity set-chain3-enabled true
  if ! assert_tv_network_denied; then
    echo 'Could not verify TV package UID firewall; refusing to open synthetic media URI' >&2
    timeout 10 adb shell cmd connectivity help || true
    exit 1
  fi
  timeout 10 adb shell dumpsys connectivity | tr -d '\r' > "$work/connectivity.txt"
  echo "TV application networking denied by Android UID firewall; device Ethernet may remain connected"
fi
adb shell settings get global airplane_mode_on | tr -d '\r' | grep -qx 1
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb logcat -c -b all
# Ask ART to verify DEX before entry, then still exercise the actual player.
# A successful pre-verification alone is not a substitute for runtime linkage.
adb shell cmd package compile -m verify -f "$package" | tr -d '\r' | tee "$work/compile.txt"
grep -Eiq '^Success([ :]|$)' "$work/compile.txt"
assert_tv_network_denied
adb shell am start -W -n "$package/com.streamtube.app.MainActivity" -a android.intent.action.VIEW -d 'https://youtu.be/00000000000'
for _ in $(seq 1 20); do pid=$(pid_of) || true; [[ "$pid" =~ ^[0-9]+$ ]] && break; sleep 1; done
[[ "$pid" =~ ^[0-9]+$ ]]
wait_route() {
  local requirement=$1 deadline=$((SECONDS + 100))
  while (( SECONDS < deadline )); do
    assert_pid; assert_no_crash
    # UIAutomator can transiently fail while Compose is drawing; stale dumps never count.
    rm -f "$work/ui.xml"
    adb shell rm -f /sdcard/oneplay-smoke.xml
    if timeout 15 adb shell uiautomator dump /sdcard/oneplay-smoke.xml >/dev/null 2>&1 && adb pull /sdcard/oneplay-smoke.xml "$work/ui.xml" >/dev/null 2>&1; then
      if python3 "$checker" "$work/ui.xml" "$package" "$device" "$requirement"; then return 0; fi
    fi
    sleep 1
  done
  echo "Required player UI ($requirement) never appeared" >&2; return 1
}
wait_route player
wait_route recovery
# Back should be safely handled by the player. Reopen with a distinct synthetic ID,
# and insist the same process reaches the player and its offline recovery UI again.
adb shell input keyevent KEYCODE_BACK
sleep 2
assert_pid; assert_no_crash
# A neutral in-app screen between opens rules out passing on a stale first player.
# TV may keep the player minimized; Home is the existing safe route.
assert_tv_network_denied
adb shell am start -W -n "$package/com.streamtube.app.MainActivity" -a android.intent.action.VIEW -d 'streamtube://open/home'
wait_route away
assert_tv_network_denied
adb shell am start -W -n "$package/com.streamtube.app.MainActivity" -a android.intent.action.VIEW -d 'https://youtu.be/00000000004'
wait_route player
wait_route recovery
sleep 3
assert_tv_network_denied
assert_pid; assert_no_crash
echo "PASS: $device API $actual_sdk non-minified release-mode app entered player and missing-media recovery twice in process $pid; no real media playback claimed."
