package app.anora.quran;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/**
 * The harakat judge: listens beside the follow-along engine (QuranTrack) and answers one question about a word the
 * engine has already placed: was each of its short vowels said as the page has it?
 *
 * The model (obadx/muaalem-fastconformer-base-v1, Quran Muaalem License 1.0, see NOTICE) writes the Quran phonetic
 * script, 13 frames of 40 ms at each step of 520 ms, with no look back over the audio. The word and the few beside it
 * are lined up with those frames in the script they must sound like (hph.json); then, in the word's own frames, each
 * fatha, damma and kasra is changed for the other two. A mistake is another vowel that fits far better than the due
 * one, unless "no vowel at all" fits as well (a vowel swallowed or stopped on says nothing).
 *
 * Plain Java, one thread: the phone runs the model with LiteRT (MuaalemService), a test with Python's (tests/follow).
 */
public final class Muaalem {

    /** The two networks; the model's memory between steps is kept inside. */
    public interface Net {
        /** 8680 samples to 80 mel bands of 55 frames each (band by band) */
        void mel(float[] pcm, float[] mel) throws Exception;

        /** 80 bands of 57 frames to 13 frames of 44 raw scores */
        void step(float[] mel, float[] logits) throws Exception;

        /** forget what was heard so far */
        void reset() throws Exception;
    }

    public interface Out {
        /** pos: which symbol of the word was said as another; said: the vowel heard there; sure: a mistake, else a doubt */
        void wrong(int id, int pos, char said, boolean sure);
    }

    /** A word read, to be judged once enough was heard after it. */
    public static final class Ask {
        public int id;
        /** the phonetic script of the words around it, in the order of the page */
        public String[] ph;
        /** the word asked about, among them */
        public int k;
        /** where the first of them began, and where the word itself ended (samples since the start) */
        public long from, end;
    }

    public static final int RATE = 16000;
    static final int PCM = 8680, MEL = 80 * 55, IN = 80 * 57, STEP_FRAMES = 13, V = 44, LOGITS = STEP_FRAMES * V;
    private static final int CHUNK = 8560, HOP = CHUNK - 240, FRONT = 120, PFR = 55, MF = 57, WARM = 8, FIRST = 49, CF = 52, OVL = 5;
    static final int FRAME = RATE / 25;                       // samples of one frame of scores (40 ms)
    private static final int KEEP = 375;                      // frames of scores kept (15 s)
    private static final int WINDOW = 150;                    // frames lined up at once at most (6 s)
    /** how much must be heard after the word's end before it is judged, and at most used */
    static float AFTER = env("MU_AFTER", 0.6f), UPTO = env("MU_UPTO", 1.5f);
    /** how much better the other vowel must fit (log probability) */
    static float SURE = env("MU_SURE", 10f);
    /** another vowel that fits better by this much, but not by SURE: a doubt, not a mistake */
    static float DOUBT = env("MU_DOUBT", 5f);
    /** quiet after the word (ms) from which its last vowel is not judged: the reader stopped on it */
    private static final int STOPPED = 200;
    private static final int IDLE = RATE * 5 / 2, LEAD = RATE * 3 / 10;
    private static final double NEG = -1e30;
    private static final String SYMBOLS = "ءبتثجحخدذرزسشصضطظعغفقكلمنهوياۦۥ\u064E\u064F\u0650\u06EA\u0640\u0672\u0687\u06BA\u06FE\u06DC\u0619";
    static final String SHORT = "\u064E\u064F\u0650";

    private static float env(String k, float d) {
        try { String v = System.getenv(k); return v == null ? d : Float.parseFloat(v); } catch (Exception e) { return d; }
    }

    /** The model's number for a phonetic symbol, or -1. */
    static int id(char c) {
        int i = SYMBOLS.indexOf(c);
        return i < 0 ? -1 : i + 2;
    }

    private final Net net;
    private final Out out;
    public boolean debug = false;
    /** its frames of scores as they are written, for an engine that follows by them (Sounds); null: nobody asks */
    public Rows rows = null;

    public interface Rows {
        /** p: log probabilities (symbolOf says of what), at: the sample the frame begins at */
        void row(float[] p, long at);
    }

    /** the phonetic symbol of a number of the model, or 0 (nothing said) */
    public static char symbolOf(int id) {
        return id >= 2 && id - 2 < SYMBOLS.length() ? SYMBOLS.charAt(id - 2) : 0;
    }
    public int judged = 0, marked = 0, doubts = 0, unlined = 0, steps = 0;
    public long netNs = 0;

    // ---- the audio not yet heard by the model ----
    private float[] pend = new float[CHUNK * 4];
    private int pendN = 0;
    private long pos = -1;                                    // the sample after the last one fed (-1: nothing yet)
    private boolean idle = true;
    private long lastLoud = -1;
    private double floor = 0.003;

    // ---- this run of the model: from a voice after quiet to the next long quiet ----
    private long start = 0;                                   // the sample its first frame begins at
    private int chunks = 0, done = 0;
    private float[] mel = new float[80 * 400];                // mel frames waiting, frame by frame
    private int melN = 0;
    private final float[] pcm = new float[PCM], melOut = new float[MEL], in = new float[IN], raw = new float[LOGITS];
    private final ArrayList<float[]> lp = new ArrayList<>();
    private int lp0 = 0;                                      // the frame number of lp's first

    // ---- how loud each 20 ms was, for the quiet after a word ----
    private static final int EHOP = RATE / 50, EN = 1000;     // 20 s
    private final float[] energy = new float[EN];
    private double eSum = 0;
    private int eCount = 0;
    private long eAt = 0;                                     // number of the next 20 ms

    private final ArrayDeque<Ask> asks = new ArrayDeque<>();

    public Muaalem(Net net, Out out) {
        this.net = net;
        this.out = out;
    }

    /** The reader starts again somewhere else: nothing asked before counts. */
    public void reset() {
        asks.clear();
    }

    public void ask(Ask a) throws Exception {
        asks.add(a);
        answer();
    }

    /** n samples of the microphone, the first of them being sample number at. */
    public void feed(float[] x, int n, long at) throws Exception {
        if (at != pos) {                                      // audio was lost: what comes now is a new beginning
            idle = true;
            pendN = 0;
            lastLoud = -1;
            eAt = at / EHOP;
            eCount = (int) (at % EHOP);
            eSum = 0;
        }
        if (pend.length < pendN + n) pend = Arrays.copyOf(pend, (pendN + n) * 2);
        System.arraycopy(x, 0, pend, pendN, n);
        pendN += n;
        pos = at + n;
        for (int i = 0; i < n; i++) {
            eSum += x[i] * x[i];
            if (++eCount < EHOP) continue;
            float rms = (float) Math.sqrt(eSum / EHOP);
            floor = rms < floor ? floor * 0.81 + rms * 0.19 : floor * 0.996 + rms * 0.004;
            if (rms > Math.max(floor * 2.5, 0.003)) lastLoud = at + i;
            energy[(int) (eAt++ % EN)] = rms;
            eSum = 0;
            eCount = 0;
        }
        boolean voice = lastLoud >= 0 && pos - lastLoud < IDLE;
        if (idle) {
            // quiet: the model rests, and the last moments are kept so the first letter is not cut
            if (!voice) {
                keep(LEAD);
                return;
            }
            keep((int) Math.min(pendN, pos - lastLoud + LEAD + n));
            idle = false;
            net.reset();
            start = pos - pendN;
            chunks = done = melN = lp0 = 0;
            lp.clear();
        }
        while (pendN >= CHUNK) chunk();
        answer();
        if (!voice) {
            idle = true;
            asks.clear();
            keep(LEAD);
        }
    }

    private void keep(int n) {
        if (pendN <= n) return;
        System.arraycopy(pend, pendN - n, pend, 0, n);
        pendN = n;
    }

    /** The next 535 ms (520 of them new) to mel frames, and a step of the model when it has enough of them. */
    private void chunk() throws Exception {
        long t0 = System.nanoTime();
        Arrays.fill(pcm, 0, FRONT, 0f);
        System.arraycopy(pend, 0, pcm, FRONT, CHUNK);
        net.mel(pcm, melOut);
        int a = chunks == 0 ? 0 : 2, b = PFR - 1;
        for (int f = a; f < b; f++, melN++) for (int k = 0; k < 80; k++) mel[melN * 80 + k] = melOut[k * PFR + f];
        chunks++;
        pendN -= HOP;
        System.arraycopy(pend, HOP, pend, 0, pendN);
        while (melN >= (done == 0 ? FIRST : MF)) {
            int w = done == 0 ? WARM : 0;
            Arrays.fill(in, 0f);
            for (int f = w; f < MF; f++) for (int k = 0; k < 80; k++) in[k * MF + f] = mel[(f - w) * 80 + k];
            net.step(in, raw);
            for (int f = 0; f < STEP_FRAMES; f++) {
                float[] p = logSoftmax(raw, f * V);
                if (rows != null) rows.row(p, start + (long) (lp0 + lp.size()) * FRAME);
                lp.add(p);
            }
            while (lp.size() > KEEP) { lp.remove(0); lp0++; }
            int adv = done == 0 ? FIRST - OVL : CF;
            melN -= adv;
            System.arraycopy(mel, adv * 80, mel, 0, melN * 80);
            done++;
            steps++;
        }
        netNs += System.nanoTime() - t0;
    }

    private static float[] logSoftmax(float[] x, int o) {
        float m = x[o];
        for (int i = 1; i < V; i++) m = Math.max(m, x[o + i]);
        double s = 0;
        for (int i = 0; i < V; i++) s += Math.exp(x[o + i] - m);
        float l = (float) Math.log(s) + m;
        float[] r = new float[V];
        for (int i = 0; i < V; i++) r[i] = x[o + i] - l;
        return r;
    }

    private void answer() {
        int heard = lp0 + lp.size();
        for (Iterator<Ask> it = asks.iterator(); it.hasNext(); ) {
            Ask a = it.next();
            if (a.end <= start) { it.remove(); continue; }     // said before this run of the model began
            if (heard < Math.ceil((a.end - start) / (double) FRAME + AFTER * 25)) continue;
            it.remove();
            judge(a, heard);
        }
    }

    // ------------------------------------------------------------------ one word

    private void judge(Ask a, int heard) {
        // the script of all the words, and the word's own place in it
        int n = 0, s0 = 0, s1 = 0;
        for (int i = 0; i < a.ph.length; i++) {
            if (i == a.k) s0 = n;
            n += a.ph[i].length();
            if (i == a.k) s1 = n;
        }
        int[] seq = new int[n];
        n = 0;
        for (String p : a.ph) for (int i = 0; i < p.length(); i++) if ((seq[n++] = id(p.charAt(i))) < 0) return;
        if (s1 <= s0) return;
        int endF = (int) ((a.end - start) / FRAME);
        int f1 = Math.min(heard, endF + Math.round(UPTO * 25));
        int f0 = Math.max(Math.max(lp0, f1 - WINDOW), (int) ((a.from - start) / FRAME) - 5);
        if (f1 - f0 < 5) return;
        float[][] L = new float[f1 - f0][];
        for (int f = f0; f < f1; f++) L[f - f0] = lp.get(f - lp0);
        int[][] at = line(L, seq);
        judged++;
        if (at[s0] == null || at[s1 - 1] == null) { unlined++; return; }
        // the word's own frames: from the last sound before it to the first after it
        int b = 0, e = L.length - 1, next = L.length - 1;
        for (int i = s0 - 1; i >= 0; i--) if (at[i] != null) { b = at[i][1] + 1; break; }
        for (int i = s1; i < seq.length; i++) if (at[i] != null) { next = at[i][0]; e = next - 1; break; }
        b = Math.min(b, at[s0][0]);
        e = Math.max(e, at[s1 - 1][1]);
        float[][] X = Arrays.copyOfRange(L, b, e + 1);
        int[] w = Arrays.copyOfRange(seq, s0, s1);
        double due = fit(X, w);
        int quiet = quietMs(start + (long) (f0 + at[s1 - 1][1]) * FRAME, start + (long) (f0 + next) * FRAME);
        double best = DOUBT;
        int bp = -1, bv = 0;
        for (int p = 0; p < w.length; p++) {
            int v = SHORT.indexOf(a.ph[a.k].charAt(p));
            if (v < 0 || (p == w.length - 1 && quiet >= STOPPED)) continue;
            int[] q = w.clone();
            double top = NEG;
            int tv = 0;
            for (int o = 0; o < 3; o++) {
                if (o == v) continue;
                q[p] = id(SHORT.charAt(o));
                double m = fit(X, q) - due;
                if (m > top) { top = m; tv = o; }
            }
            if (top <= best) continue;
            int[] none = new int[w.length - 1];
            for (int i = 0, j = 0; i < w.length; i++) if (i != p) none[j++] = w[i];
            if (fit(X, none) - due >= (top > SURE ? SURE : DOUBT)) continue;
            best = top;
            bp = p;
            bv = tv;
        }
        if (debug) System.out.printf("  MU %s [%d-%d] of %d quiet %d due %.1f%s%n", a.ph[a.k], f0 + b, f0 + e, heard, quiet, due, bp < 0 ? "" : " WRONG at " + bp + " by " + (float) best);
        if (bp < 0) return;
        if (best > SURE) marked++; else doubts++;
        out.wrong(a.id, bp, SHORT.charAt(bv), best > SURE);
    }

    /** The longest quiet between two moments, in ms (35 dB below the loud of the last seconds). */
    private int quietMs(long from, long to) {
        int m = (int) Math.min(eAt, EN);
        if (m == 0) return 0;
        float[] s = Arrays.copyOf(energy, m);
        Arrays.sort(s);
        double thr = s[(int) (m * 0.95)] * Math.pow(10, -35 / 20.0);
        int run = 0, top = 0;
        for (long i = Math.max(from / EHOP, eAt - EN); i <= to / EHOP && i < eAt; i++) {
            run = energy[(int) (i % EN)] < thr ? run + 1 : 0;
            top = Math.max(top, run);
        }
        return top * 20;
    }

    /** First and last frame of each symbol on the best way through (null: not on it). The way may begin and end
     *  anywhere in the script: the frames can cut a word in two at either edge. A short vowel is taken as any of the
     *  three here: held to the due one, the way would sooner end before a word said wrong than pass through it. */
    static int[][] line(float[][] L, int[] seq) {
        int T = L.length, S = 2 * seq.length + 1;
        double[] d = new double[S], c = new double[S];
        byte[][] bp = new byte[T][S];
        for (int s = 0; s < S; s++) d[s] = at(L[0], (s & 1) == 1 ? seq[s / 2] : 0);
        for (int t = 1; t < T; t++) {
            for (int s = 0; s < S; s++) {
                double m = d[s];
                byte k = 0;
                if (s > 0 && d[s - 1] > m) { m = d[s - 1]; k = 1; }
                if (s > 2 && (s & 1) == 1 && seq[s / 2] != seq[s / 2 - 1] && d[s - 2] > m) { m = d[s - 2]; k = 2; }
                bp[t][s] = k;
                c[s] = m + at(L[t], (s & 1) == 1 ? seq[s / 2] : 0);
            }
            double[] x = d; d = c; c = x;
        }
        int s = 0;
        for (int i = 1; i < S; i++) if (d[i] > d[s]) s = i;
        int[][] at = new int[seq.length][];
        for (int t = T - 1; t >= 0; t--) {
            if ((s & 1) == 1) {
                if (at[s / 2] == null) at[s / 2] = new int[] { t, t };
                else at[s / 2][0] = t;
            }
            s -= bp[t][s];
        }
        return at;
    }

    private static final int VOWEL = id(SHORT.charAt(0));     // the three follow one another

    private static float at(float[] p, int k) {
        return k >= VOWEL && k < VOWEL + 3 ? Math.max(p[VOWEL], Math.max(p[VOWEL + 1], p[VOWEL + 2])) : p[k];
    }

    /** log probability that exactly these symbols were said in these frames (all ways summed) */
    static double fit(float[][] X, int[] q) {
        int S = 2 * q.length + 1;
        double[] d = new double[S], c = new double[S];
        Arrays.fill(d, NEG);
        d[0] = X[0][0];
        if (S > 1) d[1] = X[0][q[0]];
        for (int t = 1; t < X.length; t++) {
            for (int s = 0; s < S; s++) {
                double m = d[s];
                if (s > 0) m = add(m, d[s - 1]);
                if (s > 2 && (s & 1) == 1 && q[s / 2] != q[s / 2 - 1]) m = add(m, d[s - 2]);
                c[s] = m + X[t][(s & 1) == 1 ? q[s / 2] : 0];
            }
            double[] x = d; d = c; c = x;
        }
        return S > 1 ? add(d[S - 1], d[S - 2]) : d[0];
    }

    private static double add(double a, double b) {
        if (a < b) { double x = a; a = b; b = x; }
        return b < a - 40 ? a : a + Math.log1p(Math.exp(b - a));
    }

    // ------------------------------------------------------------------ the word as it was heard

    /**
     * The word as the page writes it with the one vowel changed, or "" when its place cannot be told: the short vowels
     * of the script and of the page's word are counted off together, each after the same letter.
     */
    static String heard(String page, String ph, int pos, char said) {
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < page.length(); i++) if (SHORT.indexOf(page.charAt(i)) >= 0) at.add(i);
        int j = -1, i = -1;
        for (int p = 0; p <= pos; p++) {
            if (SHORT.indexOf(ph.charAt(p)) < 0) continue;
            char before = p > 0 ? letter(ph.charAt(p - 1)) : 0;
            i = -1;
            // (a tanween, or the vowel of an alif only said when starting on it, has no short vowel of its own there)
            for (int k = j + 1; k < at.size() && k <= j + 2; k++) {
                int x = at.get(k) - 1;
                while (x >= 0 && letter(page.charAt(x)) == 0) x--;
                if (page.charAt(at.get(k)) == ph.charAt(p) && x >= 0 && letter(page.charAt(x)) == before) { i = at.get(k); j = k; break; }
            }
        }
        return i < 0 ? "" : page.substring(0, i) + said + page.substring(i + 1);
    }

    /** the bare letter, hamzas on any seat as one, ta marbuta as ta; 0: not a letter */
    private static char letter(char c) {
        if ("أإؤئءٲ".indexOf(c) >= 0) return 'ء';
        if (c == 'ة') return 'ت';
        if (c == 'ى') return 'ي';
        return c >= '\u0621' && c <= '\u064A' && c != '\u0640' ? c : 0;
    }
}
