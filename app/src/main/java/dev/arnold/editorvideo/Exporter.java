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
default void onCancelled() {}
}

private static Transformer current;
private static File currentOut;
private static Callback currentCb;
private static boolean currentCancelled;
private static final Handler MAIN = new Handler(Looper.getMainLooper());

static Composition single(EditedMediaItem item) {
    return new Composition.Builder(ImmutableList.of(new EditedMediaItemSequence(ImmutableList.of(item)))).build();
}

static void cleanupOldCache(Context c, File keep) {
    try {
        File dir = c.getCacheDir();
        if (dir == null) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        String keepPath = keep != null ? keep.getAbsolutePath() : null;
        for (File f : files) {
            if (f != null && f.isFile() && f.getName().startsWith("export_") && f.getName().endsWith(".mp4")) {
                if (keepPath != null && keepPath.equals(f.getAbsolutePath())) continue;
                if (currentOut != null && currentOut.getAbsolutePath().equals(f.getAbsolutePath())) continue;
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
    } catch (Throwable ignored) {}
}

static boolean isExporting() {
    return current != null;
}

static void cancel() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        MAIN.post(Exporter::cancel);
        return;
    }
    Transformer t = current;
    File out = currentOut;
    Callback cb = currentCb;
    current = null;
    currentOut = null;
    currentCb = null;
    currentCancelled = true;
    if (t != null) {
        try { t.cancel(); } catch (Throwable ignored) {}
    }
    if (out != null) {
        try { if (out.exists()) out.delete(); } catch (Throwable ignored) {}
    }
    if (cb != null) {
        try { cb.onCancelled(); } catch (Throwable ignored) {}
    }
}

static String humanError(Throwable e) {
    if (e instanceof OutOfMemoryError) {
        return "No hay suficiente memoria para este video. Prueba con un video más corto o cierra otras apps.";
    }
    String raw = e != null && e.getMessage() != null ? e.getMessage() : "";
    String lower = raw.toLowerCase(Locale.US);
    int code = (e instanceof ExportException) ? ((ExportException) e).errorCode : 0;
    if (lower.contains("enospc") || lower.contains("no space") || lower.contains("space left") || lower.contains("espacio") || code == ExportException.ERROR_CODE_IO_FILE_NOT_FOUND && lower.contains("space")) {
        return "No hay espacio suficiente en el celular para guardar el video. Libera espacio e intenta de nuevo (" + (raw.isEmpty() ? "código " + code : raw) + ").";
    }
    if (lower.contains("outofmemory") || lower.contains("oom") || lower.contains("memory")) {
        return "No hay suficiente memoria para este video. Prueba con un video más corto o cierra otras apps (" + (raw.isEmpty() ? "código " + code : raw) + ").";
    }
    if (code == ExportException.ERROR_CODE_IO_FILE_NOT_FOUND
            || code == ExportException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
            || code == ExportException.ERROR_CODE_IO_UNSPECIFIED
            || lower.contains("enoent") || lower.contains("file not found") || lower.contains("no such file") || lower.contains("cannot open") || lower.contains("permission denial")) {
        return "El archivo ya no existe o no se pudo leer. Vuelve a elegirlo (" + (raw.isEmpty() ? "código " + code : raw) + ").";
    }
    if (code == ExportException.ERROR_CODE_DECODER_INIT_FAILED
            || code == ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
            || code == ExportException.ERROR_CODE_ENCODER_INIT_FAILED
            || code == ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED
            || code == ExportException.ERROR_CODE_MUXING_FAILED
            || lower.contains("unsupported") || lower.contains("codec") || lower.contains("format")) {
        return "Formato de video o audio no compatible con este celular (" + (raw.isEmpty() ? "código " + code : raw) + ").";
    }
    if (code != 0) {
        return "Error al exportar (código " + code + (raw.isEmpty() ? "" : ": " + raw) + ")";
    }
    return "Error al exportar" + (raw.isEmpty() ? "." : " (" + raw + ").");
}

static void export(Activity act, Composition comp, String prefix, Callback cb) {
    cleanupOldCache(act, null);
    final File out = new File(act.getCacheDir(), "export_" + System.currentTimeMillis() + ".mp4");
    final boolean[] finished = {false};
    final Context app = act.getApplicationContext();
    currentCancelled = false;
    currentOut = out;
    currentCb = cb;
    Transformer t;
    try {
        t = new Transformer.Builder(act)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(Composition composition, ExportResult exportResult) {
                        if (finished[0] || currentCancelled) return;
                        finished[0] = true;
                        current = null;
                        currentOut = null;
                        currentCb = null;
                        cb.onProgress(100);
                        new Thread(() -> {
                            try {
                                Uri u = saveToGallery(app, out, prefix);
                                MAIN.post(() -> cb.onDone(u, out));
                            } catch (Throwable e) {
                                try { if (out.exists()) out.delete(); } catch (Throwable ignored) {}
                                String msg = (e instanceof OutOfMemoryError)
                                        ? "No hay suficiente memoria para guardar el video. Cierra otras apps e intenta de nuevo."
                                        : "No se pudo guardar en la galería (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + ").";
                                MAIN.post(() -> cb.onError(msg));
                            }
                        }).start();
                    }

                    @Override
                    public void onError(Composition composition, ExportResult exportResult, ExportException e) {
                        if (finished[0] || currentCancelled) return;
                        finished[0] = true;
                        current = null;
                        currentOut = null;
                        currentCb = null;
                        try { if (out.exists()) out.delete(); } catch (Throwable ignored) {}
                        cb.onError(humanError(e));
                    }
                })
                .build();
    } catch (Throwable e) {
        finished[0] = true;
        current = null;
        currentOut = null;
        currentCb = null;
        try { if (out.exists()) out.delete(); } catch (Throwable ignored) {}
        cb.onError(humanError(e));
        return;
    }
    current = t;
    try {
        t.start(comp, out.getAbsolutePath());
    } catch (Throwable e) {
        finished[0] = true;
        current = null;
        currentOut = null;
        currentCb = null;
        try { if (out.exists()) out.delete(); } catch (Throwable ignored) {}
        cb.onError(humanError(e));
        return;
    }
    final ProgressHolder ph = new ProgressHolder();
    MAIN.post(new Runnable() {
        @Override
        public void run() {
            if (finished[0] || currentCancelled || current != t) return;
            try {
                if (t.getProgress(ph) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    cb.onProgress(ph.progress);
                } else {
                    cb.onProgress(-1);
                }
            } catch (Throwable ignored) {
                cb.onProgress(-1);
            }
            MAIN.postDelayed(this, 300);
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
        if (os == null) throw new Exception("No se pudo abrir el archivo de salida");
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
        if (os == null) throw new Exception("No se pudo abrir el archivo de salida");
        os.write(text.getBytes("UTF-8"));
    }
    return u;
}



    static Uri saveImageToGallery(Context c, android.graphics.Bitmap bmp, String prefix) throws Exception {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, prefix + "_" + stamp + ".jpg");
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/EditorVideo");
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        ContentResolver cr = c.getContentResolver();
        Uri u = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (u == null) throw new Exception("MediaStore");
        try (OutputStream os = cr.openOutputStream(u)) {
            if (os == null) throw new Exception("No se pudo abrir el archivo de salida");
            if (!bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 94, os)) {
                throw new Exception("No se pudo guardar la imagen");
            }
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Images.Media.IS_PENDING, 0);
        cr.update(u, done, null, null);
        return u;
    }

    static float estimateExportMb(long durationMs, int width, int height) {
        double seconds = Math.max(0.5, durationMs / 1000.0);
        double pixels = Math.max(1.0, (double) width * height);
        // Estimación orientativa H.264 + AAC: ~6 Mbps para 1080p, escalado por píxeles
        double mbps = 6.0 * (pixels / (1920.0 * 1080.0));
        mbps = Math.max(1.2, Math.min(12.0, mbps));
        return (float) ((seconds * mbps) / 8.0);
    }
}
