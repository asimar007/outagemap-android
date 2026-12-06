"""Converts Lucide icons (https://lucide.dev, ISC licence) into Android vector drawables.

    npm pack lucide-static && tar xzf lucide-static-*.tgz
    python3 lucide_to_vector.py package/icons ../../app/src/main/res/drawable activity bell layers ...

Each icon becomes res/drawable/lucide_<name>.xml (dashes become underscores): a 24dp vector whose
strokes are white, so the app tints them. <path>, <circle>, <rect>, <line> and <polyline> are
supported, which covers every icon the app uses. Run pathdata.py check afterwards: it confirms
that Android's own path parser reads every path the way the SVG grammar does.
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" '
        'android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n')
PATH = ('    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="2" android:strokeLineCap="round" '
        'android:strokeLineJoin="round" android:pathData="{}" />\n')


def num(v):
    f = float(v)
    return str(int(f)) if f == int(f) else ("%g" % f)


def circle(a):
    cx, cy, r = float(a["cx"]), float(a["cy"]), float(a["r"])
    # Two half arcs, the way the existing icons draw circles.
    return "M{} {}a{} {} 0 1 0 0 {} {} {} 0 1 0 0 {}z".format(
        num(cx), num(cy - r), num(r), num(r), num(2 * r), num(r), num(r), num(-2 * r))


def rect(a):
    x, y = float(a.get("x", 0)), float(a.get("y", 0))
    w, h = float(a["width"]), float(a["height"])
    rx = float(a.get("rx", a.get("ry", 0)))
    if rx <= 0:
        return "M{} {}h{}v{}h{}z".format(num(x), num(y), num(w), num(h), num(-w))
    rx = min(rx, w / 2, h / 2)
    return ("M{} {}h{}a{} {} 0 0 1 {} {}v{}a{} {} 0 0 1 {} {}h{}a{} {} 0 0 1 {} {}v{}a{} {} 0 0 1 {} {}z").format(
        num(x + rx), num(y), num(w - 2 * rx),
        num(rx), num(rx), num(rx), num(rx), num(h - 2 * rx),
        num(rx), num(rx), num(-rx), num(rx), num(-(w - 2 * rx)),
        num(rx), num(rx), num(-rx), num(-rx), num(-(h - 2 * rx)),
        num(rx), num(rx), num(rx), num(-rx))


def line(a):
    return "M{} {}L{} {}".format(num(a["x1"]), num(a["y1"]), num(a["x2"]), num(a["y2"]))


def polyline(a):
    pts = [p for p in re.split(r"[\s,]+", a["points"].strip()) if p]
    pairs = [(pts[i], pts[i + 1]) for i in range(0, len(pts) - 1, 2)]
    return "M" + "L".join("{} {}".format(num(x), num(y)) for x, y in pairs)


def convert(svg_path):
    root = ET.parse(svg_path).getroot()
    out = []
    for el in root.iter():
        tag = el.tag.split("}")[-1]
        if tag == "path":
            out.append(el.attrib["d"])
        elif tag == "circle":
            out.append(circle(el.attrib))
        elif tag == "rect":
            out.append(rect(el.attrib))
        elif tag == "line":
            out.append(line(el.attrib))
        elif tag == "polyline":
            out.append(polyline(el.attrib))
        elif tag not in ("svg", "title", "desc"):
            raise ValueError(f"{svg_path}: unsupported element <{tag}>")
    return HEAD + "".join(PATH.format(d) for d in out) + "</vector>\n"


def main():
    src, dst, names = sys.argv[1], sys.argv[2], sys.argv[3:]
    for name in names:
        xml = convert(os.path.join(src, name + ".svg"))
        target = os.path.join(dst, "lucide_" + name.replace("-", "_") + ".xml")
        with open(target, "w", encoding="utf-8") as f:
            f.write(xml)
        print("wrote", target)


if __name__ == "__main__":
    main()
