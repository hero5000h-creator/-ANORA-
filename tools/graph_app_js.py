#!/usr/bin/env python3
"""Copy the inline <script> code of src/app.html into .graphify-src/app.html.js
so Graphify's code parser (tree-sitter) can map the app's functions.

Every non-script line is left blank, so line N in the .js file is line N in
src/app.html: Graphify's file:line answers point straight at app.html.
Run before `graphify update .` (tools/graph.sh does both)."""
import pathlib, re, sys

root = pathlib.Path(__file__).resolve().parent.parent
src = root / "src" / "app.html"
out_dir = root / ".graphify-src"
out_dir.mkdir(exist_ok=True)

lines = src.read_text(encoding="utf-8").split("\n")
out, inside = [], False
open_re = re.compile(r"<script(?![^>]*\bsrc=)[^>]*>", re.I)
for line in lines:
    if not inside:
        m = open_re.search(line)
        if m:
            rest = line[m.end():]
            end = rest.lower().find("</script>")
            if end >= 0:
                out.append(rest[:end])
            else:
                out.append(rest)
                inside = True
            continue
        out.append("")
    else:
        end = line.lower().find("</script>")
        if end >= 0:
            out.append(line[:end])
            inside = False
        else:
            out.append(line)

(out_dir / "app.html.js").write_text("\n".join(out), encoding="utf-8")
print(f"wrote .graphify-src/app.html.js ({len(out)} lines, mirrors src/app.html)")
