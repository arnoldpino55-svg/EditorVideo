package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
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
    private Button exportBtn, addBtn;
    private boolean busy;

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
                try { loaded.add(new Clip(VideoInfo.load(this, u))); }
                catch (Exception e) { errs.append(e.getMessage()).append(". "); }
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
        for (Clip c : clips) t += c.end - c.start;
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
            final Runnable upd = () -> range.setText("Desde " + Ui.time(c.start) + " hasta " + Ui.time(c.end) + "  →  " + Ui.time(c.end - c.start));
            upd.run();
            card.addView(Ui.text(this, "Inicio:", 13));
            final SeekBar sStart = Ui.seek(this, 1000, (int) (c.start * 1000 / dur));
            card.addView(sStart);
            card.addView(Ui.text(this, "Fin:", 13));
            final SeekBar sEnd = Ui.seek(this, 1000, (int) (c.end * 1000 / dur));
            card.addView(sEnd);
            sStart.setOnSeekBarChangeListener(new Ui.SeekListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (!user) return;
                    long v = p * dur / 1000;
                    if (v > c.end - 300) v = Math.max(0, c.end - 300);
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
                    if (v < c.start + 300) v = Math.min(dur, c.start + 300);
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

    private void export() {
        if (busy) return;
        if (clips.isEmpty()) { Ui.toast(this, "Agrega al menos un clip"); return; }
        busy = true;
        exportBtn.setEnabled(false);
        addBtn.setEnabled(false);
        player.pause();
        float sp = speed();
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
        bar.setProgress(0);
        Exporter.export(this, comp, "editado", new Exporter.Callback() {
            @Override public void onProgress(int pct) { bar.setProgress(pct); }
            @Override public void onDone(Uri galleryUri, File file) {
                done();
                status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo. Mostrando el resultado.");
                player.setPlaybackSpeed(1f);
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
                player.prepare();
                player.play();
            }
            @Override public void onError(String msg) { done(); status.setText("❌ " + msg); }
        });
    }

    private void done() {
        busy = false;
        exportBtn.setEnabled(true);
        addBtn.setEnabled(true);
    }

    @Override
    protected void onDestroy() {
        player.release();
        super.onDestroy();
    }
}
