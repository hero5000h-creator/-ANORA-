package app.anora.quran;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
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
 * HEARD (data: text, fin), ERROR (arg1: -2 the microphone stream ended), PHRASE (arg1: number: a phrase
 * ended, older engine). VOWELS: the phrase's harakat as the FastConformer wrote them. JUDGED (data: ms, words, marked, fast):
 * how the harakat judge (MuaalemService) did in the session just ended.
 */
public class QasrService extends Service {

    static final int START = 1, STOP = 2, RESET = 3, EXPECT = 4, CLIP = 6;
    /** CLIPPED (arg1: the number of the request, data: wav): the last seconds heard, for the reader's own reading on a mistake card */
    static final int CLIPPED = 20;
    /** HINT (data: k = near | noisy | muted): something about the microphone's sound the reader can fix, at most once in 40 s each */
    static final int HINT = 21;
    /** TRANSCRIBE (data: path, replyTo): a recording on the phone heard whole, for «تسجيلاتي»; TCANCEL stops it.
     *  Replies TPROG (arg1: percent) as it goes and TDONE (data: w = words in the model's letters, ms = their starts,
     *  dur; or err) at the end. */
    static final int TRANSCRIBE = 8, TCANCEL = 9, TPROG = 22, TDONE = 23;
    private static volatile int tapeRun = 0;
    static final int READY = 10, HEARD = 11, ERROR = 12, PHRASE = 13, VOWELS = 14, JUDGED = 15;
    static final String TAG = "qasr";
    static final String SELFTEST = "app.anora.quran.QASR_SELFTEST";

    private static QuranAsr asr;
    private static boolean failed = false;
    /** follow-along (older engine): each phrase is heard again for its harakat */
    private volatile boolean checkVowels = false;
    private volatile int phraseSeq = 0;
    /** the larger model's vowel check, one phrase at a time, beside the listener */
    private final java.util.concurrent.ExecutorService vowelWork = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static String why = "";

    private volatile boolean on = false;
    private volatile Messenger client;
    /** the follow-along engine in use: the walk over the page's words (QuranTrack), or the older one (QuranListen) */
    public interface Engine {
        void reset();
        void expect(String[] words, String[] sounds, boolean back);
        void feed(float[] x, int n) throws Exception;
        void warm(int w);
        default void close() {}
    }

    /** What listens is ready to: null, or why it cannot. Slow; on the listener's own thread. */
    protected String ready() {
        return model(this) != null ? null : why;
    }

    protected Engine engine(QuranListen.Out out, boolean old, boolean vowels) {
        QuranAsr a = asr;
        track = null;
        if (old) {
            QuranListen l = new QuranListen(a, out);
            return new Engine() {
                public void reset() { l.reset(); }
                public void expect(String[] w, String[] s, boolean back) { l.expect(w, back); }
                public void feed(float[] x, int n) throws Exception { l.feed(x, n); }
                public void warm(int w) { l.warm = w; }
            };
        }
        QuranTrack t = new QuranTrack(a, out);
        t.vowels = vowels;
        track = t;
        // (a look takes its time on a thread of its own: the microphone's thread keeps the page's cursor moving)
        t.async();
        return new Engine() {
            public void close() { t.close(); }
            public void reset() { t.reset(); }
            public void expect(String[] w, String[] s, boolean back) { t.expect(w, s, back); }
            public void feed(float[] x, int n) throws Exception { t.feed(x, n); }
            public void warm(int w) { t.warm = w; }
        };
    }

    private volatile Engine listen;
    private volatile boolean oldEngine = false;
    /** the words due next (follow-along); kept for a listener that starts after they came */
    private volatile String[] expectWords = null, expectSounds = null;

    // ---- the harakat judge beside the listener (MuaalemService, a process of its own) ----
    /** the follow-along engine it answers to */
    private volatile QuranTrack track;
    private volatile boolean askJudge = false;
    private boolean judgeBound = false;
    private volatile Messenger judgeSvc;
    /** set while the judge is ready and keeping up: the audio goes to it too */
    private volatile Messenger judge;

    private final ServiceConnection judgeConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder b) {
            judgeSvc = new Messenger(b);
            if (on && askJudge) judgeSend(MuaalemService.OPEN, 0, 0, null);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            // its process ended: the engine weighs the harakat itself again
            judge = null;
            judgeSvc = null;
            judgeUnbind();
            // (Android writes down why a process ended a moment later)
            new Handler(Looper.getMainLooper()).postDelayed(() -> MuaalemService.died(QasrService.this), 1200);
        }
    };

    private void judgeOpen() {
        judge = null;
        if (!askJudge || oldEngine || !checkVowels || MuaalemService.crashes(this) > 1 || !MuaalemService.here(this)) return;
        if (judgeSvc != null) {
            judgeSend(MuaalemService.OPEN, 0, 0, null);
            return;
        }
        if (judgeBound) return;
        try {
            judgeBound = bindService(new Intent(this, MuaalemService.class), judgeConn, Context.BIND_AUTO_CREATE);
        } catch (Throwable e) {
            Log.w(TAG, "harakat judge", e);
        }
    }

    private void judgeUnbind() {
        if (!judgeBound) return;
        judgeBound = false;
        try { unbindService(judgeConn); } catch (Throwable ignored) {}
    }

    private void judgeSend(int what, int a, int b, Bundle d) {
        Messenger s = judgeSvc;
        if (s == null) return;
        Message m = Message.obtain(null, what, a, b);
        m.replyTo = inbox;
        if (d != null) m.setData(d);
        try {
            s.send(m);
        } catch (RemoteException e) {
            judge = null;
        }
    }

    private void judgeAsk(Muaalem.Ask a) {
        Bundle b = new Bundle();
        b.putStringArray("ph", a.ph);
        b.putLong("from", a.from);
        b.putLong("end", a.end);
        judgeSend(MuaalemService.ASK, a.id, a.k, b);
    }

    /** The listener's thread: the same audio for the judge. A hot phone rests it (a second model all along). */
    private void judgeHear(short[] pcm, int n, long at) {
        QuranTrack t = track;
        if (t == null) return;
        boolean use = judge != null && warm < 2;
        if (use == (t.judge == null)) t.judge = use ? this::judgeAsk : null;
        if (!use) return;
        byte[] x = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            x[2 * i] = (byte) pcm[i];
            x[2 * i + 1] = (byte) (pcm[i] >> 8);
        }
        Bundle b = new Bundle();
        b.putByteArray("x", x);
        b.putLong("at", at);
        judgeSend(MuaalemService.PCM, 0, 0, b);
    }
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

    // ---- Tilawa v6 as a second judge of the harakat (TilawaLink; trial builds only), a process of its own ----
    private volatile boolean tlWant = false;
    private boolean tlBound = false;
    private volatile Messenger tlSvc;
    /** set while it is ready: the audio goes to it too */
    private volatile boolean tlReady = false;
    private int tlAyah = -1, tlWord = -1;

    private final ServiceConnection tlConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder b) {
            tlSvc = new Messenger(b);
            if (on && tlWant) tlOpenNow();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            tlReady = false;
            tlSvc = null;
            tlUnbind();
        }
    };

    private void tlOpen() {
        tlReady = false;
        if (!tlWant || oldEngine || !checkVowels || !TilawaLink.here(this)) return;
        if (tlSvc != null) {
            tlOpenNow();
            return;
        }
        if (tlBound) return;
        try {
            tlBound = bindService(TilawaLink.intent(this), tlConn, Context.BIND_AUTO_CREATE);
        } catch (Throwable e) {
            Log.w(TAG, "tilawa", e);
        }
    }

    private void tlOpenNow() {
        tlSend(TilawaLink.OPEN, 0, 0, null);
        if (tlAyah > 0) tlSend(TilawaLink.PLACE, tlAyah, tlWord, null);
    }

    private void tlUnbind() {
        if (!tlBound) return;
        tlBound = false;
        try { unbindService(tlConn); } catch (Throwable ignored) {}
    }

    private void tlSend(int what, int a, int b, Bundle d) {
        Messenger s = tlSvc;
        if (s == null) return;
        Message m = Message.obtain(null, what, a, b);
        m.replyTo = inbox;
        if (d != null) m.setData(d);
        try {
            s.send(m);
        } catch (RemoteException e) {
            tlReady = false;
        }
    }

    /** the word due on the page ("ayah:word"), for the passage Tilawa follows */
    private void tlPlace(String at) {
        if (at == null) return;
        int c = at.indexOf(':');
        if (c <= 0) return;
        try {
            tlAyah = Integer.parseInt(at.substring(0, c));
            tlWord = Integer.parseInt(at.substring(c + 1));
        } catch (NumberFormatException e) {
            return;
        }
        if (tlWant) tlSend(TilawaLink.PLACE, tlAyah, tlWord, null);
    }

    /** The listener's thread: the same audio for Tilawa. A very hot phone rests it. */
    private void tlHear(short[] pcm, int n) {
        if (!tlReady || warm >= 3) return;
        byte[] x = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            x[2 * i] = (byte) pcm[i];
            x[2 * i + 1] = (byte) (pcm[i] >> 8);
        }
        Bundle b = new Bundle();
        b.putByteArray("x", x);
        tlSend(TilawaLink.PCM, 0, 0, b);
    }

    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), m -> {
        switch (m.what) {
            case START:
                checkVowels = (m.arg1 & 1) != 0;
                askJudge = (m.arg1 & 2) != 0;
                tlWant = (m.arg1 & 4) != 0;
                oldEngine = m.arg2 == 1;
                begin(m.replyTo);
                return true;
            case STOP:
                end();
                return true;
            case TRANSCRIBE: {
                final String path = m.getData() == null ? null : m.getData().getString("path");
                final Messenger to = m.replyTo;
                final int run = ++tapeRun;
                new Thread(() -> transcribe(path, to, run), "anora-tape").start();
                return true;
            }
            case TCANCEL:
                tapeRun++;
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
                judgeSend(MuaalemService.RESET, 0, 0, null);
                tlSend(TilawaLink.RESET, 0, 0, null);
                return true;
            case EXPECT:
                String[] w = m.getData().getStringArray("words");
                expectSounds = m.getData().getStringArray("sounds");
                expectWords = w;
                tlPlace(m.getData().getString("at"));
                Engine e = listen;
                if (e != null) e.expect(w, expectSounds, m.getData().getBoolean("back", false));
                return true;
            case MuaalemService.READY:
                judge = m.arg1 == 1 && on ? judgeSvc : null;
                return true;
            case MuaalemService.SLOW:
                Log.w(TAG, "harakat judge too slow on this phone");
                judge = null;
                return true;
            case MuaalemService.WRONG:
                QuranTrack t = track;
                if (t != null && judge != null) t.wrongVowel(m.arg1, m.arg2, m.getData().getChar("said"), m.getData().getBoolean("sure"));
                return true;
            case TilawaLink.READY:
                tlReady = m.arg1 == 1 && on;
                return true;
            case TilawaLink.VERDICT: {
                // straight to the page, as the follow-along's own verdicts go
                Messenger c = client;
                if (!on || c == null) return true;
                Bundle b = new Bundle();
                b.putString("text", "=" + m.getData().getString("text"));
                b.putBoolean("fin", false);
                send(HEARD, 0, b);
                return true;
            }
            case MuaalemService.STATS:
                send(JUDGED, 0, m.getData());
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
        judgeUnbind();
        tlUnbind();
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

    /** A phrase ended (older engine): the FastConformer hears it again whole for its harakat (VOWELS). */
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
        // (a model that does not write the harakat itself: the phrase is not checked again; the separate vowel check
        // of earlier versions, HarakatService, and its model are gone)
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
        judgeOpen();
        tlOpen();
        Thread t = new Thread(() -> run(Thread.currentThread()), "anora-qasr");
        t.setPriority(Thread.MAX_PRIORITY - 1);
        thread = t;
        t.start();
    }

    private void end() {
        on = false;
        judge = null;
        judgeSend(MuaalemService.CLOSE, 0, 0, null);
        tlReady = false;
        tlSend(TilawaLink.CLOSE, 0, 0, null);
        tlAyah = -1;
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
        String cannot = ready();
        if (thread != me || !on) return;
        if (cannot != null) {
            on = false;
            Bundle b = new Bundle();
            b.putString("why", cannot);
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
        Engine l = engine(new QuranListen.Out() {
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
        if (ew != null) l.expect(ew, expectSounds, false);
        listen = l;
        // words that came in between are not lost
        if (expectWords != ew && expectWords != null) l.expect(expectWords, expectSounds, false);
        MicCheck mic = new MicCheck();
        short[] pcm = new short[rate / 10];
        float[] x = new float[pcm.length];
        long at = 0;
        try {
            while (on && thread == me) {
                int k = ar.read(pcm, 0, pcm.length);
                if (k <= 0) {
                    if (k < 0) break;
                    continue;
                }
                for (int i = 0; i < k; i++) x[i] = pcm[i] / 32768f;
                judgeHear(pcm, k, at);
                tlHear(pcm, k);
                at += k;
                tapeAdd(pcm, k);
                String h = mic.chunk(pcm, k);
                if (h != null) {
                    Bundle hb = new Bundle();
                    hb.putString("k", h);
                    send(HINT, 0, hb);
                }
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

    /**
     * The microphone's sound, a tenth of a second at a time (Mn 2026-12-27, from Ilmify): too close (the reading is clipped),
     * a noisy room (the quiet between words stays loud), or no sound at all (a muted or covered microphone). Each is told
     * once, and again only after 40 s.
     */
    private static void tapeSend(Messenger to, int what, int arg1, Bundle b) {
        if (to == null) return;
        Message m = Message.obtain(null, what, arg1, 0);
        if (b != null) m.setData(b);
        try { to.send(m); } catch (RemoteException ignored) {}
    }

    /** «تسجيلاتي»: the file decoded to 16 kHz mono, heard in windows of 16 s that overlap by 2 s; each word is kept by the
     *  window in whose middle it starts, with its start in ms. */
    private void transcribe(String path, Messenger to, int run) {
        Bundle out = new Bundle();
        try {
            float[] x = Tape.decode(path, QuranAsr.RATE, () -> tapeRun != run, pc -> tapeSend(to, TPROG, pc / 4, null));
            if (tapeRun != run) return;
            if (x == null || x.length < QuranAsr.RATE * 2) { out.putString("err", "short"); tapeSend(to, TDONE, 0, out); return; }
            QuranAsr a = model(this);
            if (a == null) { out.putString("err", "model"); tapeSend(to, TDONE, 0, out); return; }
            final int R = QuranAsr.RATE, WIN = 16 * R, HOP = 14 * R, EDGE = R;
            java.util.ArrayList<String> words = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> ms = new java.util.ArrayList<>();
            float[] win = new float[WIN];
            for (int ws = 0; ws < x.length; ws += HOP) {
                if (tapeRun != run) return;
                int n = Math.min(WIN, x.length - ws);
                if (n < R / 2) break;
                double e = 0;
                for (int i = 0; i < n; i++) { win[i] = x[ws + i]; e += x[ws + i] * x[ws + i]; }
                tapeSend(to, TPROG, 25 + (int) (75L * ws / x.length), null);
                if (Math.sqrt(e / n) < 0.004) continue;          // silence
                float[][] lp = a.scores(win, n);
                if (lp == null || lp.length == 0) continue;
                double fms = n * 1000.0 / R / lp.length;
                long lo = ws == 0 ? 0 : ws + EDGE, hi = ws + HOP + EDGE;
                StringBuilder w = new StringBuilder();
                int prev = -1, wStart = -1;
                for (int f = 0; f <= lp.length; f++) {
                    int best = QuranAsr.TOKEN_BLANK;
                    if (f < lp.length) {
                        float[] p = lp[f];
                        for (int k = 1; k < p.length; k++) if (p[k] > p[best]) best = k;
                    }
                    boolean end = f == lp.length || (best != prev && best == QuranAsr.TOKEN_WORD);
                    if (end && w.length() > 0) {
                        long at = ws + (long) (wStart * fms * R / 1000);
                        if (at >= lo && at < hi) { words.add(w.toString()); ms.add((int) (at * 1000L / R)); }
                        w.setLength(0);
                        wStart = -1;
                    }
                    if (f < lp.length && best != prev && best != QuranAsr.TOKEN_BLANK && best != QuranAsr.TOKEN_WORD && best - 1 < 29) {
                        if (w.length() == 0) wStart = f;
                        w.append(QuranAsr.letter(best));
                    }
                    prev = best;
                }
            }
            if (tapeRun != run) return;
            int[] m = new int[ms.size()];
            for (int i = 0; i < m.length; i++) m[i] = ms.get(i);
            out.putStringArray("w", words.toArray(new String[0]));
            out.putIntArray("ms", m);
            out.putInt("dur", (int) (x.length * 1000L / R));
            tapeSend(to, TDONE, 0, out);
        } catch (Throwable e) {
            Log.e(TAG, "tape", e);
            out.putString("err", e.getClass().getSimpleName());
            tapeSend(to, TDONE, 0, out);
        }
    }

    static final class MicCheck {
        long n, quietFrom = -1;
        int clipRun, loudFloorRun;
        double peakSince;
        final double[] rmsWin = new double[50];
        final java.util.HashMap<String, Long> told = new java.util.HashMap<>();

        String chunk(short[] p, int k) {
            n++;
            long e = 0;
            int peak = 0, clip = 0;
            for (int i = 0; i < k; i++) {
                int v = Math.abs((int) p[i]);
                e += (long) v * v;
                if (v > peak) peak = v;
                if (v >= 32000) clip++;
            }
            double rms = Math.sqrt((double) e / Math.max(1, k)) / 32768.0;
            rmsWin[(int) (n % rmsWin.length)] = rms;
            peakSince = Math.max(peakSince, peak);
            // clipped: more than a few samples at full scale in three chunks out of the last few
            clipRun = clip > k / 400 ? clipRun + 1 : Math.max(0, clipRun - 1);
            if (clipRun >= 3) { clipRun = 0; return tell("near"); }
            // muted: four seconds after the start and still almost nothing at all
            if (n == 40 && peakSince < 40) return tell("muted");
            // noisy: the quietest tenth of a second in the last five is still loud, for five seconds more (a reader always breathes)
            if (n >= rmsWin.length) {
                double lo = 1;
                for (double r : rmsWin) lo = Math.min(lo, r);
                loudFloorRun = lo > 0.035 ? loudFloorRun + 1 : 0;
                if (loudFloorRun >= 50) { loudFloorRun = 0; return tell("noisy"); }
            }
            return null;
        }

        String tell(String k) {
            Long t = told.get(k);
            if (t != null && n - t < 400) return null;
            told.put(k, n);
            return k;
        }
    }
}
