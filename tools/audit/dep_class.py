# -*- coding: utf-8 -*-
"""类级依赖图 + SCC + 分层边统计。输出 build/dep_class.txt"""
import os, re, sys, collections, json

ROOT = 'src/main/java'
files = []
for dp, dn, fn in os.walk(ROOT):
    for f in fn:
        if f.endswith('.java'):
            files.append(os.path.join(dp, f))

# 1) 读源码，去注释与字符串字面量（避免伪引用）
def strip_code(src):
    out = []
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == '/' and i + 1 < n and src[i+1] == '/':
            j = src.find('\n', i)
            i = n if j < 0 else j
        elif c == '/' and i + 1 < n and src[i+1] == '*':
            j = src.find('*/', i + 2)
            i = n if j < 0 else j + 2
        elif c == '"' and i + 2 < n and src[i+1] == '"' and src[i+2] == '"':
            j = src.find('"""', i + 3)
            i = n if j < 0 else j + 3
            out.append(' ')
        elif c == '"':
            i += 1
            while i < n:
                if src[i] == '\\':
                    i += 2
                    continue
                if src[i] == '"':
                    i += 1
                    break
                i += 1
            out.append(' ')
        elif c == "'":
            i += 1
            while i < n:
                if src[i] == '\\':
                    i += 2
                    continue
                if src[i] == "'":
                    i += 1
                    break
                i += 1
            out.append(' ')
        else:
            out.append(c)
            i += 1
    return ''.join(out)

pkg_of = {}
src_of = {}
for p in files:
    raw = open(p, encoding='utf-8').read()
    m = re.search(r'^package\s+([\w.]+);', raw, re.M)
    pkg = m.group(1) if m else ''
    cls = os.path.basename(p)[:-5]
    fqn = (pkg + '.' + cls) if pkg else cls
    pkg_of[fqn] = pkg
    src_of[fqn] = strip_code(raw)
    # 顶层类型名（可能多个，记录首类型）
    # 简单名映射：文件名 = public 顶层类型

simple_to_fqn = collections.defaultdict(list)
for fqn in src_of:
    simple = fqn.rsplit('.', 1)[-1]
    simple_to_fqn[simple].append(fqn)

# 嵌套类型：找出所有 top-level 类型声明（同文件多个类）
all_types = dict(simple_to_fqn)

# 2) 边：显式 import + wildcard import + 同包
edges = collections.defaultdict(set)
def resolve(simple, cur_pkg, cur_fqn):
    cands = all_types.get(simple)
    if not cands:
        return None
    if len(cands) == 1:
        return cands[0]
    # 同包优先
    same = [c for c in cands if pkg_of.get(c) == cur_pkg]
    if same:
        return same[0]
    return cands[0]

import_re = re.compile(r'^import\s+(?:static\s+)?([\w.]+?)(?:\.\*)?;', re.M)
for fqn, code in src_of.items():
    cur_pkg = pkg_of[fqn]
    for m in import_re.finditer(code):
        imp = m.group(1)
        if imp in src_of:
            edges[fqn].add(imp)
        elif imp.rsplit('.', 1)[-1] in all_types:
            t = resolve(imp.rsplit('.', 1)[-1], cur_pkg, fqn)
            if t and t != fqn:
                edges[fqn].add(t)
    # 同包引用（简单名出现）
    # 同包类：code contains simple name as whole word
    body = code
    for other, opkg in pkg_of.items():
        if opkg == cur_pkg and other != fqn:
            simple = other.rsplit('.', 1)[-1]
            if re.search(r'\b' + re.escape(simple) + r'\b', body):
                edges[fqn].add(other)
edges = {k: v for k, v in edges.items() if v}

# 3) Tarjan SCC（迭代）
nodes = sorted(src_of)
index_counter = [0]
stack = []
on_stack = set()
indices = {}
lowlink = {}
sccs = []
sys.setrecursionlimit(20000)
def strongconnect_iter(v):
    frames = [(v, iter(edges.get(v, ())))]
    indices[v] = lowlink[v] = index_counter[0]
    index_counter[0] += 1
    stack.append(v)
    on_stack.add(v)
    while frames:
        node, it = frames[-1]
        try:
            w = next(it)
            if w not in indices:
                indices[w] = lowlink[w] = index_counter[0]
                index_counter[0] += 1
                stack.append(w)
                on_stack.add(w)
                frames.append((w, iter(edges.get(w, ()))))
            elif w in on_stack:
                lowlink[node] = min(lowlink[node], indices[w])
        except StopIteration:
            frames.pop()
            if frames:
                parent = frames[-1][0]
                lowlink[parent] = min(lowlink[parent], lowlink[node])
            if lowlink[node] == indices[node]:
                comp = []
                while True:
                    w = stack.pop()
                    on_stack.remove(w)
                    comp.append(w)
                    if w == node:
                        break
                sccs.append(comp)
for v in nodes:
    if v not in indices:
        strongconnect_iter(v)

cyclic = [c for c in sccs if len(c) > 1]
self_loops = [(v, v) for v in nodes if v in edges.get(v, ())]
acyclic_scc = [c[0] for c in sccs if len(c) == 1]
# 自环（类引用自己）不算循环

out = []
w = out.append
w('classes=%d edges=%d' % (len(edges), sum(len(v) for v in edges.values())))
w('cyclic SCCs=%d, classes in cycles=%d, self-loops=%d' % (len(cyclic), sum(len(c) for c in cyclic), len(self_loops)))
w('\n== Top cyclic SCCs ==')
for c in sorted(cyclic, key=len, reverse=True)[:20]:
    w('\n-- size %d' % len(c))
    # internal edge counts
    cs = set(c)
    ie = sum(1 for a in c for b in edges.get(a, ()) if b in cs)
    w('   internal edges=%d' % ie)
    for x in sorted(c)[:60]:
        w('   ' + x)

# 4) 分层
def layer(fqn):
    pkg = pkg_of[fqn]
    short = pkg.replace('com.deltanexus.system.', '')
    if short.startswith('test'):
        return 'test'
    if short.startswith('mixin'):
        return 'mixin'
    if short.startswith('client'):
        return 'client'
    if short.startswith('server') or short.startswith('init') or pkg == 'com.deltanexus.system':
        return 'app'
    if short.split('.')[0] in ('common', 'config', 'capability', 'api', 'network', 'value'):
        return 'infra'
    return 'domain'

w('\n== layer edges ==')
layer_edges = collections.Counter()
layer_nodes = collections.Counter()
for v in nodes:
    layer_nodes[layer(v)] += 1
for a, bs in edges.items():
    for b in bs:
        layer_edges[(layer(a), layer(b))] += 1
layers = ['domain', 'infra', 'app', 'client', 'mixin', 'test']
w('nodes: ' + str(dict(layer_nodes)))
w('      ' + ''.join(f'{l:>10}' for l in layers))
for a in layers:
    w(f'{a:>7}' + ''.join(f'{layer_edges[(a,b)]:10d}' for b in layers))

# 5) fan-in/fan-out top
fan_out = {v: len(edges.get(v, ())) for v in nodes}
fan_in = collections.Counter()
for a, bs in edges.items():
    for b in bs:
        fan_in[b] += 1
w('\n== top fan-out ==')
for v, n in sorted(fan_out.items(), key=lambda x: -x[1])[:25]:
    w(f'{n:4d} {v}')
w('\n== top fan-in ==')
for v, n in fan_in.most_common(25):
    w(f'{n:4d} {v}')

# 6) 反向边（客户端被服务端/非客户端引用、infra 引用 domain 等分层违规）
def violations():
    res = []
    order = {'domain': 0, 'infra': 1, 'app': 2, 'client': 3, 'mixin': 4, 'test': 5}
    # 规则：domain 不应引用 app/client/mixin/test；infra 不应引用 app/client；client 不应引用 server? 不用过严
    bad = []
    for a, bs in edges.items():
        la = layer(a)
        for b in bs:
            lb = layer(b)
            if la == 'domain' and lb in ('app', 'client', 'mixin', 'test'):
                bad.append((a, b))
            elif la == 'infra' and lb in ('app', 'client', 'mixin', 'test'):
                bad.append((a, b))
    return bad
bad = violations()
w('\n== domain/infra -> app/client/mixin/test edges: %d ==' % len(bad))
c = collections.Counter((layer(a), layer(b)) for a, b in bad)
w(str(dict(c)))
detail = collections.defaultdict(list)
for a, b in bad:
    detail[(layer(a), layer(b))].append((a, b))
for k, v in detail.items():
    w(f'\n-- {k}: {len(v)}')
    for a, b in v[:25]:
        w(f'   {a} -> {b}')

# 7) package-level bidirectional pairs (2-cycles) at class level
pairs = collections.Counter()
for a, bs in edges.items():
    for b in bs:
        pa, pb = pkg_of[a], pkg_of[b]
        if pa != pb:
            pairs[(pa, pb)] += 1
bidir = []
for (pa, pb), n in pairs.items():
    if (pb, pa) in pairs and pa < pb:
        bidir.append((pa.replace('com.deltanexus.system.', ''), pb.replace('com.deltanexus.system.', ''), n, pairs[(pb, pa)]))
w('\n== bidirectional package pairs (class-level) ==')
for pa, pb, n, m in sorted(bidir, key=lambda x: -(x[2] + x[3]))[:40]:
    w(f'{n:4d}/{m:<4d} {pa} <-> {pb}')

open('build/dep_class.txt', 'w', encoding='utf-8').write('\n'.join(out))
print('written', len(out), 'lines')
