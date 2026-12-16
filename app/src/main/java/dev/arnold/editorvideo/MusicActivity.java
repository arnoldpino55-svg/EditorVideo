package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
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
    private TextView videoLbl, audioLbl, offsetLbl, volLbl, status;
    private SeekBar offsetBar, volBar;
    private CheckBox loopBox, fadeBox;
    private ProgressBar bar;
    private Button previewBtn, exportBtn, pickAudioBtn;
    private VideoInfo video;
    private MusicComposer.AudioInfo audio;
    private long offsetMs;
    private boolean busy;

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

        previewBtn = Ui.button(this, "▶ Vista previa", v -> startPreview());
        root.addView(previewBtn);
        exportBtn = Ui.button(this, "💾 Exportar video con música", v -> export());
        root.addView(exportBtn);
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
                } catch (Exception e) {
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
                } catch (Exception e) {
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
                loopBox.isChecked(), fadeBox.isChecked(), forPreview);
    }

    private void releasePreview() {
        if (preview != null) {
            playerView.setPlayer(null);
            preview.release();
            preview = null;
        }
    }

    private void stopPreview() {
        if (preview != null && !busy) releasePreview();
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
        exportBtn.setEnabled(false);
        previewBtn.setEnabled(false);
        bar.setProgress(0);
        status.setText("Creando video con música… (no cierres la app)");
        Exporter.export(this, comp, "musica", new Exporter.Callback() {
            @Override public void onProgress(int pct) { bar.setProgress(pct); }
            @Override public void onDone(Uri galleryUri, File file) {
                done();
                status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo.");
            }
            @Override public void onError(String msg) {
                done();
                status.setText("❌ No se pudo crear el video. " + msg + " Prueba con otro audio (mp3 o m4a) o con otro video.");
            }
        });
    }

    private void done() {
        busy = false;
        exportBtn.setEnabled(true);
        previewBtn.setEnabled(true);
    }

    @Override
    protected void onStop() {
        releasePreview();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        releasePreview();
        super.onDestroy();
    }
}
