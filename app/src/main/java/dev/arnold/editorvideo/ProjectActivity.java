package dev.arnold.editorvideo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Editor principal unificado estilo InShot:
 * Lona (9:16, 16:9, 4:5, etc. + pellizco), Línea de tiempo visual, Deshacer/Rehacer,
 * Recortar/Cortar/Dividirse/Fotograma ±1, Velocidad Estándar + Curva, Texto, Filtros,
 * Volumen, Fondo, Opacidad, Duplicar, Girar/Espejo, Congelación, Capturar, Cambiar, Borrar,
 * Audio/Música, Estabilizar y Borradores automáticos.
 */
public class ProjectActivity extends Activity {
    static final String EXTRA_DRAFT_ID = "extra_draft_id";
    static final String EXTRA_INIT_URIS = "extra_init_uris";
    static final String EXTRA_INIT_IS_IMAGES = "extra_init_is_images";

    private static final int REQ_ADD_CLIPS = 201;
    private static final int REQ_REPLACE_CLIP = 202;
    private static final int REQ_PICK_MUSIC = 203;
    private static final int MAX_UNDO = 25;

    private ProjectModel.ProjectData project = new ProjectModel.ProjectData();
    private final ArrayDeque<ProjectModel.ProjectData> undoStack = new ArrayDeque<>();
    private final ArrayDeque<ProjectModel.ProjectData> redoStack = new ArrayDeque<>();

    private int selectedClipIdx = 0;
    private long playheadTimelineMs = 0L;
    private String activeTool = "Lona";
    private boolean fullscreen = false;
    private boolean busy = false;
    private File lastExported;

    // UI references
    private LinearLayout rootLayout, topBar, timelineBar, toolPanelContainer, bottomToolbar, exportProgressBox;
    private FrameLayout previewStage, previewCanvas, textOverlayLayer;
    private PlayerView playerView;
    private ImageView imagePreview;
    private ExoPlayer player;
    private TimelineView timelineView;
    private Button undoBtn, redoBtn, playBtn, muteQuickBtn, fullBtn, cancelExportBtn;
    private TextView timeLabel, statusLabel, exportPctLabel;
    private ProgressBar exportBar;

    private ScaleGestureDetector scaleDetector;
    private float lastTouchX, lastTouchY;
    private boolean draggingPan = false;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable playheadTicker = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying() && selectedClipIdx >= 0 && selectedClipIdx < project.clips.size()) {
                ProjectModel.ClipItem clip = project.clips.get(selectedClipIdx);
                long localPos = Math.max(0L, player.getCurrentPosition() - clip.startMs);
                long clipStartTl = project.clipStartOnTimelineMs(selectedClipIdx);
                float spd = clip.speedCurve.enabled ? clip.speedCurve.speedAt(0.5f) : clip.speed;
                playheadTimelineMs = clipStartTl + Math.round(localPos / Math.max(0.2f, spd));
                if (timelineView != null) timelineView.setPlayheadMs(playheadTimelineMs);
                updateTimeLabel();
                renderPreviewTexts();
            }
            uiHandler.postDelayed(this, 80);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        uiHandler.post(playheadTicker);

        String draftId = getIntent().getStringExtra(EXTRA_DRAFT_ID);
        ArrayList<String> initUris = getIntent().getStringArrayListExtra(EXTRA_INIT_URIS);
        boolean[] initImgs = getIntent().getBooleanArrayExtra(EXTRA_INIT_IS_IMAGES);

        if (draftId != null && !draftId.isEmpty()) {
            loadDraft(draftId);
        } else if (initUris != null && !initUris.isEmpty()) {
            importUrisAsync(initUris, initImgs, false);
        } else {
            // Si se abrió directo, abrir selector automático RECIENTE
            openAddClipsPicker();
        }
    }

    private void buildUi() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(0xFF0E1014);

        // === BARRA SUPERIOR ===
        topBar = Ui.row(this);
        topBar.setBackgroundColor(0xFF161A21);
        int tp = Ui.dp(this, 8);
        topBar.setPadding(tp, tp, tp, tp);

        topBar.addView(Ui.flatButton(this, "←", 0x00000000, Color.WHITE, v -> finish()));
        statusLabel = Ui.text(this, "Editor", 14);
        statusLabel.setTextColor(Color.WHITE);
        statusLabel.setTypeface(Typeface.DEFAULT_BOLD);
        statusLabel.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        topBar.addView(statusLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button saveDraftBtn = Ui.chipButton(this, "💾 Borrador", 0xFF26303D, Color.WHITE, v -> {
            saveDraftSilent(true);
        });
        topBar.addView(saveDraftBtn);

        View sp = new View(this);
        topBar.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));

        Button exportBtn = Ui.accentButton(this, "Exportar", 0xFF2ECC71, v -> showExportDialog());
        topBar.addView(exportBtn);
        rootLayout.addView(topBar);

        // === PROGRESO DE EXPORTACIÓN (OCULTO POR DEFECTO) ===
        exportProgressBox = Ui.col(this);
        exportProgressBox.setBackgroundColor(0xFF1B2430);
        exportProgressBox.setVisibility(View.GONE);
        exportPctLabel = Ui.text(this, "Exportando…", 13);
        exportPctLabel.setTextColor(Color.WHITE);
        exportProgressBox.addView(exportPctLabel);
        exportBar = Ui.progress(this);
        exportProgressBox.addView(exportBar);
        cancelExportBtn = Ui.accentButton(this, "✖ Cancelar exportación", 0xFFC62828, v -> Exporter.cancel());
        exportProgressBox.addView(cancelExportBtn);
        rootLayout.addView(exportProgressBox);

        // === ESCENARIO DE VISTA PREVIA CON LONA REAL + PELLIZCO ===
        previewStage = new FrameLayout(this);
        previewStage.setBackgroundColor(0xFF08090C);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        rootLayout.addView(previewStage, stageLp);

        previewCanvas = new FrameLayout(this);
        previewCanvas.setBackgroundColor(Color.BLACK);
        previewCanvas.setClipChildren(true);
        FrameLayout.LayoutParams canvasLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        canvasLp.gravity = Gravity.CENTER;
        previewStage.addView(previewCanvas, canvasLp);

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        previewCanvas.addView(playerView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        imagePreview = new ImageView(this);
        imagePreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imagePreview.setVisibility(View.GONE);
        previewCanvas.addView(imagePreview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        textOverlayLayer = new FrameLayout(this);
        previewCanvas.addView(textOverlayLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setupCanvasGestures();

        // === BARRA DE CONTROLES DE REPRODUCCIÓN + DESHACER / REHACER / PANTALLA COMPLETA ===
        LinearLayout ctrlRow = Ui.row(this);
        ctrlRow.setBackgroundColor(0xFF141820);
        int cp = Ui.dp(this, 6);
        ctrlRow.setPadding(cp, cp, cp, cp);

        undoBtn = Ui.flatButton(this, "↩", 0xFF222833, Color.WHITE, v -> undo());
        redoBtn = Ui.flatButton(this, "↪", 0xFF222833, Color.WHITE, v -> redo());
        playBtn = Ui.accentButton(this, "▶", 0xFF2ECC71, v -> togglePlay());
        timeLabel = Ui.text(this, "0:00.0 / 0:00.0", 12);
        timeLabel.setTextColor(0xFFCFD8DC);
        timeLabel.setGravity(Gravity.CENTER);
        fullBtn = Ui.flatButton(this, "⛶", 0xFF222833, Color.WHITE, v -> toggleFullscreen());

        ctrlRow.addView(undoBtn);
        ctrlRow.addView(space(4));
        ctrlRow.addView(redoBtn);
        ctrlRow.addView(space(8));
        ctrlRow.addView(playBtn);
        ctrlRow.addView(timeLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ctrlRow.addView(fullBtn);
        rootLayout.addView(ctrlRow);

        // === LÍNEA DE TIEMPO VISUAL + BOTÓN ROJO (+) + SILENCIAR ===
        timelineBar = Ui.row(this);
        timelineBar.setBackgroundColor(0xFF12161D);
        timelineBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));

        Button addRedBtn = Ui.accentButton(this, "+", 0xFFE53935, v -> openAddClipsPicker());
        addRedBtn.setTextSize(18);
        timelineBar.addView(addRedBtn, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 56)));
        timelineBar.addView(space(6));

        muteQuickBtn = Ui.flatButton(this, "🔊", 0xFF222A35, Color.WHITE, v -> toggleQuickMute());
        timelineBar.addView(muteQuickBtn, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 56)));
        timelineBar.addView(space(6));

        timelineView = new TimelineView(this);
        timelineView.setListener(new TimelineView.Listener() {
            @Override
            public void onSelectClip(int index) {
                selectedClipIdx = index;
                loadSelectedClipIntoPreview(false);
                rebuildToolPanel();
            }

            @Override
            public void onScrubTimeline(long timelineMs) {
                playheadTimelineMs = timelineMs;
                seekPreviewToTimelineMs(timelineMs);
                updateTimeLabel();
                renderPreviewTexts();
            }

            @Override
            public void onTrimChanged(int clipIndex, long newStartMs, long newEndMs, boolean finished) {
                if (clipIndex < 0 || clipIndex >= project.clips.size()) return;
                if (finished) pushUndo();
                ProjectModel.ClipItem c = project.clips.get(clipIndex);
                c.startMs = newStartMs;
                c.endMs = newEndMs;
                timelineView.setData(project.clips, selectedClipIdx, playheadTimelineMs);
                updateTimeLabel();
                if (finished) {
                    loadSelectedClipIntoPreview(false);
                    rebuildToolPanel();
                }
            }
        });
        timelineBar.addView(timelineView, new LinearLayout.LayoutParams(0, Ui.dp(this, 64), 1f));
        rootLayout.addView(timelineBar);

        // === PANEL CONTEXTUAL DE LA HERRAMIENTA ACTIVA ===
        toolPanelContainer = new LinearLayout(this);
        toolPanelContainer.setOrientation(LinearLayout.VERTICAL);
        toolPanelContainer.setBackgroundColor(0xFF171B23);
        int panelPad = Ui.dp(this, 8);
        toolPanelContainer.setPadding(panelPad, panelPad, panelPad, panelPad);
        ScrollView panelScroll = new ScrollView(this);
        panelScroll.addView(toolPanelContainer);
        rootLayout.addView(panelScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 168)));

        // === BARRA INFERIOR HORIZONTAL DE HERRAMIENTAS ESTILO INSHOT ===
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setBackgroundColor(0xFF101319);
        bottomToolbar = Ui.row(this);
        bottomToolbar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        String[][] tools = {
                {"Lona", "📐 Lona"},
                {"Audio", "🎵 Audio"},
                {"Texto", "🔤 Texto"},
                {"Filtros", "🎨 Filtros"},
                {"Recortar", "✂ Recortar"},
                {"Velocidad", "⚡ Velocidad"},
                {"Estabilizar", "🎥 Estabilizar"},
                {"Volumen", "🔊 Volumen"},
                {"Fondo", "🖼 Fondo"},
                {"Opacidad", "💧 Opacidad"},
                {"Duplicar", "⧉ Duplicar"},
                {"Girar", "↻ Girar"},
                {"Congelación", "❄ Congelar"},
                {"Capturar", "📷 Capturar"},
                {"Cambiar", "⇄ Cambiar"},
                {"Borrar", "🗑 Borrar"}
        };
        for (String[] t : tools) {
            final String key = t[0];
            Button b = Ui.chipButton(this, t[1], 0xFF1F2530, Color.WHITE, v -> onToolClicked(key));
            b.setTag(key);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40));
            blp.rightMargin = Ui.dp(this, 6);
            bottomToolbar.addView(b, blp);
        }
        hsv.addView(bottomToolbar);
        rootLayout.addView(hsv);

        setContentView(rootLayout);
        updateUndoRedoButtons();
    }

    private View space(int dp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, dp), 1));
        return v;
    }

    private void setupCanvasGestures() {
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                pushUndo();
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                ProjectModel.ClipItem c = activeClip();
                if (c == null) return false;
                c.zoom = ProjectModel.clamp(c.zoom * detector.getScaleFactor(), 0.5f, 4.0f);
                applyPreviewTransform();
                return true;
            }
        });

        previewCanvas.setOnTouchListener((v, event) -> {
            scaleDetector.onTouchEvent(event);
            ProjectModel.ClipItem c = activeClip();
            if (c == null) return true;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                draggingPan = true;
            } else if (action == MotionEvent.ACTION_MOVE && draggingPan && !scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                float dx = (event.getX() - lastTouchX) / Math.max(1, v.getWidth());
                float dy = (event.getY() - lastTouchY) / Math.max(1, v.getHeight());
                c.panX = ProjectModel.clamp(c.panX + dx, -1f, 1f);
                c.panY = ProjectModel.clamp(c.panY + dy, -1f, 1f);
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                applyPreviewTransform();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                draggingPan = false;
            }
            return true;
        });
    }

    private void onToolClicked(String key) {
        if (busy) return;
        ProjectModel.ClipItem c = activeClip();
        if (c == null && !"Lona".equals(key) && !"Audio".equals(key)) {
            Ui.toast(this, "Agrega al menos un clip primero");
            return;
        }
        // Acciones inmediatas de un toque
        if ("Duplicar".equals(key)) {
            pushUndo();
            if (project.duplicateClip(selectedClipIdx)) {
                selectedClipIdx++;
                refreshAll(false);
                Ui.toast(this, "Clip duplicado");
            }
            return;
        }
        if ("Borrar".equals(key)) {
            if (project.clips.size() <= 1) {
                Ui.toast(this, "Debe quedar al menos un clip en el proyecto");
                return;
            }
            pushUndo();
            project.clips.remove(selectedClipIdx);
            selectedClipIdx = Math.max(0, Math.min(selectedClipIdx, project.clips.size() - 1));
            refreshAll(false);
            Ui.toast(this, "Clip borrado (puedes usar ↩ Deshacer)");
            return;
        }
        if ("Estabilizar".equals(key)) {
            if (c.isImage) {
                Ui.toast(this, "El estabilizador solo aplica a videos");
                return;
            }
            Intent i = new Intent(this, StabilizeActivity.class);
            i.putExtra(ToolActivity.EXTRA_VIDEO_URI, c.uriString);
            startActivity(i);
            return;
        }
        if ("Cambiar".equals(key)) {
            Intent i = new Intent(this, RecentMediaPickerActivity.class);
            i.putExtra(RecentMediaPickerActivity.EXTRA_MODE, RecentMediaPickerActivity.MODE_SINGLE_VIDEO);
            startActivityForResult(i, REQ_REPLACE_CLIP);
            return;
        }
        if ("Capturar".equals(key)) {
            captureCurrentFrame();
            return;
        }
        if ("Congelación".equals(key)) {
            insertFreezeFrameAtPlayhead();
            return;
        }

        activeTool = key;
        timelineView.setTrimMode("Recortar".equals(key));
        highlightBottomToolbar();
        rebuildToolPanel();
    }

    private void highlightBottomToolbar() {
        for (int i = 0; i < bottomToolbar.getChildCount(); i++) {
            View child = bottomToolbar.getChildAt(i);
            if (child instanceof Button) {
                boolean sel = activeTool.equals(child.getTag());
                child.setBackground(Ui.roundedBg(this, sel ? 0xFF1F3B2B : 0xFF1F2530, 16,
                        sel ? 0xFF2ECC71 : 0x33FFFFFF, sel ? 2 : 1));
                ((Button) child).setTextColor(sel ? 0xFF2ECC71 : Color.WHITE);
            }
        }
    }

    private void rebuildToolPanel() {
        toolPanelContainer.removeAllViews();
        ProjectModel.ClipItem c = activeClip();
        if ("Lona".equals(activeTool)) buildLonaPanel(c);
        else if ("Audio".equals(activeTool)) buildAudioPanel();
        else if ("Texto".equals(activeTool)) buildTextPanel();
        else if ("Filtros".equals(activeTool)) buildFilterPanel(c);
        else if ("Recortar".equals(activeTool)) buildTrimCropSplitPanel(c);
        else if ("Velocidad".equals(activeTool)) buildSpeedPanel(c);
        else if ("Volumen".equals(activeTool)) buildVolumePanel(c);
        else if ("Fondo".equals(activeTool)) buildBgPanel(c);
        else if ("Opacidad".equals(activeTool)) buildOpacityPanel(c);
        else if ("Girar".equals(activeTool)) buildRotatePanel(c);
    }

    // === PANEL: LONA ===
    private void buildLonaPanel(ProjectModel.ClipItem c) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(this);
        for (ProjectModel.CanvasAspect asp : ProjectModel.CanvasAspect.values()) {
            boolean sel = project.canvasAspect == asp;
            Button b = Ui.chipButton(this, asp.label, sel ? 0xFF1F3B2B : 0xFF252C38,
                    sel ? 0xFF2ECC71 : Color.WHITE, v -> {
                        pushUndo();
                        project.canvasAspect = asp;
                        updateCanvasAspectLayout();
                        rebuildToolPanel();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 6);
            row.addView(b, lp);
        }
        hsv.addView(row);
        toolPanelContainer.addView(hsv);

        if (c != null) {
            TextView hint = Ui.text(this, "Pellizca para acercar · Zoom: " + String.format(Locale.US, "%.2fx", c.zoom), 12);
            hint.setTextColor(0xFFB0BEC5);
            toolPanelContainer.addView(hint);

            SeekBar zbar = Ui.seek(this, 350, Math.round((c.zoom - 0.5f) * 100f));
            zbar.setOnSeekBarChangeListener(new Ui.SeekListener() {
                @Override public void onStartTrackingTouch(SeekBar s) { pushUndo(); }
                @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    if (!fromUser) return;
                    c.zoom = 0.5f + p / 100f;
                    hint.setText("Pellizca para acercar · Zoom: " + String.format(Locale.US, "%.2fx", c.zoom));
                    applyPreviewTransform();
                }
            });
            toolPanelContainer.addView(zbar);

            LinearLayout actRow = Ui.row(this);
            actRow.addView(Ui.chipButton(this, "|<- Ajustar", 0xFF26303D, Color.WHITE, v -> {
                pushUndo(); c.zoom = 1f; c.panX = 0f; c.panY = 0f; applyPreviewTransform(); rebuildToolPanel();
            }));
            actRow.addView(space(6));
            actRow.addView(Ui.chipButton(this, "->| Llenar", 0xFF26303D, Color.WHITE, v -> {
                pushUndo(); c.zoom = 1.35f; c.panX = 0f; c.panY = 0f; applyPreviewTransform(); rebuildToolPanel();
            }));
            actRow.addView(space(6));
            actRow.addView(Ui.chipButton(this, "⌖ Centrar", 0xFF26303D, Color.WHITE, v -> {
                pushUndo(); c.panX = 0f; c.panY = 0f; applyPreviewTransform();
            }));
            toolPanelContainer.addView(actRow);
        }
    }

    // === PANEL: AUDIO / MÚSICA ===
    private void buildAudioPanel() {
        String curMusic = project.musicUriString.isEmpty() ? "Ninguna pista agregada" : "🎵 " + project.musicName;
        TextView info = Ui.text(this, "Música de fondo: " + curMusic, 13);
        info.setTextColor(Color.WHITE);
        toolPanelContainer.addView(info);

        LinearLayout row = Ui.row(this);
        row.addView(Ui.accentButton(this, "➕ Elegir música", 0xFF1E88E5, v -> {
            Intent i = new Intent(this, RecentMediaPickerActivity.class);
            i.putExtra(RecentMediaPickerActivity.EXTRA_MODE, RecentMediaPickerActivity.MODE_SINGLE_AUDIO);
            startActivityForResult(i, REQ_PICK_MUSIC);
        }));
        if (!project.musicUriString.isEmpty()) {
            row.addView(space(6));
            row.addView(Ui.chipButton(this, "🗑 Quitar", 0xFF4A1F1F, 0xFFFF8A80, v -> {
                pushUndo();
                project.musicUriString = "";
                project.musicName = "";
                rebuildToolPanel();
            }));
        }
        row.addView(space(6));
        row.addView(Ui.chipButton(this, "Mezclador completo", 0xFF26303D, Color.WHITE, v ->
                startActivity(new Intent(this, MusicActivity.class))));
        toolPanelContainer.addView(row);

        if (!project.musicUriString.isEmpty()) {
            TextView vl = Ui.text(this, "Volumen música: " + Math.round(project.musicVolume * 100) + "%", 12);
            vl.setTextColor(0xFFB0BEC5);
            toolPanelContainer.addView(vl);
            SeekBar sb = Ui.seek(this, 150, Math.round(project.musicVolume * 100));
            sb.setOnSeekBarChangeListener(new Ui.SeekListener() {
                @Override public void onStartTrackingTouch(SeekBar s) { pushUndo(); }
                @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                    if (!u) return;
                    project.musicVolume = p / 100f;
                    vl.setText("Volumen música: " + p + "%");
                }
            });
            toolPanelContainer.addView(sb);

            LinearLayout opts = Ui.row(this);
            CheckBox loop = new CheckBox(this);
            loop.setText("Repetir (loop)");
            loop.setChecked(project.musicLoop);
            loop.setOnCheckedChangeListener((b, ch) -> project.musicLoop = ch);
            CheckBox fade = new CheckBox(this);
            fade.setText("Desvanecer al final");
            fade.setChecked(project.musicFadeOut);
            fade.setOnCheckedChangeListener((b, ch) -> project.musicFadeOut = ch);
            opts.addView(loop);
            opts.addView(fade);
            toolPanelContainer.addView(opts);
        }
    }

    // === PANEL: TEXTO ===
    private void buildTextPanel() {
        LinearLayout top = Ui.row(this);
        top.addView(Ui.accentButton(this, "＋ Agregar texto", 0xFF2ECC71, v -> showTextEditorDialog(null)));
        top.addView(space(8));
        TextView cnt = Ui.text(this, project.texts.size() + " texto(s) en el proyecto", 12);
        cnt.setTextColor(0xFFB0BEC5);
        top.addView(cnt);
        toolPanelContainer.addView(top);

        for (int i = 0; i < project.texts.size(); i++) {
            final int idx = i;
            ProjectModel.TextItem t = project.texts.get(i);
            LinearLayout r = Ui.row(this);
            r.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            TextView tv = Ui.text(this, "\"" + t.text + "\" (" + Ui.time(t.startMs) + " - " + Ui.time(t.endMs) + ")", 12);
            tv.setTextColor(Color.WHITE);
            r.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.addView(Ui.chipButton(this, "Editar", 0xFF26303D, Color.WHITE, v -> showTextEditorDialog(t)));
            r.addView(space(4));
            r.addView(Ui.chipButton(this, "✕", 0xFF4A1F1F, 0xFFFF8A80, v -> {
                pushUndo();
                project.texts.remove(idx);
                renderPreviewTexts();
                rebuildToolPanel();
            }));
            toolPanelContainer.addView(r);
        }
    }

    private void showTextEditorDialog(ProjectModel.TextItem existing) {
        boolean isNew = existing == null;
        ProjectModel.TextItem draft = isNew ? new ProjectModel.TextItem() : existing.copy();
        if (isNew) {
            draft.startMs = playheadTimelineMs;
            draft.endMs = Math.min(Math.max(project.totalDurationMs(), playheadTimelineMs + 3000L), playheadTimelineMs + 3000L);
        }

        LinearLayout form = Ui.col(this);
        EditText etText = new EditText(this);
        etText.setHint("Escribe el texto…");
        etText.setText(draft.text);
        form.addView(etText);

        TextView posLbl = Ui.text(this, "Posición X / Y y tamaño:", 12);
        form.addView(posLbl);
        SeekBar sx = Ui.seek(this, 90, Math.round((draft.xNorm - 0.05f) * 100f));
        SeekBar sy = Ui.seek(this, 90, Math.round((draft.yNorm - 0.05f) * 100f));
        SeekBar sz = Ui.seek(this, 48, Math.round(draft.sizeSp - 14f));
        form.addView(Ui.text(this, "Horizontal (X):", 11)); form.addView(sx);
        form.addView(Ui.text(this, "Vertical (Y):", 11)); form.addView(sy);
        form.addView(Ui.text(this, "Tamaño:", 11)); form.addView(sz);

        LinearLayout colorRow = Ui.row(this);
        int[] colors = {Color.WHITE, Color.YELLOW, 0xFF2ECC71, 0xFF42A5F5, 0xFFFF5252, Color.BLACK};
        final int[] chosenColor = {draft.color};
        for (int col : colors) {
            Button cb = Ui.flatButton(this, "●", col == Color.BLACK ? 0xFF333333 : col,
                    col == Color.WHITE || col == Color.YELLOW ? Color.BLACK : Color.WHITE, v -> chosenColor[0] = col);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 34));
            lp.rightMargin = Ui.dp(this, 4);
            colorRow.addView(cb, lp);
        }
        form.addView(colorRow);

        CheckBox pill = new CheckBox(this);
        pill.setText("Fondo oscuro redondeado");
        pill.setChecked(draft.bgPill);
        form.addView(pill);

        CheckBox bold = new CheckBox(this);
        bold.setText("Negrita");
        bold.setChecked(draft.bold);
        form.addView(bold);

        ScrollView sv = new ScrollView(this);
        sv.addView(form);

        new AlertDialog.Builder(this)
                .setTitle(isNew ? "Agregar texto" : "Editar texto")
                .setView(sv)
                .setPositiveButton("Guardar", (d, w) -> {
                    String txt = etText.getText().toString().trim();
                    if (txt.isEmpty()) return;
                    pushUndo();
                    draft.text = txt;
                    draft.xNorm = 0.05f + sx.getProgress() / 100f;
                    draft.yNorm = 0.05f + sy.getProgress() / 100f;
                    draft.sizeSp = 14f + sz.getProgress();
                    draft.color = chosenColor[0];
                    draft.bgPill = pill.isChecked();
                    draft.bold = bold.isChecked();
                    if (isNew) {
                        project.texts.add(draft);
                    } else {
                        int idx = project.texts.indexOf(existing);
                        if (idx >= 0) project.texts.set(idx, draft);
                    }
                    renderPreviewTexts();
                    rebuildToolPanel();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // === PANEL: FILTROS ===
    private void buildFilterPanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(this);
        for (ProjectModel.FilterPreset fp : ProjectModel.FilterPreset.values()) {
            boolean sel = c.filter == fp;
            Button b = Ui.chipButton(this, fp.label, sel ? 0xFF1F3B2B : 0xFF252C38,
                    sel ? 0xFF2ECC71 : Color.WHITE, v -> {
                        pushUndo();
                        c.filter = fp;
                        rebuildToolPanel();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 6);
            row.addView(b, lp);
        }
        hsv.addView(row);
        toolPanelContainer.addView(hsv);

        TextView lbl = Ui.text(this, "Intensidad (" + c.filter.label + "): " + Math.round(c.filterIntensity * 100) + "%", 12);
        lbl.setTextColor(0xFFB0BEC5);
        toolPanelContainer.addView(lbl);
        SeekBar sb = Ui.seek(this, 100, Math.round(c.filterIntensity * 100));
        sb.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onStartTrackingTouch(SeekBar s) { pushUndo(); }
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                c.filterIntensity = p / 100f;
                lbl.setText("Intensidad (" + c.filter.label + "): " + p + "%");
            }
        });
        toolPanelContainer.addView(sb);
    }

    // === PANEL: RECORTAR / CORTAR (CROP) / DIVIDIRSE ===
    private int trimSubTab = 0; // 0=Recortar, 1=Cortar, 2=Dividirse

    private void buildTrimCropSplitPanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        LinearLayout subTabs = Ui.row(this);
        String[] names = {"Recortar", "Cortar (Crop)", "Dividirse"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            boolean sel = trimSubTab == idx;
            Button b = Ui.chipButton(this, names[i], sel ? 0xFF1F3B2B : 0xFF252C38,
                    sel ? 0xFF2ECC71 : Color.WHITE, v -> {
                        trimSubTab = idx;
                        rebuildToolPanel();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, 6);
            subTabs.addView(b, lp);
        }
        toolPanelContainer.addView(subTabs);

        if (trimSubTab == 0) {
            TextView info = Ui.text(this, "Inicio: " + Ui.time(c.startMs) + " · Fin: " + Ui.time(c.endMs)
                    + " · Duración: " + Ui.time(c.trimmedSourceMs()), 12);
            info.setTextColor(Color.WHITE);
            toolPanelContainer.addView(info);

            LinearLayout stepRow = Ui.row(this);
            long step = ProjectModel.ProjectData.frameStepMs(30f);
            stepRow.addView(Ui.chipButton(this, "⏮ Fotograma ant.", 0xFF26303D, Color.WHITE, v -> nudgePlayhead(-step)));
            stepRow.addView(space(4));
            stepRow.addView(Ui.chipButton(this, "Fotograma sig. ⏭", 0xFF26303D, Color.WHITE, v -> nudgePlayhead(step)));
            stepRow.addView(space(4));
            stepRow.addView(Ui.chipButton(this, timelineView.isZoomed() ? "🔍 Zoom: ON" : "🔍 Selección de zoom",
                    timelineView.isZoomed() ? 0xFF1F3B2B : 0xFF26303D,
                    timelineView.isZoomed() ? 0xFF2ECC71 : Color.WHITE, v -> {
                        timelineView.setZoomed(!timelineView.isZoomed());
                        rebuildToolPanel();
                    }));
            toolPanelContainer.addView(stepRow);

            LinearLayout trimBtnRow = Ui.row(this);
            trimBtnRow.setPadding(0, Ui.dp(this, 4), 0, 0);
            trimBtnRow.addView(Ui.chipButton(this, "Fijar Inicio aquí", 0xFF1B5E20, Color.WHITE, v -> {
                long localMs = currentLocalSourceMs(c);
                if (c.endMs - localMs >= ProjectModel.MIN_CLIP_MS) {
                    pushUndo();
                    c.startMs = localMs;
                    refreshAll(false);
                }
            }));
            trimBtnRow.addView(space(6));
            trimBtnRow.addView(Ui.chipButton(this, "Fijar Fin aquí", 0xFF1B5E20, Color.WHITE, v -> {
                long localMs = currentLocalSourceMs(c);
                if (localMs - c.startMs >= ProjectModel.MIN_CLIP_MS) {
                    pushUndo();
                    c.endMs = localMs;
                    refreshAll(false);
                }
            }));
            toolPanelContainer.addView(trimBtnRow);
        } else if (trimSubTab == 1) {
            // Cortar (Crop) presets + sliders L/T/R/B
            LinearLayout pRow = Ui.row(this);
            String[] cpNames = {"Libre", "1:1", "9:16", "16:9", "4:5"};
            for (String n : cpNames) {
                Button b = Ui.chipButton(this, n, 0xFF26303D, Color.WHITE, v -> {
                    pushUndo();
                    applyCropPreset(c, n);
                    rebuildToolPanel();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(this, 5);
                pRow.addView(b, lp);
            }
            toolPanelContainer.addView(pRow);

            TextView cl = Ui.text(this, String.format(Locale.US, "Recorte: Izq %d%% · Der %d%% · Sup %d%% · Inf %d%%",
                    Math.round(c.crop.left * 100), Math.round((1f - c.crop.right) * 100),
                    Math.round(c.crop.top * 100), Math.round((1f - c.crop.bottom) * 100)), 11);
            cl.setTextColor(0xFFB0BEC5);
            toolPanelContainer.addView(cl);

            SeekBar sLeft = Ui.seek(this, 45, Math.round(c.crop.left * 100));
            sLeft.setOnSeekBarChangeListener(new Ui.SeekListener() {
                @Override public void onStartTrackingTouch(SeekBar s) { pushUndo(); }
                @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                    if (!u) return;
                    c.crop.set(p / 100f, c.crop.top, c.crop.right, c.crop.bottom);
                }
            });
            toolPanelContainer.addView(sLeft);
        } else {
            // Dividirse
            TextView spTxt = Ui.text(this, "Coloca la línea roja donde quieres cortar el clip y pulsa Dividirse.", 12);
            spTxt.setTextColor(0xFFB0BEC5);
            toolPanelContainer.addView(spTxt);
            toolPanelContainer.addView(Ui.accentButton(this, "✂ Dividirse aquí", 0xFF2ECC71, v -> {
                long localMs = currentLocalSourceMs(c);
                pushUndo();
                if (project.splitClip(selectedClipIdx, localMs)) {
                    refreshAll(false);
                    Ui.toast(this, "Clip dividido en dos");
                } else {
                    undoStack.pollLast();
                    Ui.toast(this, "Mueve la línea lejos de los bordes para dividir");
                }
            }));
        }
    }

    private void applyCropPreset(ProjectModel.ClipItem c, String preset) {
        if ("Libre".equals(preset)) {
            c.crop.set(0f, 0f, 1f, 1f);
            return;
        }
        float target = 1f;
        if ("9:16".equals(preset)) target = 9f / 16f;
        else if ("16:9".equals(preset)) target = 16f / 9f;
        else if ("4:5".equals(preset)) target = 4f / 5f;

        float src = (float) c.displayW() / Math.max(1, c.displayH());
        if (src > target) {
            float keepW = target / src;
            float margin = (1f - keepW) / 2f;
            c.crop.set(margin, 0f, 1f - margin, 1f);
        } else {
            float keepH = src / target;
            float margin = (1f - keepH) / 2f;
            c.crop.set(0f, margin, 1f, 1f - margin);
        }
    }

    // === PANEL: VELOCIDAD (ESTÁNDAR + CURVA) ===
    private int speedSubTab = 0; // 0=Estándar, 1=Curva

    private void buildSpeedPanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        LinearLayout subTabs = Ui.row(this);
        Button bStd = Ui.chipButton(this, "Estándar", speedSubTab == 0 ? 0xFF1F3B2B : 0xFF252C38,
                speedSubTab == 0 ? 0xFF2ECC71 : Color.WHITE, v -> { speedSubTab = 0; rebuildToolPanel(); });
        Button bCur = Ui.chipButton(this, "Curva", speedSubTab == 1 ? 0xFF1F3B2B : 0xFF252C38,
                speedSubTab == 1 ? 0xFF2ECC71 : Color.WHITE, v -> { speedSubTab = 1; rebuildToolPanel(); });
        subTabs.addView(bStd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        subTabs.addView(space(6));
        subTabs.addView(bCur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        toolPanelContainer.addView(subTabs);

        TextView totalTxt = Ui.text(this, "Total: " + Ui.time(c.trimmedSourceMs()) + " > " + Ui.time(c.effectiveDurationMs()), 13);
        totalTxt.setTextColor(0xFF2ECC71);
        totalTxt.setTypeface(Typeface.DEFAULT_BOLD);
        toolPanelContainer.addView(totalTxt);

        if (speedSubTab == 0) {
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = Ui.row(this);
            float[] marks = {0.2f, 0.5f, 1f, 1.5f, 2f, 4f, 10f};
            for (float m : marks) {
                boolean sel = !c.speedCurve.enabled && Math.abs(c.speed - m) < 0.05f;
                String lbl = (m == (int) m ? ((int) m) : m) + "x";
                Button b = Ui.chipButton(this, lbl, sel ? 0xFF1F3B2B : 0xFF252C38,
                        sel ? 0xFF2ECC71 : Color.WHITE, v -> {
                            pushUndo();
                            c.speedCurve.enabled = false;
                            c.speed = m;
                            if (player != null) player.setPlaybackSpeed(Math.min(4f, m));
                            timelineView.setData(project.clips, selectedClipIdx, playheadTimelineMs);
                            updateTimeLabel();
                            rebuildToolPanel();
                        });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(this, 6);
                row.addView(b, lp);
            }
            hsv.addView(row);
            toolPanelContainer.addView(hsv);

            CheckBox smooth = new CheckBox(this);
            smooth.setText("Audio fluido (mantener tono natural)");
            smooth.setChecked(c.smoothAudio);
            smooth.setOnCheckedChangeListener((b, ch) -> c.smoothAudio = ch);
            toolPanelContainer.addView(smooth);
        } else {
            LinearLayout pRow = Ui.row(this);
            String[] presets = {
                    ProjectModel.SpeedCurve.PRESET_NORMAL,
                    ProjectModel.SpeedCurve.PRESET_MONTAJE,
                    ProjectModel.SpeedCurve.PRESET_BALA,
                    ProjectModel.SpeedCurve.PRESET_SALTO
            };
            for (String p : presets) {
                boolean sel = p.equals(c.speedCurve.presetName);
                Button b = Ui.chipButton(this, p, sel ? 0xFF1F3B2B : 0xFF252C38,
                        sel ? 0xFF2ECC71 : Color.WHITE, v -> {
                            pushUndo();
                            c.speedCurve.applyPreset(p);
                            timelineView.setData(project.clips, selectedClipIdx, playheadTimelineMs);
                            updateTimeLabel();
                            rebuildToolPanel();
                        });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.rightMargin = Ui.dp(this, 4);
                pRow.addView(b, lp);
            }
            toolPanelContainer.addView(pRow);

            SpeedCurveView cv = new SpeedCurveView(this);
            cv.setPoints(c.speedCurve.points);
            cv.setListener((pts, finished) -> {
                if (finished) pushUndo();
                c.speedCurve.setPoints(pts);
                c.speedCurve.enabled = true;
                c.speedCurve.presetName = ProjectModel.SpeedCurve.PRESET_CUSTOM;
                totalTxt.setText("Total: " + Ui.time(c.trimmedSourceMs()) + " > " + Ui.time(c.effectiveDurationMs()));
                timelineView.setData(project.clips, selectedClipIdx, playheadTimelineMs);
                updateTimeLabel();
            });
            toolPanelContainer.addView(cv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 90)));
        }
    }

    // === PANEL: VOLUMEN ===
    private void buildVolumePanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        TextView lbl = Ui.text(this, "Volumen del clip: " + (c.muted ? "Silenciado" : Math.round(c.volume * 100) + "%"), 13);
        lbl.setTextColor(Color.WHITE);
        toolPanelContainer.addView(lbl);

        SeekBar sb = Ui.seek(this, 200, Math.round(c.volume * 100));
        sb.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onStartTrackingTouch(SeekBar s) { pushUndo(); }
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                c.volume = p / 100f;
                c.muted = (p == 0);
                if (player != null) player.setVolume(c.muted ? 0f : Math.min(1f, c.volume));
                lbl.setText("Volumen del clip: " + p + "%");
                updateQuickMuteIcon();
            }
        });
        toolPanelContainer.addView(sb);

        toolPanelContainer.addView(Ui.chipButton(this, c.muted ? "🔊 Activar sonido" : "🔇 Silenciar clip",
                0xFF26303D, Color.WHITE, v -> {
                    pushUndo();
                    c.muted = !c.muted;
                    if (player != null) player.setVolume(c.muted ? 0f : Math.min(1f, c.volume));
                    updateQuickMuteIcon();
                    rebuildToolPanel();
                }));
    }

    // === PANEL: FONDO ===
    private void buildBgPanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(this);
        for (ProjectModel.BgStyle bg : ProjectModel.BgStyle.values()) {
            boolean sel = c.bgStyle == bg;
            Button b = Ui.chipButton(this, bg.label, sel ? 0xFF1F3B2B : 0xFF252C38,
                    sel ? 0xFF2ECC71 : Color.WHITE, v -> {
                        pushUndo();
                        c.bgStyle = bg;
                        applyPreviewTransform();
                        rebuildToolPanel();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 6);
            row.addView(b, lp);
        }
        hsv.addView(row);
        toolPanelContainer.addView(hsv);
    }

    // === PANEL: OPACIDAD ===
    private void buildOpacityPanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        TextView lbl = Ui.text(this, "Opacidad del clip: " + Math.round(c.opacity * 100) + "%", 13);
        lbl.setTextColor(Color.WHITE);
        toolPanelContainer.addView(lbl);
        SeekBar sb = Ui.seek(this, 100, Math.round(c.opacity * 100));
        sb.setOnSeekBarChangeListener(new Ui.SeekListener() {
            @Override public void onStartTrackingTouch(SeekBar s) { pushUndo(); }
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                c.opacity = p / 100f;
                lbl.setText("Opacidad del clip: " + p + "%");
                applyPreviewTransform();
            }
        });
        toolPanelContainer.addView(sb);
    }

    // === PANEL: GIRAR / ESPEJO ===
    private void buildRotatePanel(ProjectModel.ClipItem c) {
        if (c == null) return;
        TextView lbl = Ui.text(this, "Rotación: " + c.rotationDeg + "° · Espejo: " + (c.flipH ? "Activado" : "No"), 13);
        lbl.setTextColor(Color.WHITE);
        toolPanelContainer.addView(lbl);

        LinearLayout row = Ui.row(this);
        row.addView(Ui.accentButton(this, "↻ Girar +90°", 0xFF1E88E5, v -> {
            pushUndo();
            c.rotationDeg = (c.rotationDeg + 90) % 360;
            applyPreviewTransform();
            rebuildToolPanel();
        }));
        row.addView(space(8));
        row.addView(Ui.chipButton(this, c.flipH ? "⇄ Espejo: ON" : "⇄ Espejo",
                c.flipH ? 0xFF1F3B2B : 0xFF26303D, c.flipH ? 0xFF2ECC71 : Color.WHITE, v -> {
                    pushUndo();
                    c.flipH = !c.flipH;
                    applyPreviewTransform();
                    rebuildToolPanel();
                }));
        toolPanelContainer.addView(row);
    }

    // === CONGELACIÓN Y CAPTURAR ===
    private void captureCurrentFrame() {
        ProjectModel.ClipItem c = activeClip();
        if (c == null) return;
        long localMs = currentLocalSourceMs(c);
        Ui.toast(this, "Capturando fotograma…");
        new Thread(() -> {
            Bitmap bmp = extractFrameBitmap(c, localMs);
            if (bmp == null) {
                runOnUiThread(() -> Ui.toast(this, "No se pudo capturar el fotograma"));
                return;
            }
            try {
                Exporter.saveImageToGallery(this, bmp, "captura");
                bmp.recycle();
                runOnUiThread(() -> Ui.toast(this, "✅ Foto guardada en Galería › Pictures/EditorVideo"));
            } catch (Exception e) {
                bmp.recycle();
                runOnUiThread(() -> Ui.toast(this, "❌ Error al guardar foto: " + e.getMessage()));
            }
        }).start();
    }

    private void insertFreezeFrameAtPlayhead() {
        ProjectModel.ClipItem c = activeClip();
        if (c == null || c.isImage) {
            Ui.toast(this, "La congelación aplica sobre un clip de video");
            return;
        }
        long localMs = currentLocalSourceMs(c);
        Ui.toast(this, "Creando fotograma congelado…");
        new Thread(() -> {
            Bitmap bmp = extractFrameBitmap(c, localMs);
            if (bmp == null) {
                runOnUiThread(() -> Ui.toast(this, "No se pudo extraer el fotograma"));
                return;
            }
            try {
                File f = DraftStore.saveFreezeFrame(this, bmp);
                int fw = bmp.getWidth();
                int fh = bmp.getHeight();
                bmp.recycle();
                runOnUiThread(() -> {
                    pushUndo();
                    boolean didSplit = project.splitClip(selectedClipIdx, localMs);
                    ProjectModel.ClipItem freeze = new ProjectModel.ClipItem();
                    freeze.uriString = Uri.fromFile(f).toString();
                    freeze.displayName = "Congelado";
                    freeze.isImage = true;
                    freeze.sourceDurationMs = ProjectModel.DEFAULT_FREEZE_DURATION_MS;
                    freeze.startMs = 0L;
                    freeze.endMs = ProjectModel.DEFAULT_FREEZE_DURATION_MS;
                    freeze.width = fw;
                    freeze.height = fh;
                    int insertPos = didSplit ? selectedClipIdx + 1 : selectedClipIdx + 1;
                    project.clips.add(Math.min(insertPos, project.clips.size()), freeze);
                    selectedClipIdx = Math.min(insertPos, project.clips.size() - 1);
                    refreshAll(false);
                    Ui.toast(this, "❄ Congelación de 2.0 s agregada");
                });
            } catch (Exception e) {
                bmp.recycle();
                runOnUiThread(() -> Ui.toast(this, "❌ Error en congelación: " + e.getMessage()));
            }
        }).start();
    }

    private Bitmap extractFrameBitmap(ProjectModel.ClipItem c, long timeMs) {
        Uri uri = Uri.parse(c.uriString);
        if (c.isImage) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                return in != null ? BitmapFactory.decodeStream(in) : null;
            } catch (Exception e) {
                return null;
            }
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(this, uri);
            Bitmap b = r.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST);
            if (b == null) b = r.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            return b;
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    // === EXPORTACIÓN ===
    private void showExportDialog() {
        if (project.clips.isEmpty()) {
            Ui.toast(this, "Agrega al menos un clip para exportar");
            return;
        }
        long totalMs = project.totalDurationMs();
        int[] s720 = ProjectExporter.resolveOutputSize(project, ProjectExporter.RES_720);
        int[] s1080 = ProjectExporter.resolveOutputSize(project, ProjectExporter.RES_1080);
        int[] sOrig = ProjectExporter.resolveOutputSize(project, ProjectExporter.RES_ORIGINAL);

        String[] opts = {
                String.format(Locale.US, "720p (%dx%d) · ~%.1f MB (recomendado para ahorrar espacio)", s720[0], s720[1], Exporter.estimateExportMb(totalMs, s720[0], s720[1])),
                String.format(Locale.US, "1080p (%dx%d) · ~%.1f MB (alta calidad)", s1080[0], s1080[1], Exporter.estimateExportMb(totalMs, s1080[0], s1080[1])),
                String.format(Locale.US, "Original (%dx%d) · ~%.1f MB", sOrig[0], sOrig[1], Exporter.estimateExportMb(totalMs, sOrig[0], sOrig[1]))
        };
        int[] resVals = {ProjectExporter.RES_720, ProjectExporter.RES_1080, ProjectExporter.RES_ORIGINAL};

        new AlertDialog.Builder(this)
                .setTitle("Exportar video (" + project.canvasAspect.label + ")")
                .setItems(opts, (d, which) -> startExport(resVals[which]))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void startExport(int maxShortSide) {
        if (busy) return;
        saveDraftSilent(false);
        busy = true;
        if (player != null) player.pause();
        exportProgressBox.setVisibility(View.VISIBLE);
        exportBar.setProgress(0);
        exportPctLabel.setText("Preparando exportación…");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        new Thread(() -> {
            try {
                Composition comp = ProjectExporter.buildComposition(this, project, maxShortSide);
                runOnUiThread(() -> Exporter.export(this, comp, "inshot", new Exporter.Callback() {
                    @Override public void onProgress(int pct) {
                        if (pct >= 0) {
                            exportBar.setProgress(pct);
                            exportPctLabel.setText("Exportando… " + pct + "% (no cierres la app)");
                        }
                    }

                    @Override public void onDone(Uri galleryUri, File file) {
                        lastExported = file;
                        busy = false;
                        exportProgressBox.setVisibility(View.GONE);
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        Ui.toast(ProjectActivity.this, "✅ Video guardado en Galería › Movies/EditorVideo");
                        statusLabel.setText("✅ Exportado");
                        if (player != null) {
                            imagePreview.setVisibility(View.GONE);
                            playerView.setVisibility(View.VISIBLE);
                            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
                            player.prepare();
                            player.play();
                        }
                    }

                    @Override public void onError(String msg) {
                        busy = false;
                        exportProgressBox.setVisibility(View.GONE);
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        Ui.toast(ProjectActivity.this, "❌ " + msg);
                    }

                    @Override public void onCancelled() {
                        busy = false;
                        exportProgressBox.setVisibility(View.GONE);
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        Ui.toast(ProjectActivity.this, "Exportación cancelada");
                    }
                }));
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    busy = false;
                    exportProgressBox.setVisibility(View.GONE);
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    Ui.toast(ProjectActivity.this, "❌ Error al preparar exportación: " + e.getMessage());
                });
            }
        }).start();
    }

    // === UNDO / REDO ===
    private void pushUndo() {
        undoStack.addLast(project.copy());
        while (undoStack.size() > MAX_UNDO) undoStack.pollFirst();
        redoStack.clear();
        updateUndoRedoButtons();
    }

    private void undo() {
        if (undoStack.isEmpty()) return;
        redoStack.addLast(project.copy());
        project = undoStack.pollLast();
        selectedClipIdx = Math.max(0, Math.min(selectedClipIdx, Math.max(0, project.clips.size() - 1)));
        refreshAll(false);
        updateUndoRedoButtons();
    }

    private void redo() {
        if (redoStack.isEmpty()) return;
        undoStack.addLast(project.copy());
        project = redoStack.pollLast();
        selectedClipIdx = Math.max(0, Math.min(selectedClipIdx, Math.max(0, project.clips.size() - 1)));
        refreshAll(false);
        updateUndoRedoButtons();
    }

    private void updateUndoRedoButtons() {
        if (undoBtn != null) undoBtn.setAlpha(undoStack.isEmpty() ? 0.35f : 1f);
        if (redoBtn != null) redoBtn.setAlpha(redoStack.isEmpty() ? 0.35f : 1f);
    }

    // === HELPERS DE REPRODUCCIÓN, LONA Y BORRADORES ===
    private ProjectModel.ClipItem activeClip() {
        if (project.clips.isEmpty()) return null;
        selectedClipIdx = Math.max(0, Math.min(selectedClipIdx, project.clips.size() - 1));
        return project.clips.get(selectedClipIdx);
    }

    private long currentLocalSourceMs(ProjectModel.ClipItem c) {
        long clipStartTl = project.clipStartOnTimelineMs(selectedClipIdx);
        long relTl = Math.max(0L, playheadTimelineMs - clipStartTl);
        float spd = c.speedCurve.enabled ? c.speedCurve.speedAt(0.5f) : c.speed;
        long src = c.startMs + Math.round(relTl * Math.max(0.2f, spd));
        return Math.max(c.startMs, Math.min(c.endMs, src));
    }

    private void nudgePlayhead(long deltaMs) {
        long total = project.totalDurationMs();
        playheadTimelineMs = Math.max(0L, Math.min(total, playheadTimelineMs + deltaMs));
        timelineView.setPlayheadMs(playheadTimelineMs);
        seekPreviewToTimelineMs(playheadTimelineMs);
        updateTimeLabel();
        renderPreviewTexts();
    }

    private void seekPreviewToTimelineMs(long timelineMs) {
        long cursor = 0L;
        for (int i = 0; i < project.clips.size(); i++) {
            ProjectModel.ClipItem c = project.clips.get(i);
            long dur = c.effectiveDurationMs();
            if (timelineMs <= cursor + dur || i == project.clips.size() - 1) {
                if (i != selectedClipIdx) {
                    selectedClipIdx = i;
                    loadSelectedClipIntoPreview(false);
                }
                if (!c.isImage && player != null) {
                    long rel = Math.max(0L, timelineMs - cursor);
                    float spd = c.speedCurve.enabled ? c.speedCurve.speedAt(0.5f) : c.speed;
                    long target = Math.min(c.endMs, c.startMs + Math.round(rel * Math.max(0.2f, spd)));
                    player.seekTo(target);
                }
                return;
            }
            cursor += dur;
        }
    }

    private void togglePlay() {
        ProjectModel.ClipItem c = activeClip();
        if (c == null || player == null) return;
        if (c.isImage) {
            Ui.toast(this, "Clip de imagen estática (" + Ui.time(c.trimmedSourceMs()) + ")");
            return;
        }
        if (player.isPlaying()) {
            player.pause();
            playBtn.setText("▶");
        } else {
            player.play();
            playBtn.setText("⏸");
        }
    }

    private void toggleQuickMute() {
        ProjectModel.ClipItem c = activeClip();
        if (c == null) return;
        pushUndo();
        c.muted = !c.muted;
        if (player != null) player.setVolume(c.muted ? 0f : Math.min(1f, c.volume));
        updateQuickMuteIcon();
        if ("Volumen".equals(activeTool)) rebuildToolPanel();
    }

    private void updateQuickMuteIcon() {
        ProjectModel.ClipItem c = activeClip();
        if (muteQuickBtn != null) {
            muteQuickBtn.setText(c != null && c.muted ? "🔇" : "🔊");
        }
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        int vis = fullscreen ? View.GONE : View.VISIBLE;
        topBar.setVisibility(vis);
        timelineBar.setVisibility(vis);
        ((View) toolPanelContainer.getParent()).setVisibility(vis);
        ((View) bottomToolbar.getParent()).setVisibility(vis);
        previewStage.post(this::updateCanvasAspectLayout);
    }

    private void refreshAll(boolean autoPlay) {
        statusLabel.setText(project.name + " (" + project.clips.size() + ")");
        timelineView.setData(project.clips, selectedClipIdx, playheadTimelineMs);
        updateTimeLabel();
        updateQuickMuteIcon();
        loadSelectedClipIntoPreview(autoPlay);
        previewStage.post(this::updateCanvasAspectLayout);
        highlightBottomToolbar();
        rebuildToolPanel();
    }

    private void loadSelectedClipIntoPreview(boolean autoPlay) {
        ProjectModel.ClipItem c = activeClip();
        if (c == null) return;
        Uri uri = Uri.parse(c.uriString);
        if (c.isImage) {
            if (player != null) player.pause();
            playerView.setVisibility(View.GONE);
            imagePreview.setVisibility(View.VISIBLE);
            new Thread(() -> {
                Bitmap bmp = extractFrameBitmap(c, 0);
                runOnUiThread(() -> {
                    if (bmp != null) imagePreview.setImageBitmap(bmp);
                });
            }).start();
        } else {
            imagePreview.setVisibility(View.GONE);
            playerView.setVisibility(View.VISIBLE);
            if (player != null) {
                MediaItem mi = new MediaItem.Builder()
                        .setUri(uri)
                        .setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(c.startMs)
                                .setEndPositionMs(c.endMs)
                                .build())
                        .build();
                player.setMediaItem(mi);
                player.setPlaybackSpeed(Math.min(4f, Math.max(0.2f, c.speed)));
                player.setVolume(c.muted ? 0f : Math.min(1f, c.volume));
                player.prepare();
                if (autoPlay) {
                    player.play();
                    playBtn.setText("⏸");
                } else {
                    playBtn.setText("▶");
                }
            }
        }
        applyPreviewTransform();
        renderPreviewTexts();
    }

    private void updateCanvasAspectLayout() {
        int sw = previewStage.getWidth();
        int sh = previewStage.getHeight();
        if (sw <= 0 || sh <= 0) return;
        ProjectModel.ClipItem c = activeClip();
        int refW = c != null ? c.displayW() : 16;
        int refH = c != null ? c.displayH() : 9;
        float ratio = (project.canvasAspect.ratioW > 0 && project.canvasAspect.ratioH > 0)
                ? ((float) project.canvasAspect.ratioW / project.canvasAspect.ratioH)
                : ((float) refW / Math.max(1, refH));

        int cw, ch;
        if ((float) sw / sh > ratio) {
            ch = sh;
            cw = Math.round(sh * ratio);
        } else {
            cw = sw;
            ch = Math.round(sw / ratio);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.max(64, cw), Math.max(64, ch));
        lp.gravity = Gravity.CENTER;
        previewCanvas.setLayoutParams(lp);
    }

    private void applyPreviewTransform() {
        ProjectModel.ClipItem c = activeClip();
        if (c == null) return;
        previewCanvas.setBackgroundColor(c.bgStyle.color);
        View target = c.isImage ? imagePreview : playerView;
        target.setAlpha(c.opacity);
        target.setRotation(c.rotationDeg);
        target.setScaleX(c.zoom * (c.flipH ? -1f : 1f));
        target.setScaleY(c.zoom);
        target.setTranslationX(c.panX * Math.max(1, previewCanvas.getWidth()) * 0.5f);
        target.setTranslationY(c.panY * Math.max(1, previewCanvas.getHeight()) * 0.5f);
    }

    private void renderPreviewTexts() {
        textOverlayLayer.removeAllViews();
        int cw = previewCanvas.getWidth();
        int ch = previewCanvas.getHeight();
        if (cw <= 0 || ch <= 0) return;
        for (ProjectModel.TextItem t : project.texts) {
            if (playheadTimelineMs < t.startMs || playheadTimelineMs > t.endMs) continue;
            TextView tv = new TextView(this);
            tv.setText(t.text);
            tv.setTextColor(t.color);
            tv.setTextSize(Math.max(10f, t.sizeSp * 0.55f));
            tv.setTypeface(t.bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            if (t.bgPill) {
                tv.setBackground(Ui.roundedBg(this, 0xAA000000, 8, 0, 0));
                int p = Ui.dp(this, 6);
                tv.setPadding(p, p / 2, p, p / 2);
            }
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = Math.max(4, Math.round(t.xNorm * cw) - Ui.dp(this, 40));
            lp.topMargin = Math.max(4, Math.round(t.yNorm * ch) - Ui.dp(this, 16));
            textOverlayLayer.addView(tv, lp);
        }
    }

    private void updateTimeLabel() {
        if (timeLabel != null) {
            timeLabel.setText(Ui.time(playheadTimelineMs) + " / " + Ui.time(project.totalDurationMs()));
        }
    }

    // === IMPORTAR CLIPS Y BORRADORES ===
    private void openAddClipsPicker() {
        Intent i = new Intent(this, RecentMediaPickerActivity.class);
        i.putExtra(RecentMediaPickerActivity.EXTRA_MODE, RecentMediaPickerActivity.MODE_MULTI_VIDEO_IMAGE);
        startActivityForResult(i, REQ_ADD_CLIPS);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_ADD_CLIPS) {
            ArrayList<String> uris = data.getStringArrayListExtra(RecentMediaPickerActivity.EXTRA_URIS);
            boolean[] imgs = data.getBooleanArrayExtra(RecentMediaPickerActivity.EXTRA_IS_IMAGES);
            if (uris != null && !uris.isEmpty()) importUrisAsync(uris, imgs, false);
        } else if (req == REQ_REPLACE_CLIP && data.getData() != null) {
            ArrayList<String> one = new ArrayList<>();
            one.add(data.getData().toString());
            importUrisAsync(one, new boolean[]{false}, true);
        } else if (req == REQ_PICK_MUSIC && data.getData() != null) {
            Uri u = data.getData();
            new Thread(() -> {
                try {
                    MusicComposer.AudioInfo ai = MusicComposer.loadAudio(this, u);
                    runOnUiThread(() -> {
                        pushUndo();
                        project.musicUriString = u.toString();
                        project.musicName = ai.name;
                        rebuildToolPanel();
                        Ui.toast(this, "🎵 Música agregada: " + ai.name);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Ui.toast(this, "❌ No se pudo cargar el audio"));
                }
            }).start();
        }
    }

    private void importUrisAsync(ArrayList<String> uris, boolean[] isImages, boolean replaceSelected) {
        statusLabel.setText("Cargando clips…");
        new Thread(() -> {
            ArrayList<ProjectModel.ClipItem> loaded = new ArrayList<>();
            int failed = 0;
            for (int i = 0; i < uris.size(); i++) {
                Uri u = Uri.parse(uris.get(i));
                boolean isImg = isImages != null && i < isImages.length && isImages[i];
                try {
                    if (isImg) {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inJustDecodeBounds = true;
                        try (InputStream in = getContentResolver().openInputStream(u)) {
                            if (in != null) BitmapFactory.decodeStream(in, null, opts);
                        }
                        ProjectModel.ClipItem item = new ProjectModel.ClipItem();
                        item.uriString = u.toString();
                        item.displayName = "Foto";
                        item.isImage = true;
                        item.sourceDurationMs = ProjectModel.DEFAULT_IMAGE_DURATION_MS;
                        item.startMs = 0L;
                        item.endMs = ProjectModel.DEFAULT_IMAGE_DURATION_MS;
                        item.width = Math.max(16, opts.outWidth);
                        item.height = Math.max(16, opts.outHeight);
                        loaded.add(item);
                    } else {
                        VideoInfo vi = VideoInfo.load(this, u);
                        if (vi.durationMs <= 0) { failed++; continue; }
                        ProjectModel.ClipItem item = new ProjectModel.ClipItem();
                        item.uriString = u.toString();
                        item.displayName = vi.name;
                        item.isImage = false;
                        item.sourceDurationMs = vi.durationMs;
                        item.startMs = 0L;
                        item.endMs = vi.durationMs;
                        item.width = vi.width;
                        item.height = vi.height;
                        item.sourceRotation = vi.rotation;
                        loaded.add(item);
                    }
                } catch (Exception e) {
                    failed++;
                }
            }
            final int failCount = failed;
            runOnUiThread(() -> {
                if (loaded.isEmpty()) {
                    Ui.toast(this, "No se pudo cargar ningún clip válido");
                    return;
                }
                pushUndo();
                if (replaceSelected && selectedClipIdx >= 0 && selectedClipIdx < project.clips.size()) {
                    project.clips.set(selectedClipIdx, loaded.get(0));
                } else {
                    if (project.clips.isEmpty()) {
                        project.name = loaded.get(0).displayName;
                    }
                    project.clips.addAll(loaded);
                    selectedClipIdx = project.clips.size() - loaded.size();
                }
                refreshAll(false);
                if (failCount > 0) Ui.toast(this, failCount + " archivo(s) no se pudieron abrir");
            });
        }).start();
    }

    private void loadDraft(String draftId) {
        new Thread(() -> {
            try {
                ProjectModel.ProjectData loaded = DraftStore.load(this, draftId);
                if (loaded == null) {
                    runOnUiThread(() -> { Ui.toast(this, "Borrador no encontrado"); finish(); });
                    return;
                }
                // Validar que los URIs del borrador sigan accesibles
                ArrayList<ProjectModel.ClipItem> valid = new ArrayList<>();
                int missing = 0;
                for (ProjectModel.ClipItem c : loaded.clips) {
                    if (uriAccessible(Uri.parse(c.uriString))) {
                        valid.add(c);
                    } else {
                        missing++;
                    }
                }
                loaded.clips.clear();
                loaded.clips.addAll(valid);
                final int missCount = missing;
                runOnUiThread(() -> {
                    project = loaded;
                    selectedClipIdx = 0;
                    if (project.clips.isEmpty()) {
                        Ui.toast(this, "Los videos originales de este borrador fueron movidos o borrados.");
                    } else {
                        refreshAll(false);
                        if (missCount > 0) {
                            Ui.toast(this, "Aviso: " + missCount + " clip(s) original(es) ya no existen y se omitieron.");
                        }
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { Ui.toast(this, "No se pudo abrir el borrador"); finish(); });
            }
        }).start();
    }

    private boolean uriAccessible(Uri u) {
        if ("file".equals(u.getScheme())) {
            return u.getPath() != null && new File(u.getPath()).exists();
        }
        try (InputStream in = getContentResolver().openInputStream(u)) {
            return in != null;
        } catch (Exception e) {
            return false;
        }
    }

    private void saveDraftSilent(boolean showToast) {
        if (project == null || project.clips.isEmpty()) return;
        try {
            DraftStore.save(this, project);
            if (showToast) Ui.toast(this, "💾 Borrador guardado");
        } catch (Exception e) {
            if (showToast) Ui.toast(this, "No se pudo guardar el borrador");
        }
    }

    @Override
    protected void onPause() {
        saveDraftSilent(false);
        if (player != null) player.pause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(playheadTicker);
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
