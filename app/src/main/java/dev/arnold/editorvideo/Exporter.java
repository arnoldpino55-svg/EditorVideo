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
private static boolean cancelled;
private static File currentOut;

static Composition single(EditedMediaItem item) {
return new Composition.Builder(ImmutableList.of(new EditedMediaItemSequence(ImmutableList.of(item)))).build();
}

static boolean isExporting() {
return current != null;
}

static void cancel() {
cancelled = true;
Transformer t = current;
if (t != null) {
try { t.cancel(); } catch (Throwable ignored) {}
}
}

static void cleanupCache(Context c) {
try {
File[] files = c.getCacheDir().listFiles();
if (files == null) return;
for (File f : files) {
if (f.isFile() && f.getName().startsWith("export_") && f.getName().endsWith(".mp4")) {
f.delete();
}
}
} catch (Throwable ignored) {}
}

static void export(Activity act, Composition comp, String prefix, Callback cb) {
cleanupCache(act.getApplicationContext());
final File out = new File(act.getCacheDir(), "export_" + System.currentTimeMillis() + ".mp4");
final Handler h = new Handler(Looper.getMainLooper());
final boolean[] finished = {false};
final Context app = act.getApplicationContext();
cancelled = false;
currentOut = out;
Transformer t = new Transformer.Builder(act)
.setVideoMimeType(MimeTypes.VIDEO_H264)
.setAudioMimeType(MimeTypes.AUDIO_AAC)
.addListener(new Transformer.Listener() {
@Override
public void onCompleted(Composition composition, ExportResult exportResult) {
finished[0] = true;
current = null;
if (cancelled) {
out.delete();
currentOut = null;
h.post(() -> cb.onCancelled());
return;
}
cb.onProgress(100);
new Thread(() -> {
try {
Uri u = saveToGallery(app, out, prefix);
currentOut = null;
h.post(() -> cb.onDone(u, out));
} catch (Throwable e) {
currentOut = null;
h.post(() -> cb.onError("No se pudo guardar en la galería: " + e.getMessage()));
}
}).start();
}

@Override
public void onError(Composition composition, ExportResult exportResult, ExportException e) {
finished[0] = true;
current = null;
out.delete();
currentOut = null;
if (cancelled) {
h.post(() -> cb.onCancelled());
return;
}
cb.onError(friendlyError(e));
}
})
.build();
current = t;
try {
t.start(comp, out.getAbsolutePath());
} catch (Throwable e) {
finished[0] = true;
current = null;
out.delete();
currentOut = null;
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

private static String friendlyError(ExportException e) {
String detail = e.getMessage() == null ? "" : " (" + e.getMessage() + ")";
int code = e.errorCode;
String low = detail.toLowerCase(Locale.ROOT);
if (low.contains("enospc") || low.contains("no space left")) {
return "No hay suficiente espacio en el celular. Libera espacio e inténtalo de nuevo" + detail;
}
if (code == ExportException.ERROR_CODE_IO_FILE_NOT_FOUND) {
return "El archivo ya no existe o no se puede leer. Elige el video de nuevo" + detail;
}
if (code == ExportException.ERROR_CODE_IO_UNSPECIFIED) {
return "No se pudo leer o escribir el archivo. Revisa que el video siga disponible" + detail;
}
if (code == ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
|| code == ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED) {
return "El formato del video no es compatible con la exportación. Prueba con otro video" + detail;
}
if (code == ExportException.ERROR_CODE_DECODER_INIT_FAILED
|| code == ExportException.ERROR_CODE_DECODING_FAILED) {
return "No se pudo decodificar el video. Prueba con otro archivo" + detail;
}
if (code == ExportException.ERROR_CODE_ENCODER_INIT_FAILED
|| code == ExportException.ERROR_CODE_ENCODING_FAILED) {
return "No se pudo codificar el video. Prueba con un video más corto o con otra resolución" + detail;
}
return "Error al exportar" + detail;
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
