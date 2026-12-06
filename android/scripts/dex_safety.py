"""Proves that the app never runs bytecode that dx can't convert faithfully.

dx (the dexer Debian and Ubuntu package) doesn't desugar invokedynamic: Kotlin lambdas that use it
would need java.lang.invoke.LambdaMetafactory at run time, which Android doesn't have. The app is
compiled with class-based lambdas, so its own classes have none; the Kotlin standard library has
a few. Those are harmless as long as nothing the app runs can reach them.

    python3 dex_safety.py <app classes dir> <stdlib classes dir> <app package prefix, e.g. com/outagemap/>

Rapid type analysis from the app's own code: every app method is a root; a reachable method makes
its static and special call targets reachable (resolved up the superclass chain), the classes it
initializes (new, static fields, static calls) run their static initializers, and every class it
instantiates has all its methods (and its superclasses') treated as reachable, because the
platform or any virtual call may run them. Fails if a reachable method runs invokedynamic, and
prints the path that gets there. Exit code 0 means it's safe to dex with dx.
"""
import os
import struct
import sys
from collections import defaultdict

SIZES = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}


def operand_len(code, pc):
    op = code[pc]
    if op in (0x10, 0x12, 0x15, 0x16, 0x17, 0x18, 0x19, 0x36, 0x37, 0x38, 0x39, 0x3a, 0xa9, 0xbc):
        return 1
    if op in (0x11, 0x13, 0x14, 0x84, 0xb2, 0xb3, 0xb4, 0xb5, 0xb6, 0xb7, 0xb8, 0xbb, 0xbd, 0xc0, 0xc1, 0xc6, 0xc7) or 0x99 <= op <= 0xa8:
        return 2
    if op == 0xc5:
        return 3
    if op in (0xb9, 0xba, 0xc8, 0xc9):
        return 4
    if op == 0xc4:
        return 5 if code[pc + 1] == 0x84 else 3
    if op == 0xaa:  # tableswitch
        p = (pc + 4) & ~3
        low, high = struct.unpack(">ii", code[p + 4:p + 12])
        return p + 12 + 4 * (high - low + 1) - pc - 1
    if op == 0xab:  # lookupswitch
        p = (pc + 4) & ~3
        n = struct.unpack(">i", code[p + 4:p + 8])[0]
        return p + 8 + 8 * n - pc - 1
    return 0


def parse(path):
    d = open(path, "rb").read()
    count = struct.unpack(">H", d[8:10])[0]
    cp = [None] * count
    i, n = 10, 1
    while n < count:
        tag = d[i]
        if tag == 1:
            ln = struct.unpack(">H", d[i + 1:i + 3])[0]
            cp[n] = (1, d[i + 3:i + 3 + ln].decode("utf-8", "replace"))
            i += 3 + ln
        else:
            body = d[i + 1:i + 1 + SIZES[tag]]
            cp[n] = (tag, body)
            i += 1 + SIZES[tag]
        n += 2 if tag in (5, 6) else 1

    def utf(k):
        return cp[k][1]

    def cls(k):
        return utf(struct.unpack(">H", cp[k][1])[0])

    def ref(k):  # Fieldref / Methodref / InterfaceMethodref -> (owner, name, desc)
        c, nt = struct.unpack(">HH", cp[k][1])
        nm, ds = struct.unpack(">HH", cp[nt][1])
        return cls(c), utf(nm), utf(ds)

    this, sup = struct.unpack(">HH", d[i + 2:i + 6])
    name = cls(this)
    superclass = cls(sup) if sup else None
    i += 6
    ifaces = struct.unpack(">H", d[i:i + 2])[0]
    i += 2 + 2 * ifaces
    fcount = struct.unpack(">H", d[i:i + 2])[0]
    i += 2
    for _ in range(fcount):  # access, name, descriptor, then attributes
        i += 6
        acount = struct.unpack(">H", d[i:i + 2])[0]
        i += 2
        for _ in range(acount):
            i += 6 + struct.unpack(">I", d[i + 2:i + 6])[0]
    methods = {}
    mcount = struct.unpack(">H", d[i:i + 2])[0]
    i += 2
    for _ in range(mcount):
        _, nidx, didx, acount = struct.unpack(">HHHH", d[i:i + 8])
        i += 8
        key = (utf(nidx), utf(didx))
        calls, inits, news, indy = [], set(), set(), False
        for _ in range(acount):
            aname = utf(struct.unpack(">H", d[i:i + 2])[0])
            alen = struct.unpack(">I", d[i + 2:i + 6])[0]
            if aname == "Code":
                clen = struct.unpack(">I", d[i + 10:i + 14])[0]
                code = d[i + 14:i + 14 + clen]
                pc = 0
                while pc < len(code):
                    op = code[pc]
                    if op == 0xba:
                        indy = True
                    elif op in (0xb6, 0xb7, 0xb8, 0xb9):
                        idx = struct.unpack(">H", code[pc + 1:pc + 3])[0]
                        owner, mn, md = ref(idx)
                        calls.append((op, owner, mn, md))
                        if op == 0xb8:
                            inits.add(owner)
                    elif op in (0xb2, 0xb3):  # static field access initializes the class
                        inits.add(ref(struct.unpack(">H", code[pc + 1:pc + 3])[0])[0])
                    elif op == 0xbb:  # new
                        c = cls(struct.unpack(">H", code[pc + 1:pc + 3])[0])
                        news.add(c)
                        inits.add(c)
                    pc += 1 + operand_len(code, pc)
            i += 6 + alen
        methods[key] = (calls, inits, news, indy)
    return name, superclass, methods


def main():
    app_dir, lib_dir, prefix = sys.argv[1], sys.argv[2], sys.argv[3]
    classes = {}
    for root in (app_dir, lib_dir):
        for d, _, files in os.walk(root):
            for f in files:
                if f.endswith(".class") and f != "module-info.class":
                    name, sup, methods = parse(os.path.join(d, f))
                    classes[name] = (sup, methods)

    def resolve(owner, name, desc):
        c = owner
        while c in classes:
            if (name, desc) in classes[c][1]:
                return c
            c = classes[c][0]
        return None

    reachable = {}  # (class, name, desc) -> how it was reached
    work = []
    initialized, instantiated = set(), set()

    def reach(key, why):
        if key not in reachable:
            reachable[key] = why
            work.append(key)

    def initialize(c, why):
        while c in classes and c not in initialized:
            initialized.add(c)
            if ("<clinit>", "()V") in classes[c][1]:
                reach((c, "<clinit>", "()V"), why)
            c = classes[c][0]

    def instantiate(c, why):
        initialize(c, why)
        while c in classes and c not in instantiated:
            instantiated.add(c)
            for mn, md in classes[c][1]:
                reach((c, mn, md), why)
            c = classes[c][0]

    for c, (_, methods) in classes.items():
        if c.startswith(prefix):
            instantiate(c, "app code")
    while work:
        key = work.pop()
        c, mn, md = key
        calls, inits, news, _ = classes[c][1][(mn, md)]
        here = f"{c}.{mn}"
        for target in inits:
            initialize(target, here)
        for target in news:
            instantiate(target, here)
        for op, owner, cn, cd in calls:
            target = resolve(owner, cn, cd)
            if target is not None and op in (0xb7, 0xb8):
                reach((target, cn, cd), here)
            # Virtual and interface calls land on instantiated classes, whose methods are all reachable.

    bad = [k for k in reachable if classes[k[0]][1][(k[1], k[2])][3]]
    if bad:
        for k in bad[:10]:
            path, cur = [], k
            while cur is not None and len(path) < 12:
                path.append(f"{cur[0]}.{cur[1]}")
                why = reachable[cur]
                cur = next((r for r in reachable if f"{r[0]}.{r[1]}" == why), None)
            print("UNSAFE: " + " <- ".join(path))
        sys.exit(f"{len(bad)} reachable methods use invokedynamic; build with d8 instead of dx")
    lib_indy = sum(1 for (_, methods) in classes.values() for m in methods.values() if m[3])
    print(f"No reachable method uses invokedynamic ({len(reachable)} reachable of "
          f"{sum(len(m) for _, m in classes.values())} methods; {lib_indy} library methods use it and are never run)")


if __name__ == "__main__":
    main()
