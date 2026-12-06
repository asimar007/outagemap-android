#!/usr/bin/env bash
#
# Regenerates the logo vector drawables (res/drawable/logo_*.xml) and Logos.kt
# from the React icons in web/components/icons. Run it after adding a service to
# web/lib/services.ts. Needs node, npm and python3, and the upstream web checkout
# at web/ next to android/; the app builds without it.
#
# The steps: render each icon to SVG with React, normalise it (prep_svg.py: inherited
# fills, currentColor and dark-mode classes become theme-aware @color resources,
# gradient and shape transforms are baked in, clip paths are carried over), convert
# it with svg2vectordrawable, and finish the XML (post_vd.py).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
[ -d "$ROOT/web" ] || { echo "error: web/ not found next to android/. Logo conversion needs the upstream web checkout." >&2; exit 1; }
HERE="$ROOT/scripts/logos"
WORK="$ROOT/build/logos"
APP="$ROOT/android/app/src/main"
rm -rf "$WORK"
mkdir -p "$WORK/svg" "$WORK/prep" "$WORK/xml" "$WORK/stage"

(cd "$WORK" && npm init -y >/dev/null && npm install --silent --no-audit --no-fund \
  react@19.2.3 react-dom@19.2.3 tsx@4 svg2vectordrawable@2)
cp -r "$ROOT/web/lib" "$ROOT/web/components" "$ROOT/web/tsconfig.json" "$HERE/render-logos.tsx" "$WORK/stage/"
ln -s "$WORK/node_modules" "$WORK/stage/node_modules"
(cd "$WORK/stage" && node --import tsx render-logos.tsx "$WORK/svg")
for f in "$WORK"/svg/*.svg; do python3 "$HERE/prep_svg.py" "$f" "$WORK/prep/$(basename "$f")"; done
cp "$HERE/convert.mjs" "$WORK/"
(cd "$WORK" && node convert.mjs "$WORK/prep" "$WORK/xml")
python3 "$HERE/post_vd.py" "$WORK/xml"

rm -f "$APP"/res/drawable/logo_*.xml
cp "$WORK"/xml/*.xml "$APP/res/drawable/"
python3 "$HERE/write_logos_kt.py" "$WORK/svg/index.json" "$APP/java/com/outagemap/app/Logos.kt"
python3 "$HERE/pathdata.py" check "$APP/res/drawable"
