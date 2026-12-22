package app.anora.quran;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.PowerManager;
import android.os.Build;
import android.os.RemoteException;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Random;

/**
 * Runs the app's own Quran recogniser (and its microphone) in a process of its own (":qasr", see the manifest).
 *
 * ONNX Runtime is native code: if it ever fails on some phone's processor, only this process ends, never the app.
 * SpeechPlugin sees the process go (linkToDeath) and carries on with the phone's recogniser. It also keeps the
 * model's memory away from the page.
 *
 * Messages from the app: START (replyTo = where to send), STOP, RESET, EXPECT (data: words, the words due next on
 * the page in order, for follow-along).
 * Messages to the app: READY (arg1: 1 listening, 0 the model cannot run here, 2 no microphone),
 * HEARD (data: text, fin), ERROR (arg1: -2 the microphone stream ended), PHRASE (arg1: number, data: path, n:
 * the phrase's audio for the vowel check). VOWELS comes from HarakatService.
 */
public class QasrService extends Service {

    static final int START = 1, STOP = 2, RESET = 3, EXPECT = 4, CLIP = 6;
    /** CLIPPED (arg1: the number of the request, data: wav): the last seconds heard, for the reader's own reading on a mistake card */
    static final int CLIPPED = 20;
    static final int READY = 10, HEARD = 11, ERROR = 12, PHRASE = 13, VOWELS = 14;
    static final String TAG = "qasr";
    static final String SELFTEST = "app.anora.quran.QASR_SELFTEST";

    private static QuranAsr asr;
    private static boolean failed = false;
    /** follow-along: each phrase's audio is handed on for the vowel check (HarakatService, a process of its own) */
    private volatile boolean checkVowels = false;
    private volatile int phraseSeq = 0;
    /** the larger model's vowel check, one phrase at a time, beside the listener */
    private final java.util.concurrent.ExecutorService vowelWork = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static String why = "";

    private volatile boolean on = false;
    private volatile Messenger client;
    /** the follow-along engine in use: the walk over the page's words (QuranTrack), or the older one (QuranListen) */
    private interface Engine {
        void reset();
        void expect(String[] words, boolean back);
        void feed(float[] x, int n) throws Exception;
        void warm(int w);
        default void close() {}
    }

    private static Engine engine(QuranAsr a, QuranListen.Out out, boolean old, boolean vowels) {
        if (old) {
            QuranListen l = new QuranListen(a, out);
            return new Engine() {
                public void reset() { l.reset(); }
                public void expect(String[] w, boolean back) { l.expect(w, back); }
                public void feed(float[] x, int n) throws Exception { l.feed(x, n); }
                public void warm(int w) { l.warm = w; }
            };
        }
        QuranTrack t = new QuranTrack(a, out);
        t.vowels = vowels;
        // (a look takes its time on a thread of its own: the microphone's thread keeps the page's cursor moving)
        t.async();
        return new Engine() {
            public void close() { t.close(); }
            public void reset() { t.reset(); }
            public void expect(String[] w, boolean back) { t.expect(w, back); }
            public void feed(float[] x, int n) throws Exception { t.feed(x, n); }
            public void warm(int w) { t.warm = w; }
        };
    }

    private volatile Engine listen;
    private volatile boolean oldEngine = false;
    /** the words due next (follow-along); kept for a listener that starts after they came */
    private volatile String[] expectWords = null;
    private volatile Thread thread;
    /** the phone's thermal status, as 0 (cool) .. 3 (very hot): the listener decodes less often when warm */
    private volatile int warm = 0;
    private Object thermal;

    private static int warmOf(int status) {
        // NONE, LIGHT: as usual; MODERATE: a little less often; SEVERE: less; CRITICAL and above: least
        return status >= 4 ? 3 : status == 3 ? 2 : status == 2 ? 1 : 0;
    }

    private void thermalOn() {
        if (Build.VERSION.SDK_INT < 29 || thermal != null) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            warm = warmOf(pm.getCurrentThermalStatus());
            PowerManager.OnThermalStatusChangedListener t = s -> {
                warm = warmOf(s);
                Engine l = listen;
                if (l != null) l.warm(warm);
            };
            pm.addThermalStatusListener(t);
            thermal = t;
        } catch (Throwable e) {
            Log.w(TAG, "thermal", e);
        }
    }

    private void thermalOff() {
        if (Build.VERSION.SDK_INT < 29 || thermal == null) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) pm.removeThermalStatusListener((PowerManager.OnThermalStatusChangedListener) thermal);
        } catch (Throwable ignored) {}
        thermal = null;
    }

    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), m -> {
        switch (m.what) {
            case START:
                checkVowels = m.arg1 == 1;
                oldEngine = m.arg2 == 1;
                begin(m.replyTo);
                return true;
            case STOP:
                end();
                return true;
            case CLIP: {
                Bundle b = new Bundle();
                b.putByteArray("wav", clip(m.arg1));
                send(CLIPPED, m.arg2, b);
                return true;
            }
            case RESET:
                Engine l = listen;
                if (l != null) l.reset();
                return true;
            case EXPECT:
                String[] w = m.getData().getStringArray("words");
                expectWords = w;
                Engine e = listen;
                if (e != null) e.expect(w, m.getData().getBoolean("back", false));
                return true;
            default:
                return false;
        }
    }));

    @Override
    public IBinder onBind(Intent intent) {
        return inbox.getBinder();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        end();
        return false;
    }

    @Override
    public void onDestroy() {
        end();
        super.onDestroy();
    }

    /** Debuggable builds only (CI): decode a few seconds of noise and log the result, with no microphone. */
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if ((BuildConfig.CI_SELFTEST || (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) && intent != null && SELFTEST.equals(intent.getAction())) {
            new Thread(() -> {
                try {
                    QuranAsr a = model(this);
                    if (a == null) {
                        Log.e(TAG, "selftest: model failed to load");
                    } else {
                        Random r = new Random(1);
                        float[] x = new float[1600];
                        StringBuilder heard = new StringBuilder();
                        QuranTrack l = new QuranTrack(a, (t, fin) -> heard.append(fin ? "F:" : "p:").append(t).append(' '));
                        long t0 = System.nanoTime();
                        for (int c = 0; c < 40; c++) {
                            boolean loud = (c / 10) % 2 == 0;
                            for (int i = 0; i < x.length; i++) x[i] = loud ? (float) (r.nextGaussian() * 0.1) : 0f;
                            l.feed(x, x.length);
                        }
                        l.flush();
                        Log.i(TAG, "selftest ok " + (System.nanoTime() - t0) / 1000000 + "ms last=" + l.decodeMs + "ms heard=" + heard);
                    }
                } catch (Throwable e) {
                    Log.e(TAG, "selftest failed", e);
                }
                stopSelf(startId);
            }, "anora-qasr-test").start();
        }
        return START_NOT_STICKY;
    }

    /** Loads the model once per process (copied out of the APK to app storage the first time). Slow. */
    static synchronized QuranAsr model(Context ctx) {
        if (asr != null || failed) return asr;
        try {
            // (qasr-1, qasr-2: the smaller models of earlier versions, no longer used)
            new File(ctx.getFilesDir(), "qasr-1.onnx").delete();
            new File(ctx.getFilesDir(), "qasr-2.onnx").delete();
            // (harakat-1: the vowel model of earlier versions; this model hears the vowels itself)
            new File(ctx.getFilesDir(), "harakat-1.onnx").delete();
            // the model is kept in the APK in parts (a file of the source repository may not pass 100 MB), joined
            // once; its mel filterbank goes beside it (QuranAsr reads "<name>.fb")
            copiedFile(ctx, "qasr/model.fb", "qasr-3.fb");
            File f = copiedFile(ctx, "qasr/model.onnx", "qasr-3.onnx");
            int cores = Runtime.getRuntime().availableProcessors();
            // more threads, a quicker decode each step, so the word lights sooner (an 8-core phone: about a quarter faster)
            asr = new QuranAsr(f.getAbsolutePath(), cores >= 8 ? 4 : cores >= 6 ? 2 : 1);
        } catch (Throwable e) {
            Log.e(TAG, "model failed", e);
            failed = true;
            why = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return asr;
    }

    /** An asset copied once to app storage (ONNX Runtime reads a file, so the model is not held twice in memory). */
    static File copiedFile(Context ctx, String asset, String name) throws Exception {
        File f = new File(ctx.getFilesDir(), name);
        if (!f.exists() || (f.length() < 1000000 && !name.endsWith(".fb"))) {
            File tmp = new File(ctx.getFilesDir(), name + ".tmp");
            // asset, or asset.0, asset.1, ... joined in order
            java.util.List<String> parts = new java.util.ArrayList<>();
            String dir = asset.contains("/") ? asset.substring(0, asset.lastIndexOf('/')) : "", base = asset.substring(dir.isEmpty() ? 0 : dir.length() + 1);
            String[] all = ctx.getAssets().list(dir);
            if (all != null && !java.util.Arrays.asList(all).contains(base))
                for (int i = 0; java.util.Arrays.asList(all).contains(base + "." + i); i++) parts.add(asset + "." + i);
            if (parts.isEmpty()) parts.add(asset);
            try (OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                for (String part : parts) {
                    try (InputStream in = ctx.getAssets().open(part)) {
                        int k;
                        while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
                    }
                }
            }
            if (f.exists()) f.delete();
            if (!tmp.renameTo(f)) throw new Exception("rename");
        }
        return f;
    }

    static String copied(Context ctx, String asset, String name) throws Exception {
        return copiedFile(ctx, asset, name).getAbsolutePath();
    }

    /**
     * A phrase ended: its audio is written (16-bit) to a file, and the app is told; the app hands the file to the
     * vowel check, in its own process. Each file is deleted once heard.
     */
    private void phrase(float[] a, int n, Thread me) {
        if (!checkVowels || thread != me) return;
        // (the new engine weighs the harakat itself, word by word as they are read: no second hearing of the phrase)
        if (!oldEngine) return;
        // a hot phone skips the vowel check (a second model, run after every phrase) until it cools down
        if (warm >= 2) return;
        int seq = ++phraseSeq;
        QuranAsr q = asr;
        if (q != null && q.fc) {
            // the FastConformer writes the harakat itself: the phrase is heard again whole, on a thread of its own
            // (the listener goes on), and what it wrote goes to the page as the phrase's vowels
            float[] copy = java.util.Arrays.copyOf(a, n);
            // the page keeps the words lit in this phrase under its number now (they are what the vowels are of)
            send(PHRASE, seq, null);
            vowelWork.execute(() -> {
                try {
                    if (thread != me || seq != phraseSeq) return;          // a newer phrase came: this one is moot
                    QuranAsr.Full r = q.full(copy, copy.length);
                    if (r == null) return;
                    String[] sym = new String[r.text.length()];
                    for (int i = 0; i < sym.length; i++) sym[i] = String.valueOf(r.text.charAt(i));
                    Bundle v = new Bundle();
                    v.putStringArray("sym", sym);
                    v.putFloatArray("prob", r.prob);
                    v.putBoolean("u", true);
                    send(VOWELS, seq, v);
                } catch (Throwable e) {
                    Log.e(TAG, "vowels", e);
                }
            });
            return;
        }
        // a file per phrase (64 names in turn): with only four, a vowel check four phrases behind read newer audio
        // and marked the vowels of the wrong words
        File f = new File(getCacheDir(), "phrase-" + (seq % 64) + ".pcm");
        byte[] buf = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            int v = Math.max(-32768, Math.min(32767, Math.round(a[i] * 32767f)));
            buf[2 * i] = (byte) v;
            buf[2 * i + 1] = (byte) (v >> 8);
        }
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(buf);
        } catch (Throwable e) {
            Log.e(TAG, "phrase audio", e);
            return;
        }
        Bundle b = new Bundle();
        b.putString("path", f.getAbsolutePath());
        b.putInt("n", n);
        send(PHRASE, seq, b);
    }

    private void send(int what, int arg1, Bundle data) {
        Messenger c = client;
        if (c == null) return;
        Message m = Message.obtain(null, what, arg1, 0);
        if (data != null) m.setData(data);
        try {
            c.send(m);
        } catch (RemoteException e) {
            on = false;
        }
    }

    private void begin(Messenger to) {
        end();
        thermalOn();
        client = to;
        on = true;
        Thread t = new Thread(() -> run(Thread.currentThread()), "anora-qasr");
        t.setPriority(Thread.MAX_PRIORITY - 1);
        thread = t;
        t.start();
    }

    private void end() {
        on = false;
        thermalOff();
        Thread t = thread;
        thread = null;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(800); } catch (InterruptedException ignored) {}
        }
    }

    // ---- the tape: the last 30 s heard, kept so a mistake card can play the reader's own reading back ----
    private final short[] tape = new short[QuranAsr.RATE * 30];
    private long tapeN = 0;

    private void tapeAdd(short[] pcm, int k) {
        synchronized (tape) {
            int at = (int) (tapeN % tape.length);
            int a = Math.min(k, tape.length - at);
            System.arraycopy(pcm, 0, tape, at, a);
            if (a < k) System.arraycopy(pcm, a, tape, 0, k - a);
            tapeN += k;
        }
    }

    /** the last ms of the tape as a 16 kHz mono 16-bit WAV (just a header when nothing was heard) */
    private byte[] clip(int ms) {
        int rate = QuranAsr.RATE;
        short[] out;
        synchronized (tape) {
            int n = (int) Math.min(tapeN, Math.min(tape.length, (long) rate * Math.max(500, Math.min(10000, ms)) / 1000));
            out = new short[n];
            long from = tapeN - n;
            for (int i = 0; i < n; i++) out[i] = tape[(int) ((from + i) % tape.length)];
        }
        int len = out.length * 2;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + len).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + len).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
            .putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
            .put(new byte[]{'d', 'a', 't', 'a'}).putInt(len);
        for (short v : out) b.putShort(v);
        return b.array();
    }

    private void run(Thread me) {
        QuranAsr a = model(this);
        if (thread != me || !on) return;
        if (a == null) {
            on = false;
            Bundle b = new Bundle();
            b.putString("why", why);
            send(READY, 0, b);
            return;
        }
        int rate = QuranAsr.RATE;
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord ar;
        try {
            // 4 s of buffer: the recorder keeps hearing while a decode runs
            ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, rate * 2 * 4));
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                ar.release();
                throw new IllegalStateException("mic");
            }
            ar.startRecording();
        } catch (Throwable e) {
            on = false;
            send(READY, 2, null);
            return;
        }
        send(READY, 1, null);
        Engine l = engine(a, new QuranListen.Out() {
            @Override
            public void heard(String text, boolean fin) {
                if (!on || thread != me) return;
                Bundle b = new Bundle();
                b.putString("text", text);
                b.putBoolean("fin", fin);
                send(HEARD, 0, b);
            }

            @Override
            public void phrase(float[] x, int n) {
                QasrService.this.phrase(x, n, me);
            }
        }, oldEngine, checkVowels);
        l.warm(warm);
        String[] ew = expectWords;
        if (ew != null) l.expect(ew, false);
        listen = l;
        // words that came in between are not lost
        if (expectWords != ew && expectWords != null) l.expect(expectWords, false);
        short[] pcm = new short[rate / 10];
        float[] x = new float[pcm.length];
        try {
            while (on && thread == me) {
                int k = ar.read(pcm, 0, pcm.length);
                if (k <= 0) {
                    if (k < 0) break;
                    continue;
                }
                for (int i = 0; i < k; i++) x[i] = pcm[i] / 32768f;
                tapeAdd(pcm, k);
                l.feed(x, k);
            }
            if (on && thread == me) send(ERROR, -2, null);
        } catch (Throwable e) {
            Log.e(TAG, "listen failed", e);
            if (thread == me) send(ERROR, -2, null);
        } finally {
            try { ar.stop(); } catch (Throwable ignored) {}
            ar.release();
            l.close();
            if (listen == l) listen = null;
        }
    }
}
