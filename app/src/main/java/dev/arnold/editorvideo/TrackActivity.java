package dev.arnold.editorvideo;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.TextureOverlay;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;
import java.util.Locale;

/**
 * Seguimiento con zoom v1.1:
 * - Selector visual ampliado (450 dp) para mover la mira con comodidad.
 * - Área / margen de seguimiento expandible hasta 150%–180% (100% / 125% / 150% rápido + slider).
 * - Estabilizador integrado opcional ('Estabilizar cámara al seguir') con niveles 1..6.
 * - Curva de suavizado Bézier cúbica + vista previa de trayectoria 2D.
 */
public class TrackActivity extends ToolActivity {
    private BoxSelectView boxView;
    private TrackOverlayView overlayView;
    private SeekBar sizeBar, areaMarginBar, zoomBar, smoothBar;
    private TextView sizeLbl, areaMarginLbl, zoomLbl, smoothLbl, curveLbl, stabTierLbl;
    private CheckBox drawTrailExport, stabSwitch;
    private LinearLayout stabTierPanel;
    private final Button[] stabTierBtns = new Button[6];
    private final Button[] areaPresetBtns = new Button[3];
    private EasingCurveView easingView;
    private Button toggleCurveBtn, analyzeBtn, exportBtn;

    private int stabTier = 3; // 3 Estable por defecto
    private int areaMarginPct = 150; // 150% por defecto

    private ZoomTracker lastTracker;
    private Stabilizer lastStabilizer;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private boolean previewActive = false;

    private final Runnable syncRunnable = new Runnable() {
        @Override
        public void run() {
            if (!previewActive || overlayView == null || player == null) return;
            long posUs = player.getCurrentPosition() * 1000L;
            overlayView.setTimeUs(posUs);
            if (lastTracker != null && lastTracker.durationUs > 0 && easingView != null) {
                float p = (float) posUs / lastTracker.durationUs;
                easingView.setPlayhead(Math.max(0f, Math.min(1f, p)));
            }
            uiHandler.postDelayed(this, 30);
        }
    };

    @Override String title() { return "Seguimiento con zoom + Estabilizador"; }

    @Override
    void buildControls(LinearLayout c) {
        overlayView = new TrackOverlayView(this);
        FrameLayout overlayFrame = playerView.getOverlayFrameLayout();
        if (overlayFrame != null) {
            overlayFrame.addView(overlayView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        c.addView(Ui.text(this, "1) Arrastra la mira blanca sobre la persona u objeto (área ampliada 150%):", 14));
        boxView = new BoxSelectView(this);
        boxView.setMarginFactor(areaMarginPct / 100f);
        boxView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 450)));
        c.addView(boxView);

        sizeLbl = Ui.text(this, "", 14);
        c.addView(sizeLbl);
        sizeBar = Ui.seek(this, 82, 20); // 8%..90%
        sizeBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) {
                int pct = 8 + p;
                boxView.setBoxSizeNorm(pct / 100f);
                updateLabels();
            }
        });
        c.addView(sizeBar);

        // === ÁREA / MARGEN DE SEGUIMIENTO (100% / 125% / 150% + SLIDER 100..180%) ===
        areaMarginLbl = Ui.text(this, "", 14);
        c.addView(areaMarginLbl);
        LinearLayout areaRow = Ui.row(this);
        int[] areaPresets = {100, 125, 150};
        for (int i = 0; i < 3; i++) {
            final int pct = areaPresets[i];
            Button b = Ui.chipButton(this, pct + "%", 0xFF1F2530, Color.WHITE, v -> {
                areaMarginPct = pct;
                areaMarginBar.setProgress(pct - 100);
                boxView.setMarginFactor(pct / 100f);
                updateAreaButtons();
                updateLabels();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, 6);
            areaRow.addView(b, lp);
            areaPresetBtns[i] = b;
            actionViews.add(b);
        }
        c.addView(areaRow);

        areaMarginBar = Ui.seek(this, 80, areaMarginPct - 100); // 100%..180%
        areaMarginBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                areaMarginPct = 100 + p;
                boxView.setMarginFactor(areaMarginPct / 100f);
                updateAreaButtons();
                updateLabels();
            }
        });
        c.addView(areaMarginBar);

        // === ESTABILIZADOR INTEGRADO DENTRO DE SEGUIMIENTO CON ZOOM ===
        LinearLayout stabCard = Ui.col(this);
        stabCard.setBackground(Ui.roundedBg(this, 0xFF171D26, 10, 0x33FFFFFF, 1));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.topMargin = Ui.dp(this, 6);
        sclp.bottomMargin = Ui.dp(this, 6);
        stabCard.setLayoutParams(sclp);

        stabSwitch = new CheckBox(this);
        stabSwitch.setText("🎥 Estabilizar cámara al seguir (OpenCV)");
        stabSwitch.setTextColor(Color.WHITE);
        stabSwitch.setChecked(true);
        stabSwitch.setOnCheckedChangeListener((b, ch) -> {
            stabTierPanel.setVisibility(ch ? View.VISIBLE : View.GONE);
            updateLabels();
        });
        stabCard.addView(stabSwitch);

        stabTierPanel = new LinearLayout(this);
        stabTierPanel.setOrientation(LinearLayout.VERTICAL);
        stabTierLbl = Ui.text(this, "", 12);
        stabTierLbl.setTextColor(0xFFB0BEC5);
        stabTierPanel.addView(stabTierLbl);

        LinearLayout sr1 = Ui.row(this);
        LinearLayout sr2 = Ui.row(this);
        LinearLayout.LayoutParams sr2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sr2lp.topMargin = Ui.dp(this, 5);
        sr2.setLayoutParams(sr2lp);
        for (int tier = 1; tier <= 6; tier++) {
            final int t = tier;
            Button b = Ui.flatButton(this, Stabilizer.TIER_NAMES[t], 0xFF1F2530, Color.WHITE, v -> {
                stabTier = t;
                updateStabTierButtons();
                updateLabels();
            });
            b.setTextSize(11f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f);
            LinearLayout targetRow = (t <= 3) ? sr1 : sr2;
            if (targetRow.getChildCount() > 0) lp.leftMargin = Ui.dp(this, 5);
            targetRow.addView(b, lp);
            stabTierBtns[t - 1] = b;
            actionViews.add(b);
        }
        stabTierPanel.addView(sr1);
        stabTierPanel.addView(sr2);
        stabCard.addView(stabTierPanel);
        c.addView(stabCard);

        zoomLbl = Ui.text(this, "", 14);
        c.addView(zoomLbl);
        zoomBar = Ui.seek(this, 20, 8); // 1.0x..3.0x
        zoomBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { updateLabels(); }
        });
        c.addView(zoomBar);

        smoothLbl = Ui.text(this, "", 14);
        c.addView(smoothLbl);
        smoothBar = Ui.seek(this, 9, 4);
        smoothBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { updateLabels(); }
        });
        c.addView(smoothBar);

        // Curva de suavizado
        curveLbl = Ui.text(this, "Curva de suavizado: Suave", 14);
        c.addView(curveLbl);
        toggleCurveBtn = Ui.chipButton(this, "📈 Editar curva de suavizado", 0xFF26303D, Color.WHITE, v -> {
            easingView.setVisibility(easingView.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });
        c.addView(toggleCurveBtn);

        easingView = new EasingCurveView(this);
        easingView.setVisibility(View.GONE);
        easingView.setListener((name, x1, y1, x2, y2) -> {
            curveLbl.setText("Curva de suavizado: " + name);
            if (lastTracker != null) {
                lastTracker.updateEasing(x1, y1, x2, y2, 3 + smoothBar.getProgress() * 4);
                if (video != null) overlayView.setData(lastTracker, video.displayW(), video.displayH());
            }
        });
        c.addView(easingView);

        drawTrailExport = new CheckBox(this);
        drawTrailExport.setText("Dibujar mira y rastro verde en el video exportado");
        drawTrailExport.setChecked(false);
        c.addView(drawTrailExport);

        analyzeBtn = action("🎯 1. Analizar seguimiento", v -> analyzeTrack());
        c.addView(analyzeBtn);
        exportBtn = action("💾 2. Exportar video con zoom", v -> exportTracked());
        c.addView(exportBtn);

        updateAreaButtons();
        updateStabTierButtons();
        updateLabels();
    }

    private float zoom() { return 1f + zoomBar.getProgress() * 0.1f; }

    private void updateAreaButtons() {
        int[] vals = {100, 125, 150};
        for (int i = 0; i < 3; i++) {
            boolean sel = (areaMarginPct == vals[i]);
            areaPresetBtns[i].setBackground(Ui.roundedBg(this, sel ? 0xFF1F3B2B : 0xFF1E232C, 14,
                    sel ? 0xFF2ECC71 : 0x33FFFFFF, sel ? 2 : 1));
            areaPresetBtns[i].setTextColor(sel ? 0xFF2ECC71 : Color.WHITE);
        }
    }

    private void updateStabTierButtons() {
        for (int i = 0; i < 6; i++) {
            boolean sel = (stabTier == i + 1);
            stabTierBtns[i].setBackground(Ui.roundedBg(this, sel ? 0xFF1F3B2B : 0xFF1E232C, 8,
                    sel ? 0xFF2ECC71 : 0x33FFFFFF, sel ? 2 : 1));
            stabTierBtns[i].setTextColor(sel ? 0xFF2ECC71 : Color.WHITE);
        }
    }

    private void updateLabels() {
        int sizePct = 8 + sizeBar.getProgress();
        sizeLbl.setText("Tamaño de la mira: " + sizePct + "%");
        areaMarginLbl.setText("Área / margen de seguimiento alrededor del objetivo: " + areaMarginPct + "% (marco azul punteado)");
        zoomLbl.setText(String.format(Locale.US, "Zoom: %.1fx (%d%%)", zoom(), Math.round(zoom() * 100f)));
        smoothLbl.setText("Suavizado de cámara: " + (smoothBar.getProgress() + 1) + " / 10");
        Stabilizer.Config sc = Stabilizer.Config.fromTier(stabTier);
        stabTierLbl.setText("Nivel estabilizador: " + Stabilizer.TIER_NAMES[stabTier] + " (recorte ~" + sc.cropPercent() + "%)");
    }

    @Override
    void onVideoLoaded() {
        lastTracker = null;
        lastStabilizer = null;
        previewActive = false;
        uiHandler.removeCallbacks(syncRunnable);
        if (overlayView != null) overlayView.clear();
        final VideoInfo v = video;
        new Thread(() -> {
            Bitmap b = v.firstFrame(this);
            runOnUiThread(() -> {
                if (b != null) boxView.setBitmap(b);
            });
        }).start();
    }

    private void analyzeTrack() {
        if (!openCvOk) { Ui.toast(this, "OpenCV no se pudo cargar"); return; }
        RectF box = boxView.normalizedRect();
        if (box == null) { Ui.toast(this, "Primero elige un video"); return; }

        setBusy(true);
        previewActive = false;
        uiHandler.removeCallbacks(syncRunnable);
        if (overlayView != null) overlayView.clear();
        player.pause();

        final VideoInfo v = video;
        final float z = zoom();
        final int sm = 3 + smoothBar.getProgress() * 4;
        final float[] cp = easingView.getControlPoints();
        final float marginFactor = areaMarginPct / 100f;
        final boolean useStab = stabSwitch.isChecked();
        final Stabilizer.Config stabCfg = Stabilizer.Config.fromTier(stabTier);

        new Thread(() -> {
            try {
                Stabilizer stab = null;
                if (useStab) {
                    setStatus("Paso 1/3: estabilizando cámara (" + Stabilizer.TIER_NAMES[stabCfg.tier] + ")…");
                    stab = Stabilizer.analyze(this, v, stabCfg, Stabilizer.Mode.ESCENA, Stabilizer.RefSubMode.SMOOTH, null,
                            p -> showProgress(p / 2));
                }
                setStatus(useStab ? "Paso 2/3: siguiendo objetivo (área " + areaMarginPct + "%)…" : "Analizando seguimiento (área " + areaMarginPct + "%)…");
                ZoomTracker zt = ZoomTracker.analyze(this, v, box, marginFactor, z, sm, cp[0], cp[1], cp[2], cp[3],
                        p -> showProgress(useStab ? (50 + p / 2) : p));

                final Stabilizer finalStab = stab;
                runOnUiThread(() -> {
                    lastStabilizer = finalStab;
                    lastTracker = zt;
                    setBusy(false);
                    bar.setProgress(100);
                    String msg = "✅ Seguimiento listo (área " + areaMarginPct + "%"
                            + (useStab ? " + estabilizador " + Stabilizer.TIER_NAMES[stabCfg.tier] : "")
                            + (zt.lostFrames > 0 ? ", " + zt.lostFrames + " cuadros recuperados" : "")
                            + "). Revisa la vista previa y pulsa Exportar.";
                    status.setText(msg);
                    if (overlayView != null) overlayView.setData(zt, v.displayW(), v.displayH());
                    if (player != null) {
                        player.seekTo(0);
                        player.play();
                    }
                    previewActive = true;
                    uiHandler.post(syncRunnable);
                });
            } catch (OutOfMemoryError oom) {
                runOnUiThread(() -> {
                    setBusy(false);
                    status.setText("❌ Sin memoria suficiente para analizar este video.");
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    status.setText("❌ Error al seguir: " + e.getMessage());
                });
            }
        }).start();
    }

    private void exportTracked() {
        if (lastTracker == null) {
            Ui.toast(this, "Primero pulsa Analizar seguimiento");
            return;
        }
        setBusy(true);
        previewActive = false;
        uiHandler.removeCallbacks(syncRunnable);
        if (overlayView != null) overlayView.clear();

        final float[] cp = easingView.getControlPoints();
        lastTracker.zoom = zoom();
        lastTracker.updateEasing(cp[0], cp[1], cp[2], cp[3], 3 + smoothBar.getProgress() * 4);

        ImmutableList.Builder<Effect> effects = ImmutableList.builder();
        if (stabSwitch.isChecked() && lastStabilizer != null) {
            effects.add(lastTracker.effectWithStabilizer(lastStabilizer, video.displayW(), video.displayH()));
        } else {
            effects.add(lastTracker.effect());
        }
        if (drawTrailExport.isChecked()) {
            TrackOverlayEffect toe = new TrackOverlayEffect(lastTracker);
            effects.add(new OverlayEffect(ImmutableList.<TextureOverlay>of(toe)));
        }

        bar.setProgress(0);
        status.setText(stabSwitch.isChecked() && lastStabilizer != null
                ? "Paso 3/3: exportando video estabilizado con zoom…"
                : "Exportando video con zoom…");
        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(video.uri))
                .setEffects(new Effects(ImmutableList.<AudioProcessor>of(), effects.build()))
                .build();
        exportAndShow(Exporter.single(item), "seguimiento");
    }

    @Override
    protected void onStop() {
        previewActive = false;
        uiHandler.removeCallbacks(syncRunnable);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        previewActive = false;
        uiHandler.removeCallbacks(syncRunnable);
        super.onDestroy();
    }
}
