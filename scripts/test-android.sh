#!/usr/bin/env bash
#
# Tests the app's logic on the JVM, without a phone:
#   1. unit tests for alert rules, settings, the checker's retries and deadline,
#      notification wording, the screen's verdicts and wording, and the real service list
#   2. parity (only when web/ is checked out next to android/): ~20,000 status-page
#      bodies run through both the original web/lib/status-fetcher.ts and the Kotlin
#      port; every verdict must match
# Needs: a JDK, the Kotlin compiler (kotlinc) and python3. Parity also needs the web
# checkout and bun.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WEB="$ROOT/web"
SRC="$ROOT/android/app/src/main/java/com/outagemap/app"
TEST="$ROOT/android/test"
T="$ROOT/build/test"
rm -rf "$T"
mkdir -p "$T/classes"

KOTLINC="${KOTLINC:-$(command -v kotlinc || true)}"
[ -n "$KOTLINC" ] || { echo "kotlinc is not on PATH. Install the Kotlin compiler or set KOTLINC." >&2; exit 1; }
KOTLIN_HOME="${KOTLIN_HOME:-$(cd "$(dirname "$(readlink -f "$KOTLINC")")/.." && pwd)}"
CP="$T/classes:$KOTLIN_HOME/lib/kotlin-stdlib.jar"

# Only the files with no Android dependencies; org.json is Android's own implementation (test/lib).
PURE="StatusParsers Status ServiceInfo StatusChecker BuildInfo NotifySettings AlertRules NotificationText Snapshot StatusMeta"
javac -nowarn -encoding UTF-8 -d "$T/classes" "$TEST"/lib/org/json/*.java
"$KOTLINC" -nowarn -no-reflect -jvm-target 1.8 -cp "$T/classes" -d "$T/classes" \
  $(for c in $PURE; do printf '%s ' "$SRC/$c.kt"; done) "$TEST"/kotlin/com/outagemap/app/*.kt

echo "==> Vector drawables parse under Android's path rules"
python3 "$ROOT/scripts/logos/pathdata.py" check "$ROOT/android/app/src/main/res/drawable"

echo "==> Unit tests"
cp "$ROOT/android/app/src/main/assets/services.json" "$T/services.json"
java -cp "$CP" com.outagemap.app.AppTests "$T/services.json"

if [ ! -f "$WEB/lib/status-fetcher.ts" ]; then
  echo "==> Parser parity skipped: web/ is not checked out next to android/"
  exit 0
fi

echo "==> Parser parity with web/lib/status-fetcher.ts"
python3 "$TEST/parity/gen_fixtures.py" "$T/fixtures.json"
trap 'rm -f "$WEB/lib/.parity-status-fetcher.ts" "$WEB/scripts/.parity-oracle.ts"' EXIT
cp "$WEB/lib/status-fetcher.ts" "$WEB/lib/.parity-status-fetcher.ts"
printf '\nexport { parseByType };\n' >> "$WEB/lib/.parity-status-fetcher.ts"
cp "$TEST/parity/oracle.ts" "$WEB/scripts/.parity-oracle.ts"
(cd "$WEB" && bun scripts/.parity-oracle.ts "$T/fixtures.json" "$T/expected.json")
java -cp "$CP" com.outagemap.app.ParityRunner "$T/fixtures.json" "$T/actual.json"
python3 - "$T/fixtures.json" "$T/expected.json" "$T/actual.json" <<'PY'
import collections, json, sys
cases, want, got = (json.load(open(p)) for p in sys.argv[1:4])
assert len(cases) == len(want) == len(got), "result counts differ"
by_type = collections.defaultdict(lambda: [0, 0, collections.Counter()])
bad = []
for c, w, g in zip(cases, want, got):
    row = by_type[c["type"]]
    row[0] += 1
    row[2][w] += 1
    if w == g:
        row[1] += 1
    else:
        bad.append((c, w, g))
for t, (n, ok, dist) in sorted(by_type.items()):
    spread = ", ".join(f"{k} {v}" for k, v in dist.most_common())
    print(f"  {t:17} {ok:5}/{n:<5} match   ({spread})")
print(f"  {len(cases) - len(bad)}/{len(cases)} identical verdicts")
for c, w, g in bad[:15]:
    print(f"  MISMATCH {c['type']}: web={w} kotlin={g} body={c['body'][:160]!r}")
sys.exit(1 if bad else 0)
PY
