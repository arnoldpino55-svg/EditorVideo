package dev.arnold.editorvideo;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;
import java.util.Locale;

public class TrackActivity extends ToolActivity {
    private BoxSelectView boxView;
    private SeekBar zoomBar, smoothBar;
    private TextView zoomLbl, smoothLbl;

    @Override String title() { return "Seguimiento con zoom"; }

    @Override
    void buildControls(LinearLayout c) {
        c.addView(Ui.text(this, "1) Dibuja con el dedo un cuadro alrededor de la persona u objeto (primer cuadro del video):", 14));
        boxView = new BoxSelectView(this);
        boxView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300)));
        c.addView(boxView);
        zoomLbl = Ui.text(this, "", 15);
        c.addView(zoomLbl);
        zoomBar = Ui.seek(this, 20, 6); // 1.0x + p*0.1 => 1.2x..3.0x
        zoomBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { labels(); }
        });
        c.addView(zoomBar);
        smoothLbl = Ui.text(this, "", 15);
        c.addView(smoothLbl);
        smoothBar = Ui.seek(this, 9, 4);
        smoothBar.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { labels(); }
        });
        c.addView(smoothBar);
        labels();
        c.addView(action("🎯 Seguir y crear video", v -> run()));
    }

    private float zoom() { return 1.2f + zoomBar.getProgress() * 0.09f; }

    private void labels() {
        zoomLbl.setText(String.format(Locale.US, "Zoom: %.1fx", zoom()));
        smoothLbl.setText("Suavidad del movimiento: " + (smoothBar.getProgress() + 1) + " / 10");
    }

    @Override
    void onVideoLoaded() {
        final VideoInfo v = video;
        new Thread(() -> {
            Bitmap b = v.firstFrame(this);
            runOnUiThread(() -> {
                if (b == null) Ui.toast(this, "No se pudo leer el primer cuadro");
                boxView.setBitmap(b);
            });
        }).start();
    }

    private void run() {
        if (!openCvOk) { Ui.toast(this, "OpenCV no se pudo cargar"); return; }
        final RectF box = boxView.getNormRect();
        if (box == null) { Ui.toast(this, "Dibuja un cuadro alrededor del sujeto"); return; }
        setBusy(true);
        final float z = zoom();
        final int smooth = 3 + smoothBar.getProgress() * 4;
        final VideoInfo v = video;
        player.pause();
        setStatus("Paso 1 de 2: siguiendo al sujeto…");
        new Thread(() -> {
            try {
                ZoomTracker zt = ZoomTracker.analyze(this, v, box, z, smooth, p -> showProgress(p));
                runOnUiThread(() -> {
                    bar.showProgress(0);
                    status.setText("Paso 2 de 2: creando video con zoom…");
                    EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(v.uri))
                            .setEffects(new Effects(ImmutableList.<AudioProcessor>of(),
                                    ImmutableList.<Effect>of(zt.effect())))
                            .build();
                    exportAndShow(Exporter.single(item), "seguimiento");
                });
            } catch (Throwable e) {
                runOnUiThread(() -> { setBusy(false); status.setText("❌ Error al seguir: " + e.getMessage()); });
            }
        }).start();
    }
}
