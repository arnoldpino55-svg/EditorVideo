package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import androidx.media3.common.MimeTypes;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import com.google.common.collect.ImmutableList;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Exporter {
    interface Callback {
        void onProgress(int pct);
        void onDone(Uri galleryUri, File file);
        void onError(String msg);
    }

    private static Transformer current;

    static Composition single(EditedMediaItem item) {
        return new Composition.Builder(ImmutableList.of(new EditedMediaItemSequence(ImmutableList.of(item)))).build();
    }

    static void export(Activity act, Composition comp, String prefix, Callback cb) {
        final File out = new File(act.getCacheDir(), "export_" + System.currentTimeMillis() + ".mp4");
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] finished = {false};
        final Context app = act.getApplicationContext();
        Transformer t = new Transformer.Builder(act)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(Composition composition, ExportResult exportResult) {
                        finished[0] = true;
                        current = null;
                        cb.onProgress(100);
                        new Thread(() -> {
                            try {
                                Uri u = saveToGallery(app, out, prefix);
                                h.post(() -> cb.onDone(u, out));
                            } catch (Exception e) {
                                h.post(() -> cb.onError("No se pudo guardar en la galería: " + e.getMessage()));
                            }
                        }).start();
                    }

                    @Override
                    public void onError(Composition composition, ExportResult exportResult, ExportException e) {
                        finished[0] = true;
                        current = null;
                        cb.onError("Error al exportar (" + e.errorCode + "): " + e.getMessage());
                    }
                })
                .build();
        current = t;
        try {
            t.start(comp, out.getAbsolutePath());
        } catch (Exception e) {
            finished[0] = true;
            cb.onError("Error al iniciar: " + e.getMessage());
            return;
        }
        final ProgressHolder ph = new ProgressHolder();
        h.post(new Runnable() {
            @Override
            public void run() {
                if (finished[0]) return;
                if (t.getProgress(ph) == Transformer.PROGRESS_STATE_AVAILABLE) cb.onProgress(ph.progress);
                h.postDelayed(this, 300);
            }
        });
    }

    static Uri saveToGallery(Context c, File f, String prefix) throws Exception {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, prefix + "_" + stamp + ".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/EditorVideo");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        ContentResolver cr = c.getContentResolver();
        Uri u = cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (u == null) throw new Exception("MediaStore");
        try (InputStream in = new FileInputStream(f); OutputStream os = cr.openOutputStream(u)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Video.Media.IS_PENDING, 0);
        cr.update(u, done, null, null);
        return u;
    }

    static Uri saveText(Context c, String name, String mime, String text) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EditorVideo");
        ContentResolver cr = c.getContentResolver();
        Uri u = cr.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (u == null) throw new Exception("MediaStore");
        try (OutputStream os = cr.openOutputStream(u)) {
            os.write(text.getBytes("UTF-8"));
        }
        return u;
    }
}
