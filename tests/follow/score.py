"""Scores follow-along replays against their truth (tests/follow).
python3 tests/follow/score.py <runs dir> [--json out.json]
Each <name>.run.json (drive.js) is scored against <name>.truth.json (synth.py / oracle.py) found beside its audio.

Per recording:
  words     words read (once, right) that the truth timed
  lag       seconds from the end of a word as said to the page lighting it: median and 90th percentile
  late      words lit more than 2 s after they were said (the page fell behind: a stall); not counted: words said
            between a mistake and the red that caught it (the page stops there)
  lost      words read that the page never lit
  early     words lit before the word before them was even finished (the page ran ahead of the reader)
  caught    mistakes (a word said in place of another, a word left out) that turned the word red (or one beside it)
  catch_s   seconds from the end of the mistake to the red
  false     words turned red that were read right
Faults per 100 words = (false + missed mistakes + late + lost + early) / words * 100: lower is better."""
import json, os, sys, glob, statistics as st

def score(run, truth):
    lit, red = run['lit'], run['red']
    nolag = set(truth.get('nolag', [])) | (set(w['k'] for w in truth['words'][:4]) if truth.get('rec') == 'mn' else set())
    mist = {e['k']: e for e in truth['events'] if e['type'] in ('sub', 'omit')}
    order = [w['k'] for w in truth['words']]
    end = {w['k']: w['end'] for w in truth['words']}
    # (the page stops at a mistake it catches and goes back: what the reader of a recording went on to say before
    # the red came cannot be lit in time, and sooner a red is no fault)
    held = []
    for k, e in mist.items():
        hit = [red[x] for x in [k] + ['%s:%d' % (k.split(':')[0], int(k.split(':')[1]) + d) for d in (-1, 1)] if x in red and red[x] >= e.get('t0', e['t']) - 0.5]
        if hit: held.append((e['t'], min(hit)))
    lags, late, lost, early = [], [], [], []
    for i, k in enumerate(order):
        if k in nolag or k in mist: continue
        if any(a < end[k] <= b for a, b in held) and (k not in lit or lit[k] > end[k] + 2.0): continue
        if k not in lit: lost.append(k); continue
        if lit[k] <= 0.75: continue                          # before the start word (shown when following began)
        lg = lit[k] - end[k]
        lags.append(lg)
        if lg > 2.0: late.append(k)
        # (a real reader's recording is timed less exactly: running ahead is only counted on made recordings)
        # (nor on what was lit between a mistake and its red: the reader of the recording goes back there)
        if truth.get('rec') != 'mn' and i > 0 and order[i - 1] in end and lit[k] < end[order[i - 1]] - 0.25 and not any(a < lit[k] <= b for a, b in held): early.append(k)
    # a page that was never reached at the end of the recording is not "lost" past the first missed run of 3
    near = lambda k: [k] + ['%s:%d' % (k.split(':')[0], int(k.split(':')[1]) + d) for d in (-1, 1)]
    caught, catch_s = [], []
    for k, e in mist.items():
        hit = [red[x] for x in near(k) if x in red and red[x] >= e.get('t0', e['t']) - 0.5]
        if hit:
            caught.append(k); catch_s.append(min(hit) - e['t'])
    okRed = set(x for k in mist for x in near(k))
    false = [k for k in red if k not in okRed and red[k] > 0.75]
    n = len([k for k in order if k not in nolag and k not in mist])
    missed = len(mist) - len(caught)
    faults = len(false) + missed + len(late) + len(lost) + len(early)
    return {'words': n, 'lag_med': round(st.median(lags), 2) if lags else None,
            'lag_p90': round(sorted(lags)[int(len(lags) * 0.9)] if lags else 0, 2), 'late': len(late), 'lost': len(lost), 'early': len(early),
            'mistakes': len(mist), 'caught': len(caught), 'catch_s': round(st.median(catch_s), 2) if catch_s else None,
            'false': len(false), 'false_k': false, 'missed_k': [k for k in mist if k not in caught], 'late_k': late[:8], 'lost_k': lost[:8],
            'faults': faults, 'per100': round(faults * 100 / max(1, n), 1), 'cpu': run.get('stats', '')}

def main():
    d = sys.argv[1]
    rows = {}
    for f in sorted(glob.glob(os.path.join(d, '*.run.json'))):
        run = json.load(open(f))
        name = os.path.basename(f)[:-9]
        tp = run['case'].get('truth')
        if not tp or not os.path.exists(tp): continue
        rows[name] = score(run, json.load(open(tp)))
    tot = {k: sum(r[k] for r in rows.values()) for k in ('words', 'late', 'lost', 'early', 'mistakes', 'caught', 'false', 'faults')}
    lagm = [r['lag_med'] for r in rows.values() if r['lag_med'] is not None]
    print('%-26s %5s %6s %6s %4s %4s %4s %7s %5s %5s %6s' % ('recording', 'words', 'lag', 'p90', 'late', 'lost', 'erly', 'caught', 'catch', 'false', 'f/100'))
    for n, r in rows.items():
        print('%-26s %5d %6s %6s %4d %4d %4d %3d/%-3d %5s %5d %6.1f' % (n, r['words'], r['lag_med'], r['lag_p90'], r['late'], r['lost'], r['early'],
              r['caught'], r['mistakes'], r['catch_s'], r['false'], r['per100']))
    print('%-26s %5d %6s %6s %4d %4d %4d %3d/%-3d %5s %5d %6.1f' % ('ALL', tot['words'], round(st.median(lagm), 2) if lagm else '-', '', tot['late'], tot['lost'], tot['early'],
          tot['caught'], tot['mistakes'], '', tot['false'], tot['faults'] * 100 / max(1, tot['words'])))
    if '--json' in sys.argv:
        json.dump({'rows': rows, 'total': tot}, open(sys.argv[sys.argv.index('--json') + 1], 'w'), ensure_ascii=False, indent=1)
    if '-v' in sys.argv:
        for n, r in rows.items():
            print(n, 'false', r['false_k'], 'missed', r['missed_k'], 'late', r['late_k'], 'lost', r['lost_k'])

if __name__ == '__main__':
    main()
