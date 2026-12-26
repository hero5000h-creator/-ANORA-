# ANORA notes for coding agents

## Code map (Graphify)

- Setup in a fresh session (about 30 s, once): `uv tool install graphifyy` (or `pipx install graphifyy`), then `./tools/graph.sh` (about 5 s). Nothing leaves the machine: code is parsed locally with tree-sitter, no LLM.
- Most app logic is inline JavaScript in `src/app.html`. Graphify does not parse script inside HTML, so `tools/graph_app_js.py` mirrors it into `.graphify-src/app.html.js` with the same line numbers. A result like `.graphify-src/app.html.js:4641` means `src/app.html` line 4641. Always edit `src/app.html`, never the mirror.
- After changing code, rebuild with `./tools/graph.sh` (not plain `graphify update .`, which would miss app.html changes).
- `graphify-out/` and `.graphify-src/` are gitignored: the graph is rebuilt in each session, never committed. Ignore the generic rule below about a committed graph.json.
- Skipped on purpose (`.graphifyignore`): Quran text and data (`data/`, `src/data.js`, `src/k.js`), fonts and CSS, store assets.
- All app text stays فصحى (Modern Standard Arabic).
- Build output: `tools/build.py` writes the app's script to `www/app.js` and trims it and the main style with esbuild (whitespace and comments only, names kept). Run `npm ci` first or the build ships them untrimmed. Tests that need inner functions use `tests/hook.js`, which patches a copy of `www/app.js`.

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

Rules:
- When graphify-out/graph.json exists, use the graph before your first grep, search or source-file read for a codebase question, and put this rule in every subagent prompt that explores code. For a precise structural lookup, run a terse `file:line` command — `graphify def NAME`, `graphify callers NAME` / `graphify callees NAME` (add `--depth 3` for callers of callers), `graphify chain FROM TO`, `graphify importers FILE`, `graphify tests NAME`, or `graphify outline FILE`; `callers` already cross-checks with rg, so do not grep again to confirm. Use `graphify query "<question>"` for a broad question about how a feature spans files. Read raw files only for the lines these commands point to. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. When the answer is under a Markdown heading, `graphify section "<heading>"` prints that section's text, so the .md need not be opened. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
- A committed graphify-out/graph.json is rewritten whole on every build, so a large diff to it in a pull request is expected. Do not flag it as churn or suggest skipping the graph rebuild or its hooks.

## unslop (UI review skill)

- `.claude/skills/unslop` is heydamir/unslop (CC BY 4.0, by Damir Sokolovsky, credit kept in the files). Trigger: `/unslop`. Dev tool only, nothing ships in the app.
- ANORA is Arabic and Quranic: its `references/rtl.md` rules win over the general passes, and Quran text is never restyled with glow or animation.
- Run it in polish mode: the app has a real brand (gold on paper, mushaf fonts), so keep the palette, type and layout and fix only what the audit finds. Show the audit to Mn before editing.

## English mode

- Settings › Language switches to English (`localStorage["anora.lang"]="en"`) and reloads. Arabic loads nothing extra and must look exactly as before.
- Interface words stay Arabic in `src/app.html`; `tools/build.py` writes `www/en.js` from `src/i18n/` (`en.json` Arabic→English, `surahs.tsv`, `sources-en.html`, `adhkar-en.json`). A new Arabic UI string needs its English line in `src/i18n/en.json`, or it shows in Arabic in English mode.
- Quran text and the Arabic adhkar are never translated in place (see `TX_SKIP`). The meanings come word for word from QuranEnc (`data/tr/`, refresh with `tools/fetch_translation.py`); never edit those files.
