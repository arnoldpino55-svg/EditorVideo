package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.util.ArrayList;
import org.opencv.android.OpenCVLoader;

/* Base para las herramientas que trabajan sobre un solo video. */
abstract class ToolActivity extends Activity {
    static final int REQ_PICK = 11;
    static final int REQ_PICK_FALLBACK = 12;
    static final String EXTRA_VIDEO_URI = "extra_video_uri";

    protected LinearLayout root, controls;
    protected FrameLayout playerBox;
    protected PlayerView playerView;
    protected ExoPlayer player;
    protected TextView status;
    protected ProgressBar bar;
    protected Button cancelBtn;
    protected VideoInfo video;
    protected boolean busy;
    protected final ArrayList<View> actionViews = new ArrayList<>();
    protected static boolean openCvOk;
    private File lastExported;

    abstract String title();
    abstract void buildControls(LinearLayout c);
    void onVideoLoaded() {}
    void onExportProgressUi(int pct) {}
    void onExportCompletedUi() {}

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!openCvOk) {
            try { openCvOk = OpenCVLoader.initLocal(); } catch (Throwable t) { openCvOk = false; }
        }
        root = Ui.col(this);
        root.setBackgroundColor(0xFF101216);
        TextView head = Ui.text(this, title(), 22);
        head.setTextColor(Color.WHITE);
        root.addView(head);

        LinearLayout pickRow = Ui.row(this);
        Button pickBtn = Ui.accentButton(this, "🎬 Elegir video (Recientes)", 0xFF2ECC71, v -> pickRecent());
        pickRow.addView(pickBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View sp = new View(this);
        pickRow.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
        Button folderBtn = Ui.chipButton(this, "Carpetas…", 0xFF262D38, 0xFFCFD8DC, v -> pickFallback());
        pickRow.addView(folderBtn);
        root.addView(pickRow);

        playerBox = new FrameLayout(this);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 260));
        pblp.topMargin = Ui.dp(this, 8);
        playerBox.setLayoutParams(pblp);
        playerBox.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerBox.addView(playerView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(playerBox);

        controls = Ui.col(this);
        controls.setPadding(0, Ui.dp(this, 6), 0, 0);
        root.addView(controls);
        cancelBtn = Ui.accentButton(this, "✖ Cancelar exportación", 0xFFC62828, v -> Exporter.cancel());
        cancelBtn.setVisibility(View.GONE);
        root.addView(cancelBtn);
        bar = Ui.progress(this);
        root.addView(bar);
        status = Ui.text(this, "Elige un video reciente para empezar.", 14);
        status.setTextColor(0xFFCFD8DC);
        root.addView(status);
        Ui.scroll(this, root);
        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        buildControls(controls);

        String preUri = getIntent().getStringExtra(EXTRA_VIDEO_URI);
        if (preUri != null && !preUri.isEmpty()) {
            loadVideoUri(Uri.parse(preUri));
        }
    }

    protected Button action(String text, View.OnClickListener l) {
        Button b = Ui.accentButton(this, text, 0xFF1E88E5, v -> {
            if (busy) return;
            if (video == null) { Ui.toast(this, "Primero elige un video"); return; }
            l.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        b.setLayoutParams(lp);
        actionViews.add(b);
        return b;
    }

    protected void setBusy(boolean b) {
        busy = b;
        for (View v : actionViews) v.setEnabled(!b);
        if (b) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            cancelBtn.setVisibility(View.GONE);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    protected void setStatus(String s) { runOnUiThread(() -> status.setText(s)); }
    protected void showProgress(int p) { runOnUiThread(() -> bar.setProgress(Math.max(0, p))); }

    private void pickRecent() {
        if (busy) return;
        Intent i = new Intent(this, RecentMediaPickerActivity.class);
        i.putExtra(RecentMediaPickerActivity.EXTRA_MODE, RecentMediaPickerActivity.MODE_SINGLE_VIDEO);
        startActivityForResult(i, REQ_PICK);
    }

    private void pickFallback() {
        if (busy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        try {
            startActivityForResult(i, REQ_PICK_FALLBACK);
        } catch (Exception e) {
            status.setText("❌ No se pudo abrir el selector de archivos.");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if ((req != REQ_PICK && req != REQ_PICK_FALLBACK) || res != RESULT_OK || data == null || data.getData() == null) return;
        loadVideoUri(data.getData());
    }

    protected void loadVideoUri(Uri u) {
        setStatus("Cargando video…");
        new Thread(() -> {
            try {
                VideoInfo v = VideoInfo.load(this, u);
                if (v.durationMs <= 0) {
                    setStatus("❌ No se pudo leer la duración del video. Elige otro archivo.");
                    return;
                }
                runOnUiThread(() -> {
                    video = v;
                    play(v.uri);
                    status.setText(v.name + " · " + v.displayW() + "x" + v.displayH() + " · " + Ui.time(v.durationMs));
                    bar.setProgress(0);
                    onVideoLoaded();
                });
            } catch (OutOfMemoryError oom) {
                setStatus("❌ No hay suficiente memoria para este video. Prueba con un video más corto o cierra otras apps.");
            } catch (Throwable e) {
                setStatus("❌ No se pudo abrir el video: " + (e.getMessage() == null ? "archivo inválido" : e.getMessage()));
            }
        }).start();
    }

    protected void play(Uri u) {
        if (player == null) return;
        player.setMediaItem(MediaItem.fromUri(u));
        player.prepare();
        player.play();
    }

    protected void exportAndShow(Composition comp, String prefix) {
        if (player != null) player.pause();
        cancelBtn.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setStatus("Exportando… (no cierres la app)");
        Exporter.export(this, comp, prefix, new Exporter.Callback() {
            @Override public void onProgress(int pct) {
                if (pct >= 0) {
                    bar.setProgress(pct);
                    status.setText("Exportando… " + pct + "%");
                    onExportProgressUi(pct);
                } else {
                    status.setText("Exportando…");
                }
            }
            @Override public void onDone(Uri galleryUri, File file) {
                lastExported = file;
                setBusy(false);
                status.setText("✅ Listo. Guardado en Galería › Movies/EditorVideo. Mostrando el resultado.");
                onExportCompletedUi();
                play(Uri.fromFile(file));
            }
            @Override public void onError(String msg) {
                setBusy(false);
                status.setText("❌ " + msg);
            }
            @Override public void onCancelled() {
                setBusy(false);
                bar.setProgress(0);
                status.setText("Exportación cancelada");
            }
        });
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
