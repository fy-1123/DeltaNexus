# -*- coding: utf-8 -*-
import json, re, os, collections

zh = json.load(open('src/main/resources/assets/deltanexus/lang/zh_cn.json', encoding='utf-8'))
files = [os.path.join(dp, f) for dp, dn, fn in os.walk('src/main/java') for f in fn if f.endswith('.java')]
allsrc = '\n'.join(open(p, encoding='utf-8').read() for p in files)
lits = set(re.findall(r'"((?:[^"\\]|\\.)*)"', allsrc))

def used(k):
    if k in allsrc:
        return True
    n = len(k)
    for i in range(1, n - 1):
        c = k[i]
        if c == '.':
            left = k[:i + 1]
            right = k[i + 1:]
            if len(right) >= 2 and left in lits and right in lits:
                return True
            left2 = k[:i]
            right2 = k[i:]
            if len(left2) >= 4 and left2 in lits and right2 in lits:
                return True
    return False

unused = [k for k in zh if not used(k)]
print('lits:', len(lits), 'total', len(zh), 'unused', len(unused))
grp = collections.Counter()
for k in unused:
    parts = k.split('.')
    grp['.'.join(parts[:3]) if len(parts) > 3 else k] += 1
for g, c in grp.most_common(40):
    print(f'{c:4d} {g}')
open('build/lang_unused3.txt', 'w', encoding='utf-8').write('\n'.join(f'{k}\t{zh[k]}' for k in unused))
