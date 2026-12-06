"""Checks and fixes android:pathData in vector drawables against Android's own path parser.

Android reads pathData with its own tokenizer (frameworks/base/libs/hwui/PathParser.cpp),
ported below. Unlike SVG renderers it does not know that arc flags are single digits, so a
minified arc such as "a8 8 0 018-8" (flags 0 and 1 run together, as SVG allows) reads as
0, 18, -8: the arc has the wrong number of values and inflating the drawable throws
IllegalArgumentException, which crashes the app when the drawable is first shown.

  python3 pathdata.py check <res/drawable dir>   every path must parse under Android's rules
                                                  into exactly the numbers the SVG grammar gives
  python3 pathdata.py fix <res/drawable dir>     rewrites paths with explicit separators,
                                                  keeping each number's text unchanged
"""
import glob
import re
import struct
import sys

ARGS = {"m": 2, "l": 2, "h": 1, "v": 1, "c": 6, "s": 4, "q": 4, "t": 2, "a": 7, "z": 0}
NUM = re.compile(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")
ATTR = re.compile(r'(android:pathData=")([^"]*)(")')


def svg_segments(d):
    """The SVG path grammar: [(command letter, [number texts])], arc flags as single digits."""
    out, i, n = [], 0, len(d)

    def skip(i):
        while i < n and d[i] in " \t\r\n,":
            i += 1
        return i

    i = skip(i)
    while i < n:
        c = d[i]
        if not c.isalpha() or c.lower() not in ARGS:
            raise ValueError(f"command expected at {i}: {d[i:i + 20]!r}")
        cmd = c.lower()
        i += 1
        nums = []
        while True:
            i = skip(i)
            if i >= n or d[i].isalpha():
                break
            if cmd == "a" and len(nums) % 7 in (3, 4):
                if d[i] not in "01":
                    raise ValueError(f"arc flag expected at {i}: {d[i:i + 20]!r}")
                nums.append(d[i])
                i += 1
            else:
                m = NUM.match(d, i)
                if not m:
                    raise ValueError(f"number expected at {i}: {d[i:i + 20]!r}")
                nums.append(m.group())
                i = m.end()
        if ARGS[cmd] == 0 and nums:
            raise ValueError(f"{c} takes no numbers")
        if ARGS[cmd] and (not nums or len(nums) % ARGS[cmd]):
            raise ValueError(f"{c} has {len(nums)} numbers")
        out.append((c, nums))
    return out


def android_segments(s):
    """Port of PathParser::getPathDataFromAsciiString, getFloats, extract and validateVerbAndPoints."""
    L = len(s)

    def next_start(idx):
        while idx < L:
            c = s[idx]
            if (("A" <= c <= "Z") or ("a" <= c <= "z")) and c not in "eE":
                return idx
            idx += 1
        return idx

    def extract(start, end):
        cur, found, neg_or_dot, second_dot, is_exp = start, False, False, False, False
        while cur < end:
            prev_exp, is_exp = is_exp, False
            ch = s[cur]
            if ch in " ,":
                found = True
            elif ch == "-":
                if cur != start and not prev_exp:
                    found, neg_or_dot = True, True
            elif ch == ".":
                if not second_dot:
                    second_dot = True
                else:
                    found, neg_or_dot = True, True
            elif ch in "eE":
                is_exp = True
            if found:
                break
            cur += 1
        return cur, neg_or_dot

    def get_floats(start, end):
        if s[start] in "zZ":
            return []
        pts, sp = [], start + 1
        while sp < end:
            ep, neg_or_dot = extract(sp, end)
            if sp < ep:
                m = NUM.match(s, sp)  # strtof: the longest float prefix
                if not m:
                    raise ValueError(f"No float number found at {sp}: {s[sp:sp + 20]!r}")
                pts.append(float(m.group()))
            sp = ep if neg_or_dot else ep + 1
        return pts

    def validate(verb, count):
        expected = ARGS.get(verb.lower())
        if expected is None:
            raise ValueError(f"{verb} is not a valid verb")
        if expected == 0 and count == 0:
            return
        if expected > 0 and count % expected == 0:
            return
        raise ValueError(f"{verb} needs to be followed by a multiple of {expected} floats. However, {count} float(s) are found")

    start = 0
    while start < L and s[start].isspace():
        start += 1
    if start == L:
        raise ValueError("Path string cannot be empty")
    end = start + 1
    segs = []
    while end < L:
        end = next_start(end)
        pts = get_floats(start, end)
        validate(s[start], len(pts))
        segs.append((s[start], pts))
        start = end
        end += 1
    if end - start == 1 and start < L:
        if s[start].lower() not in ARGS:
            raise ValueError(f"Invalid pathData at {start}")
        segs.append((s[start], []))
    return segs


def f32(x):
    return struct.unpack("f", struct.pack("f", float(x)))[0]


def problem(d):
    """None if Android reads d exactly as the SVG grammar does, else a description."""
    try:
        want = svg_segments(d)
    except ValueError as e:
        return f"not valid SVG path data: {e}"
    try:
        got = android_segments(d)
    except ValueError as e:
        return f"Android rejects it: {e}"
    if [c for c, _ in want] != [c for c, _ in got]:
        return "Android sees different commands"
    for (c, w), (_, g) in zip(want, got):
        if len(w) != len(g) or any(f32(a) != f32(b) for a, b in zip(w, g)):
            return f"Android reads different numbers for {c}"
    return None


def canonical(d):
    return "".join(c + " ".join(nums) for c, nums in svg_segments(d))


def files(root):
    return sorted(glob.glob(root + "/*.xml"))


def main():
    mode, root = sys.argv[1], sys.argv[2]
    bad = paths = 0
    for f in files(root):
        text = open(f, encoding="utf-8").read()
        if mode == "fix":
            fixed = ATTR.sub(lambda m: m.group(1) + canonical(m.group(2)) + m.group(3), text)
            if fixed != text:
                open(f, "w", encoding="utf-8").write(fixed)
            text = fixed
        for d in (m.group(2) for m in ATTR.finditer(text)):
            paths += 1
            p = problem(d)
            if p:
                bad += 1
                print(f"  {f.split('/')[-1]}: {p}")
    print(f"pathData: {paths - bad}/{paths} paths parse identically under Android's rules")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
