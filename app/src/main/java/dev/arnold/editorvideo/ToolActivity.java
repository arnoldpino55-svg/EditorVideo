package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.util.ArrayList;
import org.opencv.android.OpenCVLoader;

/** Base para las herramientas que trabajan sobre un solo video. */
abstract class ToolActivity extends Activity {
static final int REQ_PICK = 11;
protected LinearLayout root, controls;
protected PlayerView playerView;
protected ExoPlayer player;
protected TextView status;
protected ProgressBar bar;
protected VideoInfo video;
protected boolean busy;
protected final ArrayList<View> actionViews = new ArrayList<>();
protected static boolean openCvOk;
private Button cancelBtn;
private TextView exportProgressLbl;
private boolean exporting;
private int lastProgress = -1;

abstract String title();
abstract void buildControls(LinearLayout c);
void onVideoLoaded() {}

@Override
protected void onCreate(Bundle b) {
super.onCreate(b);
if (!openCvOk) {
try { openCvOk = OpenCVLoader.initLocal(); } catch (Throwable t) { openCvOk = false; }
}
root = Ui.col(this);
root.addView(Ui.text(this, title(), 24));
root.addView(Ui.button(this, "📂 Elegir video", v -> pick()));
playerView = new PlayerView(this);
playerView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 260)));
root.addView(playerView);
controls = Ui.col(this);
controls.setPadding(0, 0, 0, 0);
root.addView(controls);
bar = Ui.progress(this);
root.addView(bar);
exportProgressLbl = Ui.text(this, "", 14);
root.addView(exportProgressLbl);
cancelBtn = Ui.button(this, "✖ Cancelar exportación", v -> cancelExport());
cancelBtn.setVisibility(View.GONE);
root.addView(cancelBtn);
status = Ui.text(this, "Elige un video para empezar.", 14);
root.addView(status);
Ui.scroll(this, root);
player = new ExoPlayer.Builder(this).build();
playerView.setPlayer(player);
buildControls(controls);
Exporter.cleanupCache(getApplicationContext());
}

protected Button action(String text, View.OnClickListener l) {
Button b = Ui.button(this, text, v -> {
if (busy) return;
if (video == null) { Ui.toast(this, "Primero elige un video"); return; }
l.onClick(v);
});
actionViews.add(b);
return b;
}

protected void setBusy(boolean b) {
busy = b;
for (View v : actionViews) v.setEnabled(!b);
}

protected void setStatus(String s) { runOnUiThread(() -> status.setText(s)); }
protected void showProgress(int p) { runOnUiThread(() -> bar.setProgress(p)); }

private void pick() {
if (busy) return;
Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
i.addCategory(Intent.CATEGORY_OPENABLE);
i.setType("video/*");
startActivityForResult(i, REQ_PICK);
}

@Override
protected void onActivityResult(int req, int res, Intent data) {
super.onActivityResult(req, res, data);
if (req != REQ_PICK || res != RESULT_OK || data == null || data.getData() == null) return;
Uri u = data.getData();
setStatus("Cargando video…");
new Thread(() -> {
try {
VideoInfo v = VideoInfo.load(this, u);
if (v.durationMs <= 0) throw new Exception("duración desconocida");
runOnUiThread(() -> {
video = v;
play(v.uri);
status.setText(v.name + " · " + v.displayW() + "x" + v.displayH() + " · " + Ui.time(v.durationMs));
bar.setProgress(0);
onVideoLoaded();
});
} catch (Throwable e) {
String msg = (e instanceof OutOfMemoryError)
? "No hay suficiente memoria para este video. Prueba con un video más corto o cierra otras apps."
: "No se pudo abrir el video: " + e.getMessage();
setStatus(msg);
}
}).start();
}

protected void play(Uri u) {
player.setMediaItem(MediaItem.fromUri(u));
player.prepare();
player.play();
}

protected void exportAndShow(Composition comp, String prefix) {
player.pause();
exporting = true;
lastProgress = -1;
getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
if (cancelBtn != null) cancelBtn.setVisibility(View.VISIBLE);
if (exportProgressLbl != null) exportProgressLbl.setText("Exportando…");
setStatus("Creando video… (no cierres la app)");
Exporter.export(this, comp, prefix, new Exporter.Callback() {
@Override public void onProgress(int pct) {
lastProgress = pct;
bar.setProgress(pct);
if (exportProgressLbl != null) exportProgressLbl.setText("Exportando… " + pct + "%");
}
@Override public void onDone(Uri galleryUri, File file) {
finishExport();
status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo. Mostrando el resultado.");
play(Uri.fromFile(file));
}
@Override public void onError(String msg) {
finishExport();
status.setText("❌ " + msg);
}
@Override public void onCancelled() {
finishExport();
bar.setProgress(0);
status.setText("Exportación cancelada");
}
});
}

private void finishExport() {
exporting = false;
if (cancelBtn != null) cancelBtn.setVisibility(View.GONE);
if (exportProgressLbl != null) exportProgressLbl.setText("");
getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
setBusy(false);
}

private void cancelExport() {
if (!exporting) return;
setStatus("Cancelando exportación…");
Exporter.cancel();
}

@Override
protected void onStop() {
if (player != null) player.pause();
super.onStop();
}

@Override
protected void onDestroy() {
if (exporting) {
try { Exporter.cancel(); } catch (Throwable ignored) {}
}
if (player != null) player.release();
super.onDestroy();
}
}
