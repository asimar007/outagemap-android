/** Renders every service logo in web/lib/services.ts to a plain SVG file. Usage: node --import tsx render-logos.tsx <dir> */
import { mkdirSync, writeFileSync } from "node:fs";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { services } from "@/lib/services";

const out = process.argv[2];
mkdirSync(out, { recursive: true });
const slug = (n: string) => n.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_|_$/g, "");
const index: Record<string, string> = {};
for (const s of services) {
  const svg = renderToStaticMarkup(createElement(s.icon));
  const file = `logo_${slug(s.name)}`;
  if (Object.values(index).includes(file)) throw new Error("duplicate slug " + file);
  index[s.name] = file;
  writeFileSync(`${out}/${file}.svg`, svg);
}
writeFileSync(`${out}/index.json`, JSON.stringify(index, null, 2));
console.log(`rendered ${services.length} logos`);
