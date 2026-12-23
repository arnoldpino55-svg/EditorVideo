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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.SpeedChangeEffect;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.ui.PlayerView;
import com.google.common.collect.ImmutableList;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class ProjectActivity extends Activity {
static final int REQ_ADD = 21;
static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f};
static final long MIN_CLIP_MS = 300;

static final class Clip {
final VideoInfo info;
long start, end;
Clip(VideoInfo i) { info = i; start = 0; end = i.durationMs; }
}

private final ArrayList<Clip> clips = new ArrayList<>();
private LinearLayout list;
private ExoPlayer player;
private TextView speedLbl, status, totalLbl, exportProgressLbl;
private SeekBar speedBar;
private ProgressBar bar;
private Button exportBtn, addBtn, cancelBtn;
private boolean busy;
private boolean exporting;
private float lastSpeed = 1f;
private int lastProgress = -1;

@Override
protected void onCreate(Bundle b) {
super.onCreate(b);
LinearLayout root = Ui.col(this);
root.addView(Ui.text(this, "Recortar, unir y velocidad", 24));
addBtn = Ui.button(this, "➕ Agregar clips (puedes elegir varios)", v -> add());
root.addView(addBtn);
PlayerView pv = new PlayerView(this);
pv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 240)));
root.addView(pv);
list = Ui.col(this);
list.setPadding(0, 0, 0, 0);
root.addView(list);
speedLbl = Ui.text(this, "Velocidad: 1x", 16);
root.addView(speedLbl);
speedBar = Ui.seek(this, SPEEDS.length - 1, 3);
speedBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
@Override public void onProgressChanged(SeekBar s, int p, boolean f) {
speedLbl.setText("Velocidad: " + fmtSpeed(speed()) + "x");
player.setPlaybackSpeed(speed());
updateTotal();
}
});
root.addView(speedBar);
totalLbl = Ui.text(this, "", 14);
root.addView(totalLbl);
exportBtn = Ui.button(this, "💾 Exportar video", v -> export());
root.addView(exportBtn);
cancelBtn = Ui.button(this, "✖ Cancelar exportación", v -> cancelExport());
cancelBtn.setVisibility(View.GONE);
root.addView(cancelBtn);
bar = Ui.progress(this);
root.addView(bar);
exportProgressLbl = Ui.text(this, "", 14);
root.addView(exportProgressLbl);
status = Ui.text(this, "Agrega clips para empezar. Se unen en el orden de la lista.", 14);
root.addView(status);
Ui.scroll(this, root);
player = new ExoPlayer.Builder(this).build();
pv.setPlayer(player);
rebuild();
Exporter.cleanupCache(getApplicationContext());
}

private float speed() { return SPEEDS[speedBar.getProgress()]; }

static String fmtSpeed(float s) {
return (s == (int) s) ? String.valueOf((int) s) : String.valueOf(s);
}

private void add() {
if (busy) return;
Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
i.addCategory(Intent.CATEGORY_OPENABLE);
i.setType("video/*");
i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
startActivityForResult(i, REQ_ADD);
}

@Override
protected void onActivityResult(int req, int res, Intent data) {
super.onActivityResult(req, res, data);
if (req != REQ_ADD || res != RESULT_OK || data == null) return;
final ArrayList<Uri> uris = new ArrayList<>();
ClipData cd = data.getClipData();
if (cd != null) for (int k = 0; k < cd.getItemCount(); k++) uris.add(cd.getItemAt(k).getUri());
else if (data.getData() != null) uris.add(data.getData());
status.setText("Cargando clips…");
new Thread(() -> {
final ArrayList<Clip> loaded = new ArrayList<>();
final StringBuilder errs = new StringBuilder();
for (Uri u : uris) {
try {
VideoInfo vi = VideoInfo.load(this, u);
if (vi.durationMs <= 0) throw new Exception("duración desconocida");
loaded.add(new Clip(vi));
} catch (Throwable e) {
errs.append(e.getMessage()).append(". ");
}
}
runOnUiThread(() -> {
clips.addAll(loaded);
rebuild();
status.setText(errs.length() > 0 ? "Algunos archivos no se pudieron abrir: " + errs : "Clips: " + clips.size());
if (!loaded.isEmpty()) preview(loaded.get(0));
});
}).start();
}

private void preview(Clip c) {
MediaItem mi = clipped(c);
player.setMediaItem(mi);
player.setPlaybackSpeed(speed());
player.prepare();
player.play();
}

private MediaItem clipped(Clip c) {
MediaItem.ClippingConfiguration.Builder cb = new MediaItem.ClippingConfiguration.Builder()
.setStartPositionMs(c.start);
cb.setEndPositionMs(c.end >= c.info.durationMs ? C.TIME_END_OF_SOURCE : c.end);
return new MediaItem.Builder().setUri(c.info.uri).setClippingConfiguration(cb.build()).build();
}

private void updateTotal() {
long t = 0;
for (Clip c : clips) t += Math.max(0, c.end - c.start);
totalLbl.setText(clips.isEmpty() ? "" : "Duración final aprox.: " + Ui.time((long) (t / speed())));
}

private void rebuild() {
list.removeAllViews();
for (int i = 0; i < clips.size(); i++) {
final int idx = i;
final Clip c = clips.get(i);
LinearLayout card = Ui.col(this);
card.setBackgroundColor(0x22FFFFFF);
LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
lp.bottomMargin = Ui.dp(this, 8);
card.setLayoutParams(lp);
card.addView(Ui.text(this, "Clip " + (i + 1) + ": " + c.info.name + " (" + Ui.time(c.info.durationMs) + ")", 15));
final TextView range = Ui.text(this, "", 14);
card.addView(range);
final long dur = Math.max(1, c.info.durationMs);
final Runnable upd = () -> range.setText("Desde " + Ui.time(c.start) + " hasta " + Ui.time(c.end) + " → " + Ui.time(Math.max(0, c.end - c.start)));
upd.run();
card.addView(Ui.text(this, "Inicio:", 13));
final SeekBar sStart = Ui.seek(this, 1000, (int) (c.start * 1000 / dur));
card.addView(sStart);
card.addView(Ui.text(this, "Fin:", 13));
final SeekBar sEnd = Ui.seek(this, 1000, (int) (c.end * 1000 / dur));
card.addView(sEnd);

LinearLayout rowStart = Ui.row(this);
rowStart.addView(Ui.smallButton(this, "−1 s", v -> { if (busy) return; adjustStart(c, -1000, sStart, sEnd, dur, upd); }));
rowStart.addView(Ui.smallButton(this, "−0,1 s", v -> { if (busy) return; adjustStart(c, -100, sStart, sEnd, dur, upd); }));
rowStart.addView(Ui.smallButton(this, "+0,1 s", v -> { if (busy) return; adjustStart(c, 100, sStart, sEnd, dur, upd); }));
rowStart.addView(Ui.smallButton(this, "+1 s", v -> { if (busy) return; adjustStart(c, 1000, sStart, sEnd, dur, upd); }));
card.addView(rowStart);

LinearLayout rowEnd = Ui.row(this);
rowEnd.addView(Ui.smallButton(this, "−1 s", v -> { if (busy) return; adjustEnd(c, -1000, sStart, sEnd, dur, upd); }));
rowEnd.addView(Ui.smallButton(this, "−0,1 s", v -> { if (busy) return; adjustEnd(c, -100, sStart, sEnd, dur, upd); }));
rowEnd.addView(Ui.smallButton(this, "+0,1 s", v -> { if (busy) return; adjustEnd(c, 100, sStart, sEnd, dur, upd); }));
rowEnd.addView(Ui.smallButton(this, "+1 s", v -> { if (busy) return; adjustEnd(c, 1000, sStart, sEnd, dur, upd); }));
card.addView(rowEnd);

LinearLayout rowHere = Ui.row(this);
rowHere.addView(Ui.smallButton(this, "Inicio = aquí", v -> {
if (busy) return;
long real = c.start + Math.max(0, player.getCurrentPosition());
if (real > c.end - MIN_CLIP_MS) real = Math.max(0, c.end - MIN_CLIP_MS);
c.start = real;
syncBars(c, sStart, sEnd, dur);
upd.run();
updateTotal();
preview(c);
}));
rowHere.addView(Ui.smallButton(this, "Fin = aquí", v -> {
if (busy) return;
long real = c.start + Math.max(0, player.getCurrentPosition());
if (real < c.start + MIN_CLIP_MS) real = Math.min(c.info.durationMs, c.start + MIN_CLIP_MS);
c.end = Math.min(c.info.durationMs, real);
syncBars(c, sStart, sEnd, dur);
upd.run();
updateTotal();
preview(c);
}));
card.addView(rowHere);

sStart.setOnSeekBarChangeListener(new Ui.SeekListener() {
@Override public void onProgressChanged(SeekBar s, int p, boolean user) {
if (!user) return;
long v = p * dur / 1000;
if (v > c.end - MIN_CLIP_MS) v = Math.max(0, c.end - MIN_CLIP_MS);
c.start = v;
upd.run();
updateTotal();
}
@Override public void onStopTrackingTouch(SeekBar s) { s.setProgress((int) (c.start * 1000 / dur)); preview(c); }
});
sEnd.setOnSeekBarChangeListener(new Ui.SeekListener() {
@Override public void onProgressChanged(SeekBar s, int p, boolean user) {
if (!user) return;
long v = p * dur / 1000;
if (v < c.start + MIN_CLIP_MS) v = Math.min(dur, c.start + MIN_CLIP_MS);
c.end = v;
upd.run();
updateTotal();
}
@Override public void onStopTrackingTouch(SeekBar s) {
s.setProgress((int) (c.end * 1000 / dur));
preview(c);
player.seekTo(Math.max(0, c.end - c.start - 2000));
}
});
LinearLayout row = Ui.row(this);
row.addView(Ui.smallButton(this, "▶ Ver", v -> preview(c)));
row.addView(Ui.smallButton(this, "↑", v -> { if (!busy && idx > 0) { Collections.swap(clips, idx, idx - 1); rebuild(); } }));
row.addView(Ui.smallButton(this, "↓", v -> { if (!busy && idx < clips.size() - 1) { Collections.swap(clips, idx, idx + 1); rebuild(); } }));
row.addView(Ui.smallButton(this, "✕ Quitar", v -> { if (!busy) { clips.remove(idx); rebuild(); } }));
card.addView(row);
list.addView(card);
}
updateTotal();
}

private void syncBars(Clip c, SeekBar sStart, SeekBar sEnd, long dur) {
sStart.setProgress((int) Math.max(0, Math.min(1000, c.start * 1000 / dur)));
sEnd.setProgress((int) Math.max(0, Math.min(1000, c.end * 1000 / dur)));
}

private void adjustStart(Clip c, long delta, SeekBar sStart, SeekBar sEnd, long dur, Runnable upd) {
long v = c.start + delta;
if (v < 0) v = 0;
if (v > c.end - MIN_CLIP_MS) v = Math.max(0, c.end - MIN_CLIP_MS);
c.start = v;
syncBars(c, sStart, sEnd, dur);
upd.run();
updateTotal();
preview(c);
}

private void adjustEnd(Clip c, long delta, SeekBar sStart, SeekBar sEnd, long dur, Runnable upd) {
long v = c.end + delta;
if (v > c.info.durationMs) v = c.info.durationMs;
if (v < c.start + MIN_CLIP_MS) v = Math.min(c.info.durationMs, c.start + MIN_CLIP_MS);
c.end = v;
syncBars(c, sStart, sEnd, dur);
upd.run();
updateTotal();
preview(c);
}

private void export() {
if (busy) return;
if (clips.isEmpty()) { Ui.toast(this, "Agrega al menos un clip"); return; }
for (int i = 0; i < clips.size(); i++) {
Clip c = clips.get(i);
if (c.start >= c.end) {
Ui.toast(this, "El clip " + (i + 1) + " tiene inicio igual o mayor que el fin. Corrígelo antes de exportar.");
status.setText("❌ Clip " + (i + 1) + ": el inicio debe ser menor que el fin.");
return;
}
if (c.end - c.start < MIN_CLIP_MS) {
Ui.toast(this, "El clip " + (i + 1) + " dura menos de 0,3 s. Ajusta el inicio o el fin.");
status.setText("❌ Clip " + (i + 1) + ": duración menor a 0,3 s. Corrígelo antes de exportar.");
return;
}
}
busy = true;
exporting = true;
lastProgress = -1;
exportBtn.setEnabled(false);
addBtn.setEnabled(false);
cancelBtn.setVisibility(View.VISIBLE);
getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
player.pause();
float sp = speed();
lastSpeed = sp;
VideoInfo first = clips.get(0).info;
int w = first.displayW(), h = first.displayH();
float k = Math.min(1f, 1920f / Math.max(w, h));
w = Math.max(2, Math.round(w * k / 2f) * 2);
h = Math.max(2, Math.round(h * k / 2f) * 2);
List<EditedMediaItem> items = new ArrayList<>();
for (Clip c : clips) {
ArrayList<Effect> ve = new ArrayList<>();
ArrayList<AudioProcessor> ae = new ArrayList<>();
if (clips.size() > 1) ve.add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT));
if (sp != 1f) {
ve.add(new SpeedChangeEffect(sp));
SonicAudioProcessor sonic = new SonicAudioProcessor();
sonic.setSpeed(sp);
ae.add(sonic);
}
items.add(new EditedMediaItem.Builder(clipped(c)).setEffects(new Effects(ae, ve)).build());
}
Composition comp = new Composition.Builder(ImmutableList.of(new EditedMediaItemSequence(items)))
.experimentalSetForceAudioTrack(true)
.build();
status.setText("Exportando… (no cierres la app)");
exportProgressLbl.setText("Exportando…");
bar.setProgress(0);
Exporter.export(this, comp, "editado", new Exporter.Callback() {
@Override public void onProgress(int pct) {
lastProgress = pct;
bar.setProgress(pct);
exportProgressLbl.setText("Exportando… " + pct + "%");
}
@Override public void onDone(Uri galleryUri, File file) {
done();
exportProgressLbl.setText("");
status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo. Mostrando el resultado.");
player.setPlaybackSpeed(1f);
player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
player.prepare();
player.play();
}
@Override public void onError(String msg) {
done();
exportProgressLbl.setText("");
status.setText("❌ " + msg);
}
@Override public void onCancelled() {
done();
exportProgressLbl.setText("");
bar.setProgress(0);
status.setText("Exportación cancelada");
}
});
}

private void cancelExport() {
if (!exporting) return;
status.setText("Cancelando exportación…");
Exporter.cancel();
}

private void done() {
busy = false;
exporting = false;
exportBtn.setEnabled(true);
addBtn.setEnabled(true);
cancelBtn.setVisibility(View.GONE);
getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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
