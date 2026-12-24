package app.anora.quran;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Tilawa v6 (MIT, github.com/yazinsai/tilawa) as a second judge of the harakat beside the follow-along. Its service
 * (TilawaService, src/tilawa) and its models are only in a build made with them (tools/tilawa.sh: the trial app,
 * the Play bundle, the GitHub release); every other build has this class alone, and here() is false there.
 * What QasrService and the service say to each other:
 *   OPEN   start listening (the service answers READY, arg1 1: ready, 0: it cannot)
 *   PLACE  the word due on the page: arg1 the ayah (from 1 over the whole Quran), arg2 its word (from 0)
 *   PCM    the audio heard ("x": 16 kHz mono s16le), in order
 *   RESET  the reader starts again somewhere else (a tap on the page)
 *   CLOSE  stop
 *   VERDICT from the service: "text", "$ayah:word:~heard" for the page (a vowel said as another)
 */
final class TilawaLink {
    static final String SERVICE = "app.anora.quran.TilawaService";
    static final int OPEN = 51, PLACE = 52, PCM = 53, RESET = 54, CLOSE = 55;
    static final int READY = 61, VERDICT = 62;

    private TilawaLink() {}

    static Intent intent(Context ctx) {
        return new Intent().setClassName(ctx, SERVICE);
    }

    /** this build has it */
    static boolean here(Context ctx) {
        if (!BuildConfig.TILAWA || Build.VERSION.SDK_INT < 24) return false;
        try {
            return ctx.getPackageManager().resolveService(intent(ctx), 0) != null;
        } catch (Throwable e) {
            return false;
        }
    }
}
