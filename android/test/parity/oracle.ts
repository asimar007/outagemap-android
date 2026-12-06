/**
 * Runs the original web parsers over the fixtures. scripts/test-android.sh copies this
 * next to a copy of lib/status-fetcher.ts that exports parseByType.
 * Mirrors fetchServiceStatus: text bodies go in as-is, others through res.json(),
 * and anything that throws counts as a failed request.
 */
import { readFileSync, writeFileSync } from "node:fs";
// @ts-expect-error generated at test time
import { parseByType } from "../lib/.parity-status-fetcher";

const TEXT = new Set(["rss", "railway_html", "flashduty_html"]);
const cases: { type: string; body: string }[] = JSON.parse(readFileSync(process.argv[2], "utf8"));
const out = cases.map(({ type, body }) => {
  try {
    // Response.json() decodes UTF-8 and drops a byte order mark before parsing.
    const parsed = TEXT.has(type) ? body : JSON.parse(body.replace(/^\uFEFF/, ""));
    return String(parseByType(parsed, type));
  } catch {
    return "THROW";
  }
});
writeFileSync(process.argv[3], JSON.stringify(out));
