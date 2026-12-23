package app.anora.quran;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.Map;
import org.tensorflow.lite.Interpreter;

/**
 * The harakat judge (Muaalem) in a process of its own (":muaalem", see the manifest). LiteRT is native code: if it
 * ever fails on some phone's processor only this process ends, and the follow-along goes on weighing the harakat with
 * its own model.
 *
 * Messages from QasrService: OPEN (replyTo = where to answer), PCM (data: x, 16-bit audio; at, the number of its first
 * sample), ASK (data: a word read, see Muaalem.Ask), RESET, CLOSE.
 * Messages back: READY (arg1: 1 ready, 0 the model cannot run here), WRONG (arg1: the ask's number, arg2: the symbol,
 * data: said, the vowel heard), SLOW (this phone cannot keep up), STATS (data).
 */
public class MuaalemService extends Service {

    static final int OPEN = 31, PCM = 32, ASK = 33, RESET = 34, CLOSE = 35;
    static final int READY = 41, WRONG = 42, SLOW = 43, STATS = 44;
    static final String SELFTEST = "app.anora.quran.MUAALEM_SELFTEST";
    private static final String TAG = "muaalem";
    private static final String MODEL = "muaalem/model.tflite", MEL = "muaalem/mel.tflite";
    /** audio waiting longer than this is dropped: a judge that far behind the reader helps no one */
    private static final int LATE_MS = 3000;

    private static LiteRt net;
    private static boolean failed = false;
    private HandlerThread work;
    private Messenger inbox, client;
    private Muaalem judge;
    private int late = 0;

    /** Whether this build carries the model at all. */
    static boolean here(Context ctx) {
        try (AssetFileDescriptor f = ctx.getAssets().openFd(MODEL)) {
            return f.getLength() > 0;
        } catch (Throwable e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ what happened on this phone before

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("muaalem", Context.MODE_PRIVATE);
    }

    /** How many times the judge crashed here with this version of the app: 1, it is tried with the plain kernels;
     *  2 or more, it is not tried again. */
    static int crashes(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.getInt("version", 0) == BuildConfig.VERSION_CODE ? p.getInt("crashes", 0) : 0;
    }

    /** The judge's process ended by itself: counted when it crashed, not when the system ended it. */
    static void died(Context ctx) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(ctx.getPackageName(), 0, 16)) {
                    if (e.getProcessName() == null || !e.getProcessName().endsWith(":muaalem")) continue;
                    int r = e.getReason();
                    Log.w(TAG, "ended: " + r + " " + e.getStatus() + " " + e.getDescription());
                    if (r != ApplicationExitInfo.REASON_CRASH_NATIVE && r != ApplicationExitInfo.REASON_CRASH && r != ApplicationExitInfo.REASON_ANR) return;
                    break;
                }
            } catch (Throwable ignored) {}
        }
        prefs(ctx).edit().putInt("crashes", crashes(ctx) + 1).putInt("version", BuildConfig.VERSION_CODE).apply();
    }

    /** SME phones (Galaxy S26 Ultra): ONNX Runtime's SME kernels, the same family LiteRT's fast path carries, ended the
     *  word recogniser there, so these phones use LiteRT's plain kernels. */
    private static boolean sme() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/cpuinfo"))) {
            for (String l; (l = r.readLine()) != null; ) if (l.startsWith("Features") && (l + " ").matches(".*\\ssme\\d*\\s.*")) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    // ------------------------------------------------------------------ the model on LiteRT

    static final class LiteRt implements Muaalem.Net {
        private final Interpreter mel, model;
        private final ByteBuffer pcm = floats(Muaalem.PCM), pcmN = ints(1), melOut = floats(Muaalem.MEL);
        private final ByteBuffer x = floats(Muaalem.IN), logits = floats(Muaalem.LOGITS);
        private ByteBuffer c1 = floats(17 * 78 * 512), c1n = floats(17 * 78 * 512), c2 = floats(17 * 512 * 8), c2n = floats(17 * 512 * 8), n = ints(1), nn = ints(1);
        final boolean fast;

        LiteRt(Context ctx, boolean fast) throws Exception {
            this.fast = fast;
            int cores = Runtime.getRuntime().availableProcessors();
            mel = new Interpreter(asset(ctx, MEL), new Interpreter.Options().setNumThreads(1).setUseXNNPACK(fast));
            model = new Interpreter(asset(ctx, MODEL), new Interpreter.Options().setNumThreads(fast ? (cores >= 8 ? 2 : 1) : (cores >= 8 ? 3 : 2)).setUseXNNPACK(fast));
            pcmN.putInt(0, Muaalem.PCM);
        }

        private static ByteBuffer floats(int k) {
            return ByteBuffer.allocateDirect(k * 4).order(ByteOrder.nativeOrder());
        }

        private static ByteBuffer ints(int k) {
            return floats(k);
        }

        /** The file read in place inside the APK (kept uncompressed there): no copy on the phone's storage. */
        private static ByteBuffer asset(Context ctx, String name) throws Exception {
            try (AssetFileDescriptor f = ctx.getAssets().openFd(name); FileInputStream in = new FileInputStream(f.getFileDescriptor())) {
                return in.getChannel().map(FileChannel.MapMode.READ_ONLY, f.getStartOffset(), f.getDeclaredLength());
            }
        }

        @Override
        public void mel(float[] a, float[] out) {
            pcm.clear();
            pcm.asFloatBuffer().put(a, 0, Muaalem.PCM);
            Map<Integer, Object> o = new HashMap<>();
            o.put(0, melOut);
            melOut.clear();
            pcmN.rewind();
            mel.runForMultipleInputsOutputs(new Object[] { pcm, pcmN }, o);
            melOut.rewind();
            melOut.asFloatBuffer().get(out, 0, Muaalem.MEL);
        }

        @Override
        public void step(float[] m, float[] out) {
            x.clear();
            x.asFloatBuffer().put(m, 0, Muaalem.IN);
            for (ByteBuffer b : new ByteBuffer[] { logits, c1, c1n, c2, c2n, n, nn }) b.clear();
            Map<Integer, Object> o = new HashMap<>();
            o.put(4, logits);
            o.put(12, c1n);
            o.put(13, c2n);
            o.put(14, nn);
            model.runForMultipleInputsOutputs(new Object[] { x, c1, c2, n }, o);
            logits.rewind();
            logits.asFloatBuffer().get(out, 0, Muaalem.LOGITS);
            ByteBuffer y = c1; c1 = c1n; c1n = y;
            y = c2; c2 = c2n; c2n = y;
            y = n; n = nn; nn = y;
        }

        @Override
        public void reset() {
            for (ByteBuffer b : new ByteBuffer[] { c1, c2, n }) {
                b.clear();
                while (b.remaining() >= 8) b.putLong(0);
                while (b.hasRemaining()) b.put((byte) 0);
                b.clear();
            }
        }
    }

    private static synchronized LiteRt net(Context ctx) {
        if (net != null || failed) return net;
        try {
            long t0 = SystemClock.elapsedRealtime();
            net = new LiteRt(ctx, crashes(ctx) == 0 && !sme());
            Log.i(TAG, "loaded in " + (SystemClock.elapsedRealtime() - t0) + " ms, " + (net.fast ? "fast" : "plain") + " kernels");
        } catch (Throwable e) {
            Log.e(TAG, "model failed", e);
            failed = true;
        }
        return net;
    }

    // ------------------------------------------------------------------ the service

    @Override
    public void onCreate() {
        super.onCreate();
        work = new HandlerThread("anora-muaalem", Process.THREAD_PRIORITY_DEFAULT);
        work.start();
        inbox = new Messenger(new Handler(work.getLooper(), this::take));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return inbox.getBinder();
    }

    @Override
    public void onDestroy() {
        if (work != null) work.quitSafely();
        super.onDestroy();
    }

    private boolean take(Message m) {
        try {
            switch (m.what) {
                case OPEN: {
                    client = m.replyTo;
                    LiteRt n = net(this);
                    late = 0;
                    judge = n == null ? null : new Muaalem(n, (id, pos, said, sure) -> {
                        Bundle b = new Bundle();
                        b.putChar("said", said);
                        b.putBoolean("sure", sure);
                        send(WRONG, id, pos, b);
                    });
                    send(READY, n == null ? 0 : 1, 0, null);
                    return true;
                }
                case PCM: {
                    if (judge == null) return true;
                    if (SystemClock.uptimeMillis() - m.getWhen() > LATE_MS) {
                        // (once may be the phone busy elsewhere; again and again, the phone is too slow for it)
                        if (++late == 20) send(SLOW, 0, 0, null);
                        return true;
                    }
                    byte[] a = m.getData().getByteArray("x");
                    if (a == null) return true;
                    float[] x = new float[a.length / 2];
                    for (int i = 0; i < x.length; i++) x[i] = (short) ((a[2 * i + 1] << 8) | (a[2 * i] & 255)) / 32768f;
                    judge.feed(x, x.length, m.getData().getLong("at"));
                    return true;
                }
                case ASK: {
                    if (judge == null) return true;
                    Bundle b = m.getData();
                    Muaalem.Ask q = new Muaalem.Ask();
                    q.id = m.arg1;
                    q.k = m.arg2;
                    q.ph = b.getStringArray("ph");
                    q.from = b.getLong("from");
                    q.end = b.getLong("end");
                    if (q.ph != null) judge.ask(q);
                    return true;
                }
                case RESET:
                    if (judge != null) judge.reset();
                    return true;
                case CLOSE: {
                    Muaalem j = judge;
                    judge = null;
                    if (j == null || j.steps == 0) return true;
                    Bundle b = new Bundle();
                    b.putInt("ms", (int) (j.netNs / 1000000 / j.steps));
                    b.putInt("words", j.judged);
                    b.putInt("marked", j.marked);
                    b.putBoolean("fast", net != null && net.fast);
                    Log.i(TAG, "session: " + b.getInt("ms") + " ms a step of 520, " + j.judged + " words, " + j.marked + " marked, " + late + " late");
                    send(STATS, 0, 0, b);
                    return true;
                }
                default:
                    return false;
            }
        } catch (Throwable e) {
            Log.e(TAG, "judge failed", e);
            judge = null;
            failed = true;
            send(READY, 0, 0, null);
            return true;
        }
    }

    private void send(int what, int a, int b, Bundle d) {
        Messenger c = client;
        if (c == null) return;
        Message m = Message.obtain(null, what, a, b);
        if (d != null) m.setData(d);
        try {
            c.send(m);
        } catch (RemoteException e) {
            client = null;
            judge = null;
        }
    }

    /** Debuggable builds only (CI): a few seconds of noise through both networks, the time logged. */
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if ((BuildConfig.CI_SELFTEST || (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) && intent != null && SELFTEST.equals(intent.getAction())) {
            new Handler(work.getLooper()).post(() -> {
                try {
                    LiteRt n = net(this);
                    if (n == null) {
                        Log.e(TAG, "selftest: model failed to load");
                    } else {
                        Muaalem j = new Muaalem(n, (id, pos, said, sure) -> {});
                        java.util.Random r = new java.util.Random(1);
                        float[] x = new float[1600];
                        for (int c = 0; c < 60; c++) {
                            for (int i = 0; i < x.length; i++) x[i] = (float) (r.nextGaussian() * 0.1);
                            j.feed(x, x.length, c * 1600L);
                        }
                        Log.i(TAG, "selftest ok steps=" + j.steps + " ms=" + j.netNs / 1000000 / Math.max(1, j.steps));
                    }
                } catch (Throwable e) {
                    Log.e(TAG, "selftest failed", e);
                }
                stopSelf(startId);
            });
        }
        return START_NOT_STICKY;
    }
}
