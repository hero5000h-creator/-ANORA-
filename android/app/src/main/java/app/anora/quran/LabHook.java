package app.anora.quran;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

/**
 * The way to the trial listener on Quran Lab's TajweedFormer (src/lab, Lab.kt). Its code and its library are only in a
 * trial build that was given a key; every other build has this class alone, and get() is null there.
 */
public abstract class LabHook {

    /** the service that listens with it, in place of QasrService */
    public abstract Class<? extends QasrService> service();

    /** the model is on the phone and has not failed: it can listen now */
    public abstract boolean ready(Context ctx);

    /** brings the model to the phone, once (it goes on by itself) */
    public abstract void fetch(Context ctx);

    /** "none", "getting", "ready" or "failed" */
    public abstract String state(Context ctx);

    /** how much of it has come, in percent */
    public abstract int percent();

    /** what went wrong last, or "" */
    public abstract String why();

    /** Quran Lab's own page for what the reader shares with it (off unless they say yes) */
    public abstract void sharing(Activity a);

    private static LabHook hook;
    private static boolean looked = false;

    public static synchronized LabHook get() {
        if (looked) return hook;
        looked = true;
        if (!BuildConfig.LAB || android.os.Build.VERSION.SDK_INT < 26) return null;
        try {
            hook = (LabHook) Class.forName("app.anora.quran.Lab").getDeclaredConstructor().newInstance();
        } catch (Throwable e) {
            Log.w("lab", "not in this build", e);
        }
        return hook;
    }
}
