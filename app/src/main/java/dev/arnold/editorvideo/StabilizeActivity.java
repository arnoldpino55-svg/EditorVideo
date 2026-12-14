package dev.arnold.editorvideo;

import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.Effect;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;

public class StabilizeActivity extends ToolActivity {
    private SeekBar strength;
    private TextView label;

    @Override String title() { return "Estabilizador"; }

    @Override
    void buildControls(LinearLayout c) {
        label = Ui.text(this, "", 15);
        c.addView(label);
        strength = Ui.seek(this, 9, 4);
        strength.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { updateLabel(); }
        });
        c.addView(strength);
        updateLabel();
        c.addView(Ui.text(this, "Más intensidad = más suave, pero recorta más el borde.", 13));
        c.addView(action("🎥 Analizar y estabilizar", v -> run()));
    }

    private void updateLabel() {
        int s = strength.getProgress() + 1;
        label.setText("Intensidad: " + s + " / 10  (recorte " + Math.round((0.05f + 0.015f * s) * 100) + "%)");
    }

    private void run() {
        if (!openCvOk) { Ui.toast(this, "OpenCV no se pudo cargar"); return; }
        setBusy(true);
        final int s = strength.getProgress() + 1;
        final VideoInfo v = video;
        player.pause();
        setStatus("Paso 1 de 2: analizando movimiento…");
        new Thread(() -> {
            try {
                Stabilizer st = Stabilizer.analyze(this, v, s, p -> showProgress(p));
                runOnUiThread(() -> {
                    bar.showProgress(0);
                    status.setText("Paso 2 de 2: creando video estabilizado…");
                    EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(v.uri))
                            .setEffects(new Effects(ImmutableList.<AudioProcessor>of(),
                                    ImmutableList.<Effect>of(st.effect(v.displayW(), v.displayH()))))
                            .build();
                    exportAndShow(Exporter.single(item), "estabilizado");
                });
            } catch (Throwable e) {
                runOnUiThread(() -> { setBusy(false); status.setText("❌ Error al analizar: " + e.getMessage()); });
            }
        }).start();
    }
}
