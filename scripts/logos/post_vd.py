"""Finishes converted vector drawables: drops a solid fill shadowed by a gradient,
and swaps placeholder colours for theme-aware colour resources."""
import re, sys, glob, xml.etree.ElementTree as ET
A = "http://schemas.android.com/apk/res/android"
AAPT = "http://schemas.android.com/aapt"
ET.register_namespace("android", A)
ET.register_namespace("aapt", AAPT)
SENTINELS = {
    "#FF010101": "@color/logo_fg",
    "#FF010102": "@color/logo_black_white",
    "#FF010103": "@color/logo_neutral_white",
    "#FF010104": "@color/logo_white_neutral",
}
def rebuild_clips(parent):
    kids = list(parent)
    for c in kids:
        if c.tag == "group": rebuild_clips(c)
    i = 0
    while i < len(list(parent)):
        kids = list(parent); c = kids[i]
        if c.tag == "path" and c.get(f"{{{A}}}fillColor") == "#FF0A0B0C":
            j = next(k for k in range(i + 1, len(kids)) if kids[k].tag == "path" and kids[k].get(f"{{{A}}}fillColor") == "#FF0A0B0D")
            group = ET.Element("group")
            ET.SubElement(group, "clip-path", {f"{{{A}}}pathData": c.get(f"{{{A}}}pathData")})
            for k in kids[i + 1:j]: parent.remove(k); group.append(k)
            parent.remove(c); parent.remove(kids[j]); parent.insert(i, group)
        i += 1

for f in glob.glob(sys.argv[1] + "/*.xml"):
    tree = ET.parse(f)
    rebuild_clips(tree.getroot())
    for el in tree.getroot().iter("path"):
        for a in el.findall(f"{{{AAPT}}}attr"):
            attr = a.get("name").split(":")[-1]
            el.attrib.pop(f"{{{A}}}{attr}", None)
        for k in ("fillColor", "strokeColor"):
            v = el.get(f"{{{A}}}{k}")
            if v in SENTINELS: el.set(f"{{{A}}}{k}", SENTINELS[v])
    ET.indent(tree, "    ")
    s = '<?xml version="1.0" encoding="utf-8"?>\n' + ET.tostring(tree.getroot(), encoding="unicode") + "\n"
    if re.search(r"#FF01010[1-4]|#FF0A0B0[CD]", s): sys.exit(f"placeholder left in {f}")
    open(f, "w").write(s)
print("post-processed")
