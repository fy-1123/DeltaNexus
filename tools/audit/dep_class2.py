# -*- coding: utf-8 -*-
"""在 dep_class.py 基础上：去掉仅 LOGGER/MODID 的 DeltaNexus 边后重算 SCC，输出 build/dep_class2.txt"""
import re, os, sys, collections

ROOT = 'src/main/java'
files = [os.path.join(dp, f) for dp, dn, fn in os.walk(ROOT) for f in fn if f.endswith('.java')]

def strip_code(src):
    out = []; i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == '/' and i + 1 < n and src[i+1] == '/':
            j = src.find('\n', i); i = n if j < 0 else j
        elif c == '/' and i + 1 < n and src[i+1] == '*':
            j = src.find('*/', i + 2); i = n if j < 0 else j + 2
        elif c == '"' and i + 2 < n and src[i+1] == '"' and src[i+2] == '"':
            j = src.find('"""', i + 3); i = n if j < 0 else j + 3; out.append(' ')
        elif c == '"':
            i += 1
            while i < n:
                if src[i] == '\\': i += 2; continue
                if src[i] == '"': i += 1; break
                i += 1
            out.append(' ')
        elif c == "'":
            i += 1
            while i < n:
                if src[i] == '\\': i += 2; continue
                if src[i] == "'": i += 1; break
                i += 1
            out.append(' ')
        else:
            out.append(c); i += 1
    return ''.join(out)

pkg_of = {}; src_of = {}
for p in files:
    raw = open(p, encoding='utf-8').read()
    m = re.search(r'^package\s+([\w.]+);', raw, re.M)
    pkg = m.group(1) if m else ''
    cls = os.path.basename(p)[:-5]
    fqn = (pkg + '.' + cls) if pkg else cls
    pkg_of[fqn] = pkg; src_of[fqn] = strip_code(raw)

simple_to_fqn = collections.defaultdict(list)
for fqn in src_of:
    simple_to_fqn[fqn.rsplit('.', 1)[-1]].append(fqn)

edges = collections.defaultdict(set)
import_re = re.compile(r'^import\s+(?:static\s+)?([\w.]+?)(?:\.\*)?;', re.M)
for fqn, code in src_of.items():
    cur_pkg = pkg_of[fqn]
    for m in import_re.finditer(code):
        imp = m.group(1)
        if imp in src_of:
            edges[fqn].add(imp)
        elif imp.rsplit('.', 1)[-1] in simple_to_fqn:
            cands = simple_to_fqn[imp.rsplit('.', 1)[-1]]
            same = [c for c in cands if pkg_of.get(c) == cur_pkg]
            t = (same or cands)[0]
            if t != fqn: edges[fqn].add(t)
    for other, opkg in pkg_of.items():
        if opkg == cur_pkg and other != fqn:
            simple = other.rsplit('.', 1)[-1]
            if re.search(r'\b' + re.escape(simple) + r'\b', code):
                edges[fqn].add(other)
edges = {k: v for k, v in edges.items() if v}

MOD = 'com.deltanexus.system.DeltaNexus'
dropped = 0
for a in list(edges):
    if MOD in edges[a]:
        refs = set(re.findall(r'DeltaNexus\.(\w+)', src_of[a]))
        if refs <= {'LOGGER', 'MODID'}:
            edges[a].discard(MOD); dropped += 1
edges = {k: v for k, v in edges.items() if v}
print('dropped LOGGER/MODID-only edges to DeltaNexus:', dropped)

sys.setrecursionlimit(30000)
def tarjan():
    index = {}; low = {}; stack = []; on = set(); ctr = [0]; sccs = []
    def strong(v):
        frames = [(v, iter(edges.get(v, ())))]
        index[v] = low[v] = ctr[0]; ctr[0] += 1
        stack.append(v); on.add(v)
        while frames:
            node, it = frames[-1]
            try:
                w = next(it)
                if w not in index:
                    index[w] = low[w] = ctr[0]; ctr[0] += 1
                    stack.append(w); on.add(w)
                    frames.append((w, iter(edges.get(w, ()))))
                elif w in on:
                    low[node] = min(low[node], index[w])
            except StopIteration:
                frames.pop()
                if frames:
                    p = frames[-1][0]; low[p] = min(low[p], low[node])
                if low[node] == index[node]:
                    comp = []
                    while True:
                        w = stack.pop(); on.remove(w); comp.append(w)
                        if w == node: break
                    sccs.append(comp)
    for v in sorted(src_of):
        if v not in index: strong(v)
    return sccs

sccs = tarjan()
cyc = [c for c in sccs if len(c) > 1]
out = []
w = out.append
w('after drop: nodes=%d edges=%d' % (len(src_of), sum(len(v) for v in edges.values())))
w('cyclic SCC sizes: ' + str(sorted([len(c) for c in cyc], reverse=True)))
for c in sorted(cyc, key=len, reverse=True)[:8]:
    w('\n-- size %d' % len(c))
    cs = set(c)
    ie = sum(1 for a in c for b in edges.get(a, ()) if b in cs)
    w('   internal edges=%d' % ie)
    for x in sorted(c)[:80]: w('   ' + x)
# 每层哪些类还在大 SCC
def layer(fqn):
    short = pkg_of[fqn].replace('com.deltanexus.system.', '')
    if short.startswith('test'): return 'test'
    if short.startswith('mixin'): return 'mixin'
    if short.startswith('client'): return 'client'
    if short.startswith('server') or short.startswith('init') or pkg_of[fqn] == 'com.deltanexus.system': return 'app'
    if short.split('.')[0] in ('common', 'config', 'capability', 'api', 'network', 'value'): return 'infra'
    return 'domain'
if cyc:
    big = set(max(cyc, key=len))
    w('\nbig SCC layer mix: ' + str(dict(collections.Counter(layer(x) for x in big))))
    w('big SCC pkg mix: ' + str(dict(collections.Counter(pkg_of[x].replace('com.deltanexus.system.','') for x in big).most_common(20))))
open('build/dep_class2.txt', 'w', encoding='utf-8').write('\n'.join(out))
print('written', len(out))
