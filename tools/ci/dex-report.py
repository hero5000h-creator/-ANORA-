#!/usr/bin/env python3
"""CI (r8-check): how much of the shrunk app's DEX code R8 renamed, and which packages it was told to leave as they are.

Google Play's "DEX code optimization" vital scores shrinking, optimisation and obfuscation; package-wide keep rules
(-keep class com.foo.** { *; }) are the usual reason a score is low. This prints the DEX size, the share of classes
R8 renamed, and the packages with the most classes left under their own names.

Usage: dex-report.py <app.apk> <mapping.txt> <dexdump>
"""
import collections
import os
import re
import subprocess
import sys
import tempfile
import zipfile

apk, mapping, dexdump = sys.argv[1:4]

renamed = set()
cls = re.compile(r'^(\S+) -> (\S+):$')
with open(mapping, encoding='utf-8') as f:
    for line in f:
        m = cls.match(line.rstrip('\n'))
        if m and m.group(1) != m.group(2):
            renamed.add(m.group(2))

names, dex_bytes = [], 0
with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as tmp:
    for info in z.infolist():
        if not re.fullmatch(r'classes\d*\.dex', info.filename):
            continue
        dex_bytes += info.file_size
        path = z.extract(info, tmp)
        out = subprocess.run([dexdump, path], capture_output=True, check=True).stdout.decode('utf-8', 'replace')
        for d in re.findall(r"Class descriptor\s*:\s*'L([^;]+);'", out):
            names.append(d.replace('/', '.'))

total = len(names)
kept = [n for n in names if n not in renamed]
pct = 100.0 * (total - len(kept)) / total if total else 0.0
by_pkg = collections.Counter('.'.join(n.split('.')[:-1][:3]) for n in kept if '.' in n)

print(f'DEX code (uncompressed): {dex_bytes / 1e6:.2f} MB in {total} classes')
print(f'classes renamed by R8 (obfuscation): {total - len(kept)} of {total} = {pct:.1f}%')
print('packages with the most classes under their own names:')
for p, n in by_pkg.most_common(15):
    print(f'  {n:5d}  {p}')
