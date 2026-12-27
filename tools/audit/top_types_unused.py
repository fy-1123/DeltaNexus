# -*- coding: utf-8 -*-
"""一次性：找出真正未被任何 Java 引用的顶层类型，并标注注解/资源引用。"""
import os, re, json
from collections import defaultdict

ROOT = os.path.join('src', 'main', 'java')
files = [os.path.join(dp, f) for dp, dn, fn in os.walk(ROOT) for f in fn if f.endswith('.java')]
src = {p: open(p, encoding='utf-8').read() for p in files}

def strip_noise(t):
    t = re.sub(r'/\*.*?\*/', ' ', t, flags=re.S)
    t = re.sub(r'//[^\n]*', ' ', t)
    t = re.sub(r'"(\\.|[^"\\])*"', '""', t)
    return t

def top_level_types(text):
    """返回顶层类型名（brace 深度 0，排除注释/字符串）。"""
    t = strip_noise(text)
    # 去掉 package / import 行
    t = re.sub(r'^(package|import)\s[^;]*;', '', t, flags=re.M)
    depth = 0
    names = []
    i = 0
    n = len(t)
    # 简单扫描：在每行上检查 depth==0 时匹配类型声明
    # 逐字符跟踪 { }
    buf = []
    # 按行处理
    pos = 0
    lines = t.split('\n')
    for ln in lines:
        if depth == 0:
            m = re.search(r'\b(?:public\s+|final\s+|abstract\s+|sealed\s+|non-sealed\s+|strictfp\s+)*(class|interface|enum|record|@interface)\s+(\w+)', ln)
            if m:
                names.append(m.group(2))
        depth += ln.count('{') - ln.count('}')
    return names

defined = {}
for p, text in src.items():
    for name in top_level_types(text):
        defined[name] = p

clean = {p: strip_noise(t) for p, t in src.items()}
res_root = os.path.join('src', 'main', 'resources')
res_all = ''
for dp, dn, fn in os.walk(res_root):
    for f in fn:
        fp = os.path.join(dp, f)
        try:
            res_all += fp + '\n' + open(fp, encoding='utf-8', errors='ignore').read() + '\n'
        except Exception:
            pass

# 也把 build.gradle / mods.toml 纳入引用检查
extra = ''
for f in ['build.gradle', 'META-INF/mods.toml', 'gradle.properties']:
    try:
        extra += open(f, encoding='utf-8', errors='ignore').read() + '\n'
    except Exception:
        pass

out = []
for name in sorted(defined):
    f = defined[name]
    pat = re.compile(r'\b' + re.escape(name) + r'\b')
    used_by = [p for p, t in clean.items() if p != f and pat.search(t)]
    if used_by:
        continue
    in_res = bool(re.search(r'\b' + re.escape(name) + r'\b', res_all + extra))
    # 注解行
    text = src[f]
    idx = text.find(name)
    # 找声明行前 3 行
    lines = text.split('\n')
    decl_line = 0
    for i, ln in enumerate(lines):
        if re.search(r'\b(class|interface|enum|record|@interface)\s+' + re.escape(name) + r'\b', ln):
            decl_line = i
            break
    ctx = '\n'.join(lines[max(0, decl_line - 4):decl_line + 1])
    out.append({'name': name, 'file': f.replace('\\', '/'), 'line': decl_line + 1, 'in_res_or_gradle': in_res, 'ctx': ctx})

print(json.dumps(out, ensure_ascii=False, indent=1))
json.dump(out, open('build/top_types_unused.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print('\ncount:', len(out))
