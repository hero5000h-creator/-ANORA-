package app.anora.quran;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * On-device Quran recitation recogniser: quran-asr-small (Conformer-CTC, 33M parameters, MIT licence), run with
 * ONNX Runtime. Audio (16 kHz mono, samples in [-1, 1]) becomes 80-bin Kaldi log-mel features, the model gives
 * letter probabilities per 40 ms, and greedy CTC turns them into bare Uthmani letters with spaces between words
 * (no harakat; ة→ه, ى/ئ→ي, ؤ→و, alif forms→ا). Plain Java (no Android classes) so it can be tested on a desktop JVM.
 */
public final class QuranAsr implements AutoCloseable {

    public static final int RATE = 16000;
    private static final int SHIFT = 160, LENGTH = 400, FFT = 512, BINS = 80;
    private static final float EPS = 1.1920929e-07f;
    /** blank, 29 letters, word separator: the model's tokens.txt */
    private static final String LETTERS = "ءابتثجحخدذرزسشصضطظعغفقكلمنهوي";
    private static final int BLANK = 0, WORD = 30;

    private static final float[] WINDOW = new float[LENGTH];
    private static final float[][] BANKS = new float[BINS][FFT / 2];
    private static final int[] BANK_LO = new int[BINS], BANK_HI = new int[BINS];
    private static final double[] COS = new double[FFT / 2], SIN = new double[FFT / 2];
    private static final int[] REV = new int[FFT];

    static {
        for (int i = 0; i < LENGTH; i++) WINDOW[i] = (float) Math.pow(0.5 - 0.5 * Math.cos(2 * Math.PI * i / (LENGTH - 1)), 0.85);
        double width = (double) RATE / FFT, lo = mel(20.0), hi = mel(RATE / 2.0 - 400.0), delta = (hi - lo) / (BINS + 1);
        for (int b = 0; b < BINS; b++) {
            double left = lo + b * delta, center = lo + (b + 1) * delta, right = lo + (b + 2) * delta;
            BANK_LO[b] = FFT / 2;
            BANK_HI[b] = 0;
            for (int i = 0; i < FFT / 2; i++) {
                double m = mel(width * i);
                if (left < m && m < right) {
                    BANKS[b][i] = (float) (m <= center ? (m - left) / (center - left) : (right - m) / (right - center));
                    BANK_LO[b] = Math.min(BANK_LO[b], i);
                    BANK_HI[b] = Math.max(BANK_HI[b], i + 1);
                }
            }
        }
        for (int i = 0; i < FFT / 2; i++) {
            COS[i] = Math.cos(2 * Math.PI * i / FFT);
            SIN[i] = -Math.sin(2 * Math.PI * i / FFT);
        }
        int bits = Integer.numberOfTrailingZeros(FFT);
        for (int i = 0; i < FFT; i++) REV[i] = Integer.reverse(i) >>> (32 - bits);
    }

    private static double mel(double f) {
        return 1127.0 * Math.log(1.0 + f / 700.0);
    }

    /** Kaldi fbank, exactly as the model was trained: 25 ms povey window, 10 ms shift, edges reflected. Returns [frames*80]. */
    public static float[] fbank(float[] wave, int n) {
        int t = (n + SHIFT / 2) / SHIFT;
        float[] out = new float[t * BINS];
        float[] fr = new float[LENGTH];
        double[] re = new double[FFT], im = new double[FFT];
        for (int f = 0; f < t; f++) {
            int start = f * SHIFT + SHIFT / 2 - LENGTH / 2;
            double mean = 0;
            for (int k = 0; k < LENGTH; k++) {
                int i = start + k;
                if (i < 0) i = -i - 1;
                if (i >= n) i = 2 * n - 1 - i;
                if (i < 0) i = 0;
                if (i >= n) i = n - 1;
                fr[k] = n > 0 ? wave[i] : 0f;
                mean += fr[k];
            }
            float m = (float) (mean / LENGTH);
            for (int k = 0; k < LENGTH; k++) fr[k] -= m;
            for (int k = LENGTH - 1; k > 0; k--) fr[k] -= 0.97f * fr[k - 1];
            fr[0] *= 1 - 0.97f;
            for (int k = 0; k < FFT; k++) {
                re[REV[k]] = k < LENGTH ? fr[k] * WINDOW[k] : 0;
                im[REV[k]] = 0;
            }
            for (int size = 2; size <= FFT; size <<= 1) {
                int half = size >> 1, step = FFT / size;
                for (int s = 0; s < FFT; s += size) {
                    for (int j = 0; j < half; j++) {
                        double c = COS[j * step], sn = SIN[j * step];
                        int a = s + j, b = a + half;
                        double tr = re[b] * c - im[b] * sn, ti = re[b] * sn + im[b] * c;
                        re[b] = re[a] - tr;
                        im[b] = im[a] - ti;
                        re[a] += tr;
                        im[a] += ti;
                    }
                }
            }
            for (int b = 0; b < BINS; b++) {
                double e = 0;
                float[] bank = BANKS[b];
                for (int i = BANK_LO[b]; i < BANK_HI[b]; i++) e += bank[i] * (re[i] * re[i] + im[i] * im[i]);
                out[f * BINS + b] = (float) Math.log(Math.max((float) e, EPS));
            }
        }
        return out;
    }

    // ---------- the larger model: a FastConformer CTC that writes the full Uthmani text, harakat too ----------
    // (quran-fastconformer-ctc-ar, CC BY 4.0, from NVIDIA's stt_ar_fastconformer_hybrid_large_pcd_v1.0). Its input is
    // NeMo's log-mel (pre-emphasis, 512-point FFT of a 25 ms Hann window, 80 mel bins from fb.bin, each bin normalised
    // over the audio); its 63 tokens are folded into this class's 31 (letters to their bare form, harakat and marks to
    // blank), so everything after the scores is the same for both models.
    private static final String FC_VOCAB = " \u0621\u0623\u0624\u0625\u0626\u0627\u0628\u0629\u062A\u062B\u062C\u062D\u062E\u062F\u0630\u0631\u0632\u0633\u0634\u0635\u0636\u0637\u0638\u0639\u063A\u0640\u0641\u0642\u0643\u0644\u0645\u0646\u0647\u0648\u0649\u064A\u064B\u064C\u064D\u064E\u064F\u0650\u0651\u0652\u0653\u0654\u0670\u0671\u06DC\u06DF\u06E0\u06E2\u06E3\u06E5\u06E6\u06E7\u06E8\u06EA\u06EB\u06EC\u06ED";
    private static final int FC_N = 63, FC_FFT = 512, FC_WIN = 400;
    /** each FastConformer token's place among this class's tokens */
    private static final int[] FC_MAP = new int[FC_N];
    private static final float[] FC_WINDOW = new float[FC_FFT];
    private float[][] fcBank;                               // 80 x 257, from fb.bin next to the model

    static {
        for (int i = 0; i < FC_N - 1; i++) {
            char c = FC_VOCAB.charAt(i);
            int k;
            if (c == ' ') k = WORD;
            else if (c == '\u0670') k = token('\u0627');              // the small alif is said as a long a
            else {
                char d = c;
                switch (c) {
                    case '\u0623': case '\u0625': case '\u0671': d = '\u0627'; break;
                    case '\u0649': case '\u0626': d = '\u064A'; break;
                    case '\u0624': d = '\u0648'; break;
                    case '\u0629': d = '\u0647'; break;
                    default:
                }
                k = token(d);
                if (k < 0) k = BLANK;                                // harakat, marks, tatweel
            }
            FC_MAP[i] = k;
        }
        FC_MAP[FC_N - 1] = BLANK;
        int off = (FC_FFT - FC_WIN) / 2;
        for (int i = 0; i < FC_WIN; i++) FC_WINDOW[off + i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (FC_WIN - 1)));
    }

    /** NeMo's features for the FastConformer: [80][frames], frames = n / 160 + 1 */
    float[][] fcFeats(float[] wave, int n) {
        int t = n / SHIFT + 1;
        float[][] out = new float[BINS][t];
        double[] re = new double[FC_FFT], im = new double[FC_FFT];
        double[] p = new double[FC_FFT / 2 + 1];
        for (int f = 0; f < t; f++) {
            int start = f * SHIFT - FC_FFT / 2;
            for (int k = 0; k < FC_FFT; k++) {
                int i = start + k;
                double x = 0;
                if (i >= 0 && i < n) x = i == 0 ? wave[0] : wave[i] - 0.97 * wave[i - 1];
                re[REV[k]] = x * FC_WINDOW[k];
                im[REV[k]] = 0;
            }
            for (int size = 2; size <= FC_FFT; size <<= 1) {
                int half = size >> 1, step = FC_FFT / size;
                for (int s0 = 0; s0 < FC_FFT; s0 += size) {
                    for (int j = 0; j < half; j++) {
                        double c = COS[j * step], sn = SIN[j * step];
                        int a = s0 + j, b = a + half;
                        double tr = re[b] * c - im[b] * sn, ti = re[b] * sn + im[b] * c;
                        re[b] = re[a] - tr;
                        im[b] = im[a] - ti;
                        re[a] += tr;
                        im[a] += ti;
                    }
                }
            }
            for (int i = 0; i <= FC_FFT / 2; i++) p[i] = re[i] * re[i] + im[i] * im[i];
            for (int b = 0; b < BINS; b++) {
                double e = 0;
                float[] bank = fcBank[b];
                for (int i = 0; i <= FC_FFT / 2; i++) if (bank[i] != 0) e += bank[i] * p[i];
                out[b][f] = (float) Math.log(e + 5.960464477539063e-08);
            }
        }
        for (int b = 0; b < BINS; b++) {
            double m = 0, v = 0;
            for (int f = 0; f < t; f++) m += out[b][f];
            m /= t;
            for (int f = 0; f < t; f++) v += (out[b][f] - m) * (out[b][f] - m);
            double sd = Math.sqrt(v / Math.max(1, t - 1)) + 1e-5;
            for (int f = 0; f < t; f++) out[b][f] = (float) ((out[b][f] - m) / sd);
        }
        return out;
    }

    /** the FastConformer's own scores at the last call of scores(): a row per frame over its 63 tokens, harakat too (blank last) */
    public float[][] full63;
    public static final int FULL_BLANK = FC_N - 1;

    /** a character's place among the FastConformer's tokens, or -1 (not one it writes) */
    public static int fullToken(char c) {
        int i = FC_VOCAB.indexOf(c);
        return i >= 0 && i < FC_N - 1 ? i : -1;
    }

    private float[][] fcScores(float[] wave, int n) throws Exception {
        float[][] F = fcFeats(wave, n);
        int t = F[0].length;
        float[] flat = new float[BINS * t];
        for (int b = 0; b < BINS; b++) System.arraycopy(F[b], 0, flat, b * t, t);
        Map<String, OnnxTensor> in = new HashMap<>();
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), new long[] { 1, BINS, t });
             OnnxTensor xl = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[] { t }), new long[] { 1 })) {
            in.put("features", x);
            in.put("lengths", xl);
            try (OrtSession.Result r = session.run(in)) {
                float[][][] lp = (float[][][]) r.get(0).getValue();
                int len = lp[0].length;
                Object lens = r.get(1).getValue();
                if (lens instanceof long[]) len = (int) Math.min(len, ((long[]) lens)[0]);
                float[][] out = new float[len][WORD + 1];
                full63 = len == lp[0].length ? lp[0] : java.util.Arrays.copyOf(lp[0], len);
                for (int f = 0; f < len; f++) {
                    float[] src = lp[0][f], dst = out[f];
                    // log of the summed probabilities of the tokens folded into each
                    double[] sum = new double[WORD + 1];
                    for (int k = 0; k < FC_N; k++) sum[FC_MAP[k]] += Math.exp(src[k]);
                    for (int k = 0; k <= WORD; k++) dst[k] = (float) Math.log(Math.max(sum[k], 1e-30));
                }
                return out;
            }
        }
    }

    /** What the FastConformer wrote, harakat and all, with each character's probability (the surest of its frames). */
    public static final class Full {
        public final String text;
        public final float[] prob;

        Full(String text, float[] prob) {
            this.text = text;
            this.prob = prob;
        }
    }

    /** the FastConformer's own greedy text, harakat and all (for checking what was said, vowels included); null otherwise */
    public Full full(float[] wave, int n) throws Exception {
        if (!fc || n < RATE / 4) return null;
        float[][] F = fcFeats(wave, n);
        int t = F[0].length;
        float[] flat = new float[BINS * t];
        for (int b = 0; b < BINS; b++) System.arraycopy(F[b], 0, flat, b * t, t);
        Map<String, OnnxTensor> in = new HashMap<>();
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), new long[] { 1, BINS, t });
             OnnxTensor xl = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[] { t }), new long[] { 1 })) {
            in.put("features", x);
            in.put("lengths", xl);
            try (OrtSession.Result r = session.run(in)) {
                float[][][] lp = (float[][][]) r.get(0).getValue();
                StringBuilder sb = new StringBuilder();
                float[] pr = new float[lp[0].length];
                int prev = -1;
                for (float[] q : lp[0]) {
                    int best = 0;
                    for (int k = 1; k < q.length; k++) if (q[k] > q[best]) best = k;
                    if (best != FC_N - 1) {
                        float pb = (float) Math.exp(q[best]);
                        if (best != prev) {
                            sb.append(FC_VOCAB.charAt(best));
                            pr[sb.length() - 1] = pb;
                        } else pr[sb.length() - 1] = Math.max(pr[sb.length() - 1], pb);
                    }
                    prev = best;
                }
                return new Full(sb.toString(), java.util.Arrays.copyOf(pr, sb.length()));
            }
        }
    }

    /** the FastConformer's own greedy text, harakat and all */
    public String fullText(float[] wave, int n) throws Exception {
        Full f = full(wave, n);
        return f == null ? "" : f.text.trim();
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    /** the larger FastConformer model (else quran-asr) */
    public final boolean fc;

    public QuranAsr(byte[] model, int threads) throws Exception {
        env = OrtEnvironment.getEnvironment();
        session = env.createSession(model, options(threads));
        // (the FastConformer needs its filterbank file: only from a model file, below)
        fc = session.getInputNames().contains("features");
    }

    /** from a model file (the phone copies it out of the APK once, so it is not held twice in memory) */
    public QuranAsr(String path, int threads) throws Exception {
        env = OrtEnvironment.getEnvironment();
        session = env.createSession(path, options(threads));
        fc = session.getInputNames().contains("features");
        if (fc) {
            // the mel filterbank (80 x 257 float32, little-endian) beside the model
            java.io.File fb = new java.io.File(new java.io.File(path).getParentFile(), new java.io.File(path).getName().replaceAll("\\.onnx$", "") + ".fb");
            if (!fb.exists()) fb = new java.io.File(new java.io.File(path).getParentFile(), "fb.bin");
            byte[] raw = java.nio.file.Files.readAllBytes(fb.toPath());
            java.nio.FloatBuffer fl = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            fcBank = new float[BINS][FC_FFT / 2 + 1];
            for (int b = 0; b < BINS; b++) fl.get(fcBank[b]);
        }
    }

    private static OrtSession.SessionOptions options(int threads) throws Exception {
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(threads);
        o.setInterOpNumThreads(1);
        // the worker threads sleep between decodes instead of spinning on the cores waiting for work (ONNX
        // Runtime spins by default: over half an hour of follow-along that alone kept the big cores busy and warm)
        o.addConfigEntry("session.intra_op.allow_spinning", "0");
        o.addConfigEntry("session.inter_op.allow_spinning", "0");
        return o;
    }

    /** Bare Uthmani letters of what was recited in wave[0..n), words separated by single spaces. */
    public String decode(float[] wave, int n) throws Exception {
        float[][] lp = scores(wave, n);
        return lp == null ? "" : greedy(lp, 0, lp.length);
    }

    /** One frame (40 ms) of the model's scores per row, over its tokens (blank, 29 letters, word separator); null for too short audio. */
    public float[][] scores(float[] wave, int n) throws Exception {
        // the model's front end needs some frames to work on (under ~0.1 s it refuses the input): 0.25 s at least
        if (n < RATE / 4) return null;
        if (fc) {
            if (fcBank == null) throw new IllegalStateException("the FastConformer needs its filterbank (.fb) beside the model file");
            return fcScores(wave, n);
        }
        float[] feats = fbank(wave, n);
        int t = feats.length / BINS;
        Map<String, OnnxTensor> in = new HashMap<>();
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(feats), new long[] { 1, t, BINS });
             OnnxTensor xl = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[] { t }), new long[] { 1 })) {
            in.put("x", x);
            in.put("x_lens", xl);
            try (OrtSession.Result r = session.run(in)) {
                float[][][] lp = (float[][][]) r.get(0).getValue();
                int len = lp[0].length;
                Object lens = r.get(1).getValue();
                if (lens instanceof long[]) len = (int) Math.min(len, ((long[]) lens)[0]);
                return len == lp[0].length ? lp[0] : java.util.Arrays.copyOf(lp[0], len);
            }
        }
    }

    /** Greedy CTC over frames [from, to) of scores: bare letters, words separated by single spaces. */
    public static String greedy(float[][] lp, int from, int to) {
        StringBuilder sb = new StringBuilder();
        int prev = -1;
        for (int f = Math.max(0, from); f < Math.min(to, lp.length); f++) {
            float[] p = lp[f];
            int best = 0;
            for (int k = 1; k < p.length; k++) if (p[k] > p[best]) best = k;
            if (best != prev && best != BLANK) {
                if (best == WORD) {
                    if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                } else if (best - 1 < LETTERS.length()) sb.append(LETTERS.charAt(best - 1));
            }
            prev = best;
        }
        return sb.toString().trim();
    }

    /** The model's token for a bare letter, or -1. */
    public static int token(char c) {
        int i = LETTERS.indexOf(c);
        return i < 0 ? -1 : i + 1;
    }

    public static final int TOKEN_BLANK = BLANK, TOKEN_WORD = WORD;

    /** The bare letter of a token between the blank and the word separator. */
    static char letter(int token) {
        return LETTERS.charAt(token - 1);
    }

    @Override
    public void close() {
        try { session.close(); } catch (Exception ignored) {}
    }
}
