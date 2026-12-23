package dev.arnold.editorvideo;

import android.graphics.Bitmap;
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

public class TrackActivity extends ToolActivity {
private BoxSelectView boxView;
private TrackOverlayView overlayView;
private SeekBar sizeBar, zoomBar, smoothBar;
private TextView sizeLbl, zoomLbl, smoothLbl, curveLbl;
private CheckBox drawTrailExport;
private EasingCurveView easingView;
private Button toggleCurveBtn, analyzeBtn, exportBtn;

private ZoomTracker lastTracker;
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

@Override String title() { return "Seguimiento con zoom"; }

@Override
void buildControls(LinearLayout c) {
    // Capa transparente encima del PlayerView para vista previa de la trayectoria
    overlayView = new TrackOverlayView(this);
    FrameLayout overlayFrame = playerView.getOverlayFrameLayout();
    if (overlayFrame != null) {
        overlayFrame.addView(overlayView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    c.addView(Ui.text(this, "1) Arrastra la mira blanca sobre la persona u objeto:", 14));
    boxView = new BoxSelectView(this);
    boxView.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300)));
    c.addView(boxView);

    sizeLbl = Ui.text(this, "", 14);
    c.addView(sizeLbl);
    sizeBar = Ui.seek(this, 67, 20); // 0.08..0.75
    sizeBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
        @Override public void onProgressChanged(SeekBar s, int p, boolean f) {
            float sz = 0.08f + p * 0.01f;
            boxView.setBoxSizeNorm(sz);
            labels();
        }
    });
    c.addView(sizeBar);

    zoomLbl = Ui.text(this, "", 15);
    c.addView(zoomLbl);
    zoomBar = Ui.seek(this, 20, 6); // 1.2x..3.0x
    zoomBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
        @Override public void onProgressChanged(SeekBar s, int p, boolean f) {
            if (lastTracker != null) lastTracker.zoom = zoom();
            labels();
        }
    });
    c.addView(zoomBar);

    smoothLbl = Ui.text(this, "", 15);
    c.addView(smoothLbl);
    smoothBar = Ui.seek(this, 9, 4);
    smoothBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
        @Override public void onProgressChanged(SeekBar s, int p, boolean f) {
            labels();
        }
    });
    c.addView(smoothBar);

    // Sección desplegable: Curvas de suavizado (cerrada por defecto)
    easingView = new EasingCurveView(this);
    easingView.setVisibility(View.GONE);
    curveLbl = Ui.text(this, "Curva: " + easingView.getCurveName(), 14);
    curveLbl.setTextColor(0xFF00E676);
    toggleCurveBtn = Ui.button(this, "▶ Curvas de suavizado", v -> {
        boolean show = easingView.getVisibility() != View.VISIBLE;
        easingView.setVisibility(show ? View.VISIBLE : View.GONE);
        toggleCurveBtn.setText(show ? "▼ Curvas de suavizado" : "▶ Curvas de suavizado");
    });
    c.addView(toggleCurveBtn);
    c.addView(curveLbl);
    c.addView(easingView);

    easingView.setListener((name, x1, y1, x2, y2) -> {
        curveLbl.setText("Curva: " + name);
        if (lastTracker != null) {
            lastTracker.updateEasing(x1, y1, x2, y2, 3 + smoothBar.getProgress() * 4);
        }
    });

    drawTrailExport = new CheckBox(this);
    drawTrailExport.setText("Mostrar trayectoria verde en el video exportado");
    drawTrailExport.setChecked(false);
    c.addView(drawTrailExport);

    analyzeBtn = action("🎯 Analizar seguimiento", v -> analyzeOnly());
    c.addView(analyzeBtn);

    exportBtn = action("🎬 Exportar video con zoom", v -> exportTracked());
    exportBtn.setEnabled(false);
    c.addView(exportBtn);

    labels();
}

private float zoom() { return 1.2f + zoomBar.getProgress() * 0.09f; }

private void labels() {
    sizeLbl.setText(String.format(Locale.US, "Tamaño del área a seguir: %d%%", Math.round(boxView.getBoxSizeNorm() * 100f)));
    zoomLbl.setText(String.format(Locale.US, "Zoom: %.1fx", zoom()));
    smoothLbl.setText("Suavidad del movimiento: " + (smoothBar.getProgress() + 1) + " / 10");
}

@Override
void onVideoLoaded() {
    previewActive = false;
    uiHandler.removeCallbacks(syncRunnable);
    lastTracker = null;
    if (overlayView != null) overlayView.clear();
    if (exportBtn != null) exportBtn.setEnabled(false);

    final VideoInfo v = video;
    new Thread(() -> {
        Bitmap b = v.firstFrame(this);
        runOnUiThread(() -> {
            if (b == null) Ui.toast(this, "No se pudo leer el primer cuadro");
            boxView.setBitmap(b);
            labels();
        });
    }).start();
}

private void analyzeOnly() {
    if (!openCvOk) { Ui.toast(this, "OpenCV no se pudo cargar"); return; }
    final RectF box = boxView.getNormRect();
    if (box == null) { Ui.toast(this, "Ajusta la mira sobre el sujeto"); return; }
    setBusy(true);
    previewActive = false;
    uiHandler.removeCallbacks(syncRunnable);
    if (overlayView != null) overlayView.clear();

    final float z = zoom();
    final int smooth = 3 + smoothBar.getProgress() * 4;
    final float[] cp = easingView.getControlPoints();
    final VideoInfo v = video;
    if (player != null) player.pause();
    bar.setProgress(0);
    setStatus("Analizando seguimiento… 0%");

    new Thread(() -> {
        try {
            ZoomTracker zt = ZoomTracker.analyze(this, v, box, z, smooth,
                    cp[0], cp[1], cp[2], cp[3],
                    p -> runOnUiThread(() -> {
                        bar.setProgress(Math.max(0, p));
                        status.setText("Analizando seguimiento… " + Math.max(0, p) + "%");
                    }));
            runOnUiThread(() -> {
                lastTracker = zt;
                setBusy(false);
                exportBtn.setEnabled(true);
                bar.setProgress(100);
                String aviso = zt.lostFrames > 0
                        ? " (cuadros perdidos: " + zt.lostFrames + ")"
                        : "";
                status.setText("✅ Seguimiento listo" + aviso + ". Reproduciendo vista previa con trayectoria.");
                if (overlayView != null) {
                    overlayView.setData(zt, v.displayW(), v.displayH());
                }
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
    effects.add(lastTracker.effect());
    if (drawTrailExport.isChecked()) {
        TrackOverlayEffect toe = new TrackOverlayEffect(lastTracker);
        effects.add(new OverlayEffect(ImmutableList.<TextureOverlay>of(toe)));
    }

    bar.setProgress(0);
    status.setText("Exportando video con zoom…");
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
