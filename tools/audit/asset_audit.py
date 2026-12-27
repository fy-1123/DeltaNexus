# -*- coding: utf-8 -*-
"""一次性：资源/注册/网络包/结构文件 的未使用扫描。"""
import os, re, json
from collections import defaultdict, Counter

JAVA = 'src/main/java'
RES = 'src/main/resources'
files = [os.path.join(dp, f) for dp, dn, fn in os.walk(JAVA) for f in fn if f.endswith('.java')]
src = {p: open(p, encoding='utf-8').read() for p in files}
allsrc = '\n'.join(src.values())

def strip_noise(t):
    t = re.sub(r'/\*.*?\*/', ' ', t, flags=re.S)
    t = re.sub(r'//[^\n]*', ' ', t)
    t = re.sub(r'"(\\.|[^"\\])*"', '""', t)
    return t
clean = '\n'.join(strip_noise(t) for t in src.values())

print('=== 1. 文本资源引用扫描 ===')
for sub in ['assets/deltanexus/textures', 'assets/deltanexus/models', 'assets/deltanexus/lang']:
    root = os.path.join(RES, sub)
    for dp, dn, fn in os.walk(root):
        for f in fn:
            p = os.path.join(dp, f).replace('\\', '/')
            rel = p[len(RES) + 1:]
            if '/lang/' in rel:
                continue
            if rel.endswith('.png'):
                key = 'deltanexus:' + rel.split('textures/', 1)[1].rsplit('.', 1)[0]
                hits = len(re.findall(re.escape(key), allsrc))
                print(f'{hits:4d}  {rel}')
            elif rel.endswith('.json'):
                key = 'deltanexus:' + rel.split('models/', 1)[1].rsplit('.', 1)[0]
                hits = len(re.findall(re.escape(key), allsrc))
                print(f'{hits:4d}  {rel}')
            else:
                print(f'  ?  {rel}')

print()
print('=== 2. 语言键：已定义但源码未引用（仅精确字面量匹配） ===')
import json as J
zh = J.load(open(os.path.join(RES, 'assets/deltanexus/lang/zh_cn.json'), encoding='utf-8'))
en = J.load(open(os.path.join(RES, 'assets/deltanexus/lang/en_us.json'), encoding='utf-8'))
unused_zh = []
for k in zh:
    if k in allsrc:
        continue
    # 也看前缀键（拼接）
    unused_zh.append(k)
print(f'keys total={len(zh)} 未在 java 源码中出现: {len(unused_zh)}')
for k in unused_zh[:80]:
    print('  ', k, '=>', zh[k])

print()
print('=== 3. 网络包：类名出现位置分布 ===')
pkt_dir = os.path.join(JAVA, 'com/deltanexus/system/network/packet')
pkts = sorted(f[:-5] for f in os.listdir(pkt_dir) if f.endswith('.java'))
print('packet classes:', len(pkts))
only_self = []
low = []
for name in pkts:
    # 引用位置：除自身文件外
    occ = Counter()
    for p, t in src.items():
        c = len(re.findall(r'\b' + re.escape(name) + r'\b', t))
        if c:
            occ[p.split('com/deltanexus/system/')[-1]] = c
    total = sum(occ.values())
    if total <= 1:
        only_self.append(name)
    elif total <= 3:
        low.append((name, total, dict(occ)))
print('仅自身出现(可能死包):', only_self)
print('出现≤3次:')
for n, c, o in low:
    print('  ', n, c, o)

print()
print('=== 4. GameTest 空结构文件 vs 测试类 ===')
struct_dir = os.path.join(RES, 'data/deltanexus/structures')
snbt = sorted(f[:-11] for f in os.listdir(struct_dir) if f.endswith('.empty.snbt'))
tests = sorted(f[:-5] for f in os.listdir(os.path.join(JAVA, 'com/deltanexus/system/test')) if f.endswith('.java'))
print('snbt:', len(snbt), ' test java:', len(tests))
norm = lambda s: s.lower()
sn = {norm(x) for x in snbt}
tn = {norm(x) for x in tests}
print('结构文件无同名测试类:', sorted(sn - tn))
print('测试类无同名结构文件:', sorted(tn - sn))

print()
print('=== 5. 未在源码中出现的资源名/模型 ===')
# model files 对应物品 id（注册名）
print('done')
