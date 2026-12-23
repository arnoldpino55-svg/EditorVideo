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

public class ProjectActivity extends Activity {
static final int REQ_ADD = 21;
static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f};
static final long MIN_CLIP_MS = 300L;

static final class Clip {
    final VideoInfo info;
    long start, end;
    Clip(VideoInfo i) { info = i; start = 0; end = i.durationMs; }
}

private final ArrayList<Clip> clips = new ArrayList<>();
private LinearLayout list;
private ExoPlayer player;
private TextView speedLbl, status, totalLbl;
private SeekBar speedBar;
private ProgressBar bar;
private Button exportBtn, cancelBtn, addBtn;
private boolean busy;
private Clip activeClip;
private File lastExported;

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
            if (player != null) player.setPlaybackSpeed(speed());
            updateTotal();
        }
    });
    root.addView(speedBar);
    totalLbl = Ui.text(this, "", 14);
    root.addView(totalLbl);
    exportBtn = Ui.button(this, "💾 Exportar video", v -> export());
    root.addView(exportBtn);
    cancelBtn = Ui.button(this, "✖ Cancelar exportación", v -> Exporter.cancel());
    cancelBtn.setVisibility(View.GONE);
    root.addView(cancelBtn);
    bar = Ui.progress(this);
    root.addView(bar);
    status = Ui.text(this, "Agrega clips para empezar. Se unen en el orden de la lista.", 14);
    root.addView(status);
    Ui.scroll(this, root);
    player = new ExoPlayer.Builder(this).build();
    pv.setPlayer(player);
    rebuild();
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
    try {
        startActivityForResult(i, REQ_ADD);
    } catch (Exception e) {
        status.setText("❌ No se pudo abrir el selector de archivos.");
    }
}

@Override
protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req != REQ_ADD || res != RESULT_OK || data == null) return;
    final ArrayList<Uri> uris = new ArrayList<>();
    ClipData cd = data.getClipData();
    if (cd != null) for (int k = 0; k < cd.getItemCount(); k++) uris.add(cd.getItemAt(k).getUri());
    else if (data.getData() != null) uris.add(data.getData());
    if (uris.isEmpty()) return;
    status.setText("Cargando clips…");
    new Thread(() -> {
        final ArrayList<Clip> loaded = new ArrayList<>();
        final StringBuilder errs = new StringBuilder();
        for (Uri u : uris) {
            try {
                VideoInfo v = VideoInfo.load(this, u);
                if (v.durationMs <= 0) {
                    errs.append(v.name).append(": no se pudo leer la duración del video. ");
                    continue;
                }
                loaded.add(new Clip(v));
            } catch (OutOfMemoryError oom) {
                errs.append("No hay suficiente memoria para este video. Prueba con un video más corto o cierra otras apps. ");
            } catch (Throwable e) {
                errs.append(e.getMessage() != null ? e.getMessage() : "archivo inválido").append(". ");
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
    if (player == null) return;
    activeClip = c;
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
        card.addView(Ui.text(this, "Clip " + (i + 1) + ": " + c.info.name + "  (" + Ui.time(c.info.durationMs) + ")", 15));
        final TextView range = Ui.text(this, "", 14);
        card.addView(range);
        final long dur = Math.max(1, c.info.durationMs);
        final Runnable upd = () -> range.setText("Desde " + Ui.time(c.start) + " hasta " + Ui.time(c.end) + "  →  " + Ui.time(Math.max(0, c.end - c.start)));
        upd.run();

        card.addView(Ui.text(this, "Inicio:", 13));
        final SeekBar sStart = Ui.seek(this, 1000, (int) (c.start * 1000 / dur));
        card.addView(sStart);

        final SeekBar sEnd = Ui.seek(this, 1000, (int) (c.end * 1000 / dur));

        final Runnable syncBarsAndPreview = () -> {
            sStart.setProgress((int) (c.start * 1000 / dur));
            sEnd.setProgress((int) (c.end * 1000 / dur));
            upd.run();
            updateTotal();
            preview(c);
        };

        LinearLayout startBtns = Ui.row(this);
        startBtns.addView(Ui.smallButton(this, "−1 s", v -> {
            c.start = Math.max(0, Math.min(c.end - MIN_CLIP_MS, c.start - 1000));
            syncBarsAndPreview.run();
        }));
        startBtns.addView(Ui.smallButton(this, "−0,1 s", v -> {
            c.start = Math.max(0, Math.min(c.end - MIN_CLIP_MS, c.start - 100));
            syncBarsAndPreview.run();
        }));
        startBtns.addView(Ui.smallButton(this, "+0,1 s", v -> {
            c.start = Math.max(0, Math.min(c.end - MIN_CLIP_MS, c.start + 100));
            syncBarsAndPreview.run();
        }));
        startBtns.addView(Ui.smallButton(this, "+1 s", v -> {
            c.start = Math.max(0, Math.min(c.end - MIN_CLIP_MS, c.start + 1000));
            syncBarsAndPreview.run();
        }));
        card.addView(startBtns);

        card.addView(Ui.text(this, "Fin:", 13));
        card.addView(sEnd);

        LinearLayout endBtns = Ui.row(this);
        endBtns.addView(Ui.smallButton(this, "−1 s", v -> {
            c.end = Math.min(dur, Math.max(c.start + MIN_CLIP_MS, c.end - 1000));
            syncBarsAndPreview.run();
            if (player != null) player.seekTo(Math.max(0, c.end - c.start - 2000));
        }));
        endBtns.addView(Ui.smallButton(this, "−0,1 s", v -> {
            c.end = Math.min(dur, Math.max(c.start + MIN_CLIP_MS, c.end - 100));
            syncBarsAndPreview.run();
            if (player != null) player.seekTo(Math.max(0, c.end - c.start - 2000));
        }));
        endBtns.addView(Ui.smallButton(this, "+0,1 s", v -> {
            c.end = Math.min(dur, Math.max(c.start + MIN_CLIP_MS, c.end + 100));
            syncBarsAndPreview.run();
            if (player != null) player.seekTo(Math.max(0, c.end - c.start - 2000));
        }));
        endBtns.addView(Ui.smallButton(this, "+1 s", v -> {
            c.end = Math.min(dur, Math.max(c.start + MIN_CLIP_MS, c.end + 1000));
            syncBarsAndPreview.run();
            if (player != null) player.seekTo(Math.max(0, c.end - c.start - 2000));
        }));
        card.addView(endBtns);

        LinearLayout hereBtns = Ui.row(this);
        hereBtns.addView(Ui.smallButton(this, "Inicio = aquí", v -> {
            if (player == null) return;
            if (activeClip != c) {
                Ui.toast(this, "Primero pulsa ▶ Ver en este clip");
                return;
            }
            long realPos = c.start + Math.max(0, player.getCurrentPosition());
            long clamped = Math.max(0, Math.min(c.end - MIN_CLIP_MS, realPos));
            c.start = clamped;
            syncBarsAndPreview.run();
        }));
        hereBtns.addView(Ui.smallButton(this, "Fin = aquí", v -> {
            if (player == null) return;
            if (activeClip != c) {
                Ui.toast(this, "Primero pulsa ▶ Ver en este clip");
                return;
            }
            long realPos = c.start + Math.max(0, player.getCurrentPosition());
            long clamped = Math.min(dur, Math.max(c.start + MIN_CLIP_MS, realPos));
            c.end = clamped;
            syncBarsAndPreview.run();
            if (player != null) player.seekTo(Math.max(0, c.end - c.start - 2000));
        }));
        card.addView(hereBtns);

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
                if (player != null) player.seekTo(Math.max(0, c.end - c.start - 2000));
            }
        });
        LinearLayout row = Ui.row(this);
        row.addView(Ui.smallButton(this, "▶ Ver", v -> preview(c)));
        row.addView(Ui.smallButton(this, "↑", v -> { if (!busy && idx > 0) { Collections.swap(clips, idx, idx - 1); rebuild(); } }));
        row.addView(Ui.smallButton(this, "↓", v -> { if (!busy && idx < clips.size() - 1) { Collections.swap(clips, idx, idx + 1); rebuild(); } }));
        row.addView(Ui.smallButton(this, "✕ Quitar", v -> { if (!busy) { if (activeClip == c) activeClip = null; clips.remove(idx); rebuild(); } }));
        card.addView(row);
        list.addView(card);
    }
    updateTotal();
}

private void export() {
    if (busy) return;
    if (clips.isEmpty()) { Ui.toast(this, "Agrega al menos un clip"); return; }
    for (int i = 0; i < clips.size(); i++) {
        Clip c = clips.get(i);
        if (c.info.durationMs <= 0) {
            status.setText("❌ El clip " + (i + 1) + " (" + c.info.name + ") no tiene una duración válida. Quítalo o elige otro archivo.");
            return;
        }
        if (c.start >= c.end || (c.end - c.start) < MIN_CLIP_MS) {
            status.setText("❌ Corrige el clip " + (i + 1) + " (" + c.info.name + "): el inicio debe ser menor que el fin y durar al menos 0,3 s.");
            return;
        }
    }
    busy = true;
    exportBtn.setEnabled(false);
    addBtn.setEnabled(false);
    cancelBtn.setVisibility(View.VISIBLE);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (player != null) player.pause();
    float sp = speed();
    VideoInfo first = clips.get(0).info;
    int w = first.displayW(), h = first.displayH();
    float k = Math.min(1f, 1920f / Math.max(w, h));
    w = Math.max(2, Math.round(w * k / 2f) * 2);
    h = Math.max(2, Math.round(h * k / 2f) * 2);
    Composition comp;
    try {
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
        comp = new Composition.Builder(ImmutableList.of(new EditedMediaItemSequence(items)))
                .experimentalSetForceAudioTrack(true)
                .build();
    } catch (Throwable e) {
        done();
        status.setText("❌ " + Exporter.humanError(e));
        return;
    }
    status.setText("Exportando… (no cierres la app)");
    bar.setProgress(0);
    Exporter.export(this, comp, "editado", new Exporter.Callback() {
        @Override public void onProgress(int pct) {
            if (pct >= 0) {
                bar.setProgress(pct);
                status.setText("Exportando… " + pct + "%");
            } else {
                status.setText("Exportando…");
            }
        }
        @Override public void onDone(Uri galleryUri, File file) {
            done();
            lastExported = file;
            status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo. Mostrando el resultado.");
            if (player != null) {
                activeClip = null;
                player.setPlaybackSpeed(1f);
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
                player.prepare();
                player.play();
            }
        }
        @Override public void onError(String msg) {
            done();
            status.setText("❌ " + msg);
        }
        @Override public void onCancelled() {
            done();
            bar.setProgress(0);
            status.setText("Exportación cancelada");
        }
    });
}

private void done() {
    busy = false;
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
    if (busy) Exporter.cancel();
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (player != null) {
        player.release();
        player = null;
    }
    Exporter.cleanupOldCache(this, lastExported);
    super.onDestroy();
}


}
