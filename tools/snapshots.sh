#!/usr/bin/env bash
# Regenerates docs/images/* from the example apps (headless, no terminal needed).
#   tools/snapshots.sh            # .svg + .txt (+ .png when resvg is available)
#   JSON_DIR=/tmp/x tools/snapshots.sh   # also writes <name>.json there
# Build the examples first: ./gradlew linkDebugExecutableMacosArm64
set -euo pipefail
cd "$(dirname "$0")/.."

OUT=docs/images
RESVG=${RESVG:-$(command -v resvg || true)}
case "$(uname -s)-$(uname -m)" in
  Darwin-arm64) TARGET=macosArm64 ;;
  Darwin-x86_64) TARGET=macosX64 ;;
  Linux-aarch64) TARGET=linuxArm64 ;;
  *) TARGET=linuxX64 ;;
esac

shot() {
  local name=$1; shift
  local bin="examples/$name/build/bin/$TARGET/debugExecutable/$name.kexe"
  [[ -x $bin ]] || { echo "missing $bin (run ./gradlew linkDebugExecutable for $TARGET)" >&2; exit 1; }
  for ext in svg txt; do "$bin" "--snapshot=$OUT/$name.$ext" "$@"; done
  if [[ -n ${JSON_DIR:-} ]]; then "$bin" "--snapshot=$JSON_DIR/$name.json" "$@"; fi
  if [[ -n $RESVG ]]; then "$RESVG" --zoom 2 "$OUT/$name.svg" "$OUT/$name.png" 2>/dev/null; fi
  echo "$name"
}

shot hello --size=60x12 --key=tab,enter --wait=500
shot dashboard --size=158x42 --wait=5000
shot gallery --size=120x36 --key=3 --wait=3000
shot deploy --size=120x36 --key=ctrl+s,right,enter --wait=13500
shot files --size=120x36 --key=down,down,down,down
