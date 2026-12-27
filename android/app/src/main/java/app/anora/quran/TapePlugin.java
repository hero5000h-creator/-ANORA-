package app.anora.quran;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * «تسجيلاتي» (Mn 2026-12-27, from Ilmify): hears a recording on the phone with the app's own Quran recogniser, in its
 * process (QasrService), so a native failure there never closes the app. transcribe({path}) resolves with
 * {w: words in the recogniser's letters, ms: their starts, dur}; it emits "progress" {pc} meanwhile. cancel() stops it.
 */
@CapacitorPlugin(name = "Tape")
public class TapePlugin extends Plugin {
    private final Handler main = new Handler(Looper.getMainLooper());
    private Messenger svc;
    private boolean bound = false;
    private PluginCall call;
    private String pending;

    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), m -> {
        if (m.what == QasrService.TPROG) {
            JSObject o = new JSObject();
            o.put("pc", m.arg1);
            notifyListeners("progress", o);
            return true;
        }
        if (m.what == QasrService.TDONE) {
            PluginCall c = call;
            call = null;
            unbindLater();
            if (c == null) return true;
            Bundle b = m.getData();
            String err = b == null ? "none" : b.getString("err");
            if (err != null) { c.reject(err, err); return true; }
            String[] w = b.getStringArray("w");
            int[] ms = b.getIntArray("ms");
            JSArray jw = new JSArray(), jm = new JSArray();
            if (w != null && ms != null) for (int i = 0; i < Math.min(w.length, ms.length); i++) { jw.put(w[i]); jm.put(ms[i]); }
            JSObject o = new JSObject();
            o.put("w", jw);
            o.put("ms", jm);
            o.put("dur", b.getInt("dur"));
            c.resolve(o);
            return true;
        }
        return false;
    }));

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder b) {
            svc = new Messenger(b);
            try {
                b.linkToDeath(() -> main.post(TapePlugin.this::died), 0);
            } catch (RemoteException e) {
                died();
                return;
            }
            if (pending != null) { send(pending); pending = null; }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            svc = null;
        }
    };

    private void died() {
        svc = null;
        bound = false;
        PluginCall c = call;
        call = null;
        if (c != null) c.reject("died", "died");
    }

    private void send(String path) {
        Message m = Message.obtain(null, QasrService.TRANSCRIBE);
        Bundle b = new Bundle();
        b.putString("path", path);
        m.setData(b);
        m.replyTo = inbox;
        try { svc.send(m); } catch (RemoteException e) { died(); }
    }

    private final Runnable unbind = () -> {
        if (call != null || !bound) return;
        bound = false;
        svc = null;
        try { getContext().unbindService(conn); } catch (Throwable ignored) {}
    };

    private void unbindLater() {
        main.removeCallbacks(unbind);
        main.postDelayed(unbind, 30000);
    }

    @PluginMethod
    public void transcribe(PluginCall c) {
        String path = c.getString("path");
        if (path == null) { c.reject("path", "path"); return; }
        if (path.startsWith("file://")) path = path.substring(7);
        final String p = path;
        main.post(() -> {
            main.removeCallbacks(unbind);
            PluginCall old = call;
            if (old != null) old.reject("replaced", "replaced");
            call = c;
            if (svc != null) { send(p); return; }
            pending = p;
            if (bound) return;
            try {
                bound = getContext().bindService(new Intent(getContext(), QasrService.class), conn, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
            } catch (Throwable e) {
                bound = false;
            }
            if (!bound) { call = null; c.reject("bind", "bind"); }
        });
    }

    @PluginMethod
    public void cancel(PluginCall c) {
        main.post(() -> {
            Messenger s = svc;
            if (s != null) try { s.send(Message.obtain(null, QasrService.TCANCEL)); } catch (RemoteException ignored) {}
            PluginCall o = call;
            call = null;
            if (o != null) o.reject("cancelled", "cancelled");
            unbindLater();
            c.resolve();
        });
    }
}
