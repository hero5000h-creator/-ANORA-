package app.anora.quran;

import java.util.Arrays;

/**
 * What a streaming model of sounds has heard so far, for the follow-along engine (QuranTrack): one row of scores per
 * 40 ms over the sounds of recitation (28 consonants, short and long vowels, the nasal of ikhfa).
 *
 * Such a model writes its scores once, a few hundred milliseconds after the voice, and never takes them back, so the
 * engine reads them here instead of hearing the last seconds again at every look. Whoever runs the model adds the
 * rows (any thread); the engine asks for a stretch of time.
 *
 * Times are samples of the microphone (16 kHz) since the start.
 */
public final class Sounds {

    public static final int FRAME = QuranAsr.RATE / 25;       // samples of one row (40 ms)

    /* The columns: QuranAsr's own numbers for the letters (so a text can be written from either), the alif standing
       for the long a, then the sounds that have no letter of their own there. */
    public static final int BLANK = QuranAsr.TOKEN_BLANK, WORD = QuranAsr.TOKEN_WORD;
    public static final int AA = QuranAsr.token('\u0627'), A = 31, I = 32, U = 33, II = 34, UU = 35, NASAL = 36, OTHER = 37, N = 38;
    /* The walk over the page's words goes by the letters alone, as with the other model (its columns): short vowels
       count as nothing there, long ones as the letter that holds them. Three columns more for the ends of words that a
       reader says in two ways: ta marbuta (a t read on, an h stopped on), tanween (an n or what it runs into read on; a
       long a or nothing stopped on) and the small waw or ya of a pronoun (held read on, dropped stopped on). */
    static final int TA = WORD + 1, TAN = WORD + 2, HELD = WORD + 3, LETTERS = WORD + 4;
    private static final float NONE = -30f;

    private static final int KEEP = 25 * 40;                  // 40 s
    private final float[][] main = new float[KEEP][], second = new float[KEEP][];
    private final long[] at = new long[KEEP];
    private long last = -1;                                   // the number of the newest row (-1: none yet)

    /** One row: log probabilities by column (kept, not copied), of the sound at sample from. second: another reading
     *  of the same sound by the same model (an earlier layer), or null. */
    public synchronized void add(float[] row, float[] second, long from) {
        long f = Math.round(from / (double) FRAME);
        if (last >= 0 && f <= last - KEEP) return;
        int i = (int) (f % KEEP);
        main[i] = row;
        this.second[i] = second;
        at[i] = f;
        last = Math.max(last, f);
    }

    /** the sample up to which the model has heard (0: nothing yet) */
    public synchronized long end() {
        return (last + 1) * FRAME;
    }

    public synchronized void clear() {
        last = -1;
        Arrays.fill(main, null);
    }

    /** The rows of a stretch of time. */
    static final class Look {
        float[][] main, second;                               // second: null when any row has none
        long from;                                            // the sample the first row begins at
    }

    private static final float[] QUIET = new float[N];
    static {
        Arrays.fill(QUIET, NONE);
        QUIET[BLANK] = 0;
    }

    /** What was heard in [from, to); rows never written (the model rested in a long quiet) read as quiet. */
    synchronized Look look(long from, long to) {
        long a = Math.max(Math.max(0, last - KEEP + 1), (from + FRAME / 2) / FRAME), b = Math.min(last + 1, to / FRAME);
        if (last < 0 || b <= a) return null;
        Look k = new Look();
        int n = (int) (b - a);
        k.main = new float[n][];
        k.second = new float[n][];
        k.from = a * FRAME;
        boolean two = true;
        for (int x = 0; x < n; x++) {
            int i = (int) ((a + x) % KEEP);
            boolean here = main[i] != null && at[i] == a + x;
            k.main[x] = here ? main[i] : QUIET;
            k.second[x] = here ? second[i] : QUIET;
            if (k.second[x] == null) two = false;
        }
        if (!two) k.second = null;
        return k;
    }

    // ------------------------------------------------------------------ the page's words as sounds

    /** a word's sounds, and which symbol of its phonetic script each one is */
    static final class Said {
        int[] tok, pos;
    }

    static boolean isShort(int tok) {
        return tok >= A && tok <= U;
    }

    /**
     * A word of the Quran phonetic script (hph.json) as sounds: a letter held or doubled is one sound, a short vowel
     * and the long one after it are the long one, and the bounce of a qalqala is no sound of its own.
     */
    static Said said(String ph) {
        int n = 0, last = -1;
        int[] t = new int[ph.length()], p = new int[ph.length()];
        for (int i = 0; i < ph.length(); i++) {
            int k = column(ph.charAt(i));
            if (k < 0 || (k == last && !isShort(k))) continue;
            if (n > 0 && ((k == AA && t[n - 1] == A) || (k == II && t[n - 1] == I) || (k == UU && t[n - 1] == U))) n--;
            t[n] = k;
            p[n++] = i;
            last = k;
        }
        Said s = new Said();
        s.tok = Arrays.copyOf(t, n);
        s.pos = Arrays.copyOf(p, n);
        return s;
    }

    /** the letters of a word for the walk, from how it sounds and how the page writes it */
    static int[] letters(Said s, String page) {
        int n = 0;
        int[] t = new int[s.tok.length];
        for (int k : s.tok) {
            int c = COLUMN[k];
            if (c != BLANK) t[n++] = c;
        }
        t = Arrays.copyOf(t, n);
        if (n == 0) return t;
        if (page.indexOf('\u0629') >= 0) {
            for (int i = n - 1; i >= Math.max(0, n - 2); i--) if (t[i] == T) { t[i] = TA; break; }
        }
        // (a tanween: its n, or the m it is said as, ends the word; run into the next word, that word has its letter)
        if (n > 1 && page.matches(".*[\u064B-\u064D\u08F0-\u08F2].*")) {
            if (isShort(s.tok[s.tok.length - 1])) t = Arrays.copyOf(t, ++n);
            else if (t[n - 1] == AA || t[n - 1] == TA) return t;
            t[n - 1] = TAN;
        } else if (n > 1 && (t[n - 1] == YY || t[n - 1] == WW) && page.matches(".*[\u06E5\u06E6][^\u0621-\u064A]*")) t[n - 1] = HELD;
        return t;
    }

    private static final int T = QuranAsr.token('\u062A'), H = QuranAsr.token('\u0647'), NN = QuranAsr.token('\u0646'),
        MM = QuranAsr.token('\u0645'), YY = QuranAsr.token('\u064A'), WW = QuranAsr.token('\u0648'), RR = QuranAsr.token('\u0631'), LL = QuranAsr.token('\u0644');
    /** each sound's column among the letters */
    private static final int[] COLUMN = new int[N];
    static {
        for (int k = 0; k < N; k++) COLUMN[k] = k <= WORD ? k : k == II ? YY : k == UU ? WW : k == NASAL ? NN : BLANK;
    }

    /** rows of sounds as rows of letters */
    static float[][] letters(float[][] rows) {
        float[][] r = new float[rows.length][];
        for (int f = 0; f < r.length; f++) {
            float[] x = rows[f], y = r[f] = new float[LETTERS];
            Arrays.fill(y, NONE);
            for (int k = 0; k < N; k++) if (k != OTHER && x[k] > NONE) y[COLUMN[k]] = (float) add(y[COLUMN[k]], x[k]);
            y[TA] = Math.max(y[T], y[H]);
            y[HELD] = Math.max(y[YY], y[WW]);
            y[TAN] = Math.max(Math.max(Math.max(y[NN], y[MM]), Math.max(y[AA], y[LL])), Math.max(Math.max(y[YY], y[WW]), y[RR]));
        }
        return r;
    }

    /** a letter whose absence says nothing */
    static boolean loose(int c) {
        return c == TAN || c == HELD;
    }

    /** letters as text (the two ends said two ways, as the page's bare spelling has them) */
    static String text(int[] letters) {
        StringBuilder b = new StringBuilder(letters.length);
        for (int k : letters) if (k != HELD) b.append(k == TA ? '\u0647' : k == TAN ? '\u0646' : QuranAsr.letter(k));
        return b.toString();
    }

    // ------------------------------------------------------------------ the script's symbols

    /** the column of a symbol of the phonetic script, or -1 (a mark that is no sound) */
    public static int column(char c) {
        switch (c) {
            case '\u064E': return A;
            case '\u0650': case '\u06EA': return I;
            case '\u064F': case '\u0619': return U;
            case '\u06E6': return II;                          // small ya: a held i
            case '\u06E5': return UU;                          // small waw: a held u
            case '\u0672': return QuranAsr.token('\u0621');    // the softened hamza
            case '\u06BA': return NASAL;                       // ikhfa
            case '\u06FE': return QuranAsr.token('\u0645');    // m before b
            case '\u0687': case '\u06DC': case '\u0640': return -1;
            default: return QuranAsr.token(c);
        }
    }

    // ------------------------------------------------------------------ one vowel for another

    /** log probability that exactly these sounds were said in rows [a, b) (all ways summed) */
    static double fit(float[][] lp, int a, int b, int[] q) {
        int S = 2 * q.length + 1;
        double[] d = new double[S], c = new double[S];
        Arrays.fill(d, -1e30);
        d[0] = quiet(lp[a]);
        if (S > 1) d[1] = lp[a][q[0]];
        for (int t = a + 1; t < b; t++) {
            float[] p = lp[t];
            double q0 = quiet(p);
            for (int s = 0; s < S; s++) {
                double m = d[s];
                if (s > 0) m = add(m, d[s - 1]);
                if (s > 2 && (s & 1) == 1 && q[s / 2] != q[s / 2 - 1]) m = add(m, d[s - 2]);
                c[s] = m + ((s & 1) == 1 ? p[q[s / 2]] : q0);
            }
            double[] x = d; d = c; c = x;
        }
        return S > 1 ? add(d[S - 1], d[S - 2]) : d[0];
    }

    private static double quiet(float[] p) {
        return add(p[BLANK], p[WORD]);
    }

    private static double add(double a, double b) {
        if (a < b) { double x = a; a = b; b = x; }
        return b < a - 40 ? a : a + Math.log1p(Math.exp(b - a));
    }

    /** how far apart two fits are, each reading held to 30 so that one alone cannot carry the sum */
    private static double gap(double alt, double due) {
        return Math.max(-30, Math.min(30, alt - due));
    }

    /** What was found about a word's short vowels. */
    static final class Slip {
        int at;                                               // which sound of the word
        char said;                                            // fatha, damma or kasra
        double by;                                            // how much better it fits
    }

    /** the weight of the model's last layer beside its earlier one, and how much better another vowel must fit: a
     *  mistake, and a doubt (whoever runs the model sets them to what was measured for it) */
    public volatile float lastLayer = 0.8f, sure = 10f, doubt = 5f;

    /**
     * The short vowel of a word that was most clearly said as another one, or null when none was: each is changed for
     * the other two in turn, in its place among the words either side. "No vowel at all" must not fit about as well
     * (a vowel swallowed says nothing).
     * q: the sounds of the stretch; [from, to): those of the word that may be asked about.
     */
    Slip slip(Look k, int a, int b, int[] q, int from, int to) {
        double due = fit(k.main, a, b, q), due2 = k.second == null ? 0 : fit(k.second, a, b, q);
        Slip r = null;
        for (int i = from; i < to; i++) {
            if (!isShort(q[i])) continue;
            int was = q[i];
            Slip top = null;
            for (int v = A; v <= U; v++) {
                if (v == was) continue;
                q[i] = v;
                double by = both(k, a, b, q, due, due2);
                if (top == null || by > top.by) { top = new Slip(); top.at = i; top.said = v == A ? '\u064E' : v == I ? '\u0650' : '\u064F'; top.by = by; }
            }
            q[i] = was;
            if (top.by <= 0 || (r != null && top.by <= r.by)) continue;
            int[] none = new int[q.length - 1];
            System.arraycopy(q, 0, none, 0, i);
            System.arraycopy(q, i + 1, none, i, q.length - i - 1);
            // (as much as is left once "not said" is set against it)
            top.by = Math.min(top.by, top.by - both(k, a, b, none, due, due2));
            if (top.by > 0 && (r == null || top.by > r.by)) r = top;
        }
        return r;
    }

    private double both(Look k, int a, int b, int[] q, double due, double due2) {
        double x = gap(fit(k.main, a, b, q), due);
        return k.second == null ? x : lastLayer * x + (1 - lastLayer) * gap(fit(k.second, a, b, q), due2);
    }
}
