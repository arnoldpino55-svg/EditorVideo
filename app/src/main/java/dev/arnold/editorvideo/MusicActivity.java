package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.CompositionPlayer;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.util.Locale;

/** Pone música a un video, silenciando por completo el audio original. */
public class MusicActivity extends Activity {
static final int REQ_VIDEO = 31, REQ_AUDIO = 32;

private PlayerView playerView;
private CompositionPlayer preview;
private ExoPlayer player;
private TextView videoLbl, audioLbl, offsetLbl, volLbl, status, exportProgressLbl;
private SeekBar offsetBar, volBar, origVolBar;
private CheckBox loopBox, fadeBox, keepAudioBox, fadeInBox;
private ProgressBar bar;
private Button previewBtn, exportBtn, pickAudioBtn, cancelBtn;
private VideoInfo video;
private MusicComposer.AudioInfo audio;
private long offsetMs;
private boolean busy;
private boolean exporting;
private int lastProgress = -1;
private boolean showingResult;

@Override
protected void onCreate(Bundle b) {
super.onCreate(b);
LinearLayout root = Ui.col(this);
root.addView(Ui.text(this, "Música / Cambiar audio", 24));
root.addView(Ui.text(this, "Ponle música a tu video. El sonido original del video no se escucha.", 14));
root.addView(Ui.button(this, "📂 1. Elegir video", v -> pick(REQ_VIDEO)));
videoLbl = Ui.text(this, "Video: ninguno", 14);
root.addView(videoLbl);
pickAudioBtn = Ui.button(this, "🎵 2. Elegir música o audio", v -> pick(REQ_AUDIO));
root.addView(pickAudioBtn);
audioLbl = Ui.text(this, "Música: ninguna", 14);
root.addView(audioLbl);

playerView = new PlayerView(this);
playerView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 260)));
root.addView(playerView);

offsetLbl = Ui.text(this, "Empezar la música desde: 0.0 s", 15);
root.addView(offsetLbl);
offsetBar = Ui.seek(this, 1, 0);
offsetBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
@Override public void onProgressChanged(SeekBar s, int p, boolean user) {
offsetMs = p * 100L;
offsetLbl.setText("Empezar la música desde: " + String.format(Locale.US, "%.1f", offsetMs / 1000f) + " s");
}
@Override public void onStopTrackingTouch(SeekBar s) { stopPreview(); }
});
root.addView(offsetBar);
LinearLayout orow = Ui.row(this);
orow.addView(Ui.smallButton(this, "−1 s", v -> nudge(-1000)));
orow.addView(Ui.smallButton(this, "−0,1 s", v -> nudge(-100)));
orow.addView(Ui.smallButton(this, "+0,1 s", v -> nudge(100)));
orow.addView(Ui.smallButton(this, "+1 s", v -> nudge(1000)));
root.addView(orow);
root.addView(Ui.text(this, "Úsalo para saltarte la introducción de la canción.", 13));

volLbl = Ui.text(this, "Volumen de la música: 100%", 15);
root.addView(volLbl);
volBar = Ui.seek(this, 150, 100);
volBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
@Override public void onProgressChanged(SeekBar s, int p, boolean user) {
volLbl.setText("Volumen de la música: " + p + "%");
}
@Override public void onStopTrackingTouch(SeekBar s) { stopPreview(); }
});
root.addView(volBar);

keepAudioBox = new CheckBox(this);
keepAudioBox.setText("Mantener el sonido original del video (mezclado con la música)");
keepAudioBox.setChecked(false);
keepAudioBox.setOnCheckedChangeListener((bv, c) -> { stopPreview(); updateOrigVolVisibility(); });
root.addView(keepAudioBox);

origVolBar = Ui.seek(this, 100, 100);
origVolBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
@Override public void onProgressChanged(SeekBar sb, int p, boolean user) {}
@Override public void onStopTrackingTouch(SeekBar s) { stopPreview(); }
});
root.addView(origVolBar);
updateOrigVolVisibility();

loopBox = new CheckBox(this);
loopBox.setText("Repetir la música si es más corta que el video");
loopBox.setChecked(true);
loopBox.setOnCheckedChangeListener((bv, c) -> stopPreview());
root.addView(loopBox);
root.addView(Ui.text(this, "Si la música es más larga, se corta al terminar el video.", 13));

fadeBox = new CheckBox(this);
fadeBox.setText("Desvanecer la música al final");
fadeBox.setChecked(true);
fadeBox.setOnCheckedChangeListener((bv, c) -> stopPreview());
root.addView(fadeBox);

fadeInBox = new CheckBox(this);
fadeInBox.setText("Aparecer la música suavemente al inicio");
fadeInBox.setChecked(false);
fadeInBox.setOnCheckedChangeListener((bv, c) -> stopPreview());
root.addView(fadeInBox);

previewBtn = Ui.button(this, "▶ Vista previa", v -> startPreview());
root.addView(previewBtn);
exportBtn = Ui.button(this, "💾 Exportar video con música", v -> export());
root.addView(exportBtn);
cancelBtn = Ui.button(this, "✖ Cancelar exportación", v -> cancelExport());
cancelBtn.setVisibility(View.GONE);
root.addView(cancelBtn);
bar = Ui.progress(this);
root.addView(bar);
exportProgressLbl = Ui.text(this, "", 14);
root.addView(exportProgressLbl);
status = Ui.text(this, "Elige un video y una música para empezar.", 14);
root.addView(status);
Ui.scroll(this, root);
Exporter.cleanupCache(getApplicationContext());
}

private void updateOrigVolVisibility() {
origVolBar.setVisibility(keepAudioBox.isChecked() ? View.VISIBLE : View.GONE);
}

private void nudge(long d) {
if (audio == null) { Ui.toast(this, "Primero elige la música"); return; }
long max = Math.max(0, audio.durationMs - 500);
offsetMs = Math.max(0, Math.min(max, offsetMs + d));
offsetBar.setProgress((int) (offsetMs / 100));
offsetMs = offsetBar.getProgress() * 100L;
offsetLbl.setText("Empezar la música desde: " + String.format(Locale.US, "%.1f", offsetMs / 1000f) + " s");
stopPreview();
}

private void pick(int req) {
if (busy) return;
Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
i.addCategory(Intent.CATEGORY_OPENABLE);
i.setType(req == REQ_VIDEO ? "video/*" : "audio/*");
try {
startActivityForResult(i, req);
} catch (Exception e) {
status.setText("❌ No se pudo abrir el selector de archivos.");
}
}

@Override
protected void onActivityResult(int req, int res, Intent data) {
super.onActivityResult(req, res, data);
if (res != RESULT_OK || data == null) return;
Uri u = data.getData();
if (u == null && data.getClipData() != null) {
ClipData cd = data.getClipData();
if (cd.getItemCount() > 0) u = cd.getItemAt(0).getUri();
}
if (u == null) return;
final Uri uri = u;
stopPreview();
if (req == REQ_VIDEO) {
status.setText("Cargando video…");
new Thread(() -> {
try {
VideoInfo v = VideoInfo.load(this, uri);
if (v.durationMs <= 0) throw new Exception("duración desconocida");
runOnUiThread(() -> {
video = v;
videoLbl.setText("Video: " + v.name + " · " + v.displayW() + "x" + v.displayH() + " · " + Ui.time(v.durationMs));
status.setText(audio == null ? "Ahora elige la música." : "Listo. Prueba la vista previa o exporta.");
});
} catch (Throwable e) {
runOnUiThread(() -> { videoLbl.setText("Video: ninguno"); status.setText("❌ No se pudo abrir el video. Elige otro archivo de video."); });
}
}).start();
} else if (req == REQ_AUDIO) {
status.setText("Cargando música…");
new Thread(() -> {
try {
MusicComposer.AudioInfo a = MusicComposer.loadAudio(this, uri);
runOnUiThread(() -> {
audio = a;
offsetMs = 0;
offsetBar.setMax((int) Math.max(1, (a.durationMs - 500) / 100));
offsetBar.setProgress(0);
audioLbl.setText("Música: " + a.name + " · " + Ui.time(a.durationMs));
status.setText(video == null ? "Ahora elige el video." : "Listo. Prueba la vista previa o exporta.");
});
} catch (Throwable e) {
runOnUiThread(() -> {
audioLbl.setText("Música: ninguna");
status.setText("❌ " + (e instanceof MusicComposer.UserError ? e.getMessage() : "No se pudo abrir el audio. Elige un archivo mp3, m4a, aac, wav u ogg."));
});
}
}).start();
}
}

private boolean ready() {
if (busy) return false;
if (video == null) { Ui.toast(this, "Primero elige un video"); return false; }
if (audio == null) { Ui.toast(this, "Primero elige la música o el audio"); return false; }
return true;
}

private Composition composition(boolean forPreview) {
return MusicComposer.build(video, audio, offsetMs, volBar.getProgress() / 100f,
keepAudioBox.isChecked(), origVolBar.getProgress() / 100f,
loopBox.isChecked(), fadeBox.isChecked(), fadeInBox.isChecked(), forPreview);
}

private void releasePreview() {
if (preview != null) {
playerView.setPlayer(null);
preview.release();
preview = null;
}
if (player != null) {
playerView.setPlayer(null);
player.release();
player = null;
}
}

private void stopPreview() {
if (!exporting) releasePreview();
}

private void startPreview() {
if (!ready()) return;
releasePreview();
try {
preview = new CompositionPlayer.Builder(this).build();
preview.addListener(new Player.Listener() {
@Override public void onPlayerError(PlaybackException error) {
status.setText("❌ No se pudo mostrar la vista previa (" + error.getErrorCodeName() + "). Igual puedes intentar exportar.");
}
});
preview.setComposition(composition(true));
preview.prepare();
preview.play();
playerView.setPlayer(preview);
status.setText("Vista previa: el video va sin su sonido original, solo con la música.");
} catch (Throwable e) {
releasePreview();
status.setText("❌ No se pudo mostrar la vista previa: " + e.getMessage());
}
}

private void export() {
if (!ready()) return;
Composition comp;
try {
comp = composition(false);
} catch (Throwable e) {
status.setText("❌ No se pudo preparar el video: " + e.getMessage());
return;
}
releasePreview();
busy = true;
exporting = true;
lastProgress = -1;
exportBtn.setEnabled(false);
previewBtn.setEnabled(false);
cancelBtn.setVisibility(View.VISIBLE);
getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
bar.setProgress(0);
exportProgressLbl.setText("Exportando…");
status.setText("Creando video con música… (no cierres la app)");
Exporter.export(this, comp, "musica", new Exporter.Callback() {
@Override public void onProgress(int pct) {
lastProgress = pct;
bar.setProgress(pct);
exportProgressLbl.setText("Exportando… " + pct + "%");
}
@Override public void onDone(Uri galleryUri, File file) {
finishExport();
status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo. Mostrando el resultado.");
showResult(file);
}
@Override public void onError(String msg) {
finishExport();
status.setText("❌ No se pudo crear el video. " + msg + " Prueba con otro audio (mp3 o m4a) o con otro video.");
}
@Override public void onCancelled() {
finishExport();
bar.setProgress(0);
status.setText("Exportación cancelada");
}
});
}

private void showResult(File file) {
try {
releasePreview();
player = new ExoPlayer.Builder(this).build();
playerView.setPlayer(player);
player.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(file)));
player.prepare();
player.play();
showingResult = true;
} catch (Throwable e) {
status.setText("❌ No se pudo mostrar el resultado: " + e.getMessage());
}
}

private void finishExport() {
busy = false;
exporting = false;
exportBtn.setEnabled(true);
previewBtn.setEnabled(true);
cancelBtn.setVisibility(View.GONE);
exportProgressLbl.setText("");
getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
}

private void cancelExport() {
if (!exporting) return;
status.setText("Cancelando exportación…");
Exporter.cancel();
}

@Override
protected void onStop() {
if (!exporting) releasePreview();
else if (preview != null) { preview.pause(); }
super.onStop();
}

@Override
protected void onDestroy() {
if (exporting) {
try { Exporter.cancel(); } catch (Throwable ignored) {}
}
releasePreview();
super.onDestroy();
}
}
