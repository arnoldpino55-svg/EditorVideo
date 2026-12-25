package dev.arnold.editorvideo;

import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;

/**
 * Estabilizador estilo InShot: 4 botones directos (Original, Bajo, Estándar, Más estable),
 * ajuste fino opcional 1–10, porcentaje en vivo sobre la vista previa y aviso 'Estabilización completada'.
 */
public class StabilizeActivity extends ToolActivity {
    private static final String[] PRESET_NAMES = {"Original", "Bajo", "Estándar", "Más estable"};
    private static final int[] PRESET_STRENGTHS = {0, 2, 5, 9};

    private final Button[] presetBtns = new Button[4];
    private int selectedPreset = 3; // Más estable por defecto
    private int customStrength = 9;

    private SeekBar strength;
    private TextView label, overlayPct, overlayDone;

    @Override String title() { return "Estabilizador"; }

    @Override
    void buildControls(LinearLayout c) {
        // Superposiciones sobre la vista previa: % en vivo y aviso "Estabilización completada"
        overlayPct = new TextView(this);
        overlayPct.setTextColor(Color.WHITE);
        overlayPct.setTextSize(28);
        overlayPct.setTypeface(Typeface.DEFAULT_BOLD);
        overlayPct.setBackground(Ui.roundedBg(this, 0xCC10141C, 12, 0xFF2ECC71, 2));
        overlayPct.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 10));
        overlayPct.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.gravity = Gravity.CENTER;
        playerBox.addView(overlayPct, plp);

        overlayDone = new TextView(this);
        overlayDone.setText("✓ Estabilización completada");
        overlayDone.setTextColor(Color.WHITE);
        overlayDone.setTextSize(15);
        overlayDone.setTypeface(Typeface.DEFAULT_BOLD);
        overlayDone.setBackground(Ui.roundedBg(this, 0xDD1B5E20, 20, 0xFF2ECC71, 1));
        overlayDone.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        overlayDone.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.CENTER;
        playerBox.addView(overlayDone, dlp);

        TextView presetsTitle = Ui.text(this, "Nivel de estabilización:", 14);
        presetsTitle.setTextColor(0xFFCFD8DC);
        c.addView(presetsTitle);

        LinearLayout row = Ui.row(this);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = Ui.flatButton(this, PRESET_NAMES[i], 0xFF1F2530, Color.WHITE, v -> selectPreset(idx));
            b.setTextSize(12);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, 5);
            row.addView(b, lp);
            presetBtns[i] = b;
            actionViews.add(b);
        }
        c.addView(row);

        label = Ui.text(this, "", 14);
        label.setTextColor(0xFFE0E0E0);
        c.addView(label);

        strength = Ui.seek(this, 10, 9);
        strength.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                customStrength = p;
                if (fromUser) {
                    selectedPreset = matchPreset(p);
                    updatePresetStyles();
                }
                updateLabel();
            }
        });
        c.addView(strength);

        TextView tip = Ui.text(this, "Más estable = movimiento más suave, con un pequeño recorte automático en los bordes.", 12);
        tip.setTextColor(0xFF90A4AE);
        c.addView(tip);

        c.addView(action("🎥 Aplicar estabilización", v -> run()));
        updatePresetStyles();
        updateLabel();
    }

    private int matchPreset(int val) {
        if (val == 0) return 0;
        if (val <= 3) return 1;
        if (val <= 6) return 2;
        return 3;
    }

    private void selectPreset(int idx) {
        selectedPreset = idx;
        customStrength = PRESET_STRENGTHS[idx];
        strength.setProgress(customStrength);
        overlayDone.setVisibility(View.GONE);
        updatePresetStyles();
        updateLabel();
    }

    private void updatePresetStyles() {
        for (int i = 0; i < 4; i++) {
            boolean sel = (i == selectedPreset);
            presetBtns[i].setBackground(Ui.roundedBg(this,
                    sel ? 0xFF1F3B2B : 0xFF1E232C, 8,
                    sel ? 0xFF2ECC71 : 0x33FFFFFF, sel ? 2 : 1));
            presetBtns[i].setTextColor(sel ? 0xFF2ECC71 : Color.WHITE);
        }
    }

    private void updateLabel() {
        if (customStrength == 0) {
            label.setText("Modo: Original (sin estabilizar · 0% recorte)");
        } else {
            label.setText("Ajuste fino: " + customStrength + " / 10  (recorte ~"
                    + Math.round((0.05f + 0.015f * customStrength) * 100) + "%)");
        }
    }

    @Override
    void onExportProgressUi(int pct) {
        int overall = 50 + (pct / 2);
        overlayPct.setText(overall + "%");
        overlayPct.setVisibility(View.VISIBLE);
    }

    @Override
    void onExportCompletedUi() {
        overlayPct.setVisibility(View.GONE);
        overlayDone.setVisibility(View.VISIBLE);
        overlayDone.postDelayed(() -> overlayDone.setVisibility(View.GONE), 3500);
    }

    private void run() {
        if (customStrength == 0) {
            Ui.toast(this, "Modo Original: sin estabilización aplicada.");
            if (video != null) play(video.uri);
            return;
        }
        if (!openCvOk) { Ui.toast(this, "OpenCV no se pudo cargar"); return; }
        setBusy(true);
        overlayDone.setVisibility(View.GONE);
        overlayPct.setText("0%");
        overlayPct.setVisibility(View.VISIBLE);

        final int s = customStrength;
        final VideoInfo v = video;
        player.pause();
        setStatus("Paso 1 de 2: analizando movimiento…");
        new Thread(() -> {
            try {
                Stabilizer st = Stabilizer.analyze(this, v, s, p -> {
                    int overall = Math.max(0, Math.min(50, p / 2));
                    showProgress(overall);
                    runOnUiThread(() -> overlayPct.setText(overall + "%"));
                });
                runOnUiThread(() -> {
                    bar.setProgress(50);
                    status.setText("Paso 2 de 2: creando video estabilizado…");
                    EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(v.uri))
                            .setEffects(new Effects(ImmutableList.<AudioProcessor>of(),
                                    ImmutableList.<Effect>of(st.effect(v.displayW(), v.displayH()))))
                            .build();
                    exportAndShow(Exporter.single(item), "estabilizado");
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    overlayPct.setVisibility(View.GONE);
                    status.setText("❌ Error al analizar: " + e.getMessage());
                });
            }
        }).start();
    }
}
