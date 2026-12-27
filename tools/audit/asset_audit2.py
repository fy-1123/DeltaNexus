# -*- coding: utf-8 -*-
"""一次性：资源 stem 引用、注册项对照、删功能残留 lang 键。"""
import os, re, json
from collections import defaultdict

JAVA = 'src/main/java'
RES = 'src/main/resources'
files = [os.path.join(dp, f) for dp, dn, fn in os.walk(JAVA) for f in fn if f.endswith('.java')]
src = {p: open(p, encoding='utf-8').read() for p in files}
allsrc = '\n'.join(src.values())
def strip_noise(t):
    t = re.sub(r'/\*.*?\*/', ' ', t, flags=re.S)
    t = re.sub(r'//[^\n]*', ' ', t)
    return t
clean = '\n'.join(strip_noise(t) for t in src.values())

print('=== A. 贴图/模型/结构 引用（按文件 stem） ===')
for sub in ['assets/deltanexus/textures', 'assets/deltanexus/models']:
    root = os.path.join(RES, sub)
    for dp, dn, fn in os.walk(root):
        for f in fn:
            stem = f.rsplit('.', 1)[0]
            p = os.path.relpath(os.path.join(dp, f), RES).replace('\\', '/')
            hits = len(re.findall(r'\b' + re.escape(stem) + r'\b', clean))
            print(f'{hits:4d}  {p}')

print()
print('=== B. lang 键：已删功能相关残留 ===')
zh = json.load(open(os.path.join(RES, 'assets/deltanexus/lang/zh_cn.json'), encoding='utf-8'))
kws = ['terminal', 'terminal_', 'bullet', 'ballistic', 'tacz', 'modular', 'recipe', 'warehouse', 'gear', 'workbench', 'web', 'tree', 'class', 'hud', 'grid', 'decrypt', 'lock', 'scene', 'trade']
for kw in kws:
    ks = [k for k in zh if kw in k.lower()]
    lit = [k for k in ks if k in allsrc]
    print(f'{kw:10s} total={len(ks):4d} 字面量命中={len(lit):4d} 未命中样例={[k for k in ks if k not in allsrc][:6]}')

print()
print('=== C. 注册物品（GridItems/LootItems/ToolItems/DoorItems + creative tabs）===')
for p in files:
    if re.search(r'/(GridItems|LootItems|ToolItems|DoorItems|ModCreativeTabs)\.java$', p):
        t = src[p]
        regs = re.findall(r'\.register\(\s*"([a-z0-9_]+)"', t)
        print(p.split('system/')[-1], '->', regs)

print()
print('=== D. 物品 id 对应 model 是否存在 ===')
mods = set(f[:-5] for f in os.listdir(os.path.join(RES, 'assets/deltanexus/models/item')) if f.endswith('.json'))
for p in files:
    if re.search(r'/(GridItems|LootItems|ToolItems|DoorItems)\.java$', p):
        for rid in re.findall(r'\.register\(\s*"([a-z0-9_]+)"', src[p]):
            if rid not in mods:
                print('  no model:', rid, 'in', p.split('system/')[-1])
print('  models:', sorted(mods))

print()
print('=== E. lang 键：全源码未出现且不含动态前缀 ===')
dyn_prefix = ('cfg.field.', 'cfg.enum.', 'cfg.', 'item.deltanexus.', 'block.deltanexus.', 'entity.deltanexus.', 'itemGroup.')
unused = []
for k in zh:
    if k in allsrc:
        continue
    if k.startswith(dyn_prefix) and not k.startswith(('cfg.msg.',)):
        continue
    unused.append(k)
print(f'static-ish unused: {len(unused)}')
for k in unused[:120]:
    print('   ', k, '=>', zh[k])
