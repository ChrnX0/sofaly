#!/usr/bin/env python3
"""Who holds a destroyed Activity in an Android heap dump (the TV's `EXTRAS --es o retrato`).

Usage: python3 -I scripts/hprof_leaks.py heap.hprof.gz [br.paulo.tvlauncher.MainActivity]

Prints only class and field names, never values: the dump holds secrets. Run it where the dump already is (one adb pull),
then delete the dump and run `retrato_apagar` on the TV. First used on 04/12/2026: 6 HOMEs held by the window's
ViewTreeObserver, because recreate() keeps the window (see WindowListeners.kt).
For each destroyed instance: its direct referrers and the shortest path from a GC root (weak/soft referents skipped).
Then every live window (View$AttachInfo) with its title and the classes of its global focus listeners.
"""
import collections, gzip, struct, sys

path = sys.argv[1]
target = sys.argv[2] if len(sys.argv) > 2 else "br.paulo.tvlauncher.MainActivity"
d = gzip.open(path).read() if path.endswith(".gz") else open(path, "rb").read()
i = d.index(b"\0") + 1
IDS = struct.unpack(">I", d[i:i + 4])[0]; i += 12
FID = ">I" if IDS == 4 else ">Q"
def rid(o): return struct.unpack(FID, d[o:o + IDS])[0]
SIZE = {2: IDS, 4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}
ROOTS = {0xFF: ("unknown", 0), 0x01: ("jni_global", IDS), 0x02: ("jni_local", 8), 0x03: ("java_frame", 8),
         0x04: ("native_stack", 4), 0x05: ("sticky_class", 0), 0x06: ("thread_block", 4), 0x07: ("monitor", 0),
         0x08: ("thread_object", 8), 0x89: ("interned", 0), 0x8A: ("finalizing", 0), 0x8B: ("debugger", 0),
         0x8C: ("ref_cleanup", 0), 0x8D: ("vm_internal", 0), 0x8E: ("jni_monitor", 8), 0x90: ("unreachable", 0)}
strings, cls_name, classes, inst, arrs, prims, roots = {}, {}, {}, {}, {}, {}, []
while i < len(d):
    tag = d[i]; ln = struct.unpack(">I", d[i + 5:i + 9])[0]; i += 9; end = i + ln
    if tag == 0x01: strings[rid(i)] = d[i + IDS:end].decode("utf8", "replace")
    elif tag == 0x02: cls_name[rid(i + 4)] = rid(i + 8 + IDS)
    elif tag in (0x0C, 0x1C):
        j = i
        while j < end:
            st = d[j]; j += 1
            if st in ROOTS:
                if st != 0x90: roots.append((rid(j), ROOTS[st][0]))
                j += IDS + ROOTS[st][1]
            elif st == 0xFE: j += 4 + IDS
            elif st == 0x20:
                c = rid(j); sup = rid(j + 4 + IDS); j += 7 * IDS + 8
                n = struct.unpack(">H", d[j:j + 2])[0]; j += 2
                for _ in range(n): j += 3 + SIZE[d[j + 2]]
                n = struct.unpack(">H", d[j:j + 2])[0]; j += 2
                statics = []
                for _ in range(n):
                    t = d[j + IDS]; statics.append((rid(j), t, j + IDS + 1)); j += IDS + 1 + SIZE[t]
                n = struct.unpack(">H", d[j:j + 2])[0]; j += 2
                fields = []
                for _ in range(n): fields.append((rid(j), d[j + IDS])); j += IDS + 1
                classes[c] = (sup, fields, statics)
            elif st == 0x21:
                o = rid(j); c = rid(j + 4 + IDS); n = struct.unpack(">I", d[j + 4 + 2 * IDS:j + 8 + 2 * IDS])[0]
                inst[o] = (c, j + 8 + 2 * IDS); j += 8 + 2 * IDS + n
            elif st == 0x22:
                o = rid(j); n = struct.unpack(">I", d[j + 4 + IDS:j + 8 + IDS])[0]
                arrs[o] = (j + 8 + 2 * IDS, n); j += 8 + 2 * IDS + n * IDS
            elif st == 0x23:
                n = struct.unpack(">I", d[j + 4 + IDS:j + 8 + IDS])[0]; t = d[j + 8 + IDS]
                prims[rid(j)] = (j + 9 + IDS, n, t); j += 9 + IDS + n * SIZE[t]
            elif st == 0xC3: j += 9 + IDS
            else: raise SystemExit("unknown heap subrecord %x at %d" % (st, j))
    i = end

def cname(c): return strings.get(cls_name.get(c), "?%x" % c).replace("/", ".")   # the JVM writes a/b/C, ART a.b.C
def chain(c):
    while c in classes: yield c; c = classes[c][0]
REFS = {c for c in classes if any(cname(k) == "java.lang.ref.Reference" for k in chain(c))}
def fields(o):
    c, k = inst[o]; out = []
    for cc in chain(c):
        for nm, t in classes[cc][1]:
            if t == 2:
                v = rid(k); fn = strings.get(nm, "?")
                if v and not (c in REFS and fn == "referent"): out.append((v, cname(cc).rsplit(".", 1)[-1] + "." + fn))
            k += SIZE[t]
    return out
def flag(o, name):
    c, k = inst[o]
    for cc in chain(c):
        for nm, t in classes[cc][1]:
            if strings.get(nm) == name: return d[k] != 0
            k += SIZE[t]
def children(o):
    if o in inst: return fields(o)
    if o in arrs:
        off, n = arrs[o]; return [(rid(off + q * IDS), "[%d]" % q) for q in range(n) if rid(off + q * IDS)]
    if o in classes:
        return [(rid(off), cname(o).rsplit(".", 1)[-1] + "::" + strings.get(nm, "?") + " (static)")
                for nm, t, off in classes[o][2] if t == 2 and rid(off)]
    return []
def desc(o):
    if o in inst: return cname(inst[o][0])
    if o in arrs: return "Object[]"
    if o in classes: return "class " + cname(o)
    return "?"
def field(o, name):
    for v, f in fields(o):
        if f.endswith("." + name): return v
def text(o):
    v = field(o, "value") if o in inst else None
    if v in prims:
        off, n, t = prims[v]
        return d[off:off + n].decode("latin1") if t == 8 else d[off:off + 2 * n].decode("utf-16-be", "replace")

tcls = {c for c in classes if cname(c) == target}
alive = [o for o, v in inst.items() if v[0] in tcls]
dead = [o for o in alive if flag(o, "mDestroyed")]
print("%s: %d instances, %d destroyed" % (target, len(alive), len(dead)))
dset = set(dead); direct = collections.defaultdict(list)
for o in list(inst) + list(arrs) + list(classes):
    for v, f in children(o):
        if v in dset: direct[v].append(desc(o) + " ." + f)
parent = {}; queue = collections.deque()
for o, t in roots:
    if o not in parent: parent[o] = (None, "ROOT " + t); queue.append(o)
while queue:
    o = queue.popleft()
    for v, f in children(o):
        if v not in parent: parent[v] = (o, f); queue.append(v)
for m in dead:
    print("\n=== destroyed %s (%s) ===" % (target.rsplit(".", 1)[-1], "strongly reachable" if m in parent else "only weakly reachable"))
    for r, q in collections.Counter(direct[m]).most_common(15): print("   %3d x %s" % (q, r))
    if m in parent:
        steps = []; o = m
        while o is not None:
            p, f = parent[o]; steps.append((desc(o), f)); o = p
        print("shortest path (root -> instance):")
        for ds, f in reversed(steps): print("   %s   via %s" % (ds, f))
print("\n=== live windows ===")
for o, (c, _) in inst.items():
    if cname(c) != "android.view.View$AttachInfo" or o not in parent: continue
    vto = field(o, "mTreeObserver"); vri = field(o, "mViewRootImpl")
    lst = field(vto, "mOnGlobalFocusListeners") if vto else None
    arr = field(lst, "array") if lst else None
    kinds = collections.Counter(desc(v) for v, _ in children(arr)) if arr in arrs else {}
    wa = field(vri, "mWindowAttributes") if vri in inst else None
    print("- %s focus listeners=%s" % (text(field(wa, "mTitle")) if wa in inst else None, dict(kinds)))
