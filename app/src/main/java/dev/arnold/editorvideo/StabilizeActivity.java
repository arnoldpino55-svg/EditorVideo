package dev.arnold.editorvideo;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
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
 * Estabilizador v1.1:
 * - Original + 6 categorías superiores (1 Bajo .. 6 Trípode) + slider fino 0..100 sincronizado.
 * - Modo Escena completa vs Modo Punto de referencia (mira 2D de 450 dp + Clavar fijo / Suave).
 * - Porcentaje en vivo sobre la vista previa y aviso '✓ Estabilización completada'.
 */
public class StabilizeActivity extends ToolActivity {
    private final Button[] tierBtns = new Button[7];
    private Button tabScene, tabRef, btnLock, btnSmooth;
    private LinearLayout refPanel;
    private BoxSelectView boxView;
    private SeekBar strengthBar, refSizeBar, refFrameBar;
    private TextView label, warnLabel, refSubDesc, refSizeLbl, refFrameLbl, overlayPct, overlayDone;

    private Stabilizer.Mode mode = Stabilizer.Mode.ESCENA;
    private Stabilizer.RefSubMode refSubMode = Stabilizer.RefSubMode.LOCK_ON;
    private int fineIntensity = Stabilizer.TIER_FINE[3]; // 3 Estable por defecto
    private int selectedTier = 3;

    @Override String title() { return "Estabilizador (6 niveles + Referencia)"; }

    @Override
    void buildControls(LinearLayout c) {
        // Superposiciones sobre la vista previa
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

        // Pestañas de modo: Escena completa vs Punto de referencia
        LinearLayout modeRow = Ui.row(this);
        tabScene = Ui.flatButton(this, "🌄 Escena completa", 0xFF1F3B2B, 0xFF2ECC71, v -> setMode(Stabilizer.Mode.ESCENA));
        tabRef = Ui.flatButton(this, "🎯 Punto de referencia", 0xFF1E232C, Color.WHITE, v -> setMode(Stabilizer.Mode.REFERENCIA));
        LinearLayout.LayoutParams mlp1 = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
        LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
        mlp2.leftMargin = Ui.dp(this, 6);
        modeRow.addView(tabScene, mlp1);
        modeRow.addView(tabRef, mlp2);
        actionViews.add(tabScene);
        actionViews.add(tabRef);
        c.addView(modeRow);

        // === PANEL PUNTO DE REFERENCIA (MIRA 2D DE 450 DP + CLAVAR FIJO / SUAVE) ===
        refPanel = Ui.col(this);
        refPanel.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        refPanel.setVisibility(View.GONE);

        TextView refHint = Ui.text(this, "Arrastra la mira blanca sobre un punto fijo (letrero, pared o persona):", 13);
        refHint.setTextColor(0xFFCFD8DC);
        refPanel.addView(refHint);

        boxView = new BoxSelectView(this);
        boxView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 450)));
        refPanel.addView(boxView);

        refSizeLbl = Ui.text(this, "Tamaño de la mira: 28%", 13);
        refSizeLbl.setTextColor(0xFFCFD8DC);
        refPanel.addView(refSizeLbl);
        refSizeBar = Ui.seek(this, 82, 20); // 8%..90%
        refSizeBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                int pct = 8 + p;
                boxView.setBoxSizeNorm(pct / 100f);
                refSizeLbl.setText("Tamaño de la mira: " + pct + "%");
            }
        });
        refPanel.addView(refSizeBar);

        refFrameLbl = Ui.text(this, "Cuadro de referencia: 0:00.0", 13);
        refFrameLbl.setTextColor(0xFFCFD8DC);
        refPanel.addView(refFrameLbl);
        refFrameBar = Ui.seek(this, 100, 0);
        refFrameBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (video != null) {
                    long ms = (video.durationMs * p) / 100L;
                    refFrameLbl.setText("Cuadro de referencia: " + Ui.time(ms));
                }
            }
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (video != null) loadReferenceFrame((video.durationMs * s.getProgress()) / 100L);
            }
        });
        refPanel.addView(refFrameBar);

        LinearLayout subRow = Ui.row(this);
        btnLock = Ui.flatButton(this, "📌 Clavar fijo", 0xFF1F3B2B, 0xFF2ECC71, v -> setRefSubMode(Stabilizer.RefSubMode.LOCK_ON));
        btnSmooth = Ui.flatButton(this, "〰 Suave", 0xFF1E232C, Color.WHITE, v -> setRefSubMode(Stabilizer.RefSubMode.SMOOTH));
        LinearLayout.LayoutParams slp1 = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f);
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f);
        slp2.leftMargin = Ui.dp(this, 6);
        subRow.addView(btnLock, slp1);
        subRow.addView(btnSmooth, slp2);
        actionViews.add(btnLock);
        actionViews.add(btnSmooth);
        refPanel.addView(subRow);

        refSubDesc = Ui.text(this, "", 12);
        refSubDesc.setTextColor(0xFF90A4AE);
        refPanel.addView(refSubDesc);
        c.addView(refPanel);

        // === SELECTOR DE 6 CATEGORÍAS SUPERIORES + ORIGINAL ===
        TextView tiersTitle = Ui.text(this, "Nivel de estabilización (Original + 6 categorías):", 14);
        tiersTitle.setTextColor(0xFFCFD8DC);
        c.addView(tiersTitle);

        LinearLayout row1 = Ui.row(this);
        for (int i = 0; i <= 3; i++) addTierButton(row1, i);
        c.addView(row1);

        LinearLayout row2 = Ui.row(this);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = Ui.dp(this, 6);
        row2.setLayoutParams(r2lp);
        for (int i = 4; i <= 6; i++) addTierButton(row2, i);
        c.addView(row2);

        label = Ui.text(this, "", 14);
        label.setTextColor(0xFFE0E0E0);
        c.addView(label);

        strengthBar = Ui.seek(this, 100, fineIntensity);
        strengthBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                fineIntensity = p;
                if (fromUser) {
                    Stabilizer.Config cfg = Stabilizer.Config.fromFineIntensity(p);
                    selectedTier = cfg.tier;
                    updateTierStyles();
                }
                updateLabels();
            }
        });
        c.addView(strengthBar);

        warnLabel = Ui.text(this, "", 12);
        warnLabel.setTextColor(0xFFFFCC80);
        c.addView(warnLabel);

        c.addView(action("🎥 Aplicar estabilización", v -> run()));

        updateModeStyles();
        updateRefSubStyles();
        updateTierStyles();
        updateLabels();
    }

    private void addTierButton(LinearLayout row, int idx) {
        Button b = Ui.flatButton(this, Stabilizer.TIER_NAMES[idx], 0xFF1F2530, Color.WHITE, v -> selectTier(idx));
        b.setTextSize(11.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
        if (row.getChildCount() > 0) lp.leftMargin = Ui.dp(this, 5);
        row.addView(b, lp);
        tierBtns[idx] = b;
        actionViews.add(b);
    }

    @Override
    void onVideoLoaded() {
        overlayDone.setVisibility(View.GONE);
        refFrameBar.setProgress(0);
        refFrameLbl.setText("Cuadro de referencia: 0:00.0");
        loadReferenceFrame(0L);
    }

    private void loadReferenceFrame(long ms) {
        final VideoInfo v = video;
        if (v == null) return;
        new Thread(() -> {
            Bitmap b = null;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(this, v.uri);
                b = r.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } catch (Exception ignored) {
            } finally {
                try { r.release(); } catch (Exception ignored) {}
            }
            final Bitmap fb = b;
            runOnUiThread(() -> {
                if (fb != null) boxView.setBitmap(fb);
            });
        }).start();
    }

    private void setMode(Stabilizer.Mode m) {
        mode = m;
        refPanel.setVisibility(m == Stabilizer.Mode.REFERENCIA ? View.VISIBLE : View.GONE);
        updateModeStyles();
    }

    private void updateModeStyles() {
        boolean isScene = mode == Stabilizer.Mode.ESCENA;
        tabScene.setBackground(Ui.roundedBg(this, isScene ? 0xFF1F3B2B : 0xFF1E232C, 8, isScene ? 0xFF2ECC71 : 0x33FFFFFF, isScene ? 2 : 1));
        tabScene.setTextColor(isScene ? 0xFF2ECC71 : Color.WHITE);
        tabRef.setBackground(Ui.roundedBg(this, !isScene ? 0xFF1F3B2B : 0xFF1E232C, 8, !isScene ? 0xFF2ECC71 : 0x33FFFFFF, !isScene ? 2 : 1));
        tabRef.setTextColor(!isScene ? 0xFF2ECC71 : Color.WHITE);
    }

    private void setRefSubMode(Stabilizer.RefSubMode sm) {
        refSubMode = sm;
        updateRefSubStyles();
    }

    private void updateRefSubStyles() {
        boolean lock = refSubMode == Stabilizer.RefSubMode.LOCK_ON;
        btnLock.setBackground(Ui.roundedBg(this, lock ? 0xFF1F3B2B : 0xFF1E232C, 8, lock ? 0xFF2ECC71 : 0x33FFFFFF, lock ? 2 : 1));
        btnLock.setTextColor(lock ? 0xFF2ECC71 : Color.WHITE);
        btnSmooth.setBackground(Ui.roundedBg(this, !lock ? 0xFF1F3B2B : 0xFF1E232C, 8, !lock ? 0xFF2ECC71 : 0x33FFFFFF, !lock ? 2 : 1));
        btnSmooth.setTextColor(!lock ? 0xFF2ECC71 : Color.WHITE);
        refSubDesc.setText(lock
                ? "Clavar fijo: mantiene el punto elegido bloqueado en su posición inicial (máxima fijación)."
                : "Suave: suaviza el movimiento del punto elegido ignorando autos o personas del fondo.");
    }

    private void selectTier(int idx) {
        selectedTier = idx;
        fineIntensity = Stabilizer.TIER_FINE[idx];
        strengthBar.setProgress(fineIntensity);
        overlayDone.setVisibility(View.GONE);
        updateTierStyles();
        updateLabels();
    }

    private void updateTierStyles() {
        for (int i = 0; i < tierBtns.length; i++) {
            boolean sel = (i == selectedTier);
            tierBtns[i].setBackground(Ui.roundedBg(this,
                    sel ? 0xFF1F3B2B : 0xFF1E232C, 8,
                    sel ? 0xFF2ECC71 : 0x33FFFFFF, sel ? 2 : 1));
            tierBtns[i].setTextColor(sel ? 0xFF2ECC71 : Color.WHITE);
        }
    }

    private void updateLabels() {
        Stabilizer.Config cfg = Stabilizer.Config.fromFineIntensity(fineIntensity);
        if (cfg.fineIntensity == 0) {
            label.setText("Modo: Original (sin estabilizar · 0% recorte)");
            warnLabel.setText("Sin cambios al video original.");
            warnLabel.setTextColor(0xFF90A4AE);
        } else {
            label.setText("Ajuste fino: " + cfg.fineIntensity + "/100 (" + Stabilizer.TIER_NAMES[cfg.tier]
                    + ") · Recorte ~" + cfg.cropPercent() + "%");
            if (cfg.cropPercent() >= 28) {
                warnLabel.setText("⚠ Recorte alto (~" + cfg.cropPercent() + "%): efecto trípode muy firme, pero en videos 720p puede bajar algo la nitidez.");
                warnLabel.setTextColor(0xFFFFCC80);
            } else {
                warnLabel.setText("Suavizado gaussiano progresivo sin bordes negros.");
                warnLabel.setTextColor(0xFF90A4AE);
            }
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
        final Stabilizer.Config cfg = Stabilizer.Config.fromFineIntensity(fineIntensity);
        if (cfg.fineIntensity == 0) {
            Ui.toast(this, "Modo Original: sin estabilización aplicada.");
            if (video != null) play(video.uri);
            return;
        }
        if (!openCvOk) { Ui.toast(this, "OpenCV no se pudo cargar"); return; }

        final RectF anchor = (mode == Stabilizer.Mode.REFERENCIA) ? boxView.normalizedRect() : null;
        if (mode == Stabilizer.Mode.REFERENCIA && anchor == null) {
            Ui.toast(this, "Primero espera a que cargue el cuadro y ubica la mira.");
            return;
        }

        setBusy(true);
        overlayDone.setVisibility(View.GONE);
        overlayPct.setText("0%");
        overlayPct.setVisibility(View.VISIBLE);

        final VideoInfo v = video;
        final Stabilizer.Mode curMode = mode;
        final Stabilizer.RefSubMode curSub = refSubMode;
        player.pause();
        setStatus("Paso 1 de 2: analizando movimiento" + (curMode == Stabilizer.Mode.REFERENCIA ? " del punto de referencia…" : "…"));
        new Thread(() -> {
            try {
                Stabilizer st = Stabilizer.analyze(this, v, cfg, curMode, curSub, anchor, p -> {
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
