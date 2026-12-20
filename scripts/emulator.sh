#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
AVD_HOME="${ANDROID_AVD_HOME:-${ANDROID_USER_HOME:-$HOME/.android}/avd}"
SYSIMG_REL="system-images/android-36.1/google_apis_playstore/x86_64"
EMULATOR="$ANDROID_SDK/emulator/emulator"
ADB="$ANDROID_SDK/platform-tools/adb"

export ANDROID_HOME="$ANDROID_SDK"
export ANDROID_SDK_ROOT="$ANDROID_SDK"

usage() {
  cat <<'EOF'
Usage: ./scripts/emulator.sh <command> [emulator-args...]

Commands:
  phone     Bootstrap (if needed) and launch the domex-phone AVD (1080x2400, 420dpi)
  tablet    Bootstrap (if needed) and launch the domex-tablet AVD (2560x1600, 320dpi)
  install   Build/install debug APK via Gradle and launch com.domex.bike/.MainActivity
  list      List available AVDs and connected ADB devices
  help      Show this help message
EOF
}

die() {
  echo "Error: $*" >&2
  exit 1
}

ensure_sdk_tool() {
  local tool_path="$1"
  [ -x "$tool_path" ] || die "Required Android SDK tool not found or not executable: $tool_path (ANDROID_SDK=$ANDROID_SDK)"
}

ensure_avd() {
  local name="$1"
  local display_name="$2"
  local width="$3"
  local height="$4"
  local density="$5"
  local orientation="$6"

  local sysimg_dir="$ANDROID_SDK/$SYSIMG_REL"
  [ -d "$sysimg_dir" ] || die "System image not found at $sysimg_dir"

  local avd_dir="$AVD_HOME/${name}.avd"
  local ini_file="$AVD_HOME/${name}.ini"
  local config_file="$avd_dir/config.ini"

  mkdir -p "$avd_dir"

  if [ ! -f "$ini_file" ]; then
    cat >"$ini_file" <<EOF
avd.ini.encoding=UTF-8
path=$avd_dir
path.rel=avd/${name}.avd
target=android-36.1
EOF
    echo "Created AVD descriptor: $ini_file"
  fi

  if [ ! -f "$config_file" ]; then
    cat >"$config_file" <<EOF
AvdId=$name
PlayStore.enabled=true
abi.type=x86_64
avd.ini.displayname=$display_name
avd.ini.encoding=UTF-8
disk.dataPartition.size=4096M
fastboot.forceColdBoot=no
hw.accelerometer=yes
hw.arc=false
hw.audioInput=no
hw.battery=yes
hw.camera.back=none
hw.camera.front=none
hw.cpu.arch=x86_64
hw.cpu.ncore=4
hw.dPad=no
hw.device.name=$name
hw.gps=yes
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.initialOrientation=$orientation
hw.keyboard=yes
hw.lcd.density=$density
hw.lcd.height=$height
hw.lcd.width=$width
hw.mainKeys=no
hw.ramSize=2048
hw.sdCard=yes
hw.sensors.orientation=yes
hw.sensors.proximity=yes
image.sysdir.1=${SYSIMG_REL}/
runtime.network.latency=none
runtime.network.speed=full
showDeviceFrame=no
tag.display=Google Play
tag.id=google_apis_playstore
vm.heapSize=256
EOF
    echo "Created AVD config: $config_file"
  fi
}

cmd_launch() {
  local profile="$1"
  shift

  ensure_sdk_tool "$EMULATOR"
  case "$profile" in
    phone)
      ensure_avd "domex-phone" "Domex Phone" 1080 2400 420 "Portrait"
      exec "$EMULATOR" -avd domex-phone -no-audio -no-boot-anim -gpu auto "$@"
      ;;
    tablet)
      ensure_avd "domex-tablet" "Domex Tablet" 2560 1600 320 "Landscape"
      exec "$EMULATOR" -avd domex-tablet -no-audio -no-boot-anim -gpu auto "$@"
      ;;
  esac
}

cmd_install() {
  ensure_sdk_tool "$ADB"

  if ! "$ADB" devices | awk 'NR > 1 && $2 == "device" { found = 1 } END { exit !found }'; then
    die "No online Android device or emulator detected. Start one first with: ./scripts/emulator.sh phone"
  fi

  local gradle_args=()
  if [ -z "${JAVA_HOME:-}" ] && ! command -v javac >/dev/null 2>&1; then
    if [ -x "/opt/android-studio/jbr/bin/javac" ]; then
      gradle_args+=("-Dorg.gradle.java.home=/opt/android-studio/jbr")
    else
      die "javac not found on PATH and JAVA_HOME is not set. Set JAVA_HOME to a JDK 17 installation."
    fi
  fi

  (cd "$REPO_ROOT" && ./gradlew "${gradle_args[@]}" installDebug)
  "$ADB" shell am start -W -n com.domex.bike/.MainActivity
}

cmd_list() {
  ensure_sdk_tool "$EMULATOR"
  ensure_sdk_tool "$ADB"

  echo "Android SDK: $ANDROID_SDK"
  echo "AVD directory: $AVD_HOME"
  echo ""
  echo "Available AVDs:"
  "$EMULATOR" -list-avds || true
  echo ""
  echo "Connected ADB devices:"
  "$ADB" devices || true
}

main() {
  local cmd="${1:-help}"
  case "$cmd" in
    phone|tablet)
      shift
      cmd_launch "$cmd" "$@"
      ;;
    install)
      shift
      cmd_install "$@"
      ;;
    list)
      shift
      cmd_list "$@"
      ;;
    help|-h|--help)
      usage
      ;;
    *)
      usage >&2
      die "Unknown command: $cmd"
      ;;
  esac
}

main "$@"
