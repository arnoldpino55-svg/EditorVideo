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
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.CompositionPlayer;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.util.Locale;

/* Pone música a un video, reemplazando o mezclando el audio original. */
public class MusicActivity extends Activity {
static final int REQ_VIDEO = 31, REQ_AUDIO = 32;

private PlayerView playerView;
private CompositionPlayer preview;
private ExoPlayer resultPlayer;
private TextView videoLbl, audioLbl, offsetLbl, volLbl, origVolLbl, status;
private SeekBar offsetBar, volBar, origVolBar;
private CheckBox keepOrigBox, loopBox, fadeInBox, fadeBox;
private ProgressBar bar;
private Button previewBtn, exportBtn, cancelBtn, pickAudioBtn;
private VideoInfo video;
private boolean videoHasAudio;
private MusicComposer.AudioInfo audio;
private long offsetMs;
private boolean busy;
private File lastExported;

@Override
protected void onCreate(Bundle b) {
    super.onCreate(b);
    LinearLayout root = Ui.col(this);
    root.addView(Ui.text(this, "Música / Cambiar audio", 24));
    root.addView(Ui.text(this, "Ponle música a tu video. Puedes silenciar o mezclar el sonido original.", 14));
    LinearLayout vRow = Ui.row(this);
    vRow.addView(Ui.accentButton(this, "🎬 1. Elegir video (Recientes)", 0xFF2ECC71, v -> pickRecent(REQ_VIDEO)),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    vRow.addView(Ui.chipButton(this, "Carpetas…", 0xFF262D38, 0xFFCFD8DC, v -> pick(REQ_VIDEO)));
    root.addView(vRow);
    videoLbl = Ui.text(this, "Video: ninguno", 14);
    root.addView(videoLbl);
    LinearLayout aRow = Ui.row(this);
    pickAudioBtn = Ui.accentButton(this, "🎵 2. Elegir música (Recientes)", 0xFF1E88E5, v -> pickRecent(REQ_AUDIO));
    aRow.addView(pickAudioBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    aRow.addView(Ui.chipButton(this, "Carpetas…", 0xFF262D38, 0xFFCFD8DC, v -> pick(REQ_AUDIO)));
    root.addView(aRow);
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

    keepOrigBox = new CheckBox(this);
    keepOrigBox.setText("Mantener el sonido original del video (mezclado con la música)");
    keepOrigBox.setChecked(false);
    root.addView(keepOrigBox);

    origVolLbl = Ui.text(this, "Volumen del sonido original: 100%", 15);
    root.addView(origVolLbl);
    origVolBar = Ui.seek(this, 100, 100);
    origVolBar.setEnabled(false);
    origVolLbl.setEnabled(false);
    origVolBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
        @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
            origVolLbl.setText("Volumen del sonido original: " + p + "%");
        }
        @Override public void onStopTrackingTouch(SeekBar s) { stopPreview(); }
    });
    root.addView(origVolBar);

    keepOrigBox.setOnCheckedChangeListener((bv, checked) -> {
        origVolBar.setEnabled(checked);
        origVolLbl.setEnabled(checked);
        stopPreview();
    });

    loopBox = new CheckBox(this);
    loopBox.setText("Repetir la música si es más corta que el video");
    loopBox.setChecked(true);
    loopBox.setOnCheckedChangeListener((bv, c) -> stopPreview());
    root.addView(loopBox);
    root.addView(Ui.text(this, "Si la música es más larga, se corta al terminar el video.", 13));

    fadeInBox = new CheckBox(this);
    fadeInBox.setText("Aparecer la música suavemente al inicio");
    fadeInBox.setChecked(false);
    fadeInBox.setOnCheckedChangeListener((bv, c) -> stopPreview());
    root.addView(fadeInBox);

    fadeBox = new CheckBox(this);
    fadeBox.setText("Desvanecer la música al final");
    fadeBox.setChecked(true);
    fadeBox.setOnCheckedChangeListener((bv, c) -> stopPreview());
    root.addView(fadeBox);

    previewBtn = Ui.button(this, "▶ Vista previa", v -> startPreview());
    root.addView(previewBtn);
    exportBtn = Ui.button(this, "💾 Exportar video con música", v -> export());
    root.addView(exportBtn);
    cancelBtn = Ui.button(this, "✖ Cancelar exportación", v -> Exporter.cancel());
    cancelBtn.setVisibility(View.GONE);
    root.addView(cancelBtn);
    bar = Ui.progress(this);
    root.addView(bar);
    status = Ui.text(this, "Elige un video y una música para empezar.", 14);
    root.addView(status);
    Ui.scroll(this, root);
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

private void pickRecent(int req) {
    if (busy) return;
    Intent i = new Intent(this, RecentMediaPickerActivity.class);
    i.putExtra(RecentMediaPickerActivity.EXTRA_MODE,
            req == REQ_VIDEO ? RecentMediaPickerActivity.MODE_SINGLE_VIDEO : RecentMediaPickerActivity.MODE_SINGLE_AUDIO);
    startActivityForResult(i, req);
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
                boolean hasAud = MusicComposer.hasAudioTrack(this, uri);
                runOnUiThread(() -> {
                    video = v;
                    videoHasAudio = hasAud;
                    String extra = hasAud ? "" : " (sin pista de audio)";
                    videoLbl.setText("Video: " + v.name + " · " + v.displayW() + "x" + v.displayH() + " · " + Ui.time(v.durationMs) + extra);
                    status.setText(audio == null ? "Ahora elige la música." : "Listo. Prueba la vista previa o exporta.");
                });
            } catch (OutOfMemoryError oom) {
                runOnUiThread(() -> {
                    videoLbl.setText("Video: ninguno");
                    status.setText("❌ No hay suficiente memoria para este video. Prueba con un video más corto o cierra otras apps.");
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    videoLbl.setText("Video: ninguno");
                    status.setText("❌ No se pudo abrir el video. Elige otro archivo de video.");
                });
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
            } catch (OutOfMemoryError oom) {
                runOnUiThread(() -> {
                    audioLbl.setText("Música: ninguna");
                    status.setText("❌ No hay suficiente memoria para cargar este audio. Cierra otras apps e intenta de nuevo.");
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
    return MusicComposer.build(
            video,
            audio,
            offsetMs,
            volBar.getProgress() / 100f,
            loopBox.isChecked(),
            fadeInBox.isChecked(),
            fadeBox.isChecked(),
            keepOrigBox.isChecked(),
            origVolBar.getProgress() / 100f,
            videoHasAudio,
            forPreview
    );
}

private void releasePreview() {
    playerView.setPlayer(null);
    if (preview != null) {
        try { preview.release(); } catch (Throwable ignored) {}
        preview = null;
    }
    if (resultPlayer != null) {
        try { resultPlayer.release(); } catch (Throwable ignored) {}
        resultPlayer = null;
    }
}

private void stopPreview() {
    if ((preview != null || resultPlayer != null) && !busy) releasePreview();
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
        if (keepOrigBox.isChecked() && videoHasAudio) {
            status.setText("Vista previa: sonido original mezclado con la música.");
        } else {
            status.setText("Vista previa: el video va sin su sonido original, solo con la música.");
        }
    } catch (Throwable e) {
        releasePreview();
        status.setText("❌ " + Exporter.humanError(e));
    }
}

private void showResult(File file) {
    releasePreview();
    try {
        resultPlayer = new ExoPlayer.Builder(this).build();
        resultPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
        playerView.setPlayer(resultPlayer);
        resultPlayer.prepare();
        resultPlayer.play();
    } catch (Throwable e) {
        releasePreview();
    }
}

private void export() {
    if (!ready()) return;
    Composition comp;
    try {
        comp = composition(false);
    } catch (Throwable e) {
        status.setText("❌ " + Exporter.humanError(e));
        return;
    }
    releasePreview();
    busy = true;
    exportBtn.setEnabled(false);
    previewBtn.setEnabled(false);
    cancelBtn.setVisibility(View.VISIBLE);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    bar.setProgress(0);
    status.setText("Exportando… (no cierres la app)");
    Exporter.export(this, comp, "musica", new Exporter.Callback() {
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
            showResult(file);
        }
        @Override public void onError(String msg) {
            done();
            status.setText("❌ No se pudo crear el video. " + msg);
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
    previewBtn.setEnabled(true);
    cancelBtn.setVisibility(View.GONE);
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
}

@Override
protected void onStop() {
    releasePreview();
    super.onStop();
}

@Override
protected void onDestroy() {
    if (busy) Exporter.cancel();
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    releasePreview();
    Exporter.cleanupOldCache(this, lastExported);
    super.onDestroy();
}


}
