#!/usr/bin/env python3
"""CI (r8-analyzer): print the scores from the R8 Configuration Analyzer's HTML report (the page draws them
from data embedded in it), so they show in the job log and summary without downloading the report."""
import re
import sys

html = open(sys.argv[1], encoding='utf-8', errors='replace').read()
print(f'report: {len(html)} characters')
seen = 0
for m in re.finditer(r'(shrink|optimi[sz]|obfuscat)[A-Za-z]*["\']?\s*[:=]\s*["\']?[0-9.]+', html, re.I):
    print('  ', html[max(0, m.start() - 60):m.end() + 60].replace('\n', ' '))
    seen += 1
    if seen >= 25:
        break
if not seen:
    for w in ('Shrink', 'Optimi', 'Obfusc'):
        for m in list(re.finditer(w, html))[:4]:
            print('  ', html[max(0, m.start() - 150):m.end() + 150].replace('\n', ' '))
