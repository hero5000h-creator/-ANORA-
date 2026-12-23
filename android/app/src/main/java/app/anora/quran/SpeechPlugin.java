package app.anora.quran;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.util.ArrayList;
import java.util.List;

/**
 * Listens while the user recites (from memory, or following the page).
 *
 * First choice: the app's own Quran recogniser (quran-asr-small, in assets/qasr), which runs on the phone with
 * no internet and knows recitation (madd, ghunna, waqf) far better than a general Arabic recogniser. It emits the
 * same "heard" events, with engine "q": the bare Uthmani letters of each word, given out word by word.
 *
 * Otherwise (model missing, or the phone cannot run it): The Android WebView has no speech recognition of its own,
 * so this uses the phone's recogniser (Arabic) and keeps restarting it after each pause until stopped.
 * Emits "heard" {text, final}: partial text while speaking, then the final text of each phrase.
 */
@CapacitorPlugin(name = "Speech", permissions = { @Permission(alias = "mic", strings = { Manifest.permission.RECORD_AUDIO }) })
public class SpeechPlugin extends Plugin {

    private SpeechRecognizer rec;
    private boolean running = false;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** The next hidden words of the page, in plain spelling: the recogniser is asked to lean towards them. */
    private ArrayList<String> bias = new ArrayList<>();
    /** Listen on the phone itself, with no internet: set after a network failure (or asked for by the page);
     *  needs Google's Arabic offline speech pack, which Android 13+ is asked to download when it is missing. */
    private boolean offline = false;
    private boolean askedModel = false;
    /** Android 13+: the phone's own Arabic recogniser, in one continuous (segmented) session. It never stops between
     *  phrases, so nothing is lost while a new session starts, and it needs no internet. Chosen when the Arabic
     *  on-device pack is installed; otherwise the usual recogniser with a restart after each phrase. */
    private boolean device = false;
    private String devLang = "ar-SA";
    private int devFails = 0;
    /** follow-along reading: quicker phrase ends (the page follows each word, it does not wait for whole phrases) */
    private boolean quick = false;

    /* ---- the app's own Quran recogniser, in its own process (QasrService) ---- */
    private static boolean qasrFailed = false;
    private boolean qOn = false;
    private PluginCall qCall;
    private Messenger svc;
    private boolean bound = false;
    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), this::fromQasr));
    private final Runnable unbindLater = this::unbindQasr;

    /* ---- the vowel check, in a process of its own (HarakatService): its failure never stops the word recogniser ---- */
    private static boolean hFailed = false;
    private Messenger hSvc;
    private boolean hBound = false;
    /** a phrase that came while the vowel check was connecting */
    private Message hWaiting;

    private final ServiceConnection hConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder b) {
            try {
                b.linkToDeath(() -> main.post(SpeechPlugin.this::harakatDied), 0);
            } catch (RemoteException e) {
                harakatDied();
                return;
            }
            hSvc = new Messenger(b);
            Message w = hWaiting;
            hWaiting = null;
            if (w != null) hSend(w);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            hSvc = null;
        }
    };

    /** Main thread: hand a phrase's audio to the vowel check. */
    private void hearVowels(int seq, Bundle d) {
        // (no audio: the recogniser heard the vowels itself, the larger model)
        if (hFailed || d == null || d.getString("path") == null) return;
        Message m = Message.obtain(null, HarakatService.HEAR, seq, 0);
        m.setData(d);
        m.replyTo = inbox;
        if (hSvc != null) {
            hSend(m);
            return;
        }
        hWaiting = m;
        if (hBound) return;
        try {
            hBound = getContext().bindService(new Intent(getContext(), HarakatService.class), hConn, Context.BIND_AUTO_CREATE);
        } catch (Throwable e) {
            hBound = false;
        }
        if (!hBound) hFailed = true;
    }

    private void hSend(Message m) {
        try {
            hSvc.send(m);
        } catch (Throwable e) {
            harakatDied();
        }
    }

    /** The vowel check's process ended: if it crashed, it is not tried again with this app version. The word
     *  recogniser carries on either way. */
    private void harakatDied() {
        hSvc = null;
        hWaiting = null;
        if (hBound) {
            try { getContext().unbindService(hConn); } catch (Throwable ignored) {}
            hBound = false;
        }
        if (hFailed) return;
        hFailed = true;
        main.postDelayed(() -> {
            String why = exitReason(":harakat");
            if (crashed(why)) prefs().edit().putLong("harakatDead", appVersion()).putString("harakatWhy", why).apply();
            else hFailed = false;
        }, 1200);
    }

    private void unbindHarakat() {
        hWaiting = null;
        if (!hBound) return;
        hBound = false;
        hSvc = null;
        try { getContext().unbindService(hConn); } catch (Throwable ignored) {}
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder b) {
            try {
                b.linkToDeath(() -> main.post(SpeechPlugin.this::qasrDied), 0);
            } catch (RemoteException e) {
                qasrDied();
                return;
            }
            svc = new Messenger(b);
            if (qOn) qSend(QasrService.START);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            svc = null;
        }
    };

    /** The recogniser's process ended on its own: carry on listening with the phone's recogniser. If it crashed
     *  (it can fail natively on some processor), it is never tried again with this app version; if the system
     *  ended it (low on memory), the next start tries it again. */
    private void qasrDied() {
        svc = null;
        if (bound) {
            try { getContext().unbindService(conn); } catch (Throwable ignored) {}
            bound = false;
        }
        if (qasrFailed) return;
        qasrFailed = true;
        boolean listening = qOn;
        // Android records why the process ended a moment later
        main.postDelayed(() -> {
            String why = exitReason();
            if (crashed(why)) {
                prefs().edit().putLong("qasrDead", appVersion()).putString("qasrWhy", why).apply();
                fellBack(why, false);
            } else {
                qasrFailed = false;
                if (listening) fellBack(why, true);
            }
        }, 1200);
        if (!qOn) return;
        qOn = false;
        PluginCall c = qCall;
        qCall = null;
        googleBegin(c);
    }

    /** Whether the last exitReason() found the record of how the process ended. */
    private boolean reasonFound = false;

    /** A crash of the recogniser itself, not the system ending it; no record counts as a crash (the safe side).
     *  Before Android 11 there is never a record: the system closing a large process for memory must not turn
     *  the recogniser off for good, so there it is always tried again. */
    private boolean crashed(String why) {
        if (Build.VERSION.SDK_INT < 30) return false;
        return !reasonFound || why == null || why.startsWith("crash") || why.startsWith("anr");
    }

    /** Tells the page that the phone's recogniser listens in place of the own one, and why (shown once). */
    private void fellBack(String why, boolean again) {
        JSObject o = new JSObject();
        o.put("code", -3);
        o.put("again", again);
        o.put("why", why == null ? "" : why);
        notifyListeners("error", o);
    }

    /** Why the recogniser's process ended last (Android 11+), e.g. "crash_native SIGSEGV". */
    private String exitReason() {
        return exitReason(":qasr");
    }

    private String exitReason(String proc) {
        reasonFound = false;
        if (Build.VERSION.SDK_INT < 30) return "";
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            for (android.app.ApplicationExitInfo e : am.getHistoricalProcessExitReasons(getContext().getPackageName(), 0, 16)) {
                if (e.getProcessName() == null || !e.getProcessName().endsWith(proc)) continue;
                String r;
                switch (e.getReason()) {
                    case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: r = "crash_native"; break;
                    case android.app.ApplicationExitInfo.REASON_CRASH: r = "crash"; break;
                    case android.app.ApplicationExitInfo.REASON_LOW_MEMORY: r = "low_memory"; break;
                    case android.app.ApplicationExitInfo.REASON_SIGNALED: r = "signaled"; break;
                    case android.app.ApplicationExitInfo.REASON_ANR: r = "anr"; break;
                    case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: r = "excessive"; break;
                    default: r = "reason" + e.getReason();
                }
                String d = e.getDescription();
                reasonFound = true;
                return r + " " + e.getStatus() + (d != null && !d.isEmpty() ? " " + d : "") + " " + Build.MODEL;
            }
        } catch (Throwable ignored) {}
        return Build.MODEL;
    }

    private android.content.SharedPreferences prefs() {
        return getContext().getSharedPreferences("speech", Context.MODE_PRIVATE);
    }

    private long appVersion() {
        try {
            android.content.pm.PackageInfo p = getContext().getPackageManager().getPackageInfo(getContext().getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Throwable e) {
            return 0;
        }
    }

    @Override
    public void load() {
        // the recogniser failed on this phone with this app version: a new version tries again
        if (prefs().getLong("qasrDead", -1) == appVersion()) qasrFailed = true;
        if (prefs().getLong("harakatDead", -1) == appVersion()) hFailed = true;
    }

    /** follow-along: check each phrase's vowels too (the page asks for it) */
    private boolean qVowels = false;
    /** the older follow-along engine asked for (a setting) */
    private boolean qOld = false;
    /** the harakat judge (MuaalemService) wanted, once the reader has seen its notice */
    private boolean qJudge = false;

    /** Whether this build has the harakat judge, and whether it still runs on this phone (it crashed twice: no). */
    @PluginMethod
    public void judge(PluginCall call) {
        JSObject o = new JSObject();
        o.put("here", MuaalemService.here(getContext()));
        o.put("works", MuaalemService.crashes(getContext()) < 2);
        call.resolve(o);
    }

    // ---- the trial listener on Quran Lab's model (LabHook; only in a trial build with a key) ----
    private boolean qLab = false;
    /** the service bound now is the trial's */
    private boolean boundLab = false;

    /** What the trial listener is doing. get: bring its model to the phone; sharing: open Quran Lab's sharing page. */
    @PluginMethod
    public void lab(PluginCall call) {
        LabHook h = LabHook.get();
        JSObject o = new JSObject();
        o.put("here", h != null);
        if (h != null) {
            if (call.getBoolean("sharing", false)) h.sharing(getActivity());
            if (call.getBoolean("get", false) && !h.ready(getContext())) h.fetch(getContext());
            o.put("state", h.state(getContext()));
            o.put("percent", h.percent());
            o.put("why", h.why());
        }
        call.resolve(o);
    }

    private void qExpect() {
        Messenger s = svc;
        if (s == null) return;
        Message m = Message.obtain(null, QasrService.EXPECT);
        Bundle b = new Bundle();
        b.putStringArray("words", expect);
        b.putStringArray("sounds", sounds);
        b.putBoolean("back", expectBack);
        expectBack = false;
        m.setData(b);
        try {
            s.send(m);
        } catch (RemoteException e) {
            qasrDied();
        }
    }

    private void qSend(int what) {
        Messenger s = svc;
        if (s == null) return;
        Message m = Message.obtain(null, what, what == QasrService.START ? (qVowels ? 1 : 0) | (qJudge && !boundLab ? 2 : 0) : 0, what == QasrService.START && qOld ? 1 : 0);
        m.replyTo = inbox;
        try {
            s.send(m);
            if (what == QasrService.START) qExpect();
        } catch (RemoteException e) {
            qasrDied();
        }
    }

    private boolean fromQasr(Message m) {
        switch (m.what) {
            case QasrService.READY: {
                PluginCall c = qCall;
                qCall = null;
                if (m.arg1 == 1) {
                    if (c != null) {
                        JSObject ok = new JSObject();
                        ok.put("lab", boundLab);
                        ok.put("device", true);
                        ok.put("quran", true);
                        c.resolve(ok);
                    }
                } else if (m.arg1 == 0) {
                    if (boundLab) {
                        // the trial listener cannot run: the app's own takes its place
                        qLab = false;
                        unbindQasr();
                        if (qOn) qStart(c);
                        else if (c != null) c.reject("stopped", "stopped");
                        return true;
                    }
                    // the page may have stopped listening while the model was loading: then nothing takes over
                    boolean wanted = qOn;
                    qasrFailed = true;
                    qOn = false;
                    unbindQasr();
                    if (wanted) googleBegin(c);
                    else if (c != null) c.reject("stopped", "stopped");
                    String why = m.getData() == null ? "" : m.getData().getString("why", "");
                    fellBack("load " + why + " " + Build.MODEL, false);
                } else {
                    qOn = false;
                    main.removeCallbacks(unbindLater);
                    main.postDelayed(unbindLater, 60000);
                    if (c != null) c.reject("mic", "mic");
                    else emitError(-2);
                }
                return true;
            }
            case QasrService.HEARD: {
                if (!qOn) return true;
                Bundle b = m.getData();
                JSObject o = new JSObject();
                o.put("text", b.getString("text", ""));
                o.put("final", b.getBoolean("fin", false));
                o.put("engine", "q");
                notifyListeners("heard", o);
                return true;
            }
            case QasrService.PHRASE: {
                if (!qOn) return true;
                JSObject o = new JSObject();
                o.put("seq", m.arg1);
                notifyListeners("phrase", o);
                hearVowels(m.arg1, m.getData());
                return true;
            }
            case QasrService.VOWELS: {
                if (!qOn) return true;
                Bundle b = m.getData();
                String[] sym = b.getStringArray("sym");
                float[] pr = b.getFloatArray("prob");
                if (sym == null || pr == null) return true;
                JSArray js = new JSArray(), jp = new JSArray();
                for (int i = 0; i < sym.length; i++) {
                    js.put(sym[i]);
                    try { jp.put(Math.round(pr[i] * 100) / 100.0); } catch (Exception ignored) {}
                }
                JSObject o = new JSObject();
                o.put("seq", m.arg1);
                o.put("sym", js);
                o.put("prob", jp);
                // u: the recogniser's own Uthmani text, harakat and all (else the vowel model's phonetic script)
                o.put("u", b.getBoolean("u", false));
                notifyListeners("vowels", o);
                return true;
            }
            case QasrService.JUDGED: {
                Bundle b = m.getData();
                JSObject o = new JSObject();
                o.put("ms", b.getInt("ms"));
                o.put("words", b.getInt("words"));
                o.put("marked", b.getInt("marked"));
                o.put("fast", b.getBoolean("fast"));
                notifyListeners("judged", o);
                return true;
            }
            case QasrService.CLIPPED: {
                PluginCall c = clips.remove(m.arg1);
                if (c == null) return true;
                byte[] w = m.getData() == null ? null : m.getData().getByteArray("wav");
                if (w == null || w.length <= 44) { c.reject("empty", "empty"); return true; }
                JSObject o = new JSObject();
                o.put("wav", android.util.Base64.encodeToString(w, android.util.Base64.NO_WRAP));
                c.resolve(o);
                return true;
            }
            case QasrService.ERROR:
                if (!qOn) return true;
                qOn = false;
                main.removeCallbacks(unbindLater);
                main.postDelayed(unbindLater, 60000);
                emitError(m.arg1);
                return true;
            default:
                return false;
        }
    }

    /** Main thread. */
    private void qStart(PluginCall call) {
        main.removeCallbacks(unbindLater);
        PluginCall old = qCall;
        if (old != null && old != call) old.resolve(new JSObject());
        qCall = call;
        qOn = true;
        LabHook h = qLab ? LabHook.get() : null;
        boolean lab = h != null && h.ready(getContext());
        if (bound && lab != boundLab) unbindQasr();
        if (svc != null) {
            qSend(QasrService.START);
            return;
        }
        if (bound) return;   // connecting: START goes out once connected
        boolean ok;
        try {
            boundLab = lab;
            ok = getContext().bindService(new Intent(getContext(), lab ? h.service() : QasrService.class), conn,
                Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
        } catch (Throwable e) {
            ok = false;
        }
        if (ok) {
            bound = true;
        } else {
            try { getContext().unbindService(conn); } catch (Throwable ignored) {}
            qasrFailed = true;
            qOn = false;
            qCall = null;
            googleBegin(call);
        }
    }

    /** Main thread. The process stays a minute after stopping, so starting again is instant. */
    private void qStop() {
        boolean was = qOn || qCall != null;
        qOn = false;
        PluginCall c = qCall;
        qCall = null;
        if (c != null) c.resolve(new JSObject());
        if (was) qSend(QasrService.STOP);
        main.removeCallbacks(unbindLater);
        if (bound) main.postDelayed(unbindLater, 60000);
    }

    private void unbindQasr() {
        main.removeCallbacks(unbindLater);
        unbindHarakat();
        if (!bound) return;
        bound = false;
        svc = null;
        try { getContext().unbindService(conn); } catch (Throwable ignored) {}
    }

    /** «تلاوتك» on a mistake card: the last seconds the own Quran recogniser heard, as WAV (base64). Only with that
     *  recogniser (the system one keeps no audio for us); rejects when it is not listening. */
    private final java.util.HashMap<Integer, PluginCall> clips = new java.util.HashMap<>();
    private int clipNo = 0;

    @PluginMethod
    public void clip(PluginCall call) {
        int ms = call.getInt("ms", 4000);
        main.post(() -> {
            Messenger s = svc;
            if (s == null || !qOn) { call.reject("none", "none"); return; }
            int id = ++clipNo;
            clips.put(id, call);
            try {
                s.send(Message.obtain(null, QasrService.CLIP, ms, id));
            } catch (RemoteException e) {
                clips.remove(id);
                call.reject("none", "none");
                return;
            }
            main.postDelayed(() -> { PluginCall c = clips.remove(id); if (c != null) c.reject("late", "late"); }, 3000);
        });
    }

    /** The reader starts again from another word (a tap on the page): forget what was heard so far. */
    @PluginMethod
    public void reset(PluginCall call) {
        main.post(() -> qSend(QasrService.RESET));
        call.resolve();
    }
    /** follow-along: the words due next on the page, in order, for the own Quran recogniser */
    private String[] expect = new String[0];
    /** how each of them must sound (Quran phonetic script), for the harakat judge; empty: not known */
    private String[] sounds = new String[0];
    /** the page went back (a word said wrong): the recogniser lines up only what is said from now on */
    private boolean expectBack = false;

    private void takeBias(PluginCall call) {
        JSArray nx = call.getArray("next", null);
        if (nx != null) {
            JSArray sn = call.getArray("sounds", null);
            ArrayList<String> e = new ArrayList<>(), so = new ArrayList<>();
            for (int k = 0; k < nx.length() && e.size() < 60; k++) {
                String w = nx.optString(k, "");
                if (w.isEmpty()) continue;
                e.add(w);
                if (sn != null) so.add(sn.optString(k, ""));
            }
            /* set on the main thread, where they are read: a call right after another could clear «back» */
            final String[] e2 = e.toArray(new String[0]), s2 = so.toArray(new String[0]);
            final boolean bk = call.getBoolean("back", false);
            main.post(() -> { expect = e2; sounds = s2; if (bk) expectBack = true; qExpect(); });
        }
        JSArray a = call.getArray("words", null);
        if (a == null) return;
        ArrayList<String> b = new ArrayList<>();
        for (int k = 0; k < a.length() && b.size() < 60; k++) {
            String w = a.optString(k, "");
            if (!w.isEmpty()) b.add(w);
        }
        bias = b;
    }

    /** New words to lean towards; used from the next phrase on (the recogniser restarts after each pause). */
    @PluginMethod
    public void bias(PluginCall call) {
        takeBias(call);
        call.resolve();
    }

    @PluginMethod
    public void start(PluginCall call) {
        takeBias(call);
        offline = call.getBoolean("offline", false);
        qVowels = call.getBoolean("vowels", false);
        qOld = call.getBoolean("oldEngine", false);
        qLab = call.getBoolean("lab", false);
        qJudge = call.getBoolean("judge", false);
        quick = call.getBoolean("quick", false);
        if (getPermissionState("mic") != PermissionState.GRANTED) {
            requestPermissionForAlias("mic", call, "micAnswered");
            return;
        }
        begin(call);
    }

    @PermissionCallback
    private void micAnswered(PluginCall call) {
        if (getPermissionState("mic") == PermissionState.GRANTED) begin(call);
        else call.reject("denied", "denied");
    }

    private void begin(PluginCall call) {
        if (!call.getBoolean("google", false) && !qasrFailed) {
            main.post(() -> {
                if (qasrFailed) googleBegin(call);
                else qStart(call);
            });
            return;
        }
        googleBegin(call);
    }

    /** call may be null: the own recogniser stopped mid-way and this one carries on in its place. */
    private void googleBegin(PluginCall call) {
        if (!SpeechRecognizer.isRecognitionAvailable(getContext())) {
            if (call != null) call.reject("unavailable", "unavailable");
            else emitError(-2);
            return;
        }
        main.post(() -> {
            main.removeCallbacks(listenR);
            running = true;
            pickDevice(() -> {
                // stopped while the device was being picked: do not open the microphone after all
                if (!running) {
                    if (call != null) call.reject("stopped", "stopped");
                    return;
                }
                listen();
                JSObject o = new JSObject();
                o.put("device", device);
                if (call != null) call.resolve(o);
            });
        });
    }

    @PluginMethod
    public void stop(PluginCall call) {
        main.post(() -> {
            main.removeCallbacks(listenR);
            qStop();
            running = false;
            destroy();
            call.resolve();
        });
    }

    @Override
    protected void handleOnDestroy() {
        main.removeCallbacks(listenR);
        qStop();
        unbindQasr();
        running = false;
        destroy();
    }

    private void destroy() {
        if (rec != null) {
            try {
                rec.cancel();
                rec.destroy();
            } catch (Exception ignored) {}
            rec = null;
        }
    }

    /** Is Arabic installed for the on-device recogniser? Asks Android to fetch it once when it can be but is not. */
    private void pickDevice(Runnable then) {
        device = false;
        if (Build.VERSION.SDK_INT < 33 || devFails >= 2) { then.run(); return; }
        try {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(getContext())) { then.run(); return; }
            final SpeechRecognizer probe = SpeechRecognizer.createOnDeviceSpeechRecognizer(getContext());
            final Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA");
            final boolean[] done = { false };
            final Runnable finish = () -> {
                if (done[0]) return;
                done[0] = true;
                try { probe.destroy(); } catch (Exception ignored) {}
                then.run();
            };
            probe.checkRecognitionSupport(i, getContext().getMainExecutor(), new RecognitionSupportCallback() {
                @Override
                public void onSupportResult(RecognitionSupport r) {
                    String tag = arabic(r.getInstalledOnDeviceLanguages());
                    if (tag != null) {
                        device = true;
                        devLang = tag;
                    } else if (!askedModel && arabic(r.getSupportedOnDeviceLanguages()) != null) {
                        askedModel = true;
                        try { probe.triggerModelDownload(i); } catch (Exception ignored) {}
                    }
                    main.post(finish);
                }

                @Override
                public void onError(int e) {
                    main.post(finish);
                }
            });
            // a recogniser that never answers must not hold the start
            main.postDelayed(finish, 1500);
        } catch (Exception e) {
            then.run();
        }
    }

    private static String arabic(List<String> tags) {
        if (tags == null) return null;
        String best = null;
        for (String t : tags) {
            if (t == null || !t.toLowerCase().startsWith("ar")) continue;
            if (t.equalsIgnoreCase("ar-SA")) return t;
            if (best == null) best = t;
        }
        return best;
    }

    private void listen() {
        if (!running) return;
        if (rec == null) {
            rec = device && Build.VERSION.SDK_INT >= 31
                ? SpeechRecognizer.createOnDeviceSpeechRecognizer(getContext())
                : SpeechRecognizer.createSpeechRecognizer(getContext());
            rec.setRecognitionListener(new Listener());
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, device ? devLang : "ar-SA");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        // several guesses per phrase: the page keeps the one that follows the mushaf furthest
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        if (Build.VERSION.SDK_INT >= 33 && !bias.isEmpty()) i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, bias);
        if (device && Build.VERSION.SDK_INT >= 33) {
            // one session for the whole reading, cut into segments at each short breath: each segment's text comes
            // at once and listening goes on with no gap
            i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, quick ? 700 : 1200);
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        } else {
            // recitation has long breaths between ayat: wait longer before ending a phrase (follow-along: shorter,
            // the words are matched from the partial text anyway)
            int sil = quick ? 1500 : 2500;
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, sil);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, sil);
            if (offline) i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        }
        try {
            rec.startListening(i);
        } catch (Exception e) {
            emitError(-1);
        }
    }

    /** one restart at a time; a stop (or a new start) takes back any still waiting, so it never lands on a new session */
    private final Runnable listenR = this::listen;

    private void again(long ms) {
        main.removeCallbacks(listenR);
        main.postDelayed(listenR, ms);
    }

    private void emit(Bundle b, boolean fin) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r == null || r.isEmpty()) return;
        JSObject o = new JSObject();
        o.put("text", r.get(0));
        o.put("final", fin);
        if (fin) {
            JSArray alts = new JSArray();
            for (String x : r) alts.put(x);
            o.put("alts", alts);
        }
        notifyListeners("heard", o);
    }

    private void emitError(int code) {
        JSObject o = new JSObject();
        o.put("code", code);
        notifyListeners("error", o);
    }

    private class Listener implements RecognitionListener {

        @Override
        public void onResults(Bundle b) {
            emit(b, true);
            again(device ? 20 : 60);
        }

        /** a breath inside the continuous session: the phrase is settled, listening never stopped */
        @Override
        public void onSegmentResults(Bundle b) {
            devFails = 0;
            emit(b, true);
        }

        @Override
        public void onEndOfSegmentedSession() {
            if (running) again(20);
        }

        @Override
        public void onPartialResults(Bundle b) {
            emit(b, false);
        }

        @Override
        public void onError(int e) {
            if (!running) return;
            if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                running = false;
                emitError(e);
                return;
            }
            // the phone's own recogniser failing over and over: back to the usual one
            if (device && e != SpeechRecognizer.ERROR_NO_MATCH && e != SpeechRecognizer.ERROR_SPEECH_TIMEOUT && ++devFails >= 2) {
                device = false;
                destroy();
                emitError(101);
                again(150);
                return;
            }
            if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || e == SpeechRecognizer.ERROR_CLIENT) {
                destroy();
                again(300);
                return;
            }
            boolean net = e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_SERVER
                || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT;
            // no internet: carry on with the phone's own recogniser instead of failing
            if (net && !offline) {
                offline = true;
                emitError(100);
                again(150);
                return;
            }
            // offline and the Arabic pack is not on the phone: ask Android to fetch it (13+) and tell the page
            if (Build.VERSION.SDK_INT >= 31 && (e == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE || e == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)) {
                if (Build.VERSION.SDK_INT >= 33 && !askedModel && rec != null) {
                    askedModel = true;
                    try {
                        Intent d = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                        d.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA");
                        rec.triggerModelDownload(d);
                    } catch (Exception ignored) {}
                }
                emitError(e);
                offline = false;
                again(3000);
                return;
            }
            // no match / speech timeout / network blips: keep listening
            again(net ? 1200 : 80);
            if (net) emitError(e);
        }

        @Override public void onReadyForSpeech(Bundle b) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float v) {}
        @Override public void onBufferReceived(byte[] b) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onEvent(int t, Bundle b) {}
    }
}
