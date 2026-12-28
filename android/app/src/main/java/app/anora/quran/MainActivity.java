package app.anora.quran;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.View;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.core.graphics.Insets;
import androidx.core.view.DisplayCutoutCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;
import android.Manifest;
import android.content.pm.PackageManager;
import android.webkit.GeolocationPermissions;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import com.getcapacitor.WebViewListener;

public class MainActivity extends BridgeActivity {

    static MainActivity inst;
    /** The page asks for the fast refresh while something moves (a touch, a page turn) and lets it go at rest. */
    private boolean fastWanted = true;
    /** Light mode on a slower phone: the screen stays at 60 Hz, so the GPU draws half as many frames and each one on time. */
    private boolean cap60 = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(PlaybackPlugin.class);
        registerPlugin(SpeechPlugin.class);
        registerPlugin(TapePlugin.class);
        registerPlugin(AudioPlugin.class);
        registerPlugin(WidgetPlugin.class);
        registerPlugin(DisplayPlugin.class);
        registerPlugin(GalleryPlugin.class);
        /* Edge to edge on every Android version, as Android 15+ already does for apps that target it: the page
           reaches under the bars and the camera, and watchCutout() tells it where they are. Google Play asks for
           this call instead of setting bar colours on the window, which Android 15 deprecated.
           The call builds the window's frame at once, from the theme of that moment. That was still the launch
           theme (the splash picture, with a title bar), so a green bar with the app's name and a squashed splash
           picture stayed above the page. The app's own theme (no title bar) is set first; Capacitor sets the same
           one a moment later anyway. */
        setTheme(R.style.AppTheme_NoActionBar);
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        inst = this;
        /* reopened from Recents after the system closed the app: the widget's old tap is not played again */
        if (savedInstanceState == null && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) fromWidget(getIntent());
        // CI only: run the own recogniser once on noise in its process (adb: --ez qasrSelfTest true); debug builds,
        // and the R8-shrunk check build (-PciSelfTest), never a store build
        boolean ci = BuildConfig.CI_SELFTEST || (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (ci && getIntent() != null && getIntent().getBooleanExtra("qasrSelfTest", false)) {
            startService(new Intent(this, QasrService.class).setAction(QasrService.SELFTEST));
            if (MuaalemService.here(this)) startService(new Intent(this, MuaalemService.class).setAction(MuaalemService.SELFTEST));
        }
        fixedTextZoom();
        immersive();
        fastestRefresh();
        watchCutout();
        survivePageLoss();
        backClosesPanels();
        coarseLocation();
    }

    /**
     * «استعمل موقعي الحالي» for prayer times and the qibla. The app declares only the approximate location
     * (enough for a city), but Capacitor's prompt asks for approximate and precise together and accepts the
     * approximate one alone only from Android 12: on Android 7 to 11 the answer was always "denied". Here the
     * page's request asks for the approximate location alone, on every version.
     */
    private GeolocationPermissions.Callback geoCb;
    private String geoOrigin;
    private ActivityResultLauncher<String> geoAsk;

    private void coarseLocation() {
        try {
            geoAsk = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
                GeolocationPermissions.Callback cb = geoCb;
                geoCb = null;
                if (cb != null) cb.invoke(geoOrigin, ok, false);
            });
            if (getBridge() == null || getBridge().getWebView() == null) return;
            getBridge().getWebView().setWebChromeClient(new BridgeWebChromeClient(getBridge()) {
                @Override
                public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        callback.invoke(origin, true, false);
                        return;
                    }
                    if (geoCb != null) geoCb.invoke(geoOrigin, false, false);
                    geoCb = callback;
                    geoOrigin = origin;
                    geoAsk.launch(Manifest.permission.ACCESS_COARSE_LOCATION);
                }
            });
        } catch (Throwable ignored) { }
    }

    /**
     * The back button (or the back swipe) first closes what is open in the page: the index, the ayah sheet,
     * settings, adhkar, memorising... one layer at a time. Only when nothing is open does the app go to the
     * background, without closing, so the recitation keeps playing and the page is where it was left.
     */
    private void backClosesPanels() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                WebView wv = getBridge() == null ? null : getBridge().getWebView();
                if (wv == null) { moveTaskToBack(true); return; }
                wv.evaluateJavascript("(window.anoraBack&&window.anoraBack())===true", v -> {
                    if (!"true".equals(v)) moveTaskToBack(true);
                });
            }
        });
    }

    /**
     * If Android ends the web view's page process (low memory with the app in the background), the default
     * is to crash the whole app. Instead, open the app again: the page then offers "أكمل التلاوة" from the
     * last ayah heard.
     */
    private void survivePageLoss() {
        if (getBridge() == null) return;
        getBridge().addWebViewListener(new WebViewListener() {
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                runOnUiThread(MainActivity.this::recreate);
                return true;
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        fromWidget(intent);
    }

    /** A tap on a home-screen widget names the screen to open ("az:sab", "page:25"); the page picks it up. */
    private void fromWidget(Intent i) {
        if (i == null || !i.hasExtra(AnoraWidget.EXTRA_GO)) return;
        WidgetPlugin.deliver(i.getStringExtra(AnoraWidget.EXTRA_GO));
        i.removeExtra(AnoraWidget.EXTRA_GO);
    }

    /** The phone's font size setting (1 = default); read by the page through Playback.insets. */
    static volatile float fontScale = 1f;

    /**
     * Android's web view follows the phone's font size setting by scaling every letter on its own, after the page
     * has measured them, so on a phone set to a larger font (common on Galaxy A and Xiaomi phones) the mushaf lines
     * ran past the frame and the page header was cut. The page sizes its text itself, so the web view keeps its
     * text at 100%; the setting is handed to the page instead, which picks a matching app text size on first run.
     */
    private void fixedTextZoom() {
        fontScale = getResources().getConfiguration().fontScale;
        if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().getSettings().setTextZoom(100);
    }

    /** Camera hole / notch size in CSS px (top, right, bottom, left), then where the top camera sits across the
     *  screen (its left and right edge, 0 and 0 when there is none); read by the page through Playback.insets. */
    static volatile int[] cut = { 0, 0, 0, 0, 0, 0 };

    /**
     * The app runs full screen, so the page reaches the camera hole. The web view does not always report it
     * (env(safe-area-inset-top) stays 0 with hidden bars), so the cutout is measured here and handed to the
     * page as --cutT/--cutR/--cutB/--cutL; the top bar then starts below the camera.
     */
    private void watchCutout() {
        View d = getWindow().getDecorView();
        ViewCompat.setOnApplyWindowInsetsListener(d, (v, in) -> {
            Insets c = in.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout());
            float k = getResources().getDisplayMetrics().density;
            int[] n = { Math.round(c.top / k), Math.round(c.right / k), Math.round(c.bottom / k), Math.round(c.left / k), 0, 0 };
            /* where the camera is across the top: the page lets its header sit beside a camera in the middle */
            DisplayCutoutCompat dc = in.getDisplayCutout();
            if (dc != null) for (android.graphics.Rect r : dc.getBoundingRects())
                if (r.top <= 0 && r.height() > 0) { n[4] = Math.round(r.left / k); n[5] = Math.round(r.right / k); break; }
            if (!java.util.Arrays.equals(n, cut)) {
                cut = n;
                pushCutout();
            }
            return ViewCompat.onApplyWindowInsets(v, in);
        });
        ViewCompat.requestApplyInsets(d);
    }

    void pushCutout() {
        try {
            int[] n = cut;
            String js = "(function(s){s.setProperty('--cutT','" + n[0] + "px');s.setProperty('--cutR','" + n[1] + "px');s.setProperty('--cutB','"
                    + n[2] + "px');s.setProperty('--cutL','" + n[3] + "px');s.setProperty('--camL','" + n[4] + "px');s.setProperty('--camR','" + n[5] + "px');window.dispatchEvent(new Event('resize'))})(document.documentElement.style)";
            if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().post(() -> getBridge().getWebView().evaluateJavascript(js, null));
        } catch (Exception ignored) { }
    }

    private long penAt = 0;
    private boolean penIn = false;
    /** hover moves seen: from the pen, and from anything (the pen check in the settings tells the two apart) */
    volatile int penCount = 0, hoverAny = 0;

    /**
     * S Pen hover: the web view keeps a hovering pen to itself on Galaxy phones (the page never sees it), so the
     * activity reads every hover event before any view does and hands the pen's position to the page, at most every
     * 50 ms: the page shows what is under the pen tip (the word's meaning, the tajweed rule, a similar verse, what a
     * button does). Hover from a mouse is left alone.
     */
    private float penX, penY;
    private void penSend(WebView w) {
        penAt = android.os.SystemClock.uptimeMillis();
        w.evaluateJavascript(String.format(java.util.Locale.US, "window.__penHover&&window.__penHover(%.1f,%.1f)", penX, penY), null);
    }
    private final Runnable penTail = () -> {
        try {
            if (penIn && getBridge() != null && getBridge().getWebView() != null) penSend(getBridge().getWebView());
        } catch (Exception ignored) { }
    };

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        try {
            int tool = e.getPointerCount() > 0 ? e.getToolType(0) : MotionEvent.TOOL_TYPE_UNKNOWN;
            boolean pen = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
                    || (e.getSource() & android.view.InputDevice.SOURCE_STYLUS) == android.view.InputDevice.SOURCE_STYLUS;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_HOVER_MOVE) { hoverAny++; if (pen) penCount++; }
            if (pen && getBridge() != null && getBridge().getWebView() != null) {
                WebView w = getBridge().getWebView();
                if (a == MotionEvent.ACTION_HOVER_EXIT) {
                    penIn = false;
                    w.removeCallbacks(penTail);
                    w.evaluateJavascript("window.__penHover&&window.__penHover(-1,-1)", null);
                } else if (a == MotionEvent.ACTION_HOVER_MOVE || a == MotionEvent.ACTION_HOVER_ENTER) {
                    int[] at = new int[2];
                    w.getLocationInWindow(at);
                    float k = getResources().getDisplayMetrics().density;
                    penX = (e.getX() - at[0]) / k;
                    penY = (e.getY() - at[1]) / k;
                    long now = android.os.SystemClock.uptimeMillis();
                    w.removeCallbacks(penTail);
                    if (!penIn || now - penAt >= 50) {
                        penIn = true;
                        penSend(w);
                    } else {
                        /* the point where the pen comes to rest is always sent, after the 50 ms gap */
                        w.postDelayed(penTail, 50 - (now - penAt));
                    }
                }
            }
        } catch (Exception ignored) { }
        return super.dispatchGenericMotionEvent(e);
    }

    /** Set by the page (Playback.volKeys): the volume keys turn pages instead of changing the volume. */
    static volatile boolean volTurn = false;

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (volTurn && (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && getBridge() != null && getBridge().getWebView() != null) {
                String js = "window.__volKey&&window.__volKey(" + (k == KeyEvent.KEYCODE_VOLUME_DOWN ? 1 : -1) + ")";
                getBridge().getWebView().evaluateJavascript(js, null);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onResume() {
        super.onResume();
        setFast(fastWanted);   // keeps the 60 Hz cap of the light performance setting
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        fixedTextZoom();
        /* folding or unfolding switches to the other screen, which has its own display modes (the 60 Hz cap stays) */
        setFast(fastWanted);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    /** Full screen for reading: the status and navigation bars stay hidden and only peek in on a swipe from the edge. */
    private void immersive() {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsetsCompat.Type.systemBars());
    }

    /**
     * Ask for the screen's highest refresh rate (120 Hz on the Fold and S Ultra) at the current resolution.
     * Without this, many phones keep apps that draw through a web view at 60 Hz, and page turns look less smooth.
     */
    /**
     * Called by the page (Display.fast). Holding the top rate all the time, even with a still page being read,
     * kept the screen and the GPU at 120 Hz for hours: more heat, so the phone slowed itself down and the app
     * felt heavy after a while. At rest the system picks the rate again (an adaptive screen drops low).
     */
    void setCap60(boolean on) {
        cap60 = on;
        setFast(fastWanted);
    }

    void setFast(boolean on) {
        fastWanted = on;
        runOnUiThread(() -> {
            frameRateVote();
            if (cap60) { pinRefresh(60f); return; }
            if (fastWanted) { fastestRefresh(); return; }
            try {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                if (lp.preferredDisplayModeId != 0 || lp.preferredRefreshRate != 0) {
                    lp.preferredDisplayModeId = 0;
                    lp.preferredRefreshRate = 0;
                    getWindow().setAttributes(lp);
                }
            } catch (Exception ignored) { }
        });
    }

    /**
     * Adaptive (LTPO) screens such as the Honor Magic 5 Pro hold 120 Hz only while a finger is down: once it lifts,
     * the system's power saving drops the rate (about 40 fps was filmed) for the rest of the page turn, though the
     * window asked for the top mode. From Android 15 the window can opt out of that while the page moves, and the
     * web view votes for a high rate each frame it draws. At rest both go back to the system's choice.
     */
    private void frameRateVote() {
        if (Build.VERSION.SDK_INT < 35) return;
        boolean hi = fastWanted && !cap60;
        try { getWindow().setFrameRatePowerSavingsBalanced(!hi); } catch (Throwable ignored) { }
        try {
            WebView wv = getBridge() == null ? null : getBridge().getWebView();
            if (wv != null) wv.setRequestedFrameRate(hi ? View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
                    : cap60 ? View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL : View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
        } catch (Throwable ignored) { }
    }

    @Override
    public void onDestroy() {
        if (inst == this) inst = null;
        // the page that drove the recitation is gone: stop its notification and wake lock instead of leaving a
        // "playing" notification whose buttons no longer reach anything (a configuration change never gets here)
        if (isFinishing() || !isChangingConfigurations()) {
            try { stopService(new Intent(this, PlaybackService.class)); } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }

    /** The supported mode at this resolution whose rate is closest to the one asked for. */
    @SuppressWarnings("deprecation")
    private void pinRefresh(float hz) {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Display d = Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
            if (d == null) return;
            Display.Mode cur = d.getMode(), best = null;
            for (Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() != cur.getPhysicalWidth() || m.getPhysicalHeight() != cur.getPhysicalHeight()) continue;
                if (best == null || Math.abs(m.getRefreshRate() - hz) < Math.abs(best.getRefreshRate() - hz)) best = m;
            }
            if (best == null) return;
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            boolean change = lp.preferredDisplayModeId != best.getModeId() || lp.preferredRefreshRate != best.getRefreshRate();
            lp.preferredDisplayModeId = best.getModeId();
            lp.preferredRefreshRate = best.getRefreshRate();
            if (change) getWindow().setAttributes(lp);
        } catch (Exception ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void fastestRefresh() {
        if (Build.VERSION.SDK_INT < 23 || !fastWanted) return;
        try {
            Display d = Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
            if (d == null) return;
            Display.Mode cur = d.getMode(), best = cur;
            for (Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() == cur.getPhysicalWidth() && m.getPhysicalHeight() == cur.getPhysicalHeight()
                        && m.getRefreshRate() > best.getRefreshRate() + 0.5f) best = m;
            }
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            boolean change = lp.preferredDisplayModeId != best.getModeId() || lp.preferredRefreshRate != best.getRefreshRate();
            lp.preferredDisplayModeId = best.getModeId();
            lp.preferredRefreshRate = best.getRefreshRate();
            if (change) getWindow().setAttributes(lp);
        } catch (Exception ignored) { }
    }
}
