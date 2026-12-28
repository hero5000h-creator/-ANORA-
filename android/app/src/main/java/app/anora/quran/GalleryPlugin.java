package app.anora.quran;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Saves a picture or a video the page made (already written to the app's cache) into the phone's gallery:
 * Pictures/Anora or Movies/Anora. Android 10 and later need no permission for this; older phones get
 * {saved:false} and the page shares the file instead.
 */
@CapacitorPlugin(name = "Gallery")
public class GalleryPlugin extends Plugin {

    @PluginMethod
    public void save(PluginCall call) {
        String path = call.getString("path"), name = call.getString("name"), mime = call.getString("mime", "");
        JSObject r = new JSObject();
        if (path == null || name == null || path.contains("..")) { call.reject("bad path"); return; }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) { r.put("saved", false); call.resolve(r); return; }
        final boolean video = mime.startsWith("video/");
        final File src = new File(getContext().getCacheDir(), path);
        if (!src.isFile()) { call.reject("no file"); return; }
        new Thread(() -> {
            ContentResolver cr = getContext().getContentResolver();
            Uri coll = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                             : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/Anora");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri out = null;
            try {
                out = cr.insert(coll, v);
                if (out == null) throw new Exception("insert");
                try (InputStream in = new FileInputStream(src); OutputStream os = cr.openOutputStream(out)) {
                    if (os == null) throw new Exception("open");
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                cr.update(out, done, null, null);
                r.put("saved", true);
                call.resolve(r);
            } catch (Exception e) {
                if (out != null) try { cr.delete(out, null, null); } catch (Exception ignored) { }
                call.reject("save failed", e);
            }
        }).start();
    }
}
