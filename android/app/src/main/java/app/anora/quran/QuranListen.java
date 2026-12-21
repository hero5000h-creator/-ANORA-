package app.anora.quran;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Turns a live stream of 16 kHz audio into recited words with the on-device Quran model.
 *
 * The model hears whole stretches of audio (it is not a streaming model), and a short piece cut out of a
 * recitation is heard badly, so it is always given the last WIN seconds of what was said and decoded again every
 * few hundred milliseconds. Each decode is lined up against the words already given out, and only the words after
 * them are new. A new word is given out ("final") once the next word has begun, or the reader pauses, so it is
 * whole; the word still being said goes out as "partial", which the page uses only when it is exactly the word due.
 * Nothing is decoded while the reader is silent. Plain Java: the phone feeds it from the microphone, a test from a file.
 */
public final class QuranListen {

    public interface Out {
        void heard(String text, boolean fin);

        /** A phrase ended (the reader stopped): its audio, for the vowel check. a[0..n) is only valid during the call. */
        default void phrase(float[] a, int n) {}
    }

    private static final int RATE = QuranAsr.RATE;
    private static final int HOP = RATE / 100;              // 10 ms energy frames
    private static final int WIN = RATE * 6;                // the model always hears the last 6 s
    private static final int PAUSE = 50;                    // 500 ms of quiet: hear the phrase once more
    private static final int STOP = 90;                     // 900 ms of quiet: the phrase is over, all of it is given out
    private static final int LONG = RATE * 28;              // a phrase's audio is kept up to 28 s (the vowel model's limit)

    private final QuranAsr asr;
    private final Out out;
    private final float[] ring = new float[WIN];
    private final float[] win = new float[WIN];
    private final float[] longRing = new float[LONG];
    private final float[] phraseBuf = new float[LONG];
    private long phraseFrom = -1;                           // where the phrase being said began (total)
    private long total = 0;                                 // samples heard since start
    private long lastDecode = 0, lastVoice = -1;
    private long since = 0;                                 // nothing heard before this (a reset) is decoded again
    private static final int STEP = RATE * 35 / 100;        // decode every 350 ms on a quick phone
    private int step = STEP;                                // grows if the phone decodes slowly
    private int sameLast = 0;                               // decodes in a row ending on the same unfinished word
    private int quiet = 0;
    private double floor = 0.003;
    private final float[] hop = new float[HOP];
    private int hopN = 0;
    private final List<String> said = new ArrayList<>();   // words given out so far (the last 24 are kept)
    private String pending = "";                            // the word still being said
    private String[] prevNew = new String[0];               // the new words of the previous decode
    public long decodeMs = 0;
    public static boolean DEBUG = false;
    /** a test replay sets how long a decode takes (ms), so a run does not depend on how busy the computer is */
    public static long SIM_MS = -1;

    /**
     * How warm the phone is (0 cool .. 3 very hot, from the phone's thermal status; any thread): a warm phone
     * decodes less often (350 ms, 500 ms, 700 ms, 1 s apart), so a long follow-along does not keep heating it.
     */
    public volatile int warm = 0;
    private static final int[] WARM_STEP = { RATE * 35 / 100, RATE / 2, RATE * 7 / 10, RATE };

    // The words due next on the page (their bare consonants), so a word that is clearly the one due is given out
    // the moment it is heard instead of waiting for a second decode to agree on it. Free decoding wavers on a long
    // madd or a slow reading, and waiting for agreement then held words back for seconds before giving out a burst.
    private volatile String[] expectNew = null;
    private String[] expect = null;
    private int ePos = 0;
    public int byExpect = 0;                                // words given out early because they were the ones due

    public QuranListen(QuranAsr asr, Out out) {
        this.asr = asr;
        this.out = out;
    }

    private volatile boolean resetAsked = false;

    /**
     * The reader starts over somewhere else (a tap on a word): forget what was heard. Safe from any thread: it is
     * carried out on the feeding thread before the next samples, never in the middle of a decode.
     */
    public void reset() {
        resetAsked = true;
    }

    /**
     * The words due next on the page, in order, from the next one due (any thread; taken before the next decode).
     * The text given out is still what was heard, never these words: they only decide when a word is given out.
     */
    public void expect(String[] words) {
        expect(words, false);
    }

    /**
     * back: the page went back (a word said wrong: the place moved two words before it, to be read again): only
     * audio heard from now on is lined up with the new words.
     */
    public void expect(String[] words, boolean back) {
        String[] m = new String[words == null ? 0 : words.length], sp = new String[m.length];
        int c = 0;
        for (int i = 0; i < m.length; i++) {
            String s = mk(words[i]);
            if (s.isEmpty()) continue;
            sp[c] = said(words[i]);
            m[c++] = s;
        }
        alignNew = new Object[] { Arrays.copyOf(m, c), back, Arrays.copyOf(sp, c) };
        String[] k = new String[words == null ? 0 : words.length];
        int n = 0;
        for (int i = 0; i < k.length; i++) {
            String s = bare(words[i]);
            if (s.isEmpty()) continue;
            k[n++] = s;
        }
        expectNew = Arrays.copyOf(k, n);
    }

    /** A page word in the model's own letters (as the page's mk(): alif forms → ا, ى/ئ → ي, ؤ → و, ة → ه). */
    static String mk(String w) {
        StringBuilder b = new StringBuilder(w.length());
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            switch (c) {
                case '\u0623': case '\u0625': case '\u0622': case '\u0671': case '\u0672': case '\u0673': c = '\u0627'; break;
                case '\u0649': case '\u0626': case '\u06CC': case '\u06D2': c = '\u064A'; break;
                case '\u0624': c = '\u0648'; break;
                case '\u0629': c = '\u0647'; break;
                case '\u06A9': c = '\u0643'; break;
                default:
            }
            if (QuranAsr.token(c) > 0) b.append(c);
        }
        return b.toString();
    }

    /**
     * A word's letters as it is said, for lining up with the audio: as mk, with the mushaf's small alif said as a
     * long a (ٱلرَّحْمَـٰنِ الرحمان, ذَٰلِكَ ذالك), except over ى، ي or و (عَلَىٰ is علي, said علا anyway).
     */
    static String said(String w) {
        StringBuilder b = new StringBuilder(w.length() + 2);
        char last = 0;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (c == '\u0670') {
                if (last != '\u0649' && last != '\u064A' && last != '\u0648') b.append('\u0627');
                continue;
            }
            String k = mk(String.valueOf(c));
            if (!k.isEmpty()) {
                b.append(k);
                last = c;
            }
        }
        return b.toString();
    }

    /** The letters a word is matched by: no vowels, no alif/hamza/waw/ya (how the page lines words up too). */
    static String bare(String w) {
        StringBuilder b = new StringBuilder(w.length());
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (c == '\u0629') c = '\u0647';                       // ة as ه
            if (c < '\u0621' || c > '\u064A') continue;             // vowels, marks, tatweel, anything else
            if ("\u0621\u0622\u0623\u0624\u0625\u0626\u0627\u0648\u0649\u064A\u0640".indexOf(c) >= 0) continue;
            b.append(c);
        }
        return b.toString();
    }

    /**
     * The decode h lined up against the page's words around the next one due (the dozen before it, already given
     * out, and those after it). Returns null when h does not follow the page (the reader is elsewhere, or the
     * decode is mostly noise): then the words are given out the free way. Otherwise {where the new words start in
     * h, how many of them to give out now, the next word due after those}. A new word is given out when it is the
     * word due (or close to it: a slip is still given out, as heard, so the page can mark it); never the last
     * word heard, which may be unfinished. A word that fits nothing between two that do
     * goes out too (the page decides what it was); two in a row stop it.
     */
    private int[] anchor(String[] h) {
        if (expect == null || expect.length == 0 || h.length == 0) return null;
        int base = Math.max(0, ePos - 12), top = Math.min(expect.length, ePos + 16), m = top - base, w = h.length;
        int due = ePos - base;
        if (due >= m) return null;
        String[] hb = new String[w];
        for (int i = 0; i < w; i++) hb[i] = bare(h[i]);
        final double GAP_H = 0.7, GAP_E = 0.9;
        double[][] d = new double[w + 1][m + 1];
        byte[][] bt = new byte[w + 1][m + 1];                    // 0 match, 1 skip a heard word, 2 skip a page word
        for (int j = 0; j <= m; j++) {
            d[0][j] = j <= due ? 0 : (j - due) * GAP_E;          // it may start anywhere up to the word due
            bt[0][j] = 2;
        }
        for (int i = 1; i <= w; i++) {
            d[i][0] = d[i - 1][0] + GAP_H;
            bt[i][0] = 1;
            for (int j = 1; j <= m; j++) {
                double c = hb[i - 1].isEmpty() ? 1 : sub(hb[i - 1], expect[base + j - 1]);
                double best = d[i - 1][j - 1] + c;
                byte b = 0;
                if (d[i - 1][j] + GAP_H < best) { best = d[i - 1][j] + GAP_H; b = 1; }
                if (d[i][j - 1] + GAP_E < best) { best = d[i][j - 1] + GAP_E; b = 2; }
                d[i][j] = best;
                bt[i][j] = b;
            }
        }
        int jEnd = 0;
        for (int j = 1; j <= m; j++) if (d[w][j] < d[w][jEnd]) jEnd = j;
        int[] at = new int[w];                                   // the page word each heard word lines up with, or -1
        double[] cost = new double[w];
        Arrays.fill(at, -1);
        for (int i = w, j = jEnd; i > 0; ) {
            if (j > 0 && bt[i][j] == 0) {
                at[i - 1] = j - 1;
                cost[i - 1] = hb[i - 1].isEmpty() ? 1 : sub(hb[i - 1], expect[base + j - 1]);
                i--;
                j--;
            } else if (j == 0 || bt[i][j] == 1) i--;
            else j--;
        }
        int good = 0, any = -1, from = -1;
        for (int i = 0; i < w; i++) {
            if (at[i] >= 0 && cost[i] <= 0.35) {
                good++;
                if (from < 0 && at[i] >= due) from = i;
            }
            if (any < 0 && at[i] >= due) any = i;
        }
        // a poor fit on the word due (a slip) still goes out, so the page can mark it, but only with a word that
        // fits after it: alone it may be the first half of the word due, which would then be given out twice
        if (from >= 0 && any >= 0 && any < from && from < w - 1) from = any;
        if (good < (w <= 2 ? 1 : Math.max(2, (w + 1) / 2))) return null;
        if (from < 0) return null;                               // nothing due heard: the free way decides
        int take = 0, next = ePos, miss = 0;
        for (int i = from; i < w; i++) {
            // the last word heard may be unfinished, and the model then guesses its ending from the Quran it knows
            // (it heard -ون where the reader went on to say -ين): it waits for the next word or the pause
            boolean fits = i < w - 1 && at[i] >= due && cost[i] <= 0.35;
            if (fits) {
                take = i - from + 1;
                next = base + at[i] + 1;
                miss = 0;
            } else if (++miss >= 2) break;
        }
        return new int[] { from, take, next };
    }

    /**
     * The page sends its list after it has taken in the words given out so far, so the list may still begin with
     * a few words given out since: the longest start of the list that is the end of what was given out is passed
     * over, or those words would be matched and given out a second time.
     */
    private int caughtUp() {
        int best = 0, m = said.size();
        for (int k = Math.min(Math.min(6, m), expect.length); k >= 1; k--) {
            boolean all = true;
            for (int i = 0; i < k && all; i++) {
                String s = bare(said.get(m - k + i));
                all = s.length() >= 2 && sub(s, expect[i]) <= 0.3;
            }
            if (all) {
                best = k;
                break;
            }
        }
        return best;
    }

    /** Words were given out: move past them in the list of words due. */
    private void passDue(String w) {
        if (expect == null) return;
        String s = bare(w);
        if (s.length() < 2) return;
        // only a close fit moves the place, and only a word or two on: a stray short word that looks like one
        // further on must not carry it past words not yet read (they would never be given out)
        for (int j = ePos; j < Math.min(expect.length, ePos + 3); j++) {
            if (sub(s, expect[j]) <= 0.3) {
                ePos = j + 1;
                return;
            }
        }
        // a word that fits none of the next few (noise, a word cut in half) does not move the place: the next
        // decode lines up with the page again, and may move on by more than a word
    }

    private void doReset() {
        resetAsked = false;
        phraseFrom = -1;
        // the words read again after a reset (a tap, or a word said wrong: the reader goes back a little) are new:
        // what was heard before is not decoded again, and nothing is decoded until the reader speaks
        since = total;
        aFloor = total;
        aSaid.clear();
        phraseWords.clear();
        judgedLast = null;
        lastGivenE = -1;
        aPos = 0;
        suspect = null;
        voicedFrom = -1;
        alPhrase = -1;
        strongAt.clear();
        lastVoice = -1;
        quiet = 0;
        sameLast = 0;
        said.clear();
        pending = "";
        prevNew = new String[0];
        Arrays.fill(ring, 0f);
    }

    /** Feed samples in [-1, 1]. Decoding happens on the caller's thread. */
    public void feed(float[] x, int len) throws Exception {
        if (resetAsked) doReset();
        for (int i = 0; i < len; i++) {
            ring[(int) (total % WIN)] = x[i];
            longRing[(int) (total % LONG)] = x[i];
            total++;
            hop[hopN++] = x[i];
            if (hopN == HOP) {
                frame();
                hopN = 0;
            }
        }
    }

    private void frame() throws Exception {
        double e = 0;
        for (float v : hop) e += v * v;
        double rms = Math.sqrt(e / HOP);
        // the room's own level: followed quickly downwards, slowly upwards
        floor = rms < floor ? floor * 0.9 + rms * 0.1 : floor * 0.998 + rms * 0.002;
        boolean loud = rms > Math.max(floor * 2.5, 0.003);
        if (loud) {
            if (phraseFrom < 0) phraseFrom = Math.max(0, total - RATE * 3 / 10);
            quiet = 0;
            lastVoice = total;
        } else quiet++;
        if ((quiet == PAUSE || quiet == STOP) && lastVoice >= 0) {
            // a pause: hear the end of the phrase again; after a longer one its last word is given out too
            decode(quiet == STOP);
            if (quiet == STOP && phraseFrom >= 0) {
                // the phrase with a little quiet on each side; a longer one keeps its last 28 s
                long from = Math.max(phraseFrom, Math.max(0, total - LONG)), to = Math.min(total, lastVoice + RATE * 3 / 10);
                int n = (int) (to - from);
                for (int i = 0; i < n; i++) phraseBuf[i] = longRing[(int) ((from + i) % LONG)];
                phraseFrom = -1;
                if (n > RATE / 2) out.phrase(phraseBuf, n);
            }
            return;
        }
        if (lastVoice >= 0 && quiet < PAUSE && total - lastDecode >= Math.max(step, WARM_STEP[Math.max(0, Math.min(3, warm))])) decode(false);
    }

    private void decode(boolean pause) throws Exception {
        lastDecode = total;
        int n = (int) Math.min(total - since, WIN);
        long start = total - n;
        for (int i = 0; i < n; i++) win[i] = ring[(int) ((start + i) % WIN)];
        long t0 = System.nanoTime();
        Object[] an0 = alignNew;
        if (an0 != null || (aWords != null && aWords.length > 0)) {
            float[][] lp = asr.scores(win, n);
            decodeMs = (System.nanoTime() - t0) / 1_000_000;
            step = (int) Math.max(STEP, Math.min(RATE * 12 / 10, (SIM_MS >= 0 ? SIM_MS : decodeMs) * RATE / 1000 * 3 / 2));
            if (aligned(lp, start, pause)) {
                // the reader paused (or the phrase ended): the words read since are judged as a whole; a reader who
                // reads on without a pause has them judged once a few seconds have been said after them
                if (pause) judge(true);
                // (a hot phone leaves it all to the pause)
                else if (warm < 2 && !phraseWords.isEmpty() && oldestEnd() >= 0 && oldestEnd() < total - JUDGE_AFTER) judge(false);
                return;
            }
            // lost: the free decode gives out what was heard, and what follows is lined up again from now
            aFloor = total;
        }
        String text = asr.decode(win, n);
        decodeMs = (System.nanoTime() - t0) / 1_000_000;
        // a phone that needs longer than a step to decode decodes less often, so it never falls behind
        step = (int) Math.max(STEP, Math.min(RATE * 12 / 10, (SIM_MS >= 0 ? SIM_MS : decodeMs) * RATE / 1000 * 3 / 2));
        if (DEBUG) System.out.printf("   dec %.2f-%.2f%s: %s%n", start / (double) RATE, total / (double) RATE, pause ? " P" : "", text);
        String[] ne = expectNew;
        if (ne != null) {
            expectNew = null;
            expect = ne;
            ePos = caughtUp();
        }
        if (text.isEmpty()) return;
        String[] h = text.split(" ");
        // the window's first word is cut in half only when the reader was speaking right where the window starts
        boolean cut = false;
        if (start > 0) {
            double e = 0;
            int k = Math.min(n, RATE / 20);
            for (int i = 0; i < k; i++) e += win[i] * win[i];
            cut = Math.sqrt(e / Math.max(1, k)) > Math.max(floor * 2.5, 0.003);
        }
        int[] an = pause ? null : anchor(h);
        if (DEBUG) System.out.println("      ePos " + ePos + (expect != null && ePos < expect.length ? " " + expect[ePos] : "") + " an " + (an == null ? "-" : an[0] + "," + an[1] + "," + an[2]));
        int from = an != null ? an[0] : newFrom(h, cut);
        String[] now = Arrays.copyOfRange(h, Math.min(from, h.length), h.length);
        // a word is given out once two decodes in a row agree on it and it is not the last word heard (that one
        // may still be unfinished); at a pause everything heard is given out
        int agree = 0;
        StringBuilder done = new StringBuilder();
        if (pause) agree = now.length;
        else {
            // The window moved on since the last decode (by more than a word on a slow phone): its first new
            // word may have slid out or come back cut. When this decode starts with the previous decode's
            // second or third new word, the ones before it were heard whole last time: they are given out now.
            if (now.length > 0 && prevNew.length > 1 && !now[0].equals(prevNew[0])) {
                for (int o = 1; o <= 2 && o < prevNew.length; o++) {
                    if (now[0].equals(prevNew[o]) && now[0].length() > 1) {
                        for (int k = 0; k < o; k++) {
                            if (done.length() > 0) done.append(' ');
                            done.append(prevNew[k]);
                            said.add(prevNew[k]);
                            passDue(prevNew[k]);
                        }
                        prevNew = Arrays.copyOfRange(prevNew, o, prevNew.length);
                        break;
                    }
                }
            }
            // the last word heard may be unfinished; it is given out in the quiet after a phrase, or once three
            // decodes in a row (most of a second) end on it unchanged, so a room that is never quite silent does
            // not hold the phrase's last word back for seconds
            if (now.length > 0 && now[now.length - 1].length() >= 3 && prevNew.length == now.length && now[now.length - 1].equals(prevNew[prevNew.length - 1])) sameLast++;
            else sameLast = 0;
            int last = quiet >= PAUSE || sameLast >= 2 ? now.length : now.length - 1;
            while (agree < last && agree < prevNew.length && now[agree].equals(prevNew[agree])) agree++;
            if (an != null && an[1] > agree) {
                byExpect += an[1] - agree;
                agree = an[1];
            }
        }
        for (int k = 0; k < agree; k++) {
            if (done.length() > 0) done.append(' ');
            done.append(now[k]);
            said.add(now[k]);
            if (an == null || k >= an[1]) passDue(now[k]);
        }
        if (an != null && agree >= an[1] && an[1] > 0) ePos = Math.max(ePos, an[2]);
        while (said.size() > 24) said.remove(0);
        if (agree > 0) sameLast = 0;
        prevNew = Arrays.copyOfRange(now, agree, now.length);
        if (done.length() > 0) out.heard(done.toString(), true);
        // the next word not yet given out: the page lights it at once when it is exactly the word due
        String next = !pause && prevNew.length > 0 ? prevNew[0] : "";
        if (!next.isEmpty() && !next.equals(pending)) out.heard(next, false);
        pending = next;
    }

    // ---------- following the page: the words due lined up with the audio (QuranAlign) ----------
    private volatile Object[] alignNew = null;              // {String[] words in model letters, Boolean back}
    private String[] aWords = null;                         // the words due, from the page, in model letters
    private String[] aSp = null;                            // the same, as said (small alifs as alifs): lined up with the audio
    private int[][] aTok = null;
    private int aPos = 0;                                   // the next word due
    private long aFloor = 0;                                // audio before this sample was given out already
    private final List<String> aSaid = new ArrayList<>();   // the page words given out (the last 24)
    private final java.util.LinkedHashMap<String, Integer> suspectH = new java.util.LinkedHashMap<>(); // what was heard in its place
    /** words given out since the reader last went back: where the list's first word due is, counted from there */
    private int aGiven = 0;
    private long alPhrase = -1;                             // where the first word given out since the last pause began
    private String slipKey = null;                          // the last word given out as said wrong ("!")
    /** when each word due (word@place) was first heard whole */
    private final java.util.HashMap<String, Long> strongAt = new java.util.HashMap<>();
    /** a word heard whole this long ago and still not over is given out (the reader is holding a madd, or breathing) */
    static int HELD = RATE;
    private String suspect = null;                          // a word heard unlike the one due, waiting for a second decode
    private long voicedFrom = -1;                           // nothing lined up since this sample (the reader may be elsewhere)
    private static final int HOP_F = RATE / 25;              // samples per model frame (40 ms)
    /** at most this cost per letter for a word to be given out as said */
    static double OK = 1.6;
    public int aligned = 0, suspects = 0, slips = 0, unsure = 0;

    private void takeAlign() {
        Object[] an = alignNew;
        if (an == null) return;
        alignNew = null;
        String[] w = (String[]) an[0];
        boolean back = (Boolean) an[1];
        aWords = w;
        aSp = (String[]) an[2];
        aTok = new int[w.length][];
        for (int i = 0; i < w.length; i++) {
            int[] t = new int[aSp[i].length()];
            for (int k = 0; k < t.length; k++) t[k] = QuranAsr.token(aSp[i].charAt(k));
            aTok[i] = t;
        }
        if (back) {
            // the reader goes back to read again: only what is said from now on counts
            suspect = null;
            suspectH.clear();
            // the page went back two words before the word said wrong, which waits (red) for the reader
            slipKey = w.length > 2 ? w[2] : null;
            strongAt.clear();
            aPos = 0;
            aFloor = total;
            aSaid.clear();
            phraseWords.clear();
            judgedLast = null;
            lastGivenE = -1;
            return;
        }
        // the page's list may still begin with words given out since it was made: pass over them
        int best = 0, m = aSaid.size();
        for (int k = Math.min(Math.min(8, m), w.length); k >= 1; k--) {
            boolean all = true;
            for (int i = 0; i < k && all; i++) all = aSaid.get(m - k + i).equals(w[i]);
            if (all) { best = k; break; }
        }
        aPos = best;
    }

    /**
     * One decode while following the page: the words due are lined up with the audio not given out yet. Words that
     * fit are given out as the page's own words (prefixed "=": the page takes them as they are); the word being
     * said goes out as partial once it fits so far. A word that does not fit, with something else said in its
     * place, may be a slip: "~" + the word due goes out as partial (the page shows it in doubt), and once two
     * decodes in a row hear the same, or the reader stops, it goes out as "?" (not heard clearly), as does a word
     * passed over; what was heard in its place is kept for judge(), which alone turns a word red ("^"), from the
     * whole phrase. Returns false when nothing could be lined up for a while: the reader is elsewhere, and the free
     * decode takes over.
     */
    private boolean aligned(float[][] lp, long start, boolean pause) {
        takeAlign();
        if (aWords == null || aWords.length == 0) return false;
        if (lp == null) return true;
        if (aPos >= aWords.length) return true;                   // the page's words are all given out: the page turns
        int T = lp.length;
        int from = (int) Math.max(0, (aFloor - start + HOP_F - 1) / HOP_F);
        if (from >= T) return true;
        int W = Math.min(24, aWords.length - aPos);
        int[][] toks = Arrays.copyOfRange(aTok, aPos, aPos + W);
        QuranAlign.Result r = QuranAlign.run(lp, from, toks, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
        if (DEBUG) {
            StringBuilder d = new StringBuilder("      al from " + from + "/" + T + " pos " + aPos + ":");
            for (int w = 0; w < W; w++) d.append(' ').append(aWords[aPos + w]).append(r.skipped[w] ? "[skip]" : r.end[w] < 0 ? "[-]" : String.format("[%d-%d %.1f b%d%s]", r.start[w], r.end[w], r.cost[w] / Math.max(1, toks[w].length), r.bad[w], r.done[w] ? "" : " ..."));
            d.append(" tail ").append(r.tailFrom).append(" free: ").append(QuranAsr.greedy(lp, from, T));
            System.out.println(d);
        }
        // heard: the word's letters lined up, each heard, and the model by itself wrote (about) the word there
        boolean[] strong = new boolean[W];
        String[] hs = new String[W];
        int strongN = 0;
        for (int w = 0; w < W; w++) {
            if (r.end[w] < 0) continue;
            hs[w] = QuranAsr.greedy(lp, r.start[w] - 1, r.end[w] + 2).replace(" ", "");
            // a long word may have one letter heard poorly (a reader's soft voice, a phone's microphone): it is still
            // followed; whether it was said right is the judge's (the whole phrase, at the pause)
            strong[w] = r.bad[w] <= (aSp[aPos + w].length() >= 5 ? 1 : 0) && heardAs(aSp[aPos + w], hs[w]) <= allowed(aSp[aPos + w]);
            if (strong[w]) strongN++;
        }
        // A word heard whole once stays heard: as the window moves on, a word ending in a long madd or followed by a
        // breath is seen held on to the window's edge (the model writes its last letters at the end of what it hears),
        // or passed over, and it waited there, holding back the words read after it, until the reader paused.
        boolean[] held = new boolean[W];
        for (int w = 0; w < W; w++) {
            String key = aWords[aPos + w] + "@" + (aGiven + w);
            Long at = strongAt.get(key);
            if (strong[w]) {
                if (at == null) strongAt.put(key, total);
                else held[w] = total - at >= HELD;
            } else if (at != null && (r.skipped[w] || r.end[w] >= 0)) {
                strong[w] = true;
                held[w] = true;
                strongN++;
            }
        }
        if (strongAt.size() > 64) strongAt.clear();
        // what the model wrote from the word's start up to the next word lined up: a word said wrong is often
        // longer than the letters of the word due that lined up with it (مصبحين for مصلحون)
        String[] hx = new String[W];
        for (int w = 0; w < W; w++) {
            if (r.end[w] < 0) continue;
            int to = r.end[w] + 6;
            for (int k = w + 1; k < W; k++) if (r.start[k] >= 0) { to = Math.min(to, r.start[k]); break; }
            hx[w] = QuranAsr.greedy(lp, r.start[w] - 1, Math.max(to, r.end[w] + 2)).replace(" ", "");
        }
        StringBuilder done = new StringBuilder();
        int gave = 0, lastEnd = -1;
        String partial = null;
        // words not heard clearly, waiting on a word heard whole and right after them (then they were said, one way
        // or another, or passed over by the reader: given out as "?")
        java.util.ArrayList<Integer> unclear = new java.util.ArrayList<>();
        for (int w = 0; w < W; w++) {
            String word = aWords[aPos + w];
            boolean over = r.done[w] || pause || held[w];
            if (unclear.isEmpty()) {
                // Said wrong: something else, a clear word, said in the due word's place: its frames written by the
                // model as another word (قال for قيل, المفسدين for المفسدون), or a clear stretch of something else
                // where it was passed over. The page decides whether it is a word of the Quran (a slip of the
                // reader) or a scrap (the model heard badly).
                String slip = null;
                if (r.end[w] >= 0 && !strong[w]) {
                    slip = slipAs(aSp[aPos + w], hs[w], w);
                    String sx = slipAs(aSp[aPos + w], hx[w], w);
                    if (slip == null) slip = sx;
                    else if (sx != null && !sx.equals(slip)) slip = slip + "|" + sx;
                } else if (r.skipped[w]) {
                    int elseN = r.elseFrom[w] < 0 ? 0 : r.elseTo[w] - r.elseFrom[w] + 1;
                    String h = elseN >= 8 ? QuranAsr.greedy(lp, r.elseFrom[w], r.elseTo[w] + 1).replace(" ", "") : "";
                    if (h.length() >= 4 && !nearBy(h, w)) slip = h;
                }
                // the word due, by itself and the word given out before it (the list is sent again after each final)
                String key = word + "@" + (aGiven + w);
                // the word was said wrong already and is waiting (red) on the page: the reader read on or tried again;
                // whatever is heard in its place now is not a new slip (the page lets it go once the reader is past it)
                if (word.equals(slipKey)) slip = null;
                if (slip != null) {
                    // kept across decodes: every hearing of what was said in the word's place (they differ a letter
                    // or two from one decode to the next; the page picks the one that is a word of the Quran)
                    boolean again = key.equals(suspect);
                    if (!again) {
                        suspects++;
                        suspectH.clear();
                    }
                    for (String h1 : slip.split("\\|")) suspectH.merge(h1, 1, Integer::sum);
                    suspect = key;
                    // Not judged here: a stretch of a few seconds cut out of the recitation is often heard badly (most
                    // of all a word at the window's edge, or a reader's soft voice), and judging it here turned right
                    // words red (الصافنات heard الي, ربي heard رين). Heard so twice in a row (or the reader stopped
                    // after it), it goes on as not heard clearly, with what was heard in its place, and the whole
                    // phrase decides at the reader's pause (judge()).
                    // It goes out only once the reader is heard past it (a word after it heard whole and right, below):
                    // given out on its own (heard so twice, or at a pause) it lit words the reader had not reached
                    // when they stopped to read the last words again, and the follow-along ran ahead of them.
                    if (!over) {
                        partial = "~" + word;
                        break;
                    }
                    // the reader stopped right after it, and most of its letters were heard there: the phrase's last
                    // word, said (well or not: the judge decides), goes out now rather than when the reader goes on
                    if (pause && r.end[w] >= 0 && r.bad[w] <= Math.max(1, aSp[aPos + w].length() / 3)) {
                        if (word.equals(slipKey)) slipKey = null;
                        done.append(done.length() > 0 ? " ?" : "?").append(word);
                        aSaid.add(word);
                        Given g = given(w, r, start);
                        g.unclear = true;
                        g.alts.putAll(suspectH);
                        suspect = null;
                        suspectH.clear();
                        gave++;
                        unsure++;
                        lastEnd = r.end[w];
                        continue;
                    }
                    unclear.add(w);
                    continue;
                }
            }
            if (strong[w]) {
                if (!over) {
                    if (unclear.isEmpty()) partial = word;          // being said: lit at once when it is the word due
                    break;
                }
                if (!unclear.isEmpty()) {
                    // what comes after words not heard clearly must be sure: a long word, or two words heard in a row
                    int nx = w + 1;
                    while (nx < W && r.end[nx] < 0) nx++;
                    boolean sure = word.length() >= 5 || (nx < W && strong[nx] && (r.done[nx] || pause) && word.length() >= 2) || (pause && word.length() >= 3);
                    // two or more passed over with nothing of them heard: a long word heard after them may be the
                    // model making a word due further on out of the start of the words due (من الله العزيز heard as
                    // العليم): the word after it must be heard too, or the reader pause there
                    int passed = 0;
                    for (int u : unclear) if (r.end[u] < 0) passed++;
                    if (passed >= 2 && !pause) sure = nx < W && strong[nx] && r.done[nx];
                    if (unclear.size() > 3) {
                        // many passed over (the reader went on further down, or back after a slip): three heard in a row
                        int run = 0;
                        for (int k = w; k < W && strong[k] && (r.done[k] || pause); k++) run++;
                        sure = run >= 3;
                    }
                    if (!sure) break;
                    // the first of them heard as another clear word, now that the reader has gone on: a slip
                    int u0 = unclear.get(0);
                    String h0 = null;
                    String k0 = aWords[aPos + u0] + "@" + (aGiven + u0);
                    if (r.end[u0] >= 0) h0 = slipAs(aSp[aPos + u0], hs[u0], u0);
                    else {
                        // passed over: what the model wrote between the word before and the word after
                        int f0 = from, f1 = r.start[w];
                        for (int k = u0 - 1; k >= 0; k--) if (r.end[k] >= 0) { f0 = r.end[k] + 1; break; }
                        for (int k = u0 + 1; k < W; k++) if (r.start[k] >= 0) { f1 = r.start[k]; break; }
                        h0 = slipAs(aSp[aPos + u0], QuranAsr.greedy(lp, f0, f1).replace(" ", ""), u0);
                    }
                    if (aWords[aPos + u0].equals(slipKey)) h0 = null;
                    else if (k0.equals(suspect)) {
                        if (h0 != null) suspectH.merge(h0, 1, Integer::sum);
                        h0 = suspectH.isEmpty() ? h0 : heardList();
                    }
                    for (int u : unclear) {
                        if (aWords[aPos + u].equals(slipKey)) slipKey = null;
                        done.append(done.length() > 0 ? " ?" : "?").append(aWords[aPos + u]);
                        aSaid.add(aWords[aPos + u]);
                        Given g = given(u, r, start);
                        g.unclear = true;
                        if (u == u0 && h0 != null) for (String h1 : h0.split("\\|")) g.alts.merge(h1, 1, Integer::sum);
                        if ((aWords[aPos + u] + "@" + (aGiven + u)).equals(suspect)) {
                            suspectH.forEach((h1, c) -> g.alts.merge(h1, c, Integer::sum));
                            suspect = null;
                            suspectH.clear();
                        }
                        gave++;
                        unsure++;
                    }
                    unclear.clear();
                }
                if (done.length() > 0) done.append(' ');
                done.append(word);
                aSaid.add(word);
                given(w, r, start);
                if (word.equals(slipKey)) slipKey = null;             // said right now: a new slip may come
                gave++;
                aligned++;
                lastEnd = r.end[w];
                continue;
            }
            if (r.end[w] < 0 && !r.skipped[w]) break;               // not reached yet
            if (!over && !r.skipped[w]) break;                      // still being said
            unclear.add(w);
        }
        // The reader stopped with words not heard clearly still waiting (a word said wrong or left out, then a word or
        // two more read, then the pause): those up to the last one that lined up fairly well go out now, as not heard
        // clearly, so the judge weighs them with the whole phrase while it is fresh. Waiting for the reader to go on
        // left a word left out unjudged: the reader read it again after the pause and it was never marked.
        if (pause && !unclear.isEmpty()) {
            int lastOk = -1;
            for (int u : unclear) if (r.end[u] >= 0 && r.bad[u] <= Math.max(1, aSp[aPos + u].length() / 3)) lastOk = u;
            for (int u : unclear) {
                if (u > lastOk) break;
                String word = aWords[aPos + u];
                if (word.equals(slipKey)) slipKey = null;
                done.append(done.length() > 0 ? " ?" : "?").append(word);
                aSaid.add(word);
                Given g = given(u, r, start);
                g.unclear = true;
                if ((word + "@" + (aGiven + u)).equals(suspect)) {
                    suspectH.forEach((h1, c) -> g.alts.merge(h1, c, Integer::sum));
                    suspect = null;
                    suspectH.clear();
                }
                gave++;
                unsure++;
                if (r.end[u] >= 0) lastEnd = Math.max(lastEnd, r.end[u]);
            }
        }
        while (aSaid.size() > 24) aSaid.remove(0);
        if (lastEnd >= 0) aFloor = Math.max(aFloor, start + (long) (lastEnd + 1) * HOP_F);
        aPos += gave;
        aGiven += gave;
        if (alPhrase < 0) for (int w = 0; w < gave; w++) if (r.start[w] >= 0) { alPhrase = start + (long) r.start[w] * HOP_F; break; }
        boolean slipOut = done.indexOf("!") >= 0;
        if (done.length() > 0) {
            voicedFrom = -1;
            out.heard("=" + done, true);
            pending = "";
        }
        if (slipOut) {
            alPhrase = -1;
            return true;                                            // the page goes back; its new words follow
        }
        if (pause) alPhrase = -1;
        if (partial != null && !partial.equals(pending)) {
            out.heard("=" + partial, false);
            pending = partial;
        }
        // nothing lined up at all for a long stretch of reading: the reader is somewhere else on the page
        if (strongN == 0 && !pause) {
            if (voicedFrom < 0) voicedFrom = Math.max(aFloor, start);
            if (total - voicedFrom > RATE * 4) {
                voicedFrom = -1;
                return false;
            }
        } else if (strongN > 0) voicedFrom = -1;
        return true;
    }

    static int[] toks(String h) {
        int[] t = new int[h.length()];
        int n = 0;
        for (int i = 0; i < h.length(); i++) { int k = QuranAsr.token(h.charAt(i)); if (k > 0) t[n++] = k; }
        return Arrays.copyOf(t, n);
    }

    // ---------- the phrase judged as a whole at the reader's pause ----------

    /** a page word given out since the reader's last pause: where it was heard, and what was heard in its place */
    private static final class Given {
        String w, sp;
        int[] tok;
        long s = -1, e = -1;                                    // samples (total), or -1: not lined up
        boolean unclear;
        /** what the follow-along heard in its place as it went, and how many times */
        final java.util.LinkedHashMap<String, Integer> alts = new java.util.LinkedHashMap<>();
    }

    private final List<Given> phraseWords = new ArrayList<>();
    private long lastGivenE = -1;
    private Given judgedLast;                               // the last word judged (lined up), for the next judge                           // where the last word given out ended (samples)
    public int judged = 0, cleared = 0;

    /** word w of this decode's list goes out: kept for the judge at the pause */
    private Given given(int w, QuranAlign.Result r, long start) {
        Given g = new Given();
        g.w = aWords[aPos + w];
        g.sp = aSp[aPos + w];
        g.tok = aTok[aPos + w];
        if (r.end[w] >= 0) {
            g.s = start + (long) r.start[w] * HOP_F;
            g.e = start + (long) (r.end[w] + 1) * HOP_F;
        } else if (lastGivenE >= 0) {
            // not lined up (passed over): it was said, if at all, after the word before it
            g.s = g.e = lastGivenE;
        }
        if (g.e >= 0) lastGivenE = g.e;
        phraseWords.add(g);
        if (phraseWords.size() > 80) phraseWords.remove(0);
        return g;
    }

    /** a word left out: at most this many frames (40 ms) between the words before and after it */
    static int OMIT_GAP = 6;
    static boolean OLD_JUDGE = System.getenv("FH_OLDJ") != null;
    /** a word said in the due word's place must fit the stretch itself: at most this much per letter below the model's pick */
    static double SUB_FIT = 1.0;
    /** ... and fit it this much better than the word due: a word close to it (a letter or two off: قال for قيل) */
    static double SUB_CLOSE = 4.0;
    /** ... a word unlike it */
    static double SUB_FAR = 12.0;
    /** ... and this much more for the last word before the reader stopped */
    static double SUB_LAST = 4.0;
    /** the larger model (FastConformer) is surer of what it hears, right or wrong: a close word needs more */
    static double FC_CLOSE = 12.0;
    /** ... and a word held before a breath more still */
    static double FC_HELD = 15.0;
    /** ... a -ين word heard as its -ون form (the model leans to -ون): far more */
    static double SUB_UN = 20.0;
    /** a word not lined up at all, with another word written in its place that fits it this much better, is said
     *  wrong whatever the pause around it (a word held before a breath is lined up, so FC_HELD is not needed then) */
    static double SUB_STRONG = 15.0;
    /** a word left out, weighed as a whole: the words beside it fit their stretch with it this much worse per letter
     *  of it than without it, and fit it well without it (per letter of theirs) */
    static double OMIT_LR = 3.0, OMIT_NB = 2.2, OMIT_FIN = 4.0;
    static int OMIT_SPAN = 45;
    static double WITNESS_M = 5.0, WITNESS_FIT_M = 6.0;
    static boolean NEW_JUDGE = System.getenv("FH_OLDV") == null;

    static int allowedBad(int n) {
        return n >= 5 ? 1 : 0;
    }

    static int lev(String a, String b) {
        int[] p = new int[b.length() + 1], c = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            c[0] = i;
            for (int j = 1; j <= b.length(); j++) c[j] = Math.min(Math.min(c[j - 1] + 1, p[j] + 1), p[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = p; p = c; c = t;
        }
        return p[b.length()];
    }

    /** a slip needs the word said to fit this much better than the word due (the model's scores, summed over the frames) */
    static double MARGIN = 5.0;
    /** the model often writes -ون for a said -ين: a -ين word heard as its -ون form needs far more */
    static double MARGIN_UN = 15.0;
    /** ... and less when the follow-along heard the same word in its place twice or more as it went */
    static double MARGIN_SEEN = 3.5;
    /** ... and more for the last word heard before the reader stopped */
    static double MARGIN_LAST = 8.0;
    /** what was heard must itself fit the audio well: at most this much per letter below the model's own pick */
    static double ALT_FIT = 0.6;

    /**
     * The reader paused: the phrase just read is heard again as a whole (a whole phrase is heard far better than the
     * few seconds the follow-along decodes as it goes), the words given out in it are lined up with it, and each is
     * weighed against what the model wrote in its place: a word goes red ("^") only when another word fits the
     * audio clearly better than the word due. A word given out as not heard clearly that fits well now loses its
     * orange mark ("+"). Sent as "=^n:word:heard|heard" and "=+n:word", n = the page words given out after it.
     */
    private long oldestEnd() {
        for (Given g : phraseWords) if (g.e >= 0) return g.e;
        return -1;
    }

    /** mid-phrase, a word is judged once this much was said after it (the audio after a word helps hear it) */
    private static final int JUDGE_AFTER = RATE * 5, JUDGE_CTX = RATE * 3 / 2, JUDGE_MAX = RATE * 16, JUDGE_BEFORE = RATE * 2;

    private void judge(boolean all) throws Exception {
        if (phraseWords.isEmpty()) return;
        // all: the reader paused, every word given out is judged; else those with 1.5 s said after them
        int cut = phraseWords.size();
        if (!all) {
            cut = 0;
            for (int i = 0; i < phraseWords.size(); i++) {
                Given g = phraseWords.get(i);
                if (g.e >= 0 && g.e > total - JUDGE_CTX) break;
                cut = i + 1;
            }
            // a word not lined up at the end of those waits with the ones after it
            while (cut > 0 && phraseWords.get(cut - 1).e < 0) cut--;
            if (cut == 0) return;
        }
        // the word after the last one judged goes along (not judged): what follows a word must not be taken for
        // something said in its place (الأرض "heard" as قال, the start of the next word قالوا)
        List<Given> L = new ArrayList<>(phraseWords.subList(0, Math.min(phraseWords.size(), cut + 1)));
        phraseWords.subList(0, cut).clear();
        int judgeN = cut;
        // the last word judged before goes first (not judged again): a word left out at the start of these has a
        // word heard right before it to stand against
        Given head = judgedLast;
        if (head != null && head.e >= 0) { L.add(0, head); judgeN++; } else head = null;
        long first = -1;
        for (Given g : L) if (g.s >= 0) { first = g.s; break; }
        if (first < 0) return;
        // with the few seconds before it: a word is heard better with what was said before it
        long from = Math.max(Math.max(0, first - JUDGE_BEFORE), Math.max(since, total - Math.min(LONG - 1, JUDGE_MAX)));
        int k0 = 0;
        while (k0 < L.size() && L.get(k0).s >= 0 && L.get(k0).s < from) k0++;
        if (k0 > 0) {
            L = L.subList(k0, L.size());
            judgeN -= k0;
        }
        int n = (int) (total - from);
        if (L.isEmpty() || n < RATE / 2) return;
        int h0 = head != null && L.get(0) == head ? 1 : 0;
        if (DEBUG) System.out.printf("      JUDGE%s %d words %.2f-%.2f%n", all ? " all" : "", L.size(), from / (double) RATE, total / (double) RATE);
        for (int i = 0; i < n; i++) phraseBuf[i] = longRing[(int) ((from + i) % LONG)];
        long t0 = System.nanoTime();
        float[][] lp = asr.scores(phraseBuf, n);
        if (lp == null) return;
        int W = L.size(), T = lp.length;
        int[][] tk = new int[W][];
        for (int i = 0; i < W; i++) tk[i] = L.get(i).tok;
        QuranAlign.Result r = QuranAlign.run(lp, 0, tk, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
        judged++;
        StringBuilder done = new StringBuilder();
        // how long each word lasted, up to the start of the next one (ms): the page weighs a long vowel (madd) held
        // too short against the reader's own pace in the same phrase. The phrase's last word is left out: its end is
        // not known (the model's alignment stops at the last letter it writes, before the voice dies away).
        StringBuilder dur = new StringBuilder();
        for (int i = h0; i < Math.min(W, judgeN); i++) {
            if (r.end[i] < 0) continue;
            int nx = -1;
            for (int k = i + 1; k < W; k++) if (r.start[k] >= 0) { nx = r.start[k]; break; }
            if (nx < 0 || nx <= r.start[i]) continue;
            int after = L.size() - 1 - i + phraseWords.size() - (L.size() - judgeN);
            dur.append(dur.length() > 0 ? " " : "").append('%').append(after).append(':').append(L.get(i).w).append(':').append((nx - r.start[i]) * 40);
        }
        judgedLast = null;
        for (int i = h0; i < Math.min(W, judgeN); i++) {
            Given g = L.get(i);
            judgedLast = r.end[i] >= 0 ? g : null;
            // not lined up, and not passed over either: nothing of it was heard before the alignment ran out. With a
            // word after it lined up, it was passed over all the same (said wrong, or left out): it is weighed like one.
            boolean laterIn = false;
            for (int k = i + 1; k < W; k++) if (r.end[k] >= 0) { laterIn = true; break; }
            if (r.end[i] < 0 && !r.skipped[i] && !laterIn) { if (DEBUG) System.out.println("        jw " + g.w + " -"); continue; }
            int s0 = 0, s1 = T;
            for (int k = i - 1; k >= 0; k--) if (r.end[k] >= 0) { s0 = r.end[k] + 1; break; }
            boolean nextIn = false;
            for (int k = i + 1; k < W; k++) if (r.start[k] >= 0) { s1 = r.start[k]; nextIn = true; break; }
            if (r.end[i] >= 0) {
                s0 = Math.max(s0, r.start[i] - 3);
                // up to the next word; the phrase's last word up to the end of what was heard (a word said wrong
                // lines up with only part of its letters, and its end would be left out: مصبح for مصبحين)
                // the phrase's last word, judged after the reader stopped: up to the end (quiet follows it)
                if (nextIn || !all) s1 = Math.min(s1, r.end[i] + 12);
            }
            // The word against what the model hears between the words beside it (a0..b0), and against each word it
            // writes there: a word left out leaves (almost) nothing between its neighbours; a word said in its place
            // fits that stretch clearly better than the word due does.
            {
                int a0 = 0, b0 = T;
                boolean prevIn = false;
                for (int k = i - 1; k >= 0; k--) if (r.end[k] >= 0) { a0 = r.end[k] + 1; prevIn = k == i - 1; break; }
                if (i == 0 && r.end[i] < 0) prevIn = false;
                for (int k = i + 1; k < W; k++) if (r.start[k] >= 0) { b0 = r.start[k]; break; }
                int o0 = r.end[i] >= 0 ? Math.max(a0, r.start[i] - 3) : a0, o1 = r.end[i] >= 0 ? Math.min(b0, r.end[i] + 5) : b0;
                // the phrase's last word, weighed after the reader stopped: up to the end of what was heard (a word
                // said wrong lines up with only part of its letters, and its own end would be cut off: مصل of مصلحين)
                if (NEW_JUDGE && all && !nextIn && r.end[i] >= 0) o1 = b0;
                // lined up only by force (half its letters or more bad): the word said there is looked for over the
                // whole stretch between the words beside it, as for a word not lined up at all
                boolean weak = NEW_JUDGE && r.end[i] >= 0 && r.bad[i] >= Math.max(2, (g.tok.length + 1) / 2);
                if (weak) { o0 = a0; o1 = b0; }
                double fin = QuranAlign.fitWordIn(lp, o0, o1, g.tok, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
                String fr = QuranAsr.greedy(lp, a0, b0).trim();
                String bh = "";
                double bm = -1e9, bfa = 0;
                java.util.LinkedHashSet<String> cs = new java.util.LinkedHashSet<>(g.alts.keySet());
                for (String f : fr.split(" ")) if (f.length() >= 2) cs.add(f);
                // and the word's own close forms (a long vowel said as another: المفسدين for المفسدون, قال for قيل):
                // the larger model often writes the word due even where the reader said its close form, so they
                // are weighed against the audio directly
                cs.addAll(closeForms(g.sp));
                for (String h : cs) {
                    // a word of the page close by (eight words either side) heard there is the reader going back
                    // over it, or the model hearing its neighbour (فمنهم ... ومنهم), not a slip
                    if (h.equals(g.sp) || !slipLike(g.sp, h, L, i) || pageNear(h, L, i, 8)) continue;
                    // a letter three times in a row is the model stuttering over a stretch it did not make out, not a word
                    if (h.matches(".*(.)\\1\\1.*")) continue;
                    double[] fb = QuranAlign.fitInBoth(lp, o0, o1, toks(h), QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
                    // (the word heard must fit where it was found by itself: its own frames, not the stretch around it)
                    if (fin - fb[0] > bm) { bm = fin - fb[0]; bh = h; bfa = fb[1]; }
                }
                int vo = QuranAlign.voiced(lp, a0, b0, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
                boolean nextNear = i + 1 < W && r.start[i + 1] >= 0;
                if (DEBUG) System.out.printf("        feat %s L %d fin %.2f gap %d voiced %d lined %b bad %d next %b alt %s m %.1f fr [%s] t %.2f bfa %.1f all %b n %d%n", g.w, g.tok.length,
                    fin / g.tok.length, b0 - a0, vo, r.end[i] >= 0, r.bad[i], nextIn, bh, bm, fr, (from + (long) a0 * HOP_F) / (double) RATE, bfa, all, g.alts.getOrDefault(bh, 0));
                String verdict = null;
                // left out: the words before and after it were both heard, right next to each other
                // (and the model does not write the word anywhere around there: a short word said quickly may line up
                // with nothing, its letters taken by the words beside it)
                int w0 = r.start[i - Math.min(i, 1)] >= 0 ? r.start[i - Math.min(i, 1)] : a0, w1 = i + 1 < W && r.end[i + 1] >= 0 ? r.end[i + 1] + 1 : b0;
                String around = QuranAsr.greedy(lp, Math.max(0, w0 - 2), Math.min(T, w1 + 3)).replace(" ", "");
                // (the word after it must not be one just read said again: a reader going back over والحافظين
                // is heard as والحافظات, the word after the one due, and the word due looks left out)
                boolean nextAgain = false;
                // (closer than lookAlike: a list of like words, الحمدون السيحون ... الامرون, is not a reader going back)
                if (i + 1 < W) for (int k = Math.max(0, i - 3); k < i; k++) { String o = L.get(k).sp, nx = L.get(i + 1).sp;
                    if (o.equals(nx) || (Math.min(o.length(), nx.length()) >= 4 && lev(o, nx) <= Math.max(1, Math.min(o.length(), nx.length()) / 4))) nextAgain = true; }
                // read past it and then back over it: between the word before and where the word due lines up
                // (its second reading) the model wrote the word after it, with nothing like the word due before
                // that: the reader passed over it (left out, or another word said in its place) and went back
                if (DEBUG && r.end[i] < 0) System.out.printf("        omitpre i %d prev %d/%d nextNear %b nextEnd %d around %s nextAgain %b badP %d badN %d%n", i, i >= 1 ? r.start[i - 1] : -9, i >= 1 ? r.end[i - 1] : -9,
                    nextNear, i + 1 < W ? r.end[i + 1] : -9, around, nextAgain, i >= 1 ? r.bad[i - 1] : -9, i + 1 < W ? r.bad[i + 1] : -9);
                String rr = NEW_JUDGE ? rereadVerdict(lp, r, L, i, a0, prevIn) : null;
                if (rr != null) verdict = rr;
                else
                if (!nextAgain && r.end[i] < 0 && prevIn && nextNear && g.tok.length >= 4 && b0 - a0 <= OMIT_GAP && vo == 0 && !around.contains(g.sp) && heardAs(g.sp, around) > allowed(g.sp)
                        && r.bad[i - 1] <= allowedBad(L.get(i - 1).tok.length) && r.bad[i + 1] <= allowedBad(L.get(i + 1).tok.length)) verdict = "-";
                // left out, weighed as a whole: the word before and the word after it fit their stretch well side
                // by side, and clearly worse with the word due between them (the reader's own pace: a word said
                // quickly may lose its letters to the words beside it, so it must cost a lot per letter of it)
                else if (NEW_JUDGE && !nextAgain && r.end[i] < 0 && i >= 1 && r.end[i - 1] >= 0 && r.start[i - 1] >= 0 && nextNear && r.end[i + 1] >= 0
                        && g.tok.length >= 3 && vo <= 3 && fin >= OMIT_FIN * g.tok.length && b0 - a0 <= OMIT_SPAN && !around.contains(g.sp)
                        && r.bad[i - 1] <= allowedBad(L.get(i - 1).tok.length) && r.bad[i + 1] <= allowedBad(L.get(i + 1).tok.length)) {
                    int[] pt = L.get(i - 1).tok, nt = L.get(i + 1).tok;
                    int[] ab = new int[pt.length + nt.length], adb = new int[pt.length + g.tok.length + nt.length];
                    System.arraycopy(pt, 0, ab, 0, pt.length); System.arraycopy(nt, 0, ab, pt.length, nt.length);
                    System.arraycopy(pt, 0, adb, 0, pt.length); System.arraycopy(g.tok, 0, adb, pt.length, g.tok.length);
                    System.arraycopy(nt, 0, adb, pt.length + g.tok.length, nt.length);
                    int x0 = Math.max(0, r.start[i - 1] - 3), x1 = Math.min(T, r.end[i + 1] + 4);
                    double fB = QuranAlign.fit(lp, x0, x1, ab, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
                    double fA = QuranAlign.fit(lp, x0, x1, adb, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
                    if (DEBUG) System.out.printf("        omit %s A %.1f B %.1f nb %d%n", g.w, fA, fB, ab.length);
                    if (fA - fB >= OMIT_LR * g.tok.length && fB <= OMIT_NB * ab.length) verdict = "-";
                }
                // not lined up at all, and the model wrote another word there by itself that fits it far better
                else if (NEW_JUDGE && (r.end[i] < 0 || weak) && nextIn && !bh.isEmpty() && bh.length() >= 3 && bm >= SUB_STRONG && bfa <= SUB_FIT * bh.length()
                        && writtenThere(bh, fr)) verdict = "*" + bh;
                // said wrong: a word heard there that fits it clearly better than the word due, with the word after it
                // heard (the phrase's last word trails off now and then)
                // (a word the model wrote there whole by itself may fit its own frames a little less: the stretch is
                // cut at the word due's end, and the word said in its place runs on: ازواجه for ازوجك)
                else if ((nextIn || (all && r.end[i] >= 0)) && !bh.isEmpty() && (bfa <= SUB_FIT * bh.length()
                        || (NEW_JUDGE && bfa <= 2 * SUB_FIT * bh.length() && java.util.Arrays.asList(fr.split(" ")).contains(bh)))) {
                    boolean close = lev(bh, g.sp) <= 1;
                    boolean un = g.sp.endsWith("\u064A\u0646") && bh.endsWith("\u0648\u0646");
                    double need = un ? SUB_UN : close ? (asr.fc ? FC_CLOSE : SUB_CLOSE) : SUB_FAR;
                    // a word the reader held and then breathed after (an ayah's end): its long vowel is heard less surely
                    if (asr.fc && r.end[i] >= 0 && i + 1 < W && r.start[i + 1] - r.end[i] > 15) need += FC_HELD;
                    if (asr.fc && r.end[i] < 0 && b0 - a0 > 40) need += FC_HELD;
                    // the phrase's last word trails off now and then: only its close form (مصبحين for مصلحين
                    // style: one letter apart), and with more margin
                    if (!nextIn) { if (!close) need = 1e9; else need += SUB_LAST; }
                    if (bm >= need && (r.end[i] < 0 || r.bad[i] >= 1 || close)) verdict = bh;
                    // two witnesses for a close form: the model wrote it by itself over the whole phrase, and the
                    // follow-along heard it so twice or more as it went (مصلحين for مصلحون): a smaller margin will do
                    // (not a -ين word heard as -ون: the model leans to -ون)
                    // or the model wrote it by itself there and it fits its frames exactly, where the word due
                    // lost a letter in the alignment (المفسدين for المفسدون)
                    else if (NEW_JUDGE && close && !un && r.bad[i] >= 1 && java.util.Arrays.asList(fr.split(" ")).contains(bh)
                            && ((bm >= WITNESS_M && g.alts.getOrDefault(bh, 0) >= 2) || (bm >= WITNESS_FIT_M && bfa <= 0.5))) verdict = bh;
                }
                if (verdict != null) {
                    int after = L.size() - 1 - i + phraseWords.size() - (L.size() - judgeN);
                    done.append(done.length() > 0 ? " " : "").append('^').append(after).append(':').append(g.w).append(':').append(verdict);
                    if (!verdict.equals("-") && !g.alts.isEmpty()) for (String h1 : g.alts.keySet()) if (!h1.equals(verdict)) done.append('|').append(h1);
                    slips++;
                    if (DEBUG) System.out.println("      VERDICT " + g.w + " " + verdict);
                    judgedLast = null;
                    break;
                }
            }
            if (s1 - s0 < 2) continue;
            double fd = QuranAlign.fitWord(lp, s0, s1, g.tok, QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
            java.util.LinkedHashSet<String> cand = new java.util.LinkedHashSet<>(g.alts.keySet());
            // what the model writes there by itself: each word of it (a word passed over may have two said in its place)
            String free = QuranAsr.greedy(lp, s0, s1);
            if (DEBUG) System.out.printf("        jw %s [%d-%d] fd %.1f free %s alts %s%s t %.2f-%.2f bad %d next %b%n", g.w, s0, s1, fd, free, g.alts, r.skipped[i] ? " skip" : "",
                (from + (long) s0 * HOP_F) / (double) RATE, (from + (long) s1 * HOP_F) / (double) RATE, r.bad[i], nextIn);
            for (String f : free.split(" ")) if (!f.isEmpty()) cand.add(f);
            String best = null;
            double bestFit = 1e9;
            StringBuilder heard = new StringBuilder();
            for (String h : cand) {
                if (!slipLike(g.sp, h, L, i)) continue;
                double fa = QuranAlign.fit(lp, s0, s1, toks(h), QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD);
                boolean un = g.sp.endsWith("\u064A\u0646") && h.endsWith("\u0648\u0646");
                // heard so twice or more as the follow-along went, too: a smaller margin will do
                double need = un ? MARGIN_UN : g.alts.getOrDefault(h, 0) >= 2 ? MARGIN_SEEN : MARGIN;
                // the phrase's last word trails off now and then (كما ءامن الناس heard النلون): unless it was heard
                // so as the follow-along went too, it needs more
                if (!nextIn && g.alts.getOrDefault(h, 0) == 0) need = Math.max(need, MARGIN_LAST);
                boolean ok = fa <= ALT_FIT * h.length() && fd - fa >= need;
                if (DEBUG) System.out.printf("      JUDGE %s [%d-%d/%d] due %.1f %s %.1f%s%n", g.w, s0, s1, T, fd, h, fa, ok ? " SLIP" : "");
                if (!ok) continue;
                if (fa < bestFit) { bestFit = fa; best = h; }
                heard.append(heard.length() > 0 ? "|" : "").append(h);
            }
            int after = L.size() - 1 - i + phraseWords.size() - (L.size() - judgeN);
            // (the older weighing over the stretch up to the next word turned right words red with the larger model:
            // the verdict above alone turns a word red)
            if (best != null && OLD_JUDGE) {
                // the best fitting first: the page takes the first that is a word of the Quran unlike the one due
                String rest = heard.toString().replace(best, "").replace("||", "|").replaceAll("^\\||\\|$", "");
                done.append(done.length() > 0 ? " " : "").append('^').append(after).append(':').append(g.w).append(':').append(best).append(rest.isEmpty() ? "" : "|" + rest);
                slips++;
                judgedLast = null;
                break;                                             // the page goes back to it: what follows is read again
            }
            // clearing an orange line costs nothing if wrong: a looser fit will do
            if (g.unclear && r.end[i] >= 0 && r.bad[i] <= (g.tok.length >= 5 ? 1 : 0) && fd <= 0.8 * g.tok.length) {
                done.append(done.length() > 0 ? " " : "").append('+').append(after).append(':').append(g.w);
                cleared++;
            }
        }
        decodeMs = (System.nanoTime() - t0) / 1_000_000;
        if (dur.length() > 0) done.append(done.length() > 0 ? " " : "").append(dur);
        if (done.length() > 0) out.heard("=" + done, true);
    }

    /** h, heard in the place of the word due, could be the reader's slip (not the word itself in pieces, nor a word beside it) */
    private static boolean slipLike(String word, String h, List<Given> L, int i) {
        if (h.length() < 3 || h.equals(word) || word.startsWith(h) || h.startsWith(word)) return false;
        // a piece of the word itself (not a word as long as it with one letter changed: ازواجه for ازوجك, the
        // ending's pronoun said wrong, is a slip)
        if (heardAs(h, word) <= (h.length() >= 6 ? 1 : 0) && h.replace("\u0627", "").length() < word.replace("\u0627", "").length() + (h.length() >= 6 ? 0 : 1)) return false;
        if (heardAs(word, h) == 0) return false;                                   // the word itself, as heard
        for (int k = Math.max(0, i - 3); k < Math.min(L.size(), i + 4); k++) {
            if (k == i) continue;
            String o = L.get(k).sp;
            if (o.equals(h) || (o.length() >= 3 && (o.contains(h) || h.contains(o)))) return false;   // a repeat
        }
        return true;
    }

    /** frames (40 ms) of voice at least between the word before and the second reading of the word due */
    static int RR_GAP = 20, RR_VO = 6;

    /** the word due was passed over and read again after the word after it: "-" (left out) or "*word" (said in its
     *  place), else null. A reader who goes back over words read right reads the word due itself first. */
    private String rereadVerdict(float[][] lp, QuranAlign.Result r, List<Given> L, int i, int a0, boolean prevIn) {
        if (!prevIn || r.end[i] < 0 || i + 1 >= L.size() || r.start[i] - a0 < RR_GAP) return null;
        if (QuranAlign.voiced(lp, a0, r.start[i], QuranAsr.TOKEN_BLANK, QuranAsr.TOKEN_WORD) < RR_VO) return null;
        String due = L.get(i).sp, nx = L.get(i + 1).sp;
        if (nx.length() < 3) return null;
        for (int k = Math.max(0, i - 3); k < i; k++) if (lookAlike(L.get(k).sp, nx)) return null;
        String[] gw = QuranAsr.greedy(lp, a0, r.start[i]).trim().split(" ");
        int at = -1;
        for (int k = 0; k < gw.length; k++) {
            String f = gw[k];
            if (f.isEmpty()) continue;
            if (f.equals(due) || lookAlike(f, due) || (f.length() >= 3 && (due.contains(f) || f.contains(due)))) return null;
            if (f.length() >= 3 && (f.equals(nx) || lookAlike(f, nx))) { at = k; break; }
        }
        if (at < 0) return null;
        // the reader read on past the word after it too (the word after that heard as well): one who goes back at
        // once corrects himself, as a teacher would let pass (اعد لهم ... اعد الله لهم)
        String n2 = i + 2 < L.size() ? L.get(i + 2).sp : null;
        boolean on = false;
        for (int k = at + 1; k < gw.length && !on; k++) {
            String f = gw[k];
            if (n2 != null) { on = f.equals(n2) || lookAlike(f, n2); continue; }
            // (the word after that not given out yet: any word heard that is not a piece of the words before)
            if (f.length() < 2 || due.contains(f)) continue;
            boolean back = false;
            for (int j = Math.max(0, i - 3); j < i; j++) if (L.get(j).sp.contains(f) || f.contains(L.get(j).sp)) back = true;
            on = !back;
        }
        if (!on) return null;
        String h = "";
        for (int k = at - 1; k >= 0; k--) {
            String f = gw[k];
            if (f.length() >= 3 && !f.matches(".*(.)\\1\\1.*") && slipLike(due, f, L, i)) { h = f; break; }
        }
        if (DEBUG) System.out.printf("        reread %s [%s] -> %s%n", due, String.join(" ", gw), h.isEmpty() ? "-" : h);
        return h.isEmpty() ? "-" : "*" + h;
    }

    /** h is (or holds, or is held in) a word the model wrote by itself in the stretch */
    static boolean writtenThere(String h, String fr) {
        for (String f : fr.split(" ")) if (f.length() >= 3 && (f.equals(h) || f.contains(h) || h.contains(f))) return true;
        return false;
    }

    /** two words alike enough for one to be heard as the other (a letter or two apart in a long word) */
    static boolean lookAlike(String a, String b) {
        if (a.equals(b)) return true;
        int n = Math.min(a.length(), b.length());
        return n >= 4 && lev(a, b) <= Math.max(1, n / 3);
    }

    /** a word's forms a long vowel apart (و ي ا swapped inside it, or its -ون / -ين ending swapped) */
    static java.util.List<String> closeForms(String w) {
        java.util.ArrayList<String> o = new java.util.ArrayList<>();
        if (w.length() < 3) return o;
        final String V = "\u0627\u0648\u064A";
        for (int i = 1; i < w.length(); i++) {
            char c = w.charAt(i);
            if (V.indexOf(c) < 0) continue;
            for (int k = 0; k < 3; k++) {
                char d = V.charAt(k);
                if (d != c) o.add(w.substring(0, i) + d + w.substring(i + 1));
            }
        }
        return o;
    }

    /** h is one of the words of the list L within d of word i (the same letters, or but for a long vowel or its first letter) */
    private boolean pageNear(String h, List<Given> L, int i, int d) {
        java.util.ArrayList<String> os = new java.util.ArrayList<>();
        for (int k = Math.max(0, i - d); k < Math.min(L.size(), i + d + 1); k++) if (k != i) os.add(L.get(k).sp);
        // the words given out before the phrase (the reader may have gone back over them) and those due after it
        for (int k = Math.max(0, aSaid.size() - d); k < aSaid.size(); k++) if (!aSaid.get(k).equals(L.get(i).w)) os.add(aSaid.get(k));
        if (aWords != null) for (int k = aPos; k < Math.min(aWords.length, aPos + d); k++) os.add(aSp[k]);
        String hb = h.replace("\u0627", "");
        for (String o : os) {
            if (o.equals(h) || o.replace("\u0627", "").equals(hb)) return true;
            if (o.length() >= 4 && h.length() >= 4 && o.substring(1).equals(h.substring(1))) return true;
        }
        return false;
    }

    /** h is (about) one of the words around word w of the list, or of the last words given out: a repeat, not a slip */
    private boolean nearBy(String h, int w) {
        for (int k = Math.max(0, aPos + w - 3); k < Math.min(aWords.length, aPos + w + 3); k++) {
            if (k == aPos + w) continue;
            String o = aSp[k];
            if (o.equals(h) || (o.length() >= 3 && (o.contains(h) || h.contains(o) || (Math.abs(o.length() - h.length()) <= 1 && heardAs(o, h) <= allowed(o))))) return true;
        }
        for (int k = Math.max(0, aSaid.size() - 4); k < aSaid.size(); k++) if (aSaid.get(k).contains(h) || h.contains(aSaid.get(k))) return true;
        return false;
    }

    /** what was heard in the due word's place, most heard first, at most four, joined by "|" */
    private String heardList() {
        java.util.ArrayList<java.util.Map.Entry<String, Integer>> l = new java.util.ArrayList<>(suspectH.entrySet());
        l.sort((x, y) -> y.getValue() - x.getValue());
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(5, l.size()); i++) b.append(i > 0 ? "|" : "").append(l.get(i).getKey());
        return b.toString();
    }

    /** the model's letters h for the word due: another clear word said in its place (a slip), or null */
    private String slipAs(String word, String h, int w) {
        if (h == null || h.length() < 3 || word.startsWith(h) || h.startsWith(word) || nearBy(h, w)) return null;
        // a piece of the word itself, as the model writes it (والقنت in والقانتات): the word heard badly, not a slip
        if (heardAs(h, word) <= (h.length() >= 6 ? 1 : 0)) return null;
        return h;
    }

    /** how many letters off a word may be heard and still count as heard: none for short words */
    static int allowed(String word) {
        int n = word.length();
        return n <= 3 ? 0 : n <= 7 ? 1 : 2;
    }

    /**
     * How far the model's own letters h are from the word: the word against the part of h it fits best (h may hold
     * a letter or two of the words beside it). A long alif the model left out costs nothing (the mushaf writes
     * some it does not say), and ى at the end may be heard as ا.
     */
    static int heardAs(String word, String h) {
        int m = word.length(), n = h.length();
        int[] p = new int[n + 1], c = new int[n + 1];
        for (int i = 1; i <= m; i++) {
            char a = word.charAt(i - 1);
            int del = a == '\u0627' ? 0 : 1;
            c[0] = p[0] + del;
            for (int j = 1; j <= n; j++) {
                char b = h.charAt(j - 1);
                boolean same = a == b || (i == m && (a == '\u064A' || a == '\u0627') && (b == '\u064A' || b == '\u0627'));
                // a long vowel heard as another (المفسدين for المفسدون, قال for قيل) is the reader's slip, not the
                // model's: it costs more than a word may be off
                boolean vow = !same && (a == '\u0648' || a == '\u064A') && (b == '\u0648' || b == '\u064A' || b == '\u0627');
                // a long a heard where the mushaf writes none (the model writes a long vowel the page leaves out)
                c[j] = Math.min(Math.min(p[j] + del, c[j - 1] + (b == '\u0627' ? 0 : 1)), p[j - 1] + (same ? 0 : vow ? 3 : 1));
            }
            int[] t = p; p = c; c = t;
        }
        int best = Integer.MAX_VALUE;
        for (int j = 0; j <= n; j++) best = Math.min(best, p[j]);
        return best;
    }

    /**
     * Where the new words start in a decode h: h is lined up against the words already given out (the start of
     * those is free, h covers only the last seconds; the first word of h may be cut in half by the window), and
     * the words of h after the last one given out are new.
     */
    private int newFrom(String[] h, boolean cut) {
        int m = said.size(), w = h.length;
        if (m == 0) return cut && w > 1 ? 1 : 0;
        final double CUT = 0.3;                                         // a cut first word: cheap to pass over
        double[][] d = new double[m + 1][w + 1];
        for (int i = 0; i <= m; i++) d[i][0] = 0;                       // any number of older words not in h
        for (int j = 1; j <= w; j++) d[0][j] = (j == 1 && cut ? CUT : 1) + d[0][j - 1];
        for (int i = 1; i <= m; i++) {
            for (int j = 1; j <= w; j++) {
                double s = d[i - 1][j - 1] + sub(said.get(i - 1), h[j - 1]);
                s = Math.min(s, d[i - 1][j] + 1);
                s = Math.min(s, d[i][j - 1] + (j == 1 && cut ? CUT : 1));
                d[i][j] = s;
            }
        }
        int best = 0;
        double low = d[m][0] + w * 0.45;                                 // nothing of h heard before
        for (int j = 1; j <= w; j++) {
            double c = d[m][j] + (w - j) * 0.45;
            if (c < low - 1e-9) {
                low = c;
                best = j;
            }
        }
        return best;
    }

    private static double sub(String a, String b) {
        if (a.equals(b)) return 0;
        int la = a.length(), lb = b.length();
        int[] p = new int[lb + 1], c = new int[lb + 1];
        for (int j = 0; j <= lb; j++) p[j] = j;
        for (int i = 1; i <= la; i++) {
            c[0] = i;
            for (int j = 1; j <= lb; j++) c[j] = Math.min(Math.min(c[j - 1] + 1, p[j] + 1), p[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = p;
            p = c;
            c = t;
        }
        return Math.min(1.0, 1.4 * p[lb] / Math.max(la, lb));
    }

    /** The reader stopped: give out the word still being said. */
    public void flush() throws Exception {
        if (lastVoice >= 0 && !pending.isEmpty()) decode(true);
    }
}
