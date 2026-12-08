#!/bin/bash
# Build app thử iOS rồi cài và mở.
#   ./run.sh          -> iPhone đang cắm cáp (ký bằng Personal Team trong Xcode)
#   ./run.sh sim      -> Simulator
#   ./run.sh log      -> kéo Documents/probe.log từ iPhone về build/probe.log
#   ./run.sh key      -> chép API key đang có trong bộ nhớ tạm của Mac vào app (không in ra)
set -euo pipefail
DIR=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$DIR/.." && pwd)
MODE=${1:-device}
BUNDLE=app.etranslator.probe
JDK="$REPO/.toolchain/mac/jdk-17.0.21.1+2/Contents/Home"
[ -z "${JAVA_HOME:-}" ] && [ -d "$JDK" ] && export JAVA_HOME="$JDK"

# iPhone đã ghép đôi đầu tiên: "<id của devicectl> <UDID cho xcodebuild>"
device() {
  local f
  f=$(mktemp)
  xcrun devicectl list devices --json-output "$f" >/dev/null 2>&1
  python3 - "$f" <<'EOF'
import json, sys
for d in json.load(open(sys.argv[1]))["result"]["devices"]:
    hp, cp = d.get("hardwareProperties", {}), d.get("connectionProperties", {})
    if hp.get("platform") == "iOS" and hp.get("reality") == "physical" and cp.get("pairingState") == "paired":
        print(d["identifier"], hp.get("udid", ""))
        break
EOF
  rm -f "$f"
}

if [ "$MODE" = log ]; then
  read -r ID _ <<<"$(device)"
  [ -n "${ID:-}" ] || { echo "Không thấy iPhone đã ghép đôi"; exit 1; }
  xcrun devicectl device copy from --device "$ID" --domain-type appDataContainer --domain-identifier "$BUNDLE" \
    --source Documents/probe.log --destination "$DIR/build/probe.log" >/dev/null
  echo "$DIR/build/probe.log"
  exit 0
fi

if [ "$MODE" = key ]; then
  # Key đang nằm trong bộ nhớ tạm của Mac (Cmd+C) -> Documents/import-key.txt của app; app lưu vào Keychain rồi xóa file.
  read -r ID _ <<<"$(device)"
  [ -n "${ID:-}" ] || { echo "Không thấy iPhone đã ghép đôi"; exit 1; }
  TMP=$(mktemp)
  chmod 600 "$TMP"
  pbpaste | tr -d '[:space:]' > "$TMP"
  case "$(head -c 3 "$TMP")" in sk-) ;; *) rm -f "$TMP"; echo "Bộ nhớ tạm của Mac không có key dạng sk-…"; exit 1;; esac
  xcrun devicectl device copy to --device "$ID" --domain-type appDataContainer --domain-identifier "$BUNDLE" \
    --source "$TMP" --destination Documents/import-key.txt >/dev/null
  rm -f "$TMP"
  xcrun devicectl device process launch --device "$ID" --terminate-existing "$BUNDLE" >/dev/null
  echo "Đã chép key vào app và mở lại app (app tự lưu vào Keychain)"
  exit 0
fi

if [ "$MODE" = sim ]; then
  TASK=linkDebugFrameworkIosSimulatorArm64; SDK=iphonesimulator; DEST="generic/platform=iOS Simulator"
else
  read -r ID UDID <<<"$(device)"
  [ -n "${ID:-}" ] || { echo "Không thấy iPhone đã ghép đôi (cắm cáp, mở khóa, bật Developer Mode)"; exit 1; }
  TASK=linkDebugFrameworkIosArm64; SDK=iphoneos; DEST="id=$UDID"
fi

echo "== Kotlin framework ($TASK)"
"$REPO/gradlew" -q --console=plain -p "$DIR" "$TASK"
echo "== Xcode project"
(cd "$DIR" && xcodegen generate --quiet)
echo "== xcodebuild ($SDK)"
xcodebuild -project "$DIR/EXPandaProbe.xcodeproj" -scheme EXPandaProbe -configuration Debug -sdk "$SDK" \
  -destination "$DEST" -derivedDataPath "$DIR/build/xcode" -allowProvisioningUpdates \
  -allowProvisioningDeviceRegistration -quiet build
APP="$DIR/build/xcode/Build/Products/Debug-$SDK/EXPandaProbe.app"

if [ "$MODE" = sim ]; then
  SIM=$(xcrun simctl list devices available | grep -m1 -oE "iPhone[^(]*\(([0-9A-F-]{36})\)" | grep -oE "[0-9A-F-]{36}")
  xcrun simctl boot "$SIM" 2>/dev/null || true
  xcrun simctl install "$SIM" "$APP"
  xcrun simctl launch "$SIM" "$BUNDLE"
  echo "Đã mở trên Simulator $SIM"
else
  xcrun devicectl device install app --device "$ID" "$APP" >/dev/null
  xcrun devicectl device process launch --device "$ID" --terminate-existing "$BUNDLE" >/dev/null
  echo "Đã cài và mở trên iPhone"
fi
