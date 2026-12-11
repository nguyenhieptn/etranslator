#!/bin/bash
# Tải ONNX Runtime 1.28.0 cho iOS (cùng bản với Android: ngưỡng của cổng ngôn ngữ chỉnh theo điểm của đúng bản này)
# vào .deps/onnxruntime.xcframework (gitignore). Nguồn: gói NuGet chính thức Microsoft.ML.OnnxRuntime trên nuget.org,
# có sẵn runtimes/ios/native/onnxruntime.xcframework.zip (framework TĨNH). Pod onnxruntime-c trỏ tới
# download.onnxruntime.ai nhưng 12/2026 trang đó lỗi chứng chỉ và trả 404, còn GitHub Releases không có bản iOS.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd)
OUT="$REPO/.deps/onnxruntime.xcframework"
VERSION=1.28.0
SHA256=769d1d3ea8ab6cd69f737c9dd4d4462aa4ad0ccfa106eaf506efc40d7bead5db
[ -d "$OUT/ios-arm64" ] && [ "${1:-}" != "-f" ] && exit 0
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
echo "== Tải ONNX Runtime $VERSION (NuGet, ~140 MB)"
curl -fsSL -o "$TMP/ort.nupkg" \
  "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$VERSION/microsoft.ml.onnxruntime.$VERSION.nupkg"
echo "$SHA256  $TMP/ort.nupkg" | shasum -a 256 -c - >/dev/null || { echo "Sai SHA-256 của gói ONNX Runtime"; exit 1; }
unzip -q "$TMP/ort.nupkg" runtimes/ios/native/onnxruntime.xcframework.zip -d "$TMP"
unzip -q "$TMP/runtimes/ios/native/onnxruntime.xcframework.zip" -d "$TMP/x"
rm -rf "$OUT" && mkdir -p "$REPO/.deps"
mv "$TMP/x/onnxruntime.xcframework" "$OUT"
rm -rf "$OUT/ios-arm64_x86_64-maccatalyst" # không dùng
echo "$OUT"
