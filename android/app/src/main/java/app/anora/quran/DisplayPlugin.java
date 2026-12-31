package app.anora.quran;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.PowerManager;
import android.view.Display;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** The screen's refresh rate: the top rate while the page moves, the system's choice while it rests. */
@CapacitorPlugin(name = "Display")
public class DisplayPlugin extends Plugin {

    private BroadcastReceiver powerRx;

    /** Battery saver turned on or off while the app is open: the page lightens its motion at once, or gives it back. */
    @Override
    public void load() {
        powerRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                JSObject r = new JSObject();
                r.put("powerSave", powerSave());
                notifyListeners("power", r);
            }
        };
        try {
            ContextCompat.registerReceiver(getContext(), powerRx, new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED);
        } catch (Exception ignored) { }
    }

    @Override
    protected void handleOnDestroy() {
        try { if (powerRx != null) getContext().unregisterReceiver(powerRx); } catch (Exception ignored) { }
        powerRx = null;
    }

    private boolean powerSave() {
        try {
            PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Exception e) { return false; }
    }

    /**
     * What the page needs to choose its motion before the first animation: battery saver, the memory, the fastest
     * CPU core and the screen's top refresh rate. A phone like the Galaxy A70 (2.0 GHz cores, a 60 Hz screen)
     * starts in light mode rather than after a few slow page turns.
     */
    @PluginMethod
    public void perf(PluginCall call) {
        JSObject r = new JSObject();
        r.put("powerSave", powerSave());
        r.put("sdk", Build.VERSION.SDK_INT);
        r.put("cores", Runtime.getRuntime().availableProcessors());
        try {
            ActivityManager am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            r.put("ramGB", Math.round(mi.totalMem / 1e8) / 10.0);
            r.put("lowRam", am.isLowRamDevice());
        } catch (Exception ignored) { }
        r.put("ghz", Math.round(maxKHz() / 1e5) / 10.0);
        try {
            MainActivity a = MainActivity.inst;
            Display d = a == null ? null : (Build.VERSION.SDK_INT >= 30 ? a.getDisplay() : a.getWindowManager().getDefaultDisplay());
            float hz = 0;
            if (d != null) for (Display.Mode m : d.getSupportedModes()) hz = Math.max(hz, m.getRefreshRate());
            r.put("hz", Math.round(hz));
        } catch (Exception ignored) { }
        call.resolve(r);
    }

    /** The highest rated frequency of any core, in kHz (0 when the system hides it). */
    private static long maxKHz() {
        long best = 0;
        try {
            File[] cpus = new File("/sys/devices/system/cpu/").listFiles((dir, n) -> n.matches("cpu\\d+"));
            if (cpus == null) return 0;
            for (File c : cpus) {
                File f = new File(c, "cpufreq/cpuinfo_max_freq");
                if (!f.canRead()) continue;
                try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                    String l = br.readLine();
                    if (l != null) best = Math.max(best, Long.parseLong(l.trim()));
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        return best;
    }

    @PluginMethod
    public void fast(PluginCall call) {
        MainActivity a = MainActivity.inst;
        if (a != null) a.setFast(Boolean.TRUE.equals(call.getBoolean("on", true)));
        call.resolve();
    }

    @PluginMethod
    public void cap60(PluginCall call) {
        MainActivity a = MainActivity.inst;
        if (a != null) a.setCap60(Boolean.TRUE.equals(call.getBoolean("on", true)));
        call.resolve();
    }

    /**
     * The installed version (the settings show it, so a tester can tell which build is on the phone) and how many
     * S Pen hover moves the app has seen since it started (the pen check in the settings).
     */
    @PluginMethod
    public void info(PluginCall call) {
        JSObject r = new JSObject();
        r.put("ver", BuildConfig.VERSION_NAME);
        r.put("code", BuildConfig.VERSION_CODE);
        MainActivity a = MainActivity.inst;
        r.put("pen", a != null ? a.penCount : 0);
        r.put("penAny", a != null ? a.hoverAny : 0);
        /* a folding phone: the paper page turn is offered only there (and in the Windows app) */
        r.put("hinge", getContext().getPackageManager().hasSystemFeature("android.hardware.sensor.hinge_angle"));
        r.put("model", Build.MODEL);
        call.resolve(r);
    }
}
