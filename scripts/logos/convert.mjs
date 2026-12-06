// Converts each SVG to an Android vector drawable. Usage: node convert.mjs <svg dir> <xml dir>
import { readFileSync, writeFileSync, readdirSync, mkdirSync } from "node:fs";
import svg2vectordrawable from "svg2vectordrawable";
const [inDir, outDir] = process.argv.slice(2);
mkdirSync(outDir, { recursive: true });
let n = 0;
for (const f of readdirSync(inDir).filter((f) => f.endsWith(".svg"))) {
  const svg = readFileSync(`${inDir}/${f}`, "utf8");
  // 16dp: the logo size in the service rows (size-4 in the web app).
  const xml = await svg2vectordrawable(svg, { floatPrecision: 3, fillBlack: true, xmlTag: true, tint: undefined });
  const sized = xml.replace(/android:width="[^"]*"/, 'android:width="24dp"').replace(/android:height="[^"]*"/, 'android:height="24dp"');
  writeFileSync(`${outDir}/${f.replace(/\.svg$/, ".xml")}`, sized);
  n++;
}
console.log(`converted ${n}`);
