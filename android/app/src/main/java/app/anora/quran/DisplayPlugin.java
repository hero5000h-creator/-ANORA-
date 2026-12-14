package app.anora.quran;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** The screen's refresh rate: the top rate while the page moves, the system's choice while it rests. */
@CapacitorPlugin(name = "Display")
public class DisplayPlugin extends Plugin {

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
        call.resolve(r);
    }
}
