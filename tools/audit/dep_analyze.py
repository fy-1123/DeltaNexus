# -*- coding: utf-8 -*-
"""一次性分析脚本：DeltaNexus 包依赖 + 疑似未引用顶层类型。"""
import os, re, sys, json
from collections import defaultdict, Counter

ROOT = os.path.join('src', 'main', 'java')
PKG_PREFIX = 'com.deltanexus'

files = []
for dp, dn, fn in os.walk(ROOT):
    for f in fn:
        if f.endswith('.java'):
            files.append(os.path.join(dp, f))

# 读文件
src = {}
for p in files:
    with open(p, encoding='utf-8') as fh:
        src[p] = fh.read()

pkg_of = {}
imports_of = defaultdict(set)
defined = {}  # type name -> file
for p, text in src.items():
    m = re.search(r'^package\s+([\w.]+);', text, re.M)
    pkg = m.group(1) if m else ''
    pkg_of[p] = pkg
    for m in re.finditer(r'^import\s+(?:static\s+)?([\w.*]+);', text, re.M):
        imports_of[p].add(m.group(1))
    for m in re.finditer(r'^\s*(?:public\s+|final\s+|abstract\s+|sealed\s+|non-sealed\s+)*(class|interface|enum|record|@interface)\s+(\w+)', text, re.M):
        defined.setdefault(m.group(2), p)

# 包级依赖：按 import 解析到具体类所属包
type_to_file = defined
pkg_edges = Counter()   # (srcPkg, dstPkg) -> count
pkg_classes = defaultdict(set)
for p, pkg in pkg_of.items():
    pkg_classes[pkg].add(p)

for p, imps in imports_of.items():
    sp = pkg_of[p]
    for imp in imps:
        if not imp.startswith(PKG_PREFIX):
            continue
        if imp.endswith('.*'):
            dp = imp[:-2]
        else:
            dp = imp.rsplit('.', 1)[0]
            # 可能是嵌套类 / 具体类
            if dp not in pkg_classes and imp in [PKG_PREFIX + '.' + x for x in []]:
                pass
        if dp == sp:
            continue
        if dp in pkg_classes:
            pkg_edges[(sp, dp)] += 1
        else:
            # 尝试按类名找
            cand = imp.rsplit('.', 1)[-1]
            if cand in type_to_file:
                dp2 = pkg_of[type_to_file[cand]]
                if dp2 != sp and dp2 in pkg_classes:
                    pkg_edges[(sp, dp2)] += 1

# 同级输出：每个包的文件数 / LOC / 出边 / 入边
pkg_loc = Counter()
for p, text in src.items():
    pkg_loc[pkg_of[p]] += text.count('\n') + 1

out_edges = defaultdict(Counter)
in_edges = defaultdict(Counter)
for (a, b), c in pkg_edges.items():
    out_edges[a][b] += c
    in_edges[b][a] += c

print('=== 包级依赖（包名相对 com.deltanexus.system）===')
short = lambda p: p.replace('com.deltanexus.system.', '').replace('com.deltanexus.', '')
allp = sorted(pkg_classes, key=lambda x: (-pkg_loc[x]))
print(f'total packages with java: {len(allp)}')
for p in allp:
    l = pkg_loc[p]
    if l == 0:
        continue
    print(f'{short(p):40s} files={len(pkg_classes[p]):3d} loc={l:5d} out={sum(out_edges[p].values()):4d} in={sum(in_edges[p].values()):4d}')

print()
print('=== 包级出边明细（>=1）===')
for a in sorted(out_edges, key=lambda x: -sum(out_edges[x].values())):
    if not out_edges[a]:
        continue
    print(short(a), '->', ', '.join(f'{short(b)}:{c}' for b, c in out_edges[a].most_common()))

# 强连通分量（包级）
sys.setrecursionlimit(10000)
nodes = [p for p in allp if pkg_loc[p] > 0]
adj = {p: [b for b in out_edges[p] if b in pkg_loc] for p in nodes}
index = {}
low = {}
onstack = {}
stack = []
counter = [0]
sccs = []

def strongconnect(v):
    index[v] = low[v] = counter[0]; counter[0] += 1
    stack.append(v); onstack[v] = True
    for w in adj[v]:
        if w not in index:
            strongconnect(w)
            low[v] = min(low[v], low[w])
        elif onstack.get(w):
            low[v] = min(low[v], index[w])
    if low[v] == index[v]:
        comp = []
        while True:
            w = stack.pop(); onstack[w] = False
            comp.append(w)
            if w == v: break
        if len(comp) > 1:
            sccs.append(comp)

for v in nodes:
    if v not in index:
        strongconnect(v)

print()
print('=== 包级循环依赖 SCC（>1 个包）===')
for comp in sccs:
    print([short(x) for x in comp])

# 疑似未引用类型：统计类型名在其他文件中的出现
print()
print('=== 疑似未引用顶层类型 ===')
# 极简去注释/字符串，避免误命中
def strip_noise(t):
    t = re.sub(r'/\*.*?\*/', ' ', t, flags=re.S)
    t = re.sub(r'//[^\n]*', ' ', t)
    t = re.sub(r'"(\\.|[^"\\])*"', '""', t)
    return t

clean = {p: strip_noise(t) for p, t in src.items()}
names = sorted(defined)
# 只处理 com.deltanexus 的
unused = []
for name in names:
    f = defined[name]
    if PKG_PREFIX not in pkg_of[f]:
        continue
    pat = re.compile(r'\b' + re.escape(name) + r'\b')
    used_by = set()
    for p, t in clean.items():
        if p == f:
            continue
        if pat.search(t):
            used_by.add(p)
    if not used_by:
        unused.append((name, f))
for name, f in unused:
    print(f'{name:40s} {f}')

json.dump({
    'pkg_edges': [[a, b, c] for (a, b), c in pkg_edges.items()],
    'sccs': sccs,
    'unused': unused,
    'loc': pkg_loc,
}, open('build/dep_report.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print('\nsaved build/dep_report.json')
