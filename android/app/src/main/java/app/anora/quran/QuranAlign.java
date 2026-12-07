package app.anora.quran;

import java.util.Arrays;

/**
 * Lines the model's letter scores up against the words due next on the page (CTC forced alignment), instead of
 * reading what the model would write by itself and matching that afterwards.
 *
 * For each frame (40 ms) a token costs how far it is below the frame's best token (0 = the model's own pick). The
 * words due are laid out in order, letter by letter, with blanks, an optional word separator and an optional
 * stretch of "something else" between them; before them and after them the audio may be anything (already
 * given out, or not said yet), at a fixed cost per frame. The cheapest way through says, word by word, where it
 * was said and how well it fits. A word said as the page has it costs little; a word said wrong costs more than
 * letting its frames be "something else", so the path goes round it: it is passed over (skip), with its audio in
 * the stretch before the next word, where the caller reads what was said instead.
 *
 * Plain Java (no Android classes), tested on a desktop JVM.
 */
final class QuranAlign {

    /** cost of a frame of audio that is not the words due (before them, after them): as the model's own pick */
    static double FREE = 0.0;
    /** cost of a frame of "something else" between two words due (a word said wrong, a repeat, a breath) */
    static double ELSE = 0.05;
    /** what each letter of a word due that is lined up gains (so the path lines up what fits, and only that) */
    static double GAIN = 2.5;
    /** a letter lined up whose best frame is further than this below the model's pick: the model did not hear it */
    static double BAD = 3.0;
    /** passing over a word due (said wrong, or not said) */
    static double SKIP = 4.0;
    /** each further word passed over from the start (the reader is further down the page than the page thinks) */
    static double JUMP = 1.5;
    /** a letter of a word due that the model did not write (the mushaf spells a word its own way now and then) */
    static double DEL = 3.0;

    static int ALIF = QuranAsr.token('\u0627');

    static final class Result {
        /** per word due: frames [start, end] of its letters, or -1 if it was not lined up */
        int[] start, end;
        /** per word due: what lining it up cost (its letters and the blanks inside it) */
        double[] cost;
        /** per word due: its letters the model did not hear (lined up far below its pick, or stepped over) */
        int[] bad;
        /** per word due: the path went on past its last letter (into the gap after it or a later word) */
        boolean[] done;
        /** per word due: passed over, with a later word lined up */
        boolean[] skipped;
        /** per word due: frames of "something else" (or of the free stretch before the first word) right before it */
        int[] elseFrom, elseTo;
        /** the frame the free stretch after the words begins, or frames */
        int tailFrom;
        /** how many words were lined up (not passed over) */
        int lined;
    }

    // state kinds
    private static final byte P = 0, BL = 1, LT = 2, GB = 3, GS = 4, GE = 5, Q = 6;

    /**
     * @param lp     the model's scores, one row per frame
     * @param from   the first frame to look at (frames before it were given out already)
     * @param words  the words due, each its tokens (letters only)
     * @param blank  the blank token, sep the word separator token
     */
    static Result run(float[][] lp, int from, int[][] words, int blank, int sep) {
        int T = lp.length, W = words.length;
        Result r = new Result();
        r.start = new int[W];
        r.end = new int[W];
        r.cost = new double[W];
        r.bad = new int[W];
        r.done = new boolean[W];
        r.skipped = new boolean[W];
        r.elseFrom = new int[W];
        r.elseTo = new int[W];
        Arrays.fill(r.start, -1);
        Arrays.fill(r.end, -1);
        Arrays.fill(r.elseFrom, -1);
        Arrays.fill(r.elseTo, -1);
        r.tailFrom = T;
        if (from >= T || W == 0) return r;

        // states: P, then for each word (blank, letter) per letter, then gap blank, gap separator, gap else; then Q
        int S = 1;
        int[] base = new int[W], gap = new int[W];
        for (int w = 0; w < W; w++) {
            base[w] = S;
            S += 2 * words[w].length;
            gap[w] = S;
            S += 3;
        }
        int q = S++;
        byte[] kind = new byte[S];
        int[] tok = new int[S], wOf = new int[S], iOf = new int[S];
        boolean[] alt = new boolean[S];
        kind[0] = P;
        kind[q] = Q;
        Arrays.fill(wOf, -1);
        for (int w = 0; w < W; w++) {
            for (int i = 0; i < words[w].length; i++) {
                int b = base[w] + 2 * i;
                kind[b] = BL; tok[b] = blank; wOf[b] = w; iOf[b] = i;
                kind[b + 1] = LT; tok[b + 1] = words[w][i]; wOf[b + 1] = w; iOf[b + 1] = i;
                alt[b + 1] = i == words[w].length - 1;   // ى at the end of a word (على، وكفى) is said as a long a
            }
            kind[gap[w]] = GB; tok[gap[w]] = blank; wOf[gap[w]] = w;
            kind[gap[w] + 1] = GS; tok[gap[w] + 1] = sep; wOf[gap[w] + 1] = w;
            kind[gap[w] + 2] = GE; wOf[gap[w] + 2] = w;
        }

        final double INF = 1e18;
        double[] prev = new double[S], cur = new double[S];
        int nF = T - from;
        int[][] back = new int[nF][S];
        Arrays.fill(prev, INF);
        // before the first frame: in P, at no cost
        double[] start0 = new double[S];
        Arrays.fill(start0, INF);
        start0[0] = 0;

        for (int f = 0; f < nF; f++) {
            float[] p = lp[from + f];
            float mx = p[0];
            for (int k = 1; k < p.length; k++) if (p[k] > mx) mx = p[k];
            double[] pv = f == 0 ? start0 : prev;
            int[] bk = back[f];
            for (int s = 0; s < S; s++) {
                double best = INF;
                int arg = -1;
                switch (kind[s]) {
                    case P:
                        best = pv[0]; arg = 0;
                        break;
                    case BL:
                    case LT: {
                        int w = wOf[s], i = iOf[s];
                        // stay
                        if (pv[s] < best) { best = pv[s]; arg = s; }
                        if (kind[s] == BL) {
                            if (i > 0) { int l = s - 1; if (pv[l] < best) { best = pv[l]; arg = l; } }
                            else { double[] e = entry(pv, w, base, gap, words, q); if (e[0] < best) { best = e[0]; arg = (int) e[1]; } }
                        } else {
                            int b = s - 1;
                            if (pv[b] < best) { best = pv[b]; arg = b; }
                            if (i > 0) {
                                int l = s - 2;
                                if (tok[l] != tok[s] && pv[l] < best) { best = pv[l]; arg = l; }
                                if (i > 1) { int l2 = s - 4; if (pv[l2] + DEL < best) { best = pv[l2] + DEL; arg = l2; } }
                                else {
                                    double[] e = entry(pv, w, base, gap, words, q);
                                    if (e[0] + DEL < best) { best = e[0] + DEL; arg = (int) e[1]; }
                                }
                            } else {
                                double[] e = entry(pv, w, base, gap, words, q);
                                if (e[0] < best) { best = e[0]; arg = (int) e[1]; }
                            }
                            // the last letter dropped: the word's second last letter goes straight on (below, in the gap)
                        }
                        break;
                    }
                    case GB:
                    case GS:
                    case GE: {
                        int w = wOf[s], last = base[w] + 2 * words[w].length - 1;
                        if (pv[s] < best) { best = pv[s]; arg = s; }
                        if (pv[last] < best) { best = pv[last]; arg = last; }
                        if (words[w].length > 1 && pv[last - 2] + DEL < best) { best = pv[last - 2] + DEL; arg = last - 2; }
                        int g = gap[w];
                        for (int o = 0; o < 3; o++) {
                            int t = g + o;
                            if (t == s) continue;
                            if (kind[s] == GS && kind[t] == GE) continue;   // else, then a separator: only through a blank
                            if (pv[t] < best) { best = pv[t]; arg = t; }
                        }
                        break;
                    }
                    default: { // Q: from anywhere that lined up something, or straight from P
                        if (pv[q] < best) { best = pv[q]; arg = q; }
                        if (pv[0] < best) { best = pv[0]; arg = 0; }
                        for (int t = 1; t < q; t++) if (kind[t] != BL && pv[t] < best) { best = pv[t]; arg = t; }
                    }
                }
                double emit;
                switch (kind[s]) {
                    case P: case Q: emit = FREE; break;
                    case GE: emit = ELSE; break;
                    default: emit = mx - score(p, tok[s], alt[s]);
                }
                // a letter of a word due, newly reached: gained
                if (kind[s] == LT && arg != s && best < INF) best -= GAIN;
                cur[s] = best >= INF ? INF : best + emit;
                bk[s] = arg;
            }
            double[] t = prev; prev = cur; cur = t;
        }

        // the cheapest end: anywhere (the last word may be still being said)
        int end = 0;
        for (int s = 1; s < S; s++) if (prev[s] < prev[end]) end = s;
        int[] path = new int[nF];
        for (int f = nF - 1, s = end; f >= 0; f--) {
            path[f] = s;
            s = back[f][s];
        }

        // read the path: where each word's letters were, what they cost, what lay between
        int maxW = -1;
        double[] c = r.cost;
        double[] lmin = new double[S];
        Arrays.fill(lmin, 1e9);
        for (int f = 0; f < nF; f++) {
            int s = path[f], w = wOf[s];
            float[] p = lp[from + f];
            float mx = p[0];
            for (int k = 1; k < p.length; k++) if (p[k] > mx) mx = p[k];
            if (kind[s] == LT || (kind[s] == BL && iOf[s] > 0)) {
                if (kind[s] == LT) {
                    if (r.start[w] < 0) r.start[w] = from + f;
                    r.end[w] = from + f;
                    lmin[s] = Math.min(lmin[s], mx - score(p, tok[s], alt[s]));
                }
                c[w] += mx - score(p, tok[s], alt[s]);
                maxW = Math.max(maxW, w);
            }
            if (kind[s] == Q && r.tailFrom == T) r.tailFrom = from + f;
        }
        // a dropped letter counts too (the path stepped over it)
        for (int f = 1; f < nF; f++) {
            int a = path[f - 1], b = path[f];
            if (kind[b] == LT && (kind[a] == LT || kind[a] == BL) && wOf[a] == wOf[b] && iOf[b] - iOf[a] >= 2) c[wOf[b]] += DEL;
        }
        // letters not heard: lined up far below the model's pick, or never reached (stepped over) though the word was
        for (int w = 0; w < W; w++) {
            if (r.end[w] < 0) continue;
            for (int i = 0; i < words[w].length; i++) {
                int s = base[w] + 2 * i + 1;
                // an alif not heard is the mushaf's spelling or a long a said short, not a slip: the model often
                // leaves a long alif out (والقانتين heard والقنتين), and then lines it up on a poor frame or steps
                // over it; counted, it kept such a word from ever being heard and the follow-along sat on it
                if (lmin[s] > BAD && words[w][i] != ALIF) r.bad[w]++;
            }
        }
        for (int w = 0; w < W; w++) {
            if (r.end[w] < 0) continue;
            r.lined++;
            int lastF = r.end[w] - from;
            // done: after its last letter the path left the word (its gap, a later word, or the free stretch with the word whole)
            for (int f = lastF + 1; f < nF; f++) {
                int s = path[f];
                if (wOf[s] == w && (kind[s] == LT || kind[s] == BL)) continue;
                boolean whole = true;
                // the free stretch counts only if the word's last letter was reached
                int lastLetter = base[w] + 2 * words[w].length - 1;
                if (kind[s] == Q) whole = path[f - 1] == lastLetter || path[f - 1] == lastLetter - 2;
                r.done[w] = whole;
                break;
            }
        }
        for (int w = 0; w < W; w++) if (r.end[w] < 0 && w < maxW) r.skipped[w] = true;
        // the "something else" (or free start) right before each word lined up or passed over
        for (int w = 0; w <= Math.min(maxW, W - 1); w++) {
            int prevW = w - 1;
            while (prevW >= 0 && r.end[prevW] < 0) prevW--;
            int a = prevW < 0 ? 0 : r.end[prevW] - from + 1, b = r.start[w] >= 0 ? r.start[w] - from : nF;
            if (r.start[w] < 0) {
                // passed over: up to the next word lined up
                int nx = w + 1;
                while (nx < W && r.start[nx] < 0) nx++;
                b = nx < W ? r.start[nx] - from : nF;
            }
            int e0 = -1, e1 = -1;
            for (int f = Math.max(0, a); f < Math.min(nF, b); f++) {
                int s = path[f];
                if (kind[s] == GE || kind[s] == P) {
                    if (e0 < 0) e0 = f;
                    e1 = f;
                }
            }
            if (e0 >= 0) {
                r.elseFrom[w] = from + e0;
                r.elseTo[w] = from + e1;
            }
        }
        return r;
    }

    /**
     * How well one word's letters fit frames [f0, f1) by themselves (CTC Viterbi): the sum, over the frames, of how
     * far the path's token is below the frame's best token (0 = the model wrote exactly this word there). Blanks
     * and the word separator may come before, between and after the letters; each letter takes one frame at least.
     * Comparing two words over the same frames says which of them was said, and by how much.
     */
    static double fit(float[][] lp, int f0, int f1, int[] w, int blank, int sep) {
        f0 = Math.max(0, f0);
        f1 = Math.min(lp.length, f1);
        int n = w.length, S = 2 * n + 1;                          // blank, letter, blank, letter, ..., blank
        if (n == 0 || f1 - f0 < n) return 1e9;
        final double INF = 1e18;
        double[] pv = new double[S], cu = new double[S];
        Arrays.fill(pv, INF);
        for (int f = f0; f < f1; f++) {
            float[] p = lp[f];
            float mx = p[0];
            for (int k = 1; k < p.length; k++) if (p[k] > mx) mx = p[k];
            float gapS = Math.max(p[blank], p[sep]);
            for (int s = 0; s < S; s++) {
                boolean letter = (s & 1) == 1;
                double best;
                if (f == f0) best = s == 0 || s == 1 ? 0 : INF;
                else {
                    best = pv[s];
                    if (s > 0) best = Math.min(best, pv[s - 1]);
                    // a letter may follow the letter before it straight away when they differ
                    if (letter && s > 1 && w[s / 2] != w[s / 2 - 1]) best = Math.min(best, pv[s - 2]);
                }
                if (best >= INF) { cu[s] = INF; continue; }
                double c = letter ? mx - score(p, w[s / 2], s / 2 == n - 1) : mx - gapS;
                cu[s] = best + c;
            }
            double[] t = pv; pv = cu; cu = t;
        }
        return Math.min(pv[S - 1], pv[S - 2]);
    }

    /** what a frame costs fitIn() when it lies outside the word (before it or after it) */
    static double OUT = 0.4;

    /**
     * fit() of a word somewhere inside frames [f0, f1): the frames before and after it may be anything, at OUT each.
     * Two words compared this way over the same stretch say which of them was said there, even when the stretch
     * holds a little of the words beside it.
     */
    static double fitIn(float[][] lp, int f0, int f1, int[] w, int blank, int sep) {
        return fitInBoth(lp, f0, f1, w, blank, sep)[0];
    }

    /**
     * fitIn(), and (second) the cost of the word's own frames alone (without the frames outside it): how well the word
     * itself fits where it was found.
     */
    static double[] fitInBoth(float[][] lp, int f0, int f1, int[] w, int blank, int sep) {
        f0 = Math.max(0, f0);
        f1 = Math.min(lp.length, f1);
        int n = w.length, S = 2 * n + 1;
        if (n == 0 || f1 - f0 < n) return new double[] { 1e9, 1e9 };
        final double INF = 1e18;
        // state 0: before the word; 1..S: the word (blank, letter, ..., blank); S+1: after it
        double[] pv = new double[S + 2], cu = new double[S + 2];
        int[] po = new int[S + 2], co = new int[S + 2];                // frames outside the word on the best path
        Arrays.fill(pv, INF);
        for (int f = f0; f < f1; f++) {
            float[] p = lp[f];
            float mx = p[0];
            for (int k = 1; k < p.length; k++) if (p[k] > mx) mx = p[k];
            float gapS = Math.max(p[blank], p[sep]);
            for (int s = 0; s < S + 2; s++) {
                double best;
                int bo = 0;
                if (f == f0) best = s <= 2 ? 0 : INF;
                else {
                    best = pv[s]; bo = po[s];
                    if (s > 0 && pv[s - 1] < best) { best = pv[s - 1]; bo = po[s - 1]; }
                    if (s == 2 && pv[0] < best) { best = pv[0]; bo = po[0]; }
                    int ws = s - 1;
                    if (ws >= 0 && ws < S && (ws & 1) == 1 && ws > 1 && w[ws / 2] != w[ws / 2 - 1] && pv[s - 2] < best) { best = pv[s - 2]; bo = po[s - 2]; }
                    if (s == S + 1 && pv[S - 1] < best) { best = pv[S - 1]; bo = po[S - 1]; }
                }
                if (best >= INF) { cu[s] = INF; co[s] = 0; continue; }
                double c;
                boolean out = s == 0 || s == S + 1;
                if (out) c = OUT;
                else {
                    int ws = s - 1;
                    c = (ws & 1) == 1 ? mx - score(p, w[ws / 2], ws / 2 == n - 1) : mx - gapS;
                }
                cu[s] = best + c;
                co[s] = bo + (out ? 1 : 0);
            }
            double[] t = pv; pv = cu; cu = t;
            int[] u = po; po = co; co = u;
        }
        int e = S;
        if (pv[S - 1] < pv[e]) e = S - 1;
        if (pv[S + 1] < pv[e]) e = S + 1;
        return new double[] { pv[e], pv[e] - OUT * po[e] };
    }

    /** fitIn() of a word of the page, with or without its long alifs (as fitWord) */
    static double fitWordIn(float[][] lp, int f0, int f1, int[] w, int blank, int sep) {
        double a = fitIn(lp, f0, f1, w, blank, sep);
        int[] b = new int[w.length];
        int n = 0;
        for (int i = 0; i < w.length; i++) if (i == 0 || w[i] != ALIF) b[n++] = w[i];
        return n == w.length ? a : Math.min(a, fitIn(lp, f0, f1, Arrays.copyOf(b, n), blank, sep));
    }

    /** frames in [f0, f1) where the model's own pick is a letter (not a blank, not the word separator) */
    static int voiced(float[][] lp, int f0, int f1, int blank, int sep) {
        int c = 0;
        for (int f = Math.max(0, f0); f < Math.min(lp.length, f1); f++) {
            float[] p = lp[f];
            int a = 0;
            for (int k = 1; k < p.length; k++) if (p[k] > p[a]) a = k;
            if (a != blank && a != sep) c++;
        }
        return c;
    }

    /**
     * fit() of a word of the page, said with or without its long alifs inside it (the model often leaves a long a
     * out, and the mushaf's small alif is said as one): the better of the two.
     */
    static double fitWord(float[][] lp, int f0, int f1, int[] w, int blank, int sep) {
        double a = fit(lp, f0, f1, w, blank, sep);
        int[] b = new int[w.length];
        int n = 0;
        for (int i = 0; i < w.length; i++) if (i == 0 || w[i] != ALIF) b[n++] = w[i];
        return n == w.length ? a : Math.min(a, fit(lp, f0, f1, Arrays.copyOf(b, n), blank, sep));
    }

    static int YA = QuranAsr.token('\u064A');

    /**
     * A letter's score in a frame: the letter's own, or (for ي and ا at the end of a word) the other's, a little
     * lower: the mushaf's ى (على، وكفى) is said as a long a, which the model writes ا. Inside a word they stay
     * apart (قيل is not قال).
     */
    private static float score(float[] p, int t, boolean letter) {
        if (letter && t == YA) return Math.max(p[YA], p[ALIF] - 0.5f);
        if (letter && t == ALIF) return Math.max(p[ALIF], p[YA] - 0.5f);
        return p[t];
    }

    /** the cheapest way into word w's first state: from P (the first word), the word before's end or gap, or over a word passed */
    private static double[] entry(double[] pv, int w, int[] base, int[] gap, int[][] words, int q) {
        double best = 1e18;
        int arg = -1;
        if (w == 0) {
            best = pv[0];
            arg = 0;
        } else {
            int last = base[w - 1] + 2 * words[w - 1].length - 1;
            if (pv[last] < best) { best = pv[last]; arg = last; }
            for (int o = 0; o < 3; o++) if (pv[gap[w - 1] + o] < best) { best = pv[gap[w - 1] + o]; arg = gap[w - 1] + o; }
        }
        // words before it passed over (said wrong, or not said, or the reader went on further down): from the end of
        // an earlier word (up to three passed over), or from the free start (any number, a little dearer each)
        for (int k = 1; k <= Math.min(3, w - 1); k++) {
            int j = w - 1 - k, last = base[j] + 2 * words[j].length - 1;
            double c = SKIP * k;
            if (pv[last] + c < best) { best = pv[last] + c; arg = last; }
            for (int o = 0; o < 3; o++) if (pv[gap[j] + o] + c < best) { best = pv[gap[j] + o] + c; arg = gap[j] + o; }
        }
        if (w >= 1 && pv[0] + SKIP + JUMP * (w - 1) < best) { best = pv[0] + SKIP + JUMP * (w - 1); arg = 0; }
        return new double[] { best, arg };
    }
}
