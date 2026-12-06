"""Normalises the rendered logo SVGs so svg2vectordrawable converts them faithfully.

- Inherited presentation attributes (on <svg> and <g>) are pushed onto every shape.
- currentColor and Tailwind class fills become placeholder colours that are later
  swapped for theme-aware @color resources (light and dark values differ).
- gradientTransform is baked into the gradient's own coordinates.
"""
import math, re, sys, xml.etree.ElementTree as ET

NS = "http://www.w3.org/2000/svg"
ET.register_namespace("", NS)
q = lambda t: f"{{{NS}}}{t}"
SHAPES = {"path", "circle", "ellipse", "rect", "polygon", "polyline", "line"}
INHERIT = ["fill", "fill-rule", "fill-opacity", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "stroke-opacity"]

# Placeholder colours -> resource names (see res/values*/logo_colors.xml)
CURRENT = "#010101"
CLASS_FILLS = {
    "fill-black dark:fill-white": "#010102",
    "fill-neutral-900 dark:fill-white": "#010103",
    "fill-white dark:fill-neutral-900": "#010104",
}

def tag(el): return el.tag.split("}")[-1]

def parse_transform(s):
    m = [1, 0, 0, 1, 0, 0]
    def mul(a, b):
        return [a[0]*b[0]+a[2]*b[1], a[1]*b[0]+a[3]*b[1], a[0]*b[2]+a[2]*b[3], a[1]*b[2]+a[3]*b[3],
                a[0]*b[4]+a[2]*b[5]+a[4], a[1]*b[4]+a[3]*b[5]+a[5]]
    for name, args in re.findall(r"(\w+)\s*\(([^)]*)\)", s or ""):
        v = [float(x) for x in re.split(r"[\s,]+", args.strip()) if x]
        if name == "matrix": t = v
        elif name == "translate": t = [1, 0, 0, 1, v[0], v[1] if len(v) > 1 else 0]
        elif name == "scale": t = [v[0], 0, 0, v[1] if len(v) > 1 else v[0], 0, 0]
        elif name == "rotate":
            a = math.radians(v[0]); c, s_ = math.cos(a), math.sin(a)
            t = [c, s_, -s_, c, 0, 0]
            if len(v) == 3:
                t = mul(mul([1, 0, 0, 1, v[1], v[2]], t), [1, 0, 0, 1, -v[1], -v[2]])
        else: raise ValueError(name)
        m = mul(m, t)
    return m

def apply(m, x, y): return m[0]*x + m[2]*y + m[4], m[1]*x + m[3]*y + m[5]

def num(v, default=0.0):
    if v is None: return default
    v = v.strip()
    return float(v[:-1]) / 100 if v.endswith("%") else float(v)

def bake_gradients(root):
    for g in root.iter():
        t = tag(g)
        if t not in ("linearGradient", "radialGradient") or not g.get("gradientTransform"):
            continue
        if g.get("gradientUnits") != "userSpaceOnUse":
            raise SystemExit(f"gradientTransform on a bounding-box gradient is not handled ({g.get('id')})")
        m = parse_transform(g.attrib.pop("gradientTransform"))
        if t == "linearGradient":
            x1, y1 = apply(m, num(g.get("x1")), num(g.get("y1")))
            x2, y2 = apply(m, num(g.get("x2"), 1.0), num(g.get("y2")))
            g.set("x1", f"{x1:.4f}"); g.set("y1", f"{y1:.4f}"); g.set("x2", f"{x2:.4f}"); g.set("y2", f"{y2:.4f}")
        else:
            cx, cy = apply(m, num(g.get("cx"), 0.5), num(g.get("cy"), 0.5))
            # Vector drawables only have circular gradients: an elliptical one keeps its area.
            r = num(g.get("r"), 0.5) * math.sqrt(abs(m[0]*m[3] - m[1]*m[2]))
            g.set("cx", f"{cx:.4f}"); g.set("cy", f"{cy:.4f}"); g.set("r", f"{r:.4f}")
            for k in ("fx", "fy"): g.attrib.pop(k, None)

def push_down(el, inherited):
    t = tag(el)
    if t in ("defs", "linearGradient", "radialGradient", "clipPath", "mask", "title", "desc"):
        return
    own = dict(inherited)
    cls = el.attrib.pop("class", None)
    if cls:
        if cls not in CLASS_FILLS: raise SystemExit(f"unknown class fill {cls!r}")
        el.set("fill", CLASS_FILLS[cls])
    for k in INHERIT:
        if el.get(k) is not None: own[k] = el.get(k)
    if t in SHAPES:
        for k, v in own.items():
            if el.get(k) is None: el.set(k, v)
    else:
        for k in INHERIT: el.attrib.pop(k, None)
    for k in ("fill", "stroke"):
        if el.get(k) == "currentColor": el.set(k, CURRENT)
    for c in el: push_down(c, own)

def prep(src, dst):
    tree = ET.parse(src)
    root = tree.getroot()
    bake_gradients(root)
    inherited = {k: root.attrib.pop(k) for k in INHERIT if root.get(k) is not None}
    for c in root: push_down(c, inherited)
    tree.write(dst, encoding="unicode")


# ---------- Flattening transforms (only for logos that need it) ----------
# svg2vectordrawable bakes transforms into solid-filled paths but drops them for
# gradient-filled ones. Where a gradient shape sits under a transform, every
# transform in the logo is applied here instead.

def mul(a, b):
    return [a[0]*b[0]+a[2]*b[1], a[1]*b[0]+a[3]*b[1], a[0]*b[2]+a[2]*b[3], a[1]*b[2]+a[3]*b[3],
            a[0]*b[4]+a[2]*b[5]+a[4], a[1]*b[4]+a[3]*b[5]+a[5]]
IDENT = [1, 0, 0, 1, 0, 0]
NUM = re.compile(r"[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?")
ARGS = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Q": 4, "T": 2, "A": 7, "Z": 0}

def parse_path(d):
    """Yields (command, [numbers]) with absolute coordinates; H/V become L."""
    i, n, out = 0, len(d), []
    cmd, cx, cy, sx, sy = None, 0.0, 0.0, 0.0, 0.0
    def skip(i):
        while i < n and d[i] in " ,\t\n\r": i += 1
        return i
    def number(i):
        i = skip(i); m = NUM.match(d, i)
        if not m: raise ValueError(f"number expected at {i}: {d[i:i+20]!r}")
        return float(m.group()), m.end()
    def flag(i):
        i = skip(i)
        if d[i] not in "01": raise ValueError("arc flag")
        return float(d[i]), i + 1
    while True:
        i = skip(i)
        if i >= n: break
        if d[i].isalpha():
            cmd = d[i]; i += 1
            if cmd in "Zz":
                out.append(("Z", [])); cx, cy = sx, sy; continue
        elif cmd is None: raise ValueError("path must start with a command")
        up, rel = cmd.upper(), cmd.islower()
        vals = []
        for k in range(ARGS[up]):
            if up == "A" and k in (3, 4): v, i = flag(i)
            else: v, i = number(i)
            vals.append(v)
        if up == "H": vals = [vals[0] + (cx if rel else 0), cy]; up = "L"
        elif up == "V": vals = [cx, vals[0] + (cy if rel else 0)]; up = "L"
        elif rel:
            if up == "A": vals[5] += cx; vals[6] += cy
            else: vals = [v + (cx if j % 2 == 0 else cy) for j, v in enumerate(vals)]
        out.append((up, vals))
        cx, cy = vals[-2], vals[-1]
        if up == "M": sx, sy = cx, cy; cmd = "l" if rel else "L"   # implicit lineto after moveto
    return out

def transform_path(d, m):
    if m == IDENT: return d
    similar = abs(m[0] - m[3]) < 1e-9 and abs(m[1]) < 1e-12 and abs(m[2]) < 1e-12 and m[0] > 0
    parts = []
    for c, v in parse_path(d):
        if c == "Z": parts.append("Z"); continue
        if c == "A":
            if not similar: raise SystemExit("arc under a rotating or non-uniform transform is not handled")
            x, y = apply(m, v[5], v[6])
            v = [v[0]*m[0], v[1]*m[0], v[2], v[3], v[4], x, y]
        else:
            pts = []
            for j in range(0, len(v), 2): pts += apply(m, v[j], v[j+1])
            v = pts
        parts.append(c + " ".join(f"{x:.3f}".rstrip("0").rstrip(".") for x in v))
    return "".join(parts)

def shape_to_path(el):
    t = tag(el); g = lambda k, dflt=0.0: float(el.get(k, dflt))
    if t == "path": return el.get("d")
    if t in ("circle", "ellipse"):
        cx, cy = g("cx"), g("cy")
        rx = g("r") if t == "circle" else g("rx"); ry = g("r") if t == "circle" else g("ry")
        return f"M{cx-rx} {cy}A{rx} {ry} 0 1 0 {cx+rx} {cy}A{rx} {ry} 0 1 0 {cx-rx} {cy}Z"
    if t == "rect" and not el.get("rx") and not el.get("ry"):
        x, y, w, h = g("x"), g("y"), g("width"), g("height")
        return f"M{x} {y}H{x+w}V{y+h}H{x}Z"
    if t in ("polygon", "polyline"):
        p = [float(x) for x in NUM.findall(el.get("points"))]
        s = "M" + " ".join(f"{p[i]} {p[i+1]}" for i in range(0, len(p), 2))
        return s + ("Z" if t == "polygon" else "")
    raise SystemExit(f"cannot flatten <{t}>")

def needs_flatten(el, m=IDENT):
    m = mul(m, parse_transform(el.get("transform"))) if el.get("transform") else m
    if tag(el) in SHAPES and (el.get("fill") or "").startswith("url(") and m != IDENT: return True
    return any(needs_flatten(c, m) for c in el if tag(c) not in ("defs", "clipPath"))

def flatten(root):
    defs = root.find(q("defs"))
    if defs is None: defs = ET.SubElement(root, q("defs"))
    by_id = {e.get("id"): e for e in root.iter() if e.get("id")}
    counter = [0]
    def clone(ref_id, m):
        src = by_id[ref_id]; counter[0] += 1
        new = ET.fromstring(ET.tostring(src)); new.set("id", f"{ref_id}__f{counter[0]}")
        t = tag(new)
        if t == "linearGradient" and new.get("gradientUnits") == "userSpaceOnUse":
            x1, y1 = apply(m, num(new.get("x1")), num(new.get("y1")))
            x2, y2 = apply(m, num(new.get("x2"), 1.0), num(new.get("y2")))
            for k, v in zip(("x1", "y1", "x2", "y2"), (x1, y1, x2, y2)): new.set(k, f"{v:.4f}")
        elif t == "radialGradient" and new.get("gradientUnits") == "userSpaceOnUse":
            cx, cy = apply(m, num(new.get("cx"), .5), num(new.get("cy"), .5))
            new.set("cx", f"{cx:.4f}"); new.set("cy", f"{cy:.4f}")
            new.set("r", f"{num(new.get('r'), .5) * math.sqrt(abs(m[0]*m[3]-m[1]*m[2])):.4f}")
        elif t == "clipPath":
            for c in new.iter():
                if tag(c) in SHAPES:
                    d = transform_path(shape_to_path(c), m)
                    for k in list(c.attrib):
                        if k not in ("fill-rule", "clip-rule"): del c.attrib[k]
                    c.tag = q("path"); c.set("d", d)
        defs.append(new)
        return new.get("id")
    def walk(el, m):
        for c in list(el):
            t = tag(c)
            if t in ("defs", "clipPath", "linearGradient", "radialGradient"): continue
            cm = mul(m, parse_transform(c.attrib.pop("transform"))) if c.get("transform") else m
            if c.get("clip-path", "").startswith("url(#"):
                c.set("clip-path", f"url(#{clone(c.get('clip-path')[5:-1], cm)})")
            if t in SHAPES:
                d = transform_path(shape_to_path(c), cm)
                for k in ("cx", "cy", "r", "rx", "ry", "x", "y", "width", "height", "points"): c.attrib.pop(k, None)
                c.tag = q("path"); c.set("d", d)
                for k in ("fill", "stroke"):
                    v = c.get(k, "")
                    if v.startswith("url(#"): c.set(k, f"url(#{clone(v[5:-1], cm)})")
                if c.get("stroke") and c.get("stroke-width"):
                    c.set("stroke-width", str(float(c.get("stroke-width")) * math.sqrt(abs(cm[0]*cm[3]-cm[1]*cm[2]))))
            else:
                walk(c, cm)
    walk(root, IDENT)
    # Clip paths defined in place are now cloned into <defs>; drop the originals.
    for parent in root.iter():
        for c in list(parent):
            if tag(c) == "clipPath" and parent is not defs: parent.remove(c)

CLIP_START, CLIP_END = "#0a0b0c", "#0a0b0d"

def mark_clips(root):
    """svg2vectordrawable drops clip paths. Each clipped element is bracketed by two
    marker paths (the first carries the clip shape) and post_vd.py rebuilds a
    <group> with a <clip-path> from them."""
    by_id = {e.get("id"): e for e in root.iter() if e.get("id")}
    parents = {c: p for p in root.iter() for c in p}
    for el in list(root.iter()):
        ref = el.get("clip-path", "")
        if not ref.startswith("url(#"): continue
        clip = by_id[ref[5:-1]]
        d = "".join(transform_path(shape_to_path(c), parse_transform(c.get("transform")) if c.get("transform") else IDENT)
                    for c in clip.iter() if tag(c) in SHAPES)
        del el.attrib["clip-path"]
        if tag(el) != "g":
            parent = parents[el]; i = list(parent).index(el)
            wrapper = ET.Element(q("g")); parent.remove(el); wrapper.append(el); parent.insert(i, wrapper); el = wrapper
        start = ET.Element(q("path"), {"d": d, "fill": CLIP_START})
        end = ET.Element(q("path"), {"d": "M0 0h0.01v0.01h-0.01z", "fill": CLIP_END})
        el.insert(0, start); el.append(end)

def prep(src, dst):  # redefined: flatten where needed
    tree = ET.parse(src)
    root = tree.getroot()
    bake_gradients(root)
    if needs_flatten(root):
        flatten(root)
        print("flattened", src)
    mark_clips(root)
    inherited = {k: root.attrib.pop(k) for k in INHERIT if root.get(k) is not None}
    for c in root: push_down(c, inherited)
    tree.write(dst, encoding="unicode")

if __name__ == "__main__":
    prep(sys.argv[1], sys.argv[2])
