#!/usr/bin/env bash
# Build Kotlin/JS shared and stage CommonJS bundles for WeChat mini program.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/miniprogram/packageApp/libs/shared"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
GRADLE="${GRADLE:-$ROOT/gradlew}"
TERSER_VERSION="${TERSER_VERSION:-5.44.0}"

cd "$ROOT"
"$GRADLE" :shared:jsNodeDevelopmentLibraryDistribution

mkdir -p "$OUT"
# Remove only top-level JS chunks; keep vendored @js-joda/ directory intact.
rm -f "$OUT"/*.js
trap 'rm -f "$OUT"/*.tmp' EXIT

SRC="$ROOT/shared/build/dist/js/developmentLibrary/NumberOurDays-shared.js"
if [ ! -f "$SRC" ]; then
  SRC="$(find "$ROOT/shared/build" -type f -name 'NumberOurDays-shared.js' | head -1)"
fi
if [ -z "$SRC" ] || [ ! -f "$SRC" ]; then
  echo "NumberOurDays-shared.js not found" >&2
  exit 1
fi
cp -f "$SRC" "$OUT/NumberOurDays-shared.js"
DIR="$(dirname "$SRC")"
find "$DIR" -maxdepth 1 -type f -name '*.js' -exec cp -f {} "$OUT/" \;

# WeChat resolves require('@js-joda/core') as ./@js-joda/core.js (already commit-tracked).
mkdir -p "$OUT/@js-joda"
if [ ! -f "$OUT/@js-joda/core.js" ]; then
  JS_JODA_SRC="$(find "$ROOT/build/js" -type f -name 'js-joda.js' 2>/dev/null | head -1 || true)"
  if [ -n "$JS_JODA_SRC" ] && [ -f "$JS_JODA_SRC" ]; then
    cp -f "$JS_JODA_SRC" "$OUT/@js-joda/core.js"
  else
    echo "Missing @js-joda/core.js shim; restore commit-tracked $OUT/@js-joda/core.js" >&2
    exit 1
  fi
fi
cat > "$OUT/format-util.js" <<'EOS'
function format(fmt) {
  var args = Array.prototype.slice.call(arguments, 1)
  var i = 0
  return String(fmt).replace(/%s|%d|%j/g, function (m) {
    var v = args[i++]
    if (m === '%j') { try { return JSON.stringify(v) } catch (e) { return String(v) } }
    return String(v)
  })
}
module.exports = format
module.exports.format = format
EOS
echo "WeChat shims ready in $OUT/@js-joda and format-util.js"

# Minify for WeChat 2MB source limit (skip already-minified vendored shims).
# Strict: any terser error fails the script and never overwrites the original chunk.
while IFS= read -r -d '' f; do
  echo "Minifying $(basename "$f") (terser@$TERSER_VERSION)..."
  npx --yes "terser@$TERSER_VERSION" "$f" -c -m -o "$f.tmp"
  mv -f "$f.tmp" "$f"
done < <(find "$OUT" -maxdepth 1 -name '*.js' ! -name 'format-util.js' -print0)

# Node smoke and WeChat both resolve './@js-joda/core.js'; rewrite the bare
# npm specifier after minify (terser would re-quote require strings).
for f in "$OUT"/*.js; do
  perl -pi -e 's/require\(["\x27]\@js-joda\/core["\x27]\)/require(".\/\@js-joda\/core.js")/g' "$f"
done

# Verify no bare @js-joda require remains that WeChat / Node could not resolve.
if grep -q 'require("@js-joda/' "$OUT"/*.js || grep -q "require('@js-joda/" "$OUT"/*.js; then
  echo "Unresolved bare @js-joda require left in bundle" >&2
  exit 1
fi

echo "Staged and minified bundles in $OUT"
