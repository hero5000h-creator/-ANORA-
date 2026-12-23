package app.anora.quran;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Follow-along engine, written anew (QuranListen is the older one; both speak the same protocol to the page).
 *
 * One idea instead of many rules: the reader's audio is a walk through the words due. Every few hundred
 * milliseconds the model scores the last seconds of audio, and a single best path is found through a graph of the
 * words due in which the reader may, at a price, do what readers do: read the next word, hold a silence, pass over
 * a word (leave it out, or say something else in its place), go on from further down, or go back a few words and
 * read them again.
 * The path says where the reader is (words are given out as the path passes them) and where something went wrong
 * (a word the path passed over). A word passed over is then weighed strictly, against the audio where it should
 * have been, before it is given out as a mistake: left out ("-"), another word said ("*word"), or its close form
 * (a long vowel changed). A word said wrong is heard once more by itself before it goes out: the model can hear the
 * same stretch otherwise from one start of the audio to another.
 *
 * Costs are how far below the model's own pick a letter is at a frame (0 = the model wrote exactly that), summed.
 * Plain Java: the phone feeds it from the microphone, a test from a file.
 */
public final class QuranTrack {
    private static final int RATE = QuranAsr.RATE;
    private static final int HOP = RATE / 100;              // 10 ms energy frames
    private static final int PAUSE = 50, STOP = 90;         // quiet (10 ms frames): hear again; the phrase is over
    private static final int LONG = RATE * 28;
    private static final int STEP = RATE * 35 / 100;
    private static final int[] WARM_STEP = { RATE * 35 / 100, RATE / 2, RATE * 7 / 10, RATE };
    private static final int BL = QuranAsr.TOKEN_BLANK, SEP = QuranAsr.TOKEN_WORD;
    private static final float INF = 1e9f;

    // ---- the prices of the walk ----
    /** a frame of speech that belongs to no word due (between two words) */
    static float FILL = env("FT_FILL", 4.0f);
    /** a frame of speech inside a word that is not one of its letters (a letter the model writes and the page does not) */
    static float INS = env("FT_INS", 6.0f);
    /** a letter of the word the model did not write (a long a costs next to nothing: the model often leaves it out) */
    static float DEL = env("FT_DEL", 5.0f), DEL_ALIF = 0.4f, DEL_HAMZA = 1.5f;
    /** passing over a word: this, and this much per letter of it */
    static float MISS = env("FT_MISS", 5.0f), MISS_L = env("FT_MISSL", 1.0f);
    /** going back to read again from up to BACK_N words before */
    static float BACK = env("FT_BACK", 4.0f);
    /** going on from several words further down: this, and this much per word passed over */
    static float JUMP = env("FT_JUMP", 22.0f), JUMP_W = env("FT_JUMPW", 1.5f);
    static float JUMP_BACK = env("FT_JUMPB", 8.0f);
    static int BACK_N = (int) env("FT_BACKN", 6), AHEAD = 12;
    /** a word passed whole at up to this cost per letter is given out as said; above it, as not heard clearly */
    static float OK = env("FT_OK", 1.6f), STRONG = env("FT_STRONG", 0.5f), WROTE = env("FT_WROTE", 0.7f);

    // ---- the strict weighing of a word passed over or said wrong ----
    static float OMIT_LR = env("FT_OMIT_LR", 3.0f), OMIT_NB = 2.2f;
    static float OMIT_SURE = env("FT_OMIT_SURE", 8.0f);
    static int OMIT_VO = 3, OMIT_SPAN = 45, SUB_VO = 4;
    static int OMIT_MIN = (int) env("FT_OMIT_MIN", 2);
    static float OMIT_TINY = env("FT_OMIT_TINY", 8.0f);
    static float SUB_STRONG = env("FT_SUB", 15.0f), SUB_FIT = 1.0f;
    static float WITNESS = env("FT_WIT", 4.0f), WIT_FIT = 0.5f;
    static float CLOSE = env("FT_CLOSE", 12.0f), CLOSE_UN = 30.0f, CLOSE_HELD = 15.0f, CLOSE_LAST = 4.0f;

    private static float env(String k, float d) {
        try { String v = System.getenv(k); return v == null ? d : Float.parseFloat(v); } catch (Throwable e) { return d; }
    }

    private final QuranAsr asr;
    /** what a streaming model of sounds heard (then there is no asr): the same walk, over its rows of scores */
    private final Sounds snd;
    private final QuranListen.Out out;
    /** a long a left out: the letters' model often leaves one out, a model of sounds hardly ever */
    private final float alifOut;
    private final float[] longRing = new float[LONG];
    private final float[] buf = new float[LONG];
    private long hard = 0;                                    // nothing before this sample is heard at all (a new start)
    private long total = 0, since = 0, lastVoice = -1, phraseFrom = -1;
    private volatile long lastDecode = 0;
    private volatile int step = STEP;
    private int quiet = 0, hopN = 0;
    /* Two clocks. `fed` is the microphone's: every sample that came in. `total` is the look's: the audio as far as
       the look now running hears it. With no worker (replays, the self-test) the two are one. With a worker
       (async(): the phone) a look takes its time on its own thread while the microphone's thread goes on counting
       voice and moving the provisional cursor, so the page does not stand still for as long as a look takes. */
    private volatile long fed = 0;
    private double floor = 0.003;
    private final float[] hop = new float[HOP];
    private final boolean[] loudAt = new boolean[LONG / HOP];   // each 10 ms of the last seconds: voice or quiet
    public long decodeMs = 0;
    public static boolean DEBUG = false;
    public static long SIM_MS = -1;
    public static long SLOW_MS = 0;
    public volatile int warm = 0;
    public int aligned = 0, suspects = 0, slips = 0, unsure = 0, judged = 0, cleared = 0, byExpect = 0;

    /** a word due */
    private static final class W {
        String w, sp;
        int[] tok;
        boolean judged;
        boolean unclear;
        String raw;                                           // as the page writes it, harakat too
        int[] full;                                           // the same in the model's own tokens
        String subH;
        int subTick = -9;
        int okTick = -9;                                      // the last look in which the walk read it whole and well
        boolean pre;                                          // "look at this word again" went out for it (a doubt not yet sure)
        String note;                                          // a vowel heard nearly as another: not sure enough for a mistake
        long s = -1, e = -1;                                  // where it was last read (samples)
        String ph;                                            // how it must sound (phonetic script), or null
        Sounds.Said said;                                     // the same as sounds (only over a model of sounds)
        boolean ayahEnd;                                      // the last word of its ayah (read as a stop)
    }

    private final List<W> E = new ArrayList<>();
    private int nEmit = 0;                                    // words of E given out
    private int p0 = 0;                                       // the walk starts before this word ...
    private long anchor = 0;                                  // ... at this sample
    private long lastProgress = 0, freeFrom = 0;
    private volatile Object[] expectNew = null;
    private volatile boolean resetAsked = false;

    public QuranTrack(QuranAsr asr, QuranListen.Out out) {
        this.asr = asr;
        this.snd = null;
        this.alifOut = DEL_ALIF;
        this.out = out;
    }

    /** An engine over what a streaming model hears by itself: its rows come in beside the audio fed here, counted from
     *  the same first sample. */
    public QuranTrack(Sounds snd, QuranListen.Out out) {
        this.asr = null;
        this.snd = snd;
        this.alifOut = 2.5f;
        this.out = out;
    }

    public void reset() {
        resetAsked = true;
    }

    public void expect(String[] words) {
        expect(words, false);
    }

    /** The words due next on the page, from the next one due. back: the page went back (a word said wrong). */
    public void expect(String[] words, boolean back) {
        expect(words, null, back);
    }

    /** sounds: how each word must sound, in the Quran phonetic script (the last word of an ayah ends in "."; "" or
     *  a null list: not known), for the harakat judge beside this engine. */
    public void expect(String[] words, String[] sounds, boolean back) {
        expectNew = new Object[] { words == null ? new String[0] : words.clone(), back, sounds };
    }

    // ---- the harakat judge that listens beside this engine (Muaalem), when there is one ----

    public interface Judge {
        void ask(Muaalem.Ask a);
    }

    /** null: the harakat are weighed here, with this engine's own model (vowel) */
    public volatile Judge judge;
    private static final class Asked {
        final W w;
        final int id;
        final String ph;

        Asked(W w, int id, String ph) { this.w = w; this.id = id; this.ph = ph; }
    }
    private final List<Asked> asked = new ArrayList<>();
    private final java.util.concurrent.ConcurrentLinkedQueue<Object[]> wrong = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private int askNo = 0;

    /** The judge's answer (any thread): the symbol at pos of the word asked about was said as another vowel (sure), or
     *  nearly so (a quiet note on the word). */
    public void wrongVowel(int id, int pos, char said, boolean sure) {
        wrong.add(new Object[] { id, pos, said, sure });
    }

    /** Asks the judge about word i, read at e (null: not a word it can judge). */
    private boolean ask(int i) {
        Judge j = judge;
        W w = E.get(i);
        if (j == null || w.ph == null || w.s < 0 || w.e <= w.s) return false;
        if (w.ayahEnd) return true;                           // (read as a stop or read on: both are right)
        // the words read just before it, one after the other, as far as five seconds back
        int a = i;
        while (a > 0 && i - a < 12) {
            W p = E.get(a - 1), q = E.get(a);
            if (p.ph == null || p.unclear || p.s < 0 || p.s >= q.s || q.s - p.e > RATE * 2 || p.s < w.e - RATE * 5) break;
            a--;
        }
        int b = i + 1;
        while (b < E.size() && b <= i + 3 && E.get(b).ph != null) b++;
        Muaalem.Ask k = new Muaalem.Ask();
        k.id = ++askNo;
        k.k = i - a;
        k.ph = new String[b - a];
        for (int x = a; x < b; x++) k.ph[x - a] = E.get(x).ph;
        k.from = E.get(a).s;
        k.end = w.e;
        asked.add(new Asked(w, k.id, w.ph));
        if (asked.size() > 24) asked.remove(0);
        j.ask(k);
        return true;
    }

    /** What the judge found goes out as a mistake on its word, if the page still follows the same list of words. */
    private void answers() {
        for (Object[] o; (o = wrong.poll()) != null; ) {
            Asked a = null;
            for (Asked x : asked) if (x.id == (Integer) o[0]) a = x;
            int i = a == null ? -1 : E.indexOf(a.w);
            if (i < 0 || i >= nEmit) continue;
            boolean sure = (Boolean) o[3];
            if (sure) slips++; else notes++;
            String h = Muaalem.heard(a.w.raw, a.ph, (Integer) o[1], (Character) o[2]);
            if (DEBUG) System.out.println("      VERDICT (harakat) " + a.w.w + " " + h);
            out.heard((sure ? "=^" : "=&") + (nEmit - 1 - i) + ":" + a.w.w + ":~" + h, true);
        }
    }

    private void doReset() {
        since = total;
        hard = total;
        anchor = total;
        freeFrom = total;
        lastProgress = total;
        E.clear();
        asked.clear();
        nEmit = 0;
        p0 = 0;
        lastEnd = -1; saidN = 0; pace = 0;
        pvS = null;
    }

    // ------------------------------------------------------------------ the look on its own thread

    private volatile Thread work;
    private final Object q = new Object();
    private boolean qTick, qPause, qStop, qReset, qWrong;
    private long qAt, qResetAt, qPhFrom = -1, qPhTo;
    private volatile boolean busy;
    private volatile Throwable failed;

    /** Looks run on a thread of their own from now on (the phone). close() ends it. */
    public void async() {
        if (work != null) return;
        Thread t = new Thread(this::loop, "anora-look");
        t.setDaemon(true);
        work = t;
        t.start();
    }

    public void close() {
        Thread t = work;
        work = null;
        if (t != null) t.interrupt();
    }

    private void loop() {
        Thread me = Thread.currentThread();
        while (work == me) {
            boolean t, p, s, r;
            long at, ra, pf, pt;
            synchronized (q) {
                while (!qTick && !qReset && !qWrong) {
                    busy = false;
                    try { q.wait(); } catch (InterruptedException e) { return; }
                }
                t = qTick; p = qPause; s = qStop; r = qReset; at = qAt; ra = qResetAt; pf = qPhFrom; pt = qPhTo;
                qTick = qPause = qStop = qReset = qWrong = false;
                qPhFrom = -1;
            }
            try {
                if (r) { total = ra; doReset(); }
                if (!wrong.isEmpty()) answers();
                if (t && !(r && at < ra)) {
                    total = at;
                    tick(p, s);
                    if (pf >= 0) phraseOut(pf, pt);
                }
            } catch (Throwable e) {
                failed = e;
                return;
            }
        }
    }

    /** A look is due: here and now with no worker; else the worker takes it (one waits at most, the latest). */
    private void look(boolean pause, boolean stop, long phFrom, long phTo) throws Exception {
        if (work == null) {
            tick(pause, stop);
            if (phFrom >= 0) phraseOut(phFrom, phTo);
            return;
        }
        synchronized (q) {
            qTick = true; qPause |= pause; qStop |= stop; qAt = fed;
            if (phFrom >= 0) { qPhFrom = phFrom; qPhTo = phTo; }
            busy = true;
            q.notify();
        }
    }

    private void phraseOut(long from, long to) {
        int n = (int) (to - from);
        if (n <= RATE / 2 || n > buf.length) return;
        for (int i = 0; i < n; i++) buf[i] = longRing[(int) ((from + i) % LONG)];
        out.phrase(buf, n);
    }

    private void takeExpect() {
        Object[] x = expectNew;
        if (x == null) return;
        expectNew = null;
        String[] words = (String[]) x[0];
        boolean back = (Boolean) x[1];
        String[] sounds = (String[]) x[2];
        int at = -1;
        List<W> N = new ArrayList<>();
        for (String s : words) {
            at++;
            String m = QuranListen.mk(s);
            if (m.isEmpty()) continue;
            W w = new W();
            w.w = m;
            w.sp = QuranListen.said(s);
            w.raw = s;
            w.tok = QuranListen.toks(w.sp);
            if (w.tok.length == 0) continue;
            String ph = sounds != null && at < sounds.length ? sounds[at] : null;
            if (ph != null && ph.endsWith(".")) { w.ayahEnd = true; ph = ph.substring(0, ph.length() - 1); }
            if (ph != null && !ph.isEmpty()) w.ph = ph;
            sounds(w);
            N.add(w);
        }
        if (!back && !E.isEmpty() && !N.isEmpty()) {
            // the same list, further on: the page's list starts at a word already given out, or the next one
            for (int k = nEmit; k >= Math.max(0, nEmit - 8); k--) {
                int m = 0;
                while (m < 3 && k + m < E.size() && m < N.size() && E.get(k + m).w.equals(N.get(m).w)) m++;
                if (m == Math.min(3, Math.min(N.size(), E.size() - k)) && m > 0) {
                    // (how the words sound may come after the words: the page reads its table when following starts)
                    for (int i = 0; i < N.size() && k + i < E.size(); i++) {
                        W o = E.get(k + i), q = N.get(i);
                        if (o.ph == null && q.ph != null && o.w.equals(q.w)) { o.ph = q.ph; o.ayahEnd = q.ayahEnd; sounds(o); }
                    }
                    for (int i = E.size() - k; i < N.size(); i++) E.add(N.get(i));
                    trim();
                    return;
                }
            }
        }
        // the page went back for a word said wrong: where in the new list the reader had got to (a reader who does
        // not go back says that word next)
        cont = -1;
        if (back && farRead >= 0 && !N.isEmpty()) {
            for (int o = Math.min(nEmit, E.size() - 1); o >= Math.max(0, nEmit - 16) && cont < 0; o--) {
                int m = 0;
                while (m < 3 && o + m < E.size() && m < N.size() && E.get(o + m).w.equals(N.get(m).w)) m++;
                if (m == Math.min(3, Math.min(N.size(), E.size() - o)) && m > 0 && farRead + 1 - o > 0 && farRead + 1 - o < Math.min(N.size(), 14)) cont = farRead + 1 - o;
            }
        }
        // (a slow phone hears a word a second after it was said: what the reader said after the last word read,
        // before the page went back, is theirs too, and is lined up with the word they had got to)
        long saidTo = back && cont >= 0 && farAt >= Math.max(hard, total - RATE * 5) && farAt <= total ? farAt : total;
        if (DEBUG && back) System.out.printf("   BACK cont %d farRead %d nEmit %d saidTo -%.2f s%n", cont, farRead, nEmit, (total - saidTo) / (double) RATE);
        farRead = -1;
        farAt = -1;
        E.clear();
        E.addAll(N);
        nEmit = 0;
        p0 = 0;
        // (the page went back: only what is said from now on is lined up; else the last moments count too)
        anchor = back ? saidTo : Math.max(since, Math.min(anchor, total));
        if (back) since = saidTo;
        backList = back;
        if (back) { lastEnd = -1; saidN = 0; pvS = null; }
        if (!back && anchor < total - RATE * 3) anchor = Math.max(since, total - RATE * 3);
        lastProgress = total;
    }

    /** over a model of sounds a word is the letters that are said of it, not those the page writes */
    private void sounds(W w) {
        if (snd == null || w.ph == null) return;
        Sounds.Said s = Sounds.said(w.ph);
        int[] t = Sounds.letters(s, w.raw);
        if (t.length == 0) return;
        w.said = s;
        w.tok = t;
        w.sp = Sounds.text(t);
    }

    /** words long passed are dropped from the list */
    private void trim() {
        int cut = Math.min(p0, nEmit) - 6;
        if (cut < 20) return;
        for (int i = 0; i < cut; i++) E.remove(0);
        p0 -= cut;
        nEmit -= cut;
        farRead -= cut;
    }

    public void feed(float[] x, int len) throws Exception {
        if (failed != null) throw new Exception(failed);
        if (resetAsked) {
            resetAsked = false;
            phraseFrom = -1;
            lastVoice = -1;
            quiet = 0;
            if (work == null) { total = fed; doReset(); }
            else synchronized (q) { qReset = true; qResetAt = fed; qTick = qPause = qStop = false; qPhFrom = -1; busy = true; q.notify(); }
        }
        final boolean own = work == null;
        long f = fed;
        // (the judge's answers are given out by whoever owns the list of words: the look's thread, where there is one)
        if (!wrong.isEmpty()) {
            if (own) answers();
            else synchronized (q) { qWrong = true; q.notify(); }
        }
        for (int i = 0; i < len; i++) {
            longRing[(int) (f % LONG)] = x[i];
            fed = ++f;
            if (own) total = f;
            hop[hopN++] = x[i];
            if (hopN == HOP) {
                frame();
                hopN = 0;
            }
        }
    }

    public void flush() throws Exception {
        if (lastVoice >= 0) look(true, true, -1, 0);
    }

    private void frame() throws Exception {
        final long now = fed;
        double e = 0;
        for (float v : hop) e += v * v;
        double rms = Math.sqrt(e / HOP);
        floor = rms < floor ? floor * 0.9 + rms * 0.1 : floor * 0.998 + rms * 0.002;
        boolean loud = rms > Math.max(floor * 2.5, 0.003);
        loudAt[(int) (((now - 1) / HOP) % loudAt.length)] = loud;
        if (loud) {
            if (phraseFrom < 0) phraseFrom = Math.max(0, now - RATE * 3 / 10);
            quiet = 0;
            lastVoice = now;
        } else quiet++;
        ahead(loud);
        if (snd != null) { listened(now); return; }
        if ((quiet == PAUSE || quiet == STOP) && lastVoice >= 0) {
            long from = -1, to = 0;
            if (quiet == STOP && phraseFrom >= 0) {
                from = Math.max(phraseFrom, Math.max(0, now - LONG));
                to = Math.min(now, lastVoice + RATE * 3 / 10);
                phraseFrom = -1;
            }
            look(true, quiet == STOP, from, to);
            return;
        }
        if (lastVoice >= 0 && quiet < PAUSE && !busy && now - lastDecode >= Math.max(step, WARM_STEP[Math.max(0, Math.min(3, warm))])) look(false, false, -1, 0);
    }

    private long seen = 0;
    private int rest = 0;                                     // the quiet already looked at: 1 a pause, 2 the end of the phrase

    /** Over a streaming model: a look whenever it has written more (less often on a phone that is getting hot), and at a
     *  pause once it has heard as far as that. */
    private void listened(long now) throws Exception {
        if (lastVoice < 0) return;
        if (quiet == 0) rest = 0;
        long end = snd.end();
        // (a phone that cannot keep up: not waited for longer than this)
        boolean in = end >= lastVoice + RATE / 5 || quiet >= STOP * 3;
        int r = !in ? 0 : quiet >= STOP ? 2 : quiet >= PAUSE ? 1 : 0;
        if (r > rest) {
            rest = r;
            seen = end;
            look(true, r == 2, -1, 0);
        } else if (rest == 0 && end > seen && !busy && now - lastDecode >= (warm > 0 ? WARM_STEP[Math.min(3, warm)] : RATE / 10)) {
            seen = end;
            look(false, false, -1, 0);
        }
    }

    // ------------------------------------------------------------------ the word being said now

    /* Between two looks the page would stand still for as long as a look takes. The reader's own pace (letters per
       second of voice, from the last words read) says how far they have probably got since the last word given out:
       ">n" lights the next n words in a lighter tier, never as said. It is held on a short leash, stands still on
       quiet, and every look puts it right. */
    private static final int PV_LEASH = (int) envF("FT_PV_LEASH", 1);
    private static final float PV_IN = envF("FT_PV_IN", 0.3f);  // this far into a word (of its letters) it lights
    private static final float PV_CAP = envF("FT_PV_CAP", 2f);
    private static final int PV_TAIL = (int) envF("FT_PV_TAIL", 30);   // voice after a word's last letter that is still that word (10 ms)
    private static final boolean PV_ON = envF("FT_PV", 1) > 0;
    /** What the microphone's thread needs to know of the last look, whole and never changed once given. */
    private static final class Pv {
        int[] len;                                            // letters of the next words due
        double pace;                                          // letters per 10 ms of voice; 0: not known yet
        long lastEnd, progressAt;                             // where the last word given out ended; when one last went out
        boolean hold;
    }
    private volatile Pv pvS;
    private Pv pvSeen;
    private int pv = 0, pvSent = 0, pvLoud = 0;
    private boolean pvForce;
    private double pace = 0;
    private long busyTo = 0;                                  // (replays) the look that began before this is still running

    private void ahead(boolean loud) {
        if (!PV_ON) return;
        final long now = fed;
        Pv s = pvS;
        if (s != pvSeen) {
            // a look ended: the page has moved, so the count starts again from the new last word
            pvSeen = s;
            pv = 0;
            pvForce = true;
            pvLoud = s == null || s.hold ? 0 : voice(s.lastEnd, now);
        } else if (loud) pvLoud++;
        int n = 0;
        if (s != null && !s.hold && s.pace > 0 && now - s.progressAt <= RATE * 3 && quiet < PAUSE) {
            double said = Math.max(0, pvLoud - PV_TAIL) * s.pace, cum = 0;
            while (n < s.len.length) {
                int len = s.len[n];
                if (said < cum + Math.min(PV_CAP, len * PV_IN)) break;
                cum += len;
                n++;
            }
            if (n < pv) n = pv;                               // it does not step back between two looks
        }
        pv = n;
        if (now < busyTo) return;
        if (pvForce ? pv > 0 || pvSent > 0 : pv != pvSent) { pvSent = pv; out.heard("=>" + pv, false); }
        pvForce = false;
    }

    private final long[][] said = new long[8][3];             // the last words read well: letters, from, to
    private int saidN = 0;
    private long lastEnd = -1;                                // where the last word given out ended; -1: not known

    /** After a look: the pace from the last words read, and the voice since the last word given out. */
    private void paceNow(int before, boolean marked) {
        if (!PV_ON) return;
        for (int k = before; k < nEmit; k++) {
            W w = E.get(k);
            lastEnd = w.e;
            if (w.s < 0 || w.e < 0 || w.unclear) continue;
            long[] r = said[saidN++ % said.length];
            r[0] = w.w.length(); r[1] = w.s; r[2] = w.e;
        }
        if (marked) lastEnd = -1;
        int n = Math.min(saidN, said.length), letters = 0;
        long s = Long.MAX_VALUE, e = -1;
        for (int i = 0; i < n; i++) { letters += said[i][0]; s = Math.min(s, said[i][1]); e = Math.max(e, said[i][2]); }
        if (nEmit > before && n >= 3 && e - s > RATE / 2 && e - s < RATE * 20 && total - s < LONG - RATE) {
            int v = voice(s, e);
            if (v >= 30) { double p = letters / (double) v; pace = pace > 0 ? pace * 0.5 + p * 0.5 : p; }
        }
        Pv p = new Pv();
        p.hold = lastEnd < 0 || total - lastEnd > LONG - RATE * 2 || nEmit >= E.size();
        p.len = new int[p.hold ? 0 : Math.min(PV_LEASH, E.size() - nEmit)];
        for (int i = 0; i < p.len.length; i++) p.len[i] = E.get(nEmit + i).w.length();
        p.pace = pace;
        p.lastEnd = lastEnd;
        p.progressAt = lastProgress;
        pvS = p;
    }

    private int voice(long a, long b) {
        int v = 0;
        for (long f = Math.max(0, a / HOP); f * HOP < b; f++) if (loudAt[(int) (f % loudAt.length)]) v++;
        return v;
    }

    // ------------------------------------------------------------------ one look at the audio

    private Sounds.Look heard;                                // (over a streaming model) what this look reads
    private float[][] C;                                      // cost of each token at each frame
    private float[] cb;                                       // cost of silence at each frame
    private boolean[] nb;                                     // the model wrote a letter at this frame
    private int T;
    private double hopS;                                      // samples per frame
    private long from;

    private static final int CTX = RATE * 3 / 2, MAXW = RATE * 14, KEEP = RATE * 6;

    private void tick(boolean pause, boolean stop) throws Exception {
        lastDecode = total;
        if (SIM_MS >= 0) busyTo = total + SIM_MS * RATE / 1000;
        takeExpect();
        if (E.isEmpty()) { free(pause); return; }
        if (anchor < since) anchor = since;
        if (total - anchor > MAXW - CTX) {
            // the reader has been somewhere else for long: the walk starts again from the last seconds
            anchor = total - RATE * 8;
            p0 = Math.max(p0, Math.max(0, nEmit - 2));
        }
        // (what was said before the words due is still heard, as far as it goes: a hearing that starts in the middle of
        // a phrase blurs the words after the cut)
        from = Math.max(hard, Math.max(anchor - CTX, total - MAXW));
        from = Math.max(from, total - LONG);
        // (a long quiet at the head of what is heard blurs the model's hearing of the words after it: it is cut)
        long fl = from / HOP;
        while (fl * HOP < total && !loudAt[(int) (fl % loudAt.length)]) fl++;
        if (fl * HOP - from > RATE * 6 / 10) from = fl * HOP - RATE * 4 / 10;
        // (nothing given out for three seconds: every other look hears the last four seconds alone. What is heard from
        // a cut in the middle of a held sound can be blurred all along, and the reader may be far from there by now)
        stuck = total - lastProgress > RATE * 3;
        alt = snd == null && stuck && total - from > RATE * 5 && (tickNo & 1) == 1;
        if (alt) from = total - RATE * 4;
        int n = (int) (total - from);
        if (n < RATE / 4) return;
        long t0 = System.nanoTime();
        float[][] lp;
        if (snd != null) {
            heard = snd.look(from, total);
            if (heard == null) return;
            from = heard.from;
            n = heard.main.length * Sounds.FRAME;
            lp = Sounds.letters(heard.main);
        } else {
            for (int i = 0; i < n; i++) buf[i] = longRing[(int) ((from + i) % LONG)];
            lp = asr.scores(buf, n);
            F63 = asr.fc ? asr.full63 : null;
        }
        if (SLOW_MS > 0 && work != null) Thread.sleep(SLOW_MS);    // (replays: a look as slow as on a weak phone)
        decodeMs = (System.nanoTime() - t0) / 1_000_000;
        step = (int) Math.max(STEP, Math.min(RATE * 12 / 10, (SIM_MS >= 0 ? SIM_MS : decodeMs) * RATE / 1000 * 3 / 2));
        if (lp == null || lp.length < 3) return;
        costs(lp, n);
        LPdbg = lp;
        aligned++;
        int fa = Math.max(0, Math.min(T - 1, (int) Math.round((anchor - from) / hopS)));
        faNow = fa;
        // (nothing given out for three seconds: the reader may have gone on from further down, so further is looked)
        int k1 = Math.min(E.size(), Math.max(nEmit, p0) + (total - lastProgress > RATE * 3 ? AHEAD * 2 : AHEAD));
        if (k1 <= p0) return;
        quietEnd = pause;
        easyStart = backList && nEmit == 0;
        // (the few words before the first are in the walk too, to be reached only by going back)
        int a0 = Math.max(0, p0 - BACK_N);
        List<Ev> path = walk(fa, a0, k1, p0 - a0);
        if (DEBUG) System.out.printf("  tick %.2f%s win %.2f- anchor %.2f p0 %d nEmit %d: %s%n", total / (double) RATE, stop ? " STOP" : pause ? " P" : "", from / (double) RATE,
            anchor / (double) RATE, p0, nEmit, show(path));
        boolean went = give(path, pause, stop, lp);
        if (!went) lost(lp, pause, path);
    }

    private void costs(float[][] lp, int n) {
        T = lp.length;
        hopS = n / (double) T;
        int V = lp[0].length;
        if (C == null || C.length < T || C[0].length != V) C = new float[Math.max(T, 400)][V];
        if (cb == null || cb.length < T) { cb = new float[Math.max(T, 400)]; nb = new boolean[Math.max(T, 400)]; }
        for (int t = 0; t < T; t++) {
            float[] p = lp[t];
            int best = 0;
            for (int k = 1; k < V; k++) if (p[k] > p[best]) best = k;
            float m = p[best];
            float[] c = C[t];
            for (int k = 0; k < V; k++) c[k] = m - p[k];
            cb[t] = Math.min(c[BL], SEP < V ? c[SEP] : INF);
            nb[t] = best != BL && best != SEP;
        }
    }

    /** an event of the walk, in time order: a word read (wholly or not), or a word passed over */
    private static final class Ev {
        int k;                                                // word (index in E)
        boolean miss, whole;
        int t0, t1;                                           // first and last frame in its letters (miss: the frame)
        float cost;
        int dels;
        float[] mc;                                           // each letter's best cost over its frames (INF: never there)
    }

    private String show(List<Ev> p) {
        StringBuilder b = new StringBuilder();
        for (Ev e : p) {
            if (e.miss) b.append(" (").append(E.get(e.k).w).append(")");
            else b.append(' ').append(E.get(e.k).w).append(String.format("[%d-%d %.1f%s%s]", e.t0, e.t1, e.cost, e.dels > 0 ? " d" + e.dels : "", e.whole ? "" : " ..."));
        }
        return b.toString();
    }

    // state numbering for words a..b-1: word k letters at base[k] + 2j, the silence inside after letter j at
    // base[k] + 2j + 1, the gap after word k at gap0 + (k - a) + 1 (gap0: before the first word)
    private int[] base;
    private float[][] D;
    private int[][] P;

    private float del(int tok) {
        return Sounds.loose(tok) ? DEL_ALIF : tok == QuranAsr.token('\u0627') ? alifOut : tok == QuranAsr.token('\u0621') ? DEL_HAMZA : DEL;
    }

    private static boolean runs(int last, int first) {
        return last == first || last == Sounds.TAN;
    }

    /** The best walk over frames [fa, T) through words [a, b) of E, starting in the gap before word a. */
    private boolean quietEnd;
    /** the page has just gone back for a word said wrong: the reader may well have read on from further down */
    private boolean easyStart;
    private float[][] LPdbg;

    private List<Ev> walk(int fa, int a, int b, int start) {
        int K = b - a;
        if (base == null || base.length < K + 1) base = new int[K + 8];
        int S = 0;
        for (int k = 0; k < K; k++) { base[k] = S; S += 2 * E.get(a + k).tok.length; }
        int gap0 = S;
        S += K + 1;
        int F = T - fa;
        if (D == null || D.length < F || D[0].length < S) { D = new float[Math.max(F, 400)][Math.max(S, 1200)]; P = new int[Math.max(F, 400)][Math.max(S, 1200)]; }
        float[] prev = new float[S], cur;
        Arrays.fill(prev, INF);
        prev[gap0 + start] = 0;
        for (int f = 0; f < F; f++) {
            int t = fa + f;
            cur = D[f];
            int[] bp = P[f];
            float[] c = C[t];
            float gapC = Math.min(cb[t], FILL), inC = Math.min(cb[t], INS);
            // the gap before the first word
            cur[gap0] = prev[gap0] + gapC;
            bp[gap0] = gap0;
            for (int k = 0; k < K; k++) {
                int[] tok = E.get(a + k).tok;
                int L = tok.length, B = base[k];
                // entering the word: from the gap before it, from the last letter of the word before it, or from a
                // gap after it or after one of the next few (the reader goes back)
                float ent = prev[gap0 + k];
                int entS = gap0 + k;
                for (int i = k; i < Math.min(K, k + BACK_N + 1); i++) {
                    float v = prev[gap0 + i + 1] + BACK;
                    if (v < ent) { ent = v; entS = gap0 + i + 1; }
                }
                float run = INF;
                int runS = 0;
                if (k > 0) {
                    int[] pt = E.get(a + k - 1).tok;
                    int ps = base[k - 1] + 2 * (pt.length - 1);
                    // (a model of sounds hears the letter that ends one word and begins the next once: مِن نِّعمة)
                    if (snd != null && L > 1 && runs(pt[pt.length - 1], tok[0])) {
                        if (prev[ps] < prev[gap0 + k]) { run = prev[ps]; runS = ps; } else { run = prev[gap0 + k]; runS = gap0 + k; }
                        run += DEL_ALIF;
                    }
                    if (pt[pt.length - 1] != tok[0] && prev[ps] < ent) { ent = prev[ps]; entS = ps; }
                }
                for (int j = 0; j < L; j++) {
                    int s = B + 2 * j;
                    float best = prev[s];
                    int from = s;
                    if (j == 0) {
                        if (ent < best) { best = ent; from = entS; }
                    } else {
                        if (prev[s - 1] < best) { best = prev[s - 1]; from = s - 1; }
                        if (tok[j - 1] != tok[j] && prev[s - 2] < best) { best = prev[s - 2]; from = s - 2; }
                        // the letter before it left out
                        float d = del(tok[j - 1]);
                        if (j == 1) {
                            if (ent + d < best) { best = ent + d; from = -(entS + 2); }
                            if (run < best) { best = run; from = -(runS + 2); }
                        } else {
                            if (prev[s - 3] + d < best) { best = prev[s - 3] + d; from = -(s - 3 + 2); }
                            if (tok[j - 2] != tok[j] && prev[s - 4] + d < best) { best = prev[s - 4] + d; from = -(s - 4 + 2); }
                        }
                    }
                    cur[s] = best + c[tok[j]];
                    bp[s] = from;
                    if (j < L - 1) {
                        // the silence (or a letter not of the word) after this letter
                        int q = s + 1;
                        if (prev[q] <= prev[s]) { cur[q] = prev[q] + inC; bp[q] = q; } else { cur[q] = prev[s] + inC; bp[q] = s; }
                    }
                }
                // the gap after the word: stayed in, came from its last letter (or the one before it, the last left
                // out), or the word was passed over (from the gap before it, at this very frame)
                cur[B + 2 * L - 1] = INF;                           // (no state there: after the last letter comes the gap)
                bp[B + 2 * L - 1] = gap0;
                int g = gap0 + k + 1, last = B + 2 * (L - 1);
                float best = prev[g];
                int from = g;
                if (prev[last] < best) { best = prev[last]; from = last; }
                if (L >= 2) {
                    float d = del(tok[L - 1]);
                    if (prev[last - 2] + d < best) { best = prev[last - 2] + d; from = -(last - 2 + 2); }
                    if (prev[last - 1] + d < best) { best = prev[last - 1] + d; from = -(last - 1 + 2); }
                }
                best += gapC;
                float ms = cur[gap0 + k] + MISS + MISS_L * L;
                if (ms < best) { best = ms; from = Integer.MIN_VALUE + (gap0 + k); }
                // several words passed over at once (the reader went on from further down)
                for (int q = 0; q < k; q++) {
                    float v = cur[gap0 + q] + (q == start && easyStart ? JUMP_BACK : JUMP) + JUMP_W * (k + 1 - q);
                    if (v < best) { best = v; from = Integer.MIN_VALUE + (gap0 + q); }
                }
                cur[g] = best;
                bp[g] = from;
            }
            prev = cur;
        }
        // the end: wherever the walk is cheapest (the reader is in the middle of something)
        // (after half a second of quiet the reader is not in the middle of a word: one left unfinished pays for
        // the letters not said)
        int s = gap0;
        float[] lastD = D[F - 1];
        float bestEnd = lastD[gap0], endPay = 0;
        int endDels = 0;
        for (int k = 0; k < K; k++) {
            int[] tok = E.get(a + k).tok;
            for (int x = base[k]; x < base[k] + 2 * tok.length - 1; x++) {
                float pay = 0;
                int nd = 0;
                if (quietEnd) for (int j = (x - base[k]) / 2 + 1; j < tok.length; j++) { pay += del(tok[j]); nd++; }
                if (lastD[x] + pay < bestEnd) { bestEnd = lastD[x] + pay; s = x; endPay = pay; endDels = nd; }
            }
        }
        for (int i = gap0; i < S; i++) if (lastD[i] < bestEnd) { bestEnd = lastD[i]; s = i; endPay = 0; endDels = 0; }
        if (DEBUG) System.out.printf("   end %.1f gap0 %.1f F %d K %d wrote %s%n", bestEnd, lastD[gap0], F, K, QuranAsr.greedy(LPdbg, fa, T));
        // back along the walk
        int[] st = new int[F];
        List<int[]> missAt = new ArrayList<>();                 // {frame, word}
        List<int[]> delAt = new ArrayList<>();                  // {frame, state entered}
        for (int f = F - 1; f >= 0; f--) {
            // (words passed over at this frame: the gap was reached from the gap before, at the same frame)
            while (P[f][s] <= Integer.MIN_VALUE + S) {
                int g = P[f][s] - Integer.MIN_VALUE;
                for (int q = s - gap0 - 1; q >= g - gap0; q--) missAt.add(new int[] { f, q });
                s = g;
            }
            st[f] = s;
            int p = P[f][s];
            if (p < 0) { delAt.add(new int[] { f, s }); p = -p - 2; }
            s = p;
        }
        // the first frame's own way in may hold words passed over before any audio (never: the start gap is free)
        java.util.Collections.reverse(missAt);
        List<Ev> out = new ArrayList<>();
        int mi = 0;
        Ev cur2 = null;
        for (int f = 0; f < F; f++) {
            while (mi < missAt.size() && missAt.get(mi)[0] == f) {
                Ev m = new Ev();
                m.miss = true;
                m.k = a + missAt.get(mi)[1];
                m.t0 = m.t1 = fa + f;
                if (cur2 != null) { out.add(cur2); cur2 = null; }
                out.add(m);
                mi++;
            }
            int x = st[f];
            if (x >= gap0) { if (cur2 != null) { out.add(cur2); cur2 = null; } continue; }
            int k = 0;
            while (k + 1 < K && base[k + 1] <= x) k++;
            int j = (x - base[k]) / 2;
            boolean letter = (x - base[k]) % 2 == 0;
            int L = E.get(a + k).tok.length;
            // a new reading of a word: another word, or the same word entered again at its first letter from a gap
            boolean fresh = cur2 == null || cur2.k != a + k || (letter && j == 0 && f > 0 && st[f - 1] >= gap0);
            if (fresh) {
                if (cur2 != null) out.add(cur2);
                cur2 = new Ev();
                cur2.k = a + k;
                cur2.t0 = fa + f;
                cur2.cost = 0;
                cur2.mc = new float[L];
                Arrays.fill(cur2.mc, INF);
            }
            float before = f == 0 ? 0 : D[f - 1][st[f - 1]];
            cur2.cost += D[f][x] - before;
            if (letter) {
                cur2.t1 = fa + f;
                if (j == L - 1) cur2.whole = true;
                cur2.mc[j] = Math.min(cur2.mc[j], C[fa + f][E.get(a + k).tok[j]]);
            }
        }
        if (cur2 != null) {
            out.add(cur2);
            if (endDels > 0 || (quietEnd && !cur2.whole && endPay == 0)) { cur2.whole = true; cur2.cost += endPay; cur2.dels += endDels; }
        }
        // letters left out: counted on the reading they belong to; one that ends a word makes it whole
        for (int[] d : delAt) {
            int f = d[0], x = d[1];
            if (x >= gap0) {
                int k = x - gap0 - 1;
                for (int i = out.size() - 1; i >= 0; i--) { Ev e = out.get(i); if (!e.miss && e.k == a + k && e.t1 < fa + f) { e.dels++; e.whole = true; e.cost += del(E.get(a + k).tok[E.get(a + k).tok.length - 1]); break; } }
            } else {
                for (Ev e : out) if (!e.miss && e.t0 <= fa + f && e.t1 >= fa + f) { e.dels++; break; }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ what the walk means for the page

    /** the last event of word k in the walk (or null) */
    private static Ev lastOf(List<Ev> p, int k) {
        for (int i = p.size() - 1; i >= 0; i--) if (p.get(i).k == k) return p.get(i);
        return null;
    }

    private boolean okRead(Ev e) {
        if (e == null || e.miss || !e.whole) return false;
        int L = E.get(e.k).tok.length;
        // (at least half its letters heard: a word "finished" by a pause alone is not read)
        if (!(e.cost <= OK * L && L - e.dels >= (L + 1) / 2)) return false;
        // the model itself wrote half its letters or more (both, of a word with one or two beside a long a): over
        // noise every letter is cheap, and a short word would pass with none of it said
        int[] tok = E.get(e.k).tok;
        int m = 0, hit = 0, alif = QuranAsr.token('\u0627');
        for (int j = 0; j < L; j++) if (tok[j] != alif) { m++; if (e.mc != null && e.mc[j] <= WROTE) hit++; }
        return m == 0 || hit >= (m <= 2 ? m : (m + 1) / 2);
    }

    private boolean strongRead(Ev e) {
        int L = E.get(e.k).tok.length;
        return okRead(e) && e.cost <= STRONG * L;                // (a letter left out costs more than that, but for a long a)
    }

    private int tickNo = 0;
    private boolean stuck, backList, alt;
    private int faNow = 0;
    /** the furthest word read in the last look; after the page went back: the word the reader was about to say (or -1) */
    private int farRead = -1, cont = -1;
    private long farAt = -1;

    /** Words the walk has passed are given out; words passed over long enough ago are weighed. true: something went out. */
    private boolean give(List<Ev> path, boolean pause, boolean stop, float[][] lp) {
        StringBuilder done = new StringBuilder();
        int far = -1;
        for (Ev e : path) if (!e.miss) far = Math.max(far, e.k);
        Ev end = path.isEmpty() ? null : path.get(path.size() - 1);
        int before = nEmit;
        // (not the word at the very end of the audio: the model may write a word before it is all said)
        for (Ev e : path) if (!e.miss && e.whole && e.k > farRead && (e != end || T - 1 - e.t1 >= 8)) { farRead = e.k; farAt = from + (long) ((e.t1 + 1) * hopS); }
        tickNo++;
        // what the walk read whole and well in this look and in the one before it too: one look alone may take a
        // wrong turn (the last frames are heard least well), so anything out of the ordinary waits for two
        boolean[] twice = new boolean[E.size()];
        for (int k = nEmit; k < E.size(); k++) {
            Ev e = lastOf(path, k);
            if (okRead(e)) { twice[k] = E.get(k).okTick >= tickNo - (stuck ? 2 : 1); E.get(k).okTick = tickNo; }
        }
        StringBuilder verdict = new StringBuilder(), dur = new StringBuilder();
        while (nEmit < E.size()) {
            W w = E.get(nEmit);
            Ev e = lastOf(path, nEmit);
            if (e == null) break;
            // the reader did not go back with the page but went on: the words up to where they were go out as not
            // heard (they were said before), and the word they went on to is weighed like any other
            if (backList && cont > 0 && nEmit < cont && e.miss && cont + 1 <= far) {
                boolean all = true;
                for (int k = nEmit; k < cont && all; k++) { Ev x = lastOf(path, k); all = x != null && x.miss; }
                Ev c = lastOf(path, cont), c1 = lastOf(path, cont + 1);
                if (all && c != null && (c.miss || c.whole) && c1 != null && strongRead(c1) && (c.miss || c1.t0 > c.t1) && (c1 != end || T - 1 - c1.t1 >= 4)) {
                    while (nEmit < cont) {
                        E.get(nEmit).judged = true;
                        done.append(done.length() > 0 ? " " : "").append('?').append(E.get(nEmit).w);
                        nEmit++;
                    }
                    continue;
                }
            }
            // a word said wrong is marked as soon as the next word is read well after it (the reader is told at
            // once, not a phrase later): another word in its place, heard there a second time by itself
            Ev nxt = nEmit + 1 <= far ? lastOf(path, nEmit + 1) : null;
            if (!w.judged && nxt != null && !nxt.miss && (e.miss || nxt.t0 > e.t1) && strongRead(nxt) && (nxt != end || T - 1 - nxt.t1 >= 4)
                && (e.miss || (e.whole && !okRead(e)))) {
                String v = e.miss ? weighMiss(path, e, lp) : weighRead(path, e, lp, stop);
                if (v != null && e.miss && !v.startsWith("*") && !twice[nEmit + 1]) v = null;
                // (left out: said so at two looks running. One look may run a short word into the one before it: أعدّ الله)
                if ("-".equals(v) && !omitTwice(w)) v = null;
                if (v == null) doubt(verdict, 0, w);
                if (v != null) {
                    done.append(done.length() > 0 ? " " : "").append('?').append(w.w);
                    nEmit++;
                    w.judged = true;
                    judged++;
                    slips++;
                    verdict.append("^0:").append(w.w).append(':').append(v);
                    if (DEBUG) System.out.println("      VERDICT (at once) " + w.w + " " + v);
                    break;
                }
            }
            String tag;
            if (e.miss) {
                // passed over: goes out (as not heard clearly) with the word read after it. Several passed over at
                // once (the reader went on from further down): two words read after them, strongly
                int nx = nEmit + 1;
                while (nx <= far && lastOf(path, nx) != null && lastOf(path, nx).miss) nx++;
                if (nx > far) break;
                Ev a = lastOf(path, nx);
                boolean on = readOn(path, nx, far, twice);
                if (!on && (!okRead(a) || !(twice[nx] || stop))) break;
                // (not after the page went back two words for a word said wrong: the reader may say that word again alone)
                if (!on && nx - nEmit >= 2 && !(backList && nx <= 2)) {
                    Ev b = nx + 1 <= far ? lastOf(path, nx + 1) : null;
                    if (b == null || !strongRead(a) || !strongRead(b) || !twice[nx + 1]) break;
                }
                tag = "?";
            } else if (!e.whole) break;
            else {
                int L = w.tok.length;
                boolean movedOn = e != end || T - 1 - e.t1 >= 8;
                // the word before it read just before it (no word passed over, no going back in between)
                boolean flow = nEmit == 0 || E.get(nEmit - 1).unclear == false;
                if (okRead(e)) {
                    boolean strong = strongRead(e) && T - 1 - e.t1 >= 1 && L >= 3 && flow;
                    if (!(strong || ((movedOn || pause) && (twice[nEmit] || strongRead(e) || stop)))) break;
                    tag = "";
                } else {
                    boolean laterOk = false;
                    for (int k = nEmit + 1; k <= far; k++) if (okRead(lastOf(path, k)) && twice[k]) { laterOk = true; break; }
                    if (!(laterOk || stop)) break;
                    tag = "?";
                }
                w.s = from + (long) (e.t0 * hopS);
                w.e = from + (long) ((e.t1 + 1) * hopS);
            }
            w.unclear = !tag.isEmpty();
            if (w.unclear) unsure++;
            done.append(done.length() > 0 ? " " : "").append(tag).append(w.w);
            nEmit++;
        }
        if (nEmit > before) lastProgress = total;
        // words given out and not weighed yet: once two more words were given out after them and over a second
        // said, or the reader stopped
        int lastJ = -1;
        for (int i = Math.max(0, p0 - 1); i < nEmit; i++) {
            W w = E.get(i);
            if (w.judged) { lastJ = i; continue; }
            // (a look at the last seconds alone does not hold what came before a word passed over: the next whole look weighs)
            if (alt) break;
            Ev e = lastOf(path, i);
            if (e == null) { w.judged = true; lastJ = i; continue; }
            boolean ready = stop || (nEmit - 1 - i >= 1 && (T - 1 - e.t1) * hopS >= RATE * 0.9);
            // read past and then gone back over: weighed as passed over at the first reading
            Ev m = passedOver(path, i, stop);
            if (!ready && m == null) break;
            // (a word passed over with only one word read after it yet: weighed now, and again at the next look if nothing sure)
            boolean soon = m == null && e.miss && !stop && nEmit - 1 - i < 2;
            String v = m != null ? weighMiss(path, m, lp) : e.miss ? (soon ? weighMiss(path, e, lp) : null) : weighRead(path, e, lp, stop);
            if (soon && "-".equals(v) && !omitTwice(w)) { doubt(verdict, nEmit - 1 - i, w); break; }
            if ((!ready || soon) && v == null) break;
            // the word itself was read: its harakat, each weighed against the other two short vowels in its place
            if (v == null && vowels && m == null && !e.miss && e.whole && okRead(e) && (judge == null || w.subTick != tickNo) && !ask(i)) {
                Ev nx = i + 1 < nEmit ? lastOf(path, i + 1) : null;
                nx = nx != null && !nx.miss && nx.t0 > e.t1 ? nx : null;
                String hv = snd != null ? vowelSaid(path, i, e, nx) : vowel(w, e, nx);
                if (hv != null) v = "~" + hv;
            }
            // (another word seen in its place for the first time at this look: the next look says if it holds)
            if (v == null && w.subTick == tickNo) { doubt(verdict, nEmit - 1 - i, w); break; }
            w.judged = true;
            lastJ = i;
            judged++;
            int after = nEmit - 1 - i;
            // a doubt that did not hold is taken back; a vowel heard nearly as another stays as a note on the word
            if (v == null && w.note != null && !w.pre) { verdict.append(verdict.length() > 0 ? " " : "").append('&').append(after).append(':').append(w.w).append(":~").append(w.note); notes++; }
            else if (v == null && w.pre) verdict.append(verdict.length() > 0 ? " " : "").append('+').append(after).append(':').append(w.w);
            if (v != null) {
                verdict.append(verdict.length() > 0 ? " " : "").append('^').append(after).append(':').append(w.w).append(':').append(v);
                slips++;
                if (DEBUG) System.out.println("      VERDICT " + w.w + " " + v);
                break;
            }
            if (!e.miss) {
                Ev nx = null;
                for (Ev x : path) if (!x.miss && x.k == i + 1 && x.t0 > e.t0) { nx = x; break; }
                if (nx != null) dur.append(dur.length() > 0 ? " " : "").append('%').append(after).append(':').append(w.w).append(':').append((nx.t0 - e.t0) * 40);
            }
        }
        // the walk starts next time a few words before the last one weighed (the reader may go back over them)
        if (lastJ >= 0) {
            int np = Math.max(p0, lastJ - (BACK_N - 1));
            for (int k = np; k <= lastJ; k++) {
                // (where it was read when it was given out: what the walk makes of it now may be a passing guess)
                W w = E.get(k);
                if (w.s < 0) continue;
                long at = Math.max(0, w.s - (long) (2 * hopS));
                // (not further back than a few seconds: a slow reader's words would make the audio heard each
                // time longer and longer)
                if (at < total - KEEP && k < lastJ) continue;
                if (at >= anchor) { anchor = at; p0 = k; }
                break;
            }
            trim();
        }
        if (done.length() > 0) out.heard("=" + done, true);
        if (verdict.length() > 0 || dur.length() > 0) out.heard("=" + verdict + (verdict.length() > 0 && dur.length() > 0 ? " " : "") + dur, true);
        paceNow(before, verdict.length() > 0);
        return done.length() > 0 || verdict.length() > 0;
    }

    /** Over a model of sounds two words in a row read strongly, at two looks running, say for sure where the reader is
     *  (it writes what was said, and does not lean to the words of the page): what was passed over before them is past. */
    private boolean readOn(List<Ev> path, int from, int far, boolean[] twice) {
        if (snd == null) return false;
        for (int k = Math.max(from, nEmit); k < far; k++) {
            if (!twice[k] || !twice[k + 1]) continue;
            Ev a = lastOf(path, k), b = lastOf(path, k + 1);
            if (strongRead(a) && strongRead(b) && b.t0 > a.t1 && E.get(k).tok.length + E.get(k + 1).tok.length >= 6) return true;
        }
        return false;
    }

    private int notes = 0;

    /** A doubt about a word seen for the first time at this look (the next look says if it holds): the page may show "look at this word again". */
    private void doubt(StringBuilder out, int after, W w) {
        if (w.pre || w.subTick != tickNo) return;
        w.pre = true;
        notes++;
        out.append(out.length() > 0 ? " " : "").append('&').append(after).append(':').append(w.w).append(':').append("-".equals(w.subH) ? "-" : "*");
        if (DEBUG) System.out.println("      DOUBT " + w.w + " " + w.subH);
    }

    /** a word found left out at this look: was it found so at a look just before too? (noted, if not) */
    private boolean omitTwice(W w) {
        if ("-".equals(w.subH) && w.subTick < tickNo && w.subTick >= tickNo - 3) return true;
        if (!"-".equals(w.subH) || w.subTick != tickNo) { w.subH = "-"; w.subTick = tickNo; }
        return false;
    }

    /** word i passed over in the walk with words after it read before the reader came back to it: that event */
    private Ev passedOver(List<Ev> path, int i, boolean stop) {
        for (int x = 0; x < path.size(); x++) {
            Ev m = path.get(x);
            if (!m.miss || m.k != i) continue;
            int ok = 0;
            for (int y = x + 1; y < path.size(); y++) {
                Ev e = path.get(y);
                if (e.k <= i) break;
                if (!e.miss && e.whole && e.cost <= OK * E.get(e.k).tok.length) ok++;
            }
            if (ok >= 2) return m;
            // (still the last thing known of it)
            // (the reader stopped after one more word: a reader who goes back at once corrects himself, and is let pass)
            if (stop && lastOf(path, i) == m && ok >= 1) return m;
        }
        return null;
    }

    /** A word passed over: left out ("-"), another word said in its place ("*word"), or nothing sure (null). */
    private String weighMiss(List<Ev> path, Ev m, float[][] lp) {
        int x = path.indexOf(m);
        Ev pv = null, nx = null;
        for (int y = x - 1; y >= 0; y--) if (!path.get(y).miss) { pv = path.get(y); break; }
        for (int y = x + 1; y < path.size(); y++) if (!path.get(y).miss) { nx = path.get(y); break; }
        // (the word the reader went on to after the page went back: what was said from then on is its stretch)
        boolean head = pv == null && backList && cont > 0 && m.k == cont;
        if ((pv == null && !head) || nx == null || !nx.whole) return null;
        // several words passed over in one go (a line skipped, the end of an ayah left out): the first is marked as
        // left out when the words either side were read well right next to each other, with nothing said between
        if (!head && pv.k == m.k - 1 && nx.k > m.k + 1 && nx.k - m.k <= 12) {
            if (!pv.whole || !strongRead(pv) || !strongRead(nx)) return null;
            int ga = pv.t1 + 1, gb = nx.t0, gv = 0;
            for (int t = ga; t < gb; t++) if (nb[t]) gv++;
            if (gv > OMIT_VO || gb - ga > OMIT_SPAN) return null;
            W pw2 = E.get(pv.k), nw2 = E.get(nx.k);
            for (int k = Math.max(0, m.k - 3); k < m.k; k++) if (same(E.get(k).sp, nw2.sp)) return null;
            int[] ab = cat(pw2.tok, nw2.tok), adb = pw2.tok;
            int sum = 0;
            for (int k = m.k; k < nx.k; k++) { adb = cat(adb, E.get(k).tok); sum += E.get(k).tok.length; }
            adb = cat(adb, nw2.tok);
            int x0 = Math.max(0, pv.t0 - 3), x1 = Math.min(T, nx.t1 + 4);
            float fB = strict(x0, x1, ab), fA = strict(x0, x1, adb);
            if (DEBUG) System.out.printf("        omit %d words from %s A %.1f B %.1f%n", nx.k - m.k, E.get(m.k).w, fA, fB);
            return fA - fB >= OMIT_LR * sum && fB <= OMIT_NB * ab.length ? "-" : null;
        }
        // only one word passed over between two read right, side by side in the page
        if ((!head && pv.k != m.k - 1) || nx.k != m.k + 1) return null;
        W w = E.get(m.k), pw = head ? null : E.get(pv.k), nw = E.get(nx.k);
        if (nx.cost > OK * nw.tok.length || (!head && (pv.cost > OK * pw.tok.length || !pv.whole))) return null;
        int a0 = head ? faNow : pv.t1 + 1, b0 = nx.t0;
        int vo = 0;
        for (int t = a0; t < b0; t++) if (nb[t]) vo++;
        String fr = QuranAsr.greedy(lp, a0, b0).trim();
        if (DEBUG) System.out.printf("        miss %s gap %d vo %d fr [%s]%n", w.w, b0 - a0, vo, fr);
        if (vo <= OMIT_VO) {
            if (head) return null;
            // (a word of two letters (من، لا، هم) is easily swallowed by its neighbours: it is only left out for sure,
            // and with the words either side read strongly)
            boolean tiny = w.tok.length < 3;
            if (w.tok.length < OMIT_MIN || b0 - a0 > OMIT_SPAN) return null;
            if (tiny && !(strongRead(pv) && strongRead(nx))) return null;
            // (not a reader going back: the word after it must not be one just read)
            for (int k = Math.max(0, m.k - 3); k < m.k; k++) if (same(E.get(k).sp, nw.sp)) return null;
            int x0 = Math.max(0, pv.t0 - 3), x1 = Math.min(T, nx.t1 + 4);
            int[] ab = cat(pw.tok, nw.tok), adb = cat(cat(pw.tok, w.tok), nw.tok);
            float fB = strict(x0, x1, ab), fA = strict(x0, x1, adb);
            if (DEBUG) System.out.printf("        omit %s A %.1f B %.1f%n", w.w, fA, fB);
            float mg = fA - fB;
            if (tiny) return mg >= OMIT_TINY * w.tok.length && fB <= OMIT_NB * ab.length ? "-" : null;
            return mg >= OMIT_LR * w.tok.length && (fB <= OMIT_NB * ab.length || mg >= OMIT_SURE * w.tok.length) ? "-" : null;
        }
        if (vo < SUB_VO) return null;
        // another word said there: the longest the model wrote, when it fits the stretch far better than the word due
        String h = "";
        for (String f : fr.split(" ")) if (f.length() > h.length()) h = f;
        // (a word of the page further on or back is a slip all the same: the walk read the words beside this one
        // in their own place; only the two words either side are the reader stumbling over them)
        if (h.length() < 3 || h.matches(".*(.)\\1\\1.*")) return null;
        for (int k = Math.max(0, m.k - 2); k <= Math.min(E.size() - 1, m.k + 2); k++) if (k != m.k && (same(E.get(k).sp, h) || E.get(k).sp.contains(h) || h.contains(E.get(k).sp))) return null;
        if (w.sp.startsWith(h) || h.startsWith(w.sp)) return null;
        float fd = strict(a0, b0, w.tok), fh = strict(a0, b0, QuranListen.toks(h));
        if (DEBUG) System.out.printf("        sub %s due %.1f %s %.1f%n", w.w, fd, h, fh);
        if (!(fd - fh >= SUB_STRONG && fh <= SUB_FIT * h.length())) return null;
        return again(w, h, a0, b0, w.tok, QuranListen.toks(h), SUB_STRONG / 2) ? "*" + h : null;
    }

    /** whether harakat are weighed too (the reader's setting) */
    public volatile boolean vowels = true;
    private float[][] F63;                                    // the model's own scores at this look, harakat too
    private static final String SHORT = "\u064E\u064F\u0650";
    private static final float VW_M = envF("FT_VW_M", 4f), VW_LAST = envF("FT_VW_LAST", 2f), VW_ALT = envF("FT_VW_ALT", 3.5f);
    private static final int VW_JOIN = 5;
    /** a vowel that wins by this much less than a mistake needs is kept as a note on the word */
    private static final float VW_NOTE = envF("FT_VW_NOTE", 1.5f);

    private static float envF(String k, float d) {
        try { String v = System.getenv(k); return v == null ? d : Float.parseFloat(v); } catch (Exception x) { return d; }
    }

    private static int[] fullToks(String s) {
        int n = 0;
        int[] o = new int[s.length()];
        for (int i = 0; i < s.length(); i++) { int t = QuranAsr.fullToken(s.charAt(i)); if (t > 0) o[n++] = t; }
        return java.util.Arrays.copyOf(o, n);
    }

    /** how well the letters and harakat q fit frames [a, b) of the model's own scores (the best way through) */
    private float fit63(int a, int b, int[] q) {
        int S = 2 * q.length + 1, B = QuranAsr.FULL_BLANK;
        float NEG = -1e30f;
        float[] p = new float[S], n = new float[S];
        java.util.Arrays.fill(p, NEG);
        p[0] = F63[a][B];
        if (S > 1) p[1] = F63[a][q[0]];
        for (int t = a + 1; t < b; t++) {
            float[] f = F63[t];
            for (int x = 0; x < S; x++) {
                float best = p[x];
                if (x > 0 && p[x - 1] > best) best = p[x - 1];
                if (x > 1 && (x & 1) == 1 && q[x / 2] != q[x / 2 - 1] && p[x - 2] > best) best = p[x - 2];
                n[x] = best <= NEG ? NEG : best + f[(x & 1) == 1 ? q[x / 2] : B];
            }
            float[] y = p; p = n; n = y;
        }
        return S > 1 ? Math.max(p[S - 1], p[S - 2]) : p[0];
    }

    /**
     * A word read: one of its short vowels said as another (the word as heard, harakat and all), or null. Each fatha,
     * damma and kasra is changed for the other two in turn, and the word so written must fit what was heard there
     * far better than the word as the page has it. The last vowel must win by more unless the next word was read
     * right after it (a reader who stops on a word drops its last vowel, rightly).
     */
    private String vowel(W w, Ev e, Ev nx) {
        if (F63 == null || w.raw == null || F63.length < T) return null;
        if (w.full == null) w.full = fullToks(w.raw);
        if (w.full.length < 3) return null;
        int a = Math.max(0, e.t0 - 2), b = Math.min(T, e.t1 + 4);
        if (nx != null) b = Math.min(b, nx.t0 + 1);
        if (b - a < w.full.length / 2 + 2) return null;
        float sd = fit63(a, b, w.full);
        boolean join = nx != null && nx.t0 - e.t1 <= VW_JOIN;
        String d = w.raw, bestS = null;
        int lastV = -1;
        for (int c = 0; c < d.length(); c++) if (SHORT.indexOf(d.charAt(c)) >= 0) lastV = c;
        float best = -1e-3f, bestN = -VW_NOTE;
        w.note = null;
        for (int c = 0; c < d.length(); c++) {
            int v = SHORT.indexOf(d.charAt(c));
            // (a vowel held long by its own letter after it, as in قالوا, is not one a reader changes)
            if (v < 0 || longVowel(d, c)) continue;
            // (the hamza written under its alif is only ever said with a kasra)
            if (c > 0 && d.charAt(c - 1) == '\u0625') continue;
            // (the last vowel of a word the reader may have stopped on must win by more)
            float needM = c == lastV && !join ? VW_M + VW_LAST : VW_M;
            for (int o = 0; o < 3; o++) {
                if (o == v) continue;
                String alt = d.substring(0, c) + SHORT.charAt(o) + d.substring(c + 1);
                int[] q = fullToks(alt);
                float sa = fit63(a, b, q);
                if (DEBUG) System.out.printf("VW\t%s\t%d\t%d\t%d\t%b\t%.2f\t%.2f\t%.2f\t%.2f\t%d\t%d\t%d\t%s%n", d, c, o, c == lastV ? 1 : 0, join, sa - sd, sa - sd, -sd / q.length, -sd / q.length, b - a, q.length, tickNo, alt);
                // (the word as heard must itself fit what was said: a stretch that fits neither says nothing)
                if (sa - sd - needM > best && -sa <= VW_ALT * q.length) { best = sa - sd - needM; bestS = alt; }
                else if (sa - sd - needM > bestN && -sa <= VW_ALT * q.length) { bestN = sa - sd - needM; w.note = alt; }
            }
        }
        if (DEBUG && bestS != null) System.out.printf("        vowel %s heard %s by %.1f (due fit %.1f)%n", d, bestS, best, -sd / w.full.length);
        if (bestS != null) w.note = null;
        return bestS;
    }

    /**
     * The same over a model of sounds: the word among the ones read either side of it, one of its short vowels changed
     * for the other two in turn. The last vowel is asked about only when the next word was read right after it.
     */
    private String vowelSaid(List<Ev> path, int i, Ev e, Ev nx) {
        W w = E.get(i);
        w.note = null;
        if (w.said == null || heard == null) return null;
        Ev pv = i > 0 ? lastOf(path, i - 1) : null;
        if (pv != null && (pv.miss || !pv.whole || pv.t1 >= e.t0 || E.get(i - 1).said == null)) pv = null;
        if (nx != null && E.get(i + 1).said == null) nx = null;
        int[] q = w.said.tok;
        int a = 0, b = q.length;
        boolean join = nx != null && nx.t0 - e.t1 <= VW_JOIN + 3;
        if (!join) while (b > 0 && Sounds.isShort(q[b - 1])) b--;
        if (pv != null) { int[] p = E.get(i - 1).said.tok; q = cat(p, q); a += p.length; b += p.length; }
        if (nx != null) q = cat(q, E.get(i + 1).said.tok);
        int t0 = pv != null ? pv.t0 : e.t0, t1 = nx != null ? Math.min(T, nx.t1 + 3) : Math.min(T, e.t1 + 12);
        if (t1 - t0 < q.length / 2 + 2) return null;
        Sounds.Slip s = snd.slip(heard, t0, t1, q.clone(), a, b);
        if (DEBUG && s == null) System.out.printf("        vowel %s right%n", w.ph);
        if (s == null) return null;
        if (DEBUG) System.out.printf("        vowel %s sound %d said %s by %.1f%n", w.ph, s.at - a, s.said, s.by);
        if (s.by < snd.doubt) return null;
        String h = Muaalem.heard(w.raw, w.ph, w.said.pos[s.at - a], s.said);
        if (h.isEmpty()) return null;
        if (s.by >= snd.sure) return h;
        w.note = h;
        return null;
    }

    /** the short vowel at c is followed by the letter that holds it long (alif, waw or ya with no haraka of its own) */
    private static boolean longVowel(String d, int c) {
        int j = c + 1;
        while (j < d.length() && (d.charAt(j) == '\u0651' || d.charAt(j) == '\u0653')) j++;
        if (j >= d.length()) return false;
        char x = d.charAt(j);
        if (x == '\u0670') return true;
        if ("\u0627\u0649\u0648\u064A".indexOf(x) < 0) return false;
        char y = j + 1 < d.length() ? d.charAt(j + 1) : ' ';
        return SHORT.indexOf(y) < 0 && "\u0652\u064B\u064C\u064D\u0651".indexOf(y) < 0;
    }

    private final float[] buf2 = new float[RATE * 8];

    /** Frames [a0, b0) heard again with a second or so either side: does `alt` still fit them better than `due` by `need`? */
    private boolean again(W w, String h, int a0, int b0, int[] due, int[] alt, float need) {
        float d = againBy(a0, b0, due, alt, need);
        // (a second hearing that could not be made says nothing either way: only the same word found at two looks is as sure)
        if (d >= need) return true;
        // (the second hearing is cut short and may write the word badly: the same word found there at two looks
        // running, and the second hearing leaning the same way, is as sure)
        boolean seen = h.equals(w.subH) && w.subTick < tickNo && w.subTick >= tickNo - 3;
        if (!seen) { w.subH = h; w.subTick = tickNo; }
        return seen && (Float.isNaN(d) || d >= need / 3);
    }

    /** by how much `alt` fits frames [a0, b0) better than `due` when heard again with a second or so either side */
    private float againBy(int a0, int b0, int[] due, int[] alt, float need) {
        if (snd != null) {
            // (the same model's earlier reading of the very same frames)
            if (heard == null || heard.second == null) return Float.NaN;
            float[][] kC = C;
            float[] kb = cb;
            boolean[] kn = nb;
            C = null; cb = null; nb = null;
            costs(Sounds.letters(heard.second), heard.second.length * Sounds.FRAME);
            float d = strict(a0, b0, due) - strict(a0, b0, alt);
            C = kC; cb = kb; nb = kn;
            return d;
        }
        long s0 = Math.max(Math.max(hard, total - LONG), from + (long) (a0 * hopS) - RATE * 13 / 10);
        long s1 = Math.min(total, from + (long) (b0 * hopS) + RATE * 7 / 10);
        int n = (int) Math.min(buf2.length, s1 - s0);
        if (n < RATE / 2) return Float.NaN;
        for (int i = 0; i < n; i++) buf2[i] = longRing[(int) ((s0 + i) % LONG)];
        float[][] keepC = C;
        float[] keepCb = cb;
        boolean[] keepNb = nb;
        int keepT = T;
        double keepHop = hopS;
        float ok = Float.NaN;
        try {
            float[][] lp = asr.scores(buf2, n);
            if (lp != null && lp.length >= 3) {
                C = null; cb = null; nb = null;
                costs(lp, n);
                int x0 = Math.max(0, (int) Math.round((from + a0 * keepHop - s0) / hopS)), x1 = Math.min(T, (int) Math.round((from + b0 * keepHop - s0) / hopS));
                if (x1 - x0 >= 2) {
                    float fd = strict(x0, x1, due), fh = strict(x0, x1, alt);
                    if (DEBUG) System.out.printf("        again due %.1f alt %.1f need %.1f [%s]%n", fd, fh, need, QuranAsr.greedy(lp, x0, x1).trim());
                    ok = fd - fh;
                }
            }
        } catch (Exception ex) {
            ok = Float.NaN;
        }
        C = keepC; cb = keepCb; nb = keepNb; T = keepT; hopS = keepHop;
        return ok;
    }

    /** A word read: its close form said instead (a long vowel changed), or another word the model wrote there. */
    private String weighRead(List<Ev> path, Ev e, float[][] lp, boolean stop) {
        W w = E.get(e.k);
        Ev nx = null, pv = null;
        int x = path.indexOf(e);
        for (int y = x + 1; y < path.size(); y++) if (!path.get(y).miss) { nx = path.get(y); break; }
        for (int y = x - 1; y >= 0; y--) if (!path.get(y).miss) { pv = path.get(y); break; }
        if (nx != null && nx.k <= e.k) nx = null;                   // the reader went back after it: its end is unsure
        if (nx == null && !stop) return null;
        // (the letters a surah opens with, الم: each is said by its name, and no other word is like them)
        if (snd != null && w.tok.length >= 2 * w.w.length()) return null;
        int a0 = Math.max(pv == null ? 0 : pv.t1 + 1, snd != null && pv == null ? e.t0 : e.t0 - 3), b0 = nx != null ? Math.min(nx.t0, e.t1 + 6) : T;
        if (b0 - a0 < 2) return null;
        float fd = strict(a0, b0, w.tok);
        java.util.List<String> vowelForms = QuranListen.closeForms(w.sp);
        java.util.LinkedHashSet<String> cs = new java.util.LinkedHashSet<>(vowelForms);
        String fr = QuranAsr.greedy(lp, a0, b0).trim();
        for (String f : fr.split(" ")) if (f.length() >= 3) cs.add(f);
        String bh = null;
        float bm = -INF, bn = 0;
        // (over a model of sounds: a word said between the two it belongs between, both read right, is in its place, and
        // no reading of another word of the page)
        boolean placed = snd != null && pv != null && nx != null && pv.k == e.k - 1 && nx.k == e.k + 1 && okRead(pv) && okRead(nx);
        for (String h : cs) {
            if (h.equals(w.sp) || h.equals(w.w) || (!placed && near(h, e.k)) || h.matches(".*(.)\\1\\1.*")) continue;
            if (w.sp.startsWith(h) || h.startsWith(w.sp)) continue;
            // (a model of sounds writes a letter shared with the word before or after once: ومنهم من without its m)
            if (snd != null && w.sp.contains(h)) continue;
            int lv = QuranListen.lev(h, w.sp);
            // the same word as the model spells it (a long a more or less) is no slip
            if (h.replace("\u0627", "").equals(w.sp.replace("\u0627", ""))) continue;
            float fh = strict(a0, b0, QuranListen.toks(h));
            if (fh > SUB_FIT * h.length()) continue;
            boolean un = w.sp.endsWith("\u064A\u0646") && h.endsWith("\u0648\u0646");
            float need = lv <= 1 ? (un ? CLOSE_UN : CLOSE) : SUB_STRONG;
            if (nx != null && nx.t0 - e.t1 > 15) need += CLOSE_HELD;
            // (the last word before a stop: nothing after it holds its end in place, so more is asked)
            if (nx == null) need += lv > 1 ? CLOSE_LAST * 2 : CLOSE_LAST;
            // the model wrote that very word there by itself and it fits exactly: far less will do
            // (only a long vowel said as another, قال for قيل: a consonant the model lost, عادوا for عاهدوا, is its own slip)
            if (!un && vowelForms.contains(h) && fh <= WIT_FIT && Arrays.asList(fr.split(" ")).contains(h)) need = Math.min(need, WITNESS);
            if (DEBUG) System.out.printf("        read %s due %.1f %s %.1f need %.1f%n", w.w, fd, h, fh, need);
            if (fd - fh >= need && fd - fh > bm) { bm = fd - fh; bh = (lv <= 1 ? "" : "*") + h; bn = need; }
        }
        // (the model can hear a word otherwise from one start of the audio to another: the stretch is heard once
        // more by itself, and the other word must win there too)
        if (bh != null && !again(w, bh, a0, b0, w.tok, QuranListen.toks(bh.startsWith("*") ? bh.substring(1) : bh), bn / 2)) return null;
        return bh;
    }

    private static boolean same(String a, String b) {
        if (a.equals(b)) return true;
        int n = Math.min(a.length(), b.length());
        return n >= 4 && QuranListen.lev(a, b) <= Math.max(1, n / 4);
    }

    /** h is (about) a word of the page within eight words of word i: the reader going back or ahead, not a slip */
    private boolean near(String h, int i) {
        String hb = h.replace("\u0627", "");
        for (int k = Math.max(0, i - 8); k < Math.min(E.size(), i + 9); k++) {
            if (k == i) continue;
            String o = E.get(k).sp;
            if (o.equals(h) || o.replace("\u0627", "").equals(hb)) return true;
            if (o.length() >= 4 && h.length() >= 4 && o.substring(1).equals(h.substring(1))) return true;
            if (o.length() >= 3 && Math.abs(k - i) <= 3 && (o.contains(h) || h.contains(o))) return true;
        }
        return false;
    }

    private static int[] cat(int[] a, int[] b) {
        int[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /**
     * The cost of saying exactly these letters over frames [t0, t1): every letter must be there (a long a may be
     * left out for next to nothing), with silence around and between them.
     */
    private float strict(int t0, int t1, int[] tok) {
        t0 = Math.max(0, t0);
        t1 = Math.min(T, t1);
        int L = tok.length;
        if (L == 0 || t1 <= t0) return INF;
        int S = 2 * L + 1;
        float[] p = new float[S], c = new float[S];
        Arrays.fill(p, INF);
        p[0] = 0;
        float alif = QuranAsr.token('\u0627');
        for (int t = t0; t < t1; t++) {
            float[] ct = C[t];
            for (int s = 0; s < S; s++) {
                float best = p[s];
                if (s > 0 && p[s - 1] < best) best = p[s - 1];
                if (s % 2 == 1) {
                    int j = s / 2;
                    if (j > 0 && tok[j - 1] != tok[j] && p[s - 2] < best) best = p[s - 2];
                    // the letter before it a long a left out
                    if (j > 0 && (tok[j - 1] == alif || Sounds.loose(tok[j - 1]))) {
                        float v = Math.min(s >= 3 ? p[s - 3] : INF, s >= 4 && (j < 2 || tok[j - 2] != tok[j]) ? p[s - 4] : INF) + del(tok[j - 1]);
                        if (v < best) best = v;
                    }
                    c[s] = best + ct[tok[j]];
                } else {
                    c[s] = best + cb[t];
                }
            }
            float[] x = p; p = c; c = x;
        }
        float r = Math.min(p[S - 1], p[S - 2]);
        if (L >= 2 && (tok[L - 1] == alif || Sounds.loose(tok[L - 1]))) r = Math.min(r, Math.min(p[S - 3], p[S - 4]) + del(tok[L - 1]));
        return r;
    }

    // ------------------------------------------------------------------ the reader is not where the page thinks

    /** Nothing of the walk went out for long while the reader speaks: what was heard goes out as it is, for the page to find. */
    /* After LOST_S with nothing given out the words heard go to the page and the hearing starts afresh. Before that,
       after HINT_S, the same words go once as a hint ("@"): the page may find from them that the reader went to
       another ayah, and nothing here changes, so a word being weighed is still weighed. */
    private static final float LOST_S = envF("FT_LOST_S", 6f), HINT_S = envF("FT_HINT_S", 4f);
    private long hintFor = -1;

    private void lost(float[][] lp, boolean pause, List<Ev> path) {
        if (alt) return;
        final boolean hint = total - lastProgress < RATE * LOST_S;
        if (hint && (HINT_S <= 0 || total - lastProgress < RATE * HINT_S || hintFor == lastProgress)) return;
        int f0 = Math.max(0, T - (int) (RATE * 6 / hopS));
        // (from the first word that starts in what is heard: the tail of a word cut by the window reads as a scrap,
        // and the page looks the place up from these words)
        if (f0 > 0) for (int t = f0; t < Math.min(T, f0 + (int) (RATE * 2 / hopS)); t++) {
            int b = 0;
            for (int k = 1; k < lp[t].length; k++) if (lp[t][k] > lp[t][b]) b = k;
            if (b == SEP) { f0 = t; break; }
        }
        // (letters the walk reads well as words due are not lost: the reader is saying again what was already given out)
        int vo = 0;
        for (int t = f0; t < T; t++) {
            if (!nb[t]) continue;
            boolean in = false;
            for (Ev e : path) if (!e.miss && t >= e.t0 && t <= e.t1 && e.cost <= OK * E.get(e.k).tok.length) { in = true; break; }
            if (!in) vo++;
        }
        if (vo < 12) return;
        // up to the last word finished (a word cut in the middle would be heard as another word, here and after)
        int cut = T;
        if (!pause) {
            cut = -1;
            for (int t = T - 4; t > f0; t--) {
                int b = 0;
                for (int k = 1; k < lp[t].length; k++) if (lp[t][k] > lp[t][b]) b = k;
                if (b == SEP) { cut = t; break; }
            }
            if (cut < 0) return;
        }
        String text = QuranAsr.greedy(lp, f0, cut).trim();
        if (text.length() < 6) return;
        if (hint) {
            hintFor = lastProgress;
            if (DEBUG) System.out.println("   hint: " + text);
            out.heard("=@ " + text, true);
            return;
        }
        lastProgress = total;
        if (DEBUG) System.out.println("   lost: " + text);
        out.heard(text, true);
        // (the page finds the place from these words: they are not heard again as the words due after them)
        since = Math.min(total, from + (long) (cut * hopS));
    }

    /** No words due (the page is finding where the reader is): words go out as heard, once a little more was said after them. */
    private void free(boolean pause) throws Exception {
        if (freeFrom < since) freeFrom = since;
        if (total - freeFrom > RATE * 10) freeFrom = total - RATE * 6;
        long f = Math.max(freeFrom - RATE / 5, Math.max(since, total - LONG));
        int n = (int) (total - f);
        if (n < RATE / 4) return;
        long t0 = System.nanoTime();
        float[][] lp;
        if (snd != null) {
            Sounds.Look k = snd.look(f, total);
            if (k == null) return;
            f = k.from;
            n = k.main.length * Sounds.FRAME;
            lp = Sounds.letters(k.main);
        } else {
            for (int i = 0; i < n; i++) buf[i] = longRing[(int) ((f + i) % LONG)];
            lp = asr.scores(buf, n);
        }
        if (SLOW_MS > 0 && work != null) Thread.sleep(SLOW_MS);    // (replays: a look as slow as on a weak phone)
        decodeMs = (System.nanoTime() - t0) / 1_000_000;
        step = (int) Math.max(STEP, Math.min(RATE * 12 / 10, (SIM_MS >= 0 ? SIM_MS : decodeMs) * RATE / 1000 * 3 / 2));
        if (lp == null) return;
        int Tn = lp.length;
        double hs = n / (double) Tn;
        // words that ended half a second ago or more (all of them at a pause)
        int f0 = (int) Math.max(0, (freeFrom - f) / hs), cut = pause ? Tn : Tn - (int) (RATE / 2 / hs);
        int lastEnd = -1, prev = -1;
        boolean inWord = false;
        for (int t = f0; t < Tn; t++) {
            float[] p = lp[t];
            int best = 0;
            for (int k = 1; k < p.length; k++) if (p[k] > p[best]) best = k;
            if (best == SEP && inWord && t <= cut) { lastEnd = t; inWord = false; }
            else if (best != BL && best != SEP) inWord = true;
            prev = best;
        }
        if (pause && inWord) lastEnd = Tn;
        if (lastEnd <= f0) return;
        String text = QuranAsr.greedy(lp, f0, lastEnd).trim();
        freeFrom = f + (long) (lastEnd * hs);
        if (DEBUG) System.out.println("   free: " + text);
        if (!text.isEmpty()) out.heard(text, true);
    }
}
