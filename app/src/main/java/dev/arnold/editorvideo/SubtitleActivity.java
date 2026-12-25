package dev.arnold.editorvideo;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.TextureOverlay;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Subtítulos automáticos (Whisper offline) + OCR en pantalla (JP/EN) + Traductor offline JP/EN -> ES
 * + importación directa de archivos .srt recientes.
 */
public class SubtitleActivity extends ToolActivity {
    private static final int REQ_PICK_SRT = 701;

    private static final String[] LANG_NAMES = {
            "Detectar automáticamente", "Español", "Inglés (EN)", "Japonés (JA)",
            "Portugués", "Francés", "Italiano", "Alemán", "Coreano", "Chino", "Ruso"
    };
    private static final String[] LANG_CODES = {
            "auto", "es", "en", "ja", "pt", "fr", "it", "de", "ko", "zh", "ru"
    };

    private static final String[] TRANS_SRC_NAMES = {"Auto (detectar)", "Japonés (JA) → Español", "Inglés (EN) → Español", "Otro idioma → Español"};
    private static final String[] TRANS_SRC_CODES = {"auto", "ja", "en", "auto"};

    private static final String[] OCR_SCRIPT_NAMES = {"Japonés (Kanji / Kana + Latino)", "Inglés / Latino"};
    private static final String[] OCR_STEP_NAMES = {"Cada 1.0 s (más rápido)", "Cada 0.5 s (más preciso)"};
    private static final long[] OCR_STEP_MS = {1000L, 500L};

    private Button tabWhisper, tabOcr;
    private LinearLayout whisperPanel, ocrPanel;

    // Whisper controls
    private Spinner lang;
    private RadioButton tiny, base;

    // OCR controls
    private Spinner ocrScriptSpinner, ocrStepSpinner;
    private EditText ocrFromEt, ocrToEt;
    private CheckBox ocrBottomZoneBox, ocrAutoTranslateBox;

    // Translation & SRT controls
    private Spinner transSrcSpinner;
    private CheckBox bilingualBox;
    private EditText edit;

    private final Handler h = new Handler(Looper.getMainLooper());

    @Override String title() { return "Subtítulos y Traductor JP/EN→ES"; }

    @Override
    void buildControls(LinearLayout c) {
        // Pestañas: Voz (Whisper) vs Leer en pantalla (OCR)
        LinearLayout tabRow = Ui.row(this);
        tabWhisper = Ui.flatButton(this, "🎙 Voz → Subtítulos", 0xFF1F3B2B, 0xFF2ECC71, v -> showMode(true));
        tabOcr = Ui.flatButton(this, "👁 Leer en pantalla (OCR)", 0xFF1E232C, Color.WHITE, v -> showMode(false));
        LinearLayout.LayoutParams tlp1 = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
        tlp2.leftMargin = Ui.dp(this, 6);
        tabRow.addView(tabWhisper, tlp1);
        tabRow.addView(tabOcr, tlp2);
        c.addView(tabRow);

        // === PANEL 1: WHISPER (VOZ) ===
        whisperPanel = Ui.col(this);
        whisperPanel.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        whisperPanel.addView(Ui.text(this, "Idioma de la voz del video:", 14));
        lang = new Spinner(this);
        lang.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, LANG_NAMES));
        whisperPanel.addView(lang);

        whisperPanel.addView(Ui.text(this, "Modelo Whisper offline (se descarga una sola vez):", 14));
        RadioGroup g = new RadioGroup(this);
        tiny = new RadioButton(this);
        tiny.setText("Rápido (tiny, ~75 MB)");
        tiny.setId(1001);
        base = new RadioButton(this);
        base.setText("Más preciso (base, ~142 MB, mejor para japonés)");
        base.setId(1002);
        g.addView(tiny);
        g.addView(base);
        g.check(1001);
        whisperPanel.addView(g);
        whisperPanel.addView(action("💬 Generar subtítulos desde la voz", v -> generateWhisper()));
        c.addView(whisperPanel);

        // === PANEL 2: OCR EN PANTALLA ===
        ocrPanel = Ui.col(this);
        ocrPanel.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        ocrPanel.setVisibility(View.GONE);

        ocrPanel.addView(Ui.text(this, "Idioma del texto quemado en el video:", 14));
        ocrScriptSpinner = new Spinner(this);
        ocrScriptSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, OCR_SCRIPT_NAMES));
        ocrPanel.addView(ocrScriptSpinner);

        ocrPanel.addView(Ui.text(this, "Frecuencia de lectura:", 14));
        ocrStepSpinner = new Spinner(this);
        ocrStepSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, OCR_STEP_NAMES));
        ocrPanel.addView(ocrStepSpinner);

        LinearLayout rangeRow = Ui.row(this);
        TextView fromLbl = Ui.text(this, "Desde (m:s): ", 13);
        ocrFromEt = new EditText(this);
        ocrFromEt.setText("0:00");
        ocrFromEt.setTextSize(13);
        ocrFromEt.setSingleLine(true);
        TextView toLbl = Ui.text(this, "  Hasta (m:s, vacío=fin): ", 13);
        ocrToEt = new EditText(this);
        ocrToEt.setHint("fin");
        ocrToEt.setTextSize(13);
        ocrToEt.setSingleLine(true);
        rangeRow.addView(fromLbl);
        rangeRow.addView(ocrFromEt, new LinearLayout.LayoutParams(Ui.dp(this, 68), ViewGroup.LayoutParams.WRAP_CONTENT));
        rangeRow.addView(toLbl);
        rangeRow.addView(ocrToEt, new LinearLayout.LayoutParams(Ui.dp(this, 68), ViewGroup.LayoutParams.WRAP_CONTENT));
        ocrPanel.addView(rangeRow);

        ocrBottomZoneBox = new CheckBox(this);
        ocrBottomZoneBox.setText("Leer solo la franja inferior (34% inferior, recomendado)");
        ocrBottomZoneBox.setChecked(true);
        ocrPanel.addView(ocrBottomZoneBox);

        ocrAutoTranslateBox = new CheckBox(this);
        ocrAutoTranslateBox.setText("Traducir automáticamente a español al terminar");
        ocrAutoTranslateBox.setChecked(true);
        ocrPanel.addView(ocrAutoTranslateBox);

        ocrPanel.addView(action("👁 Leer subtítulos en pantalla (OCR)", v -> runOcr()));
        c.addView(ocrPanel);

        // === TRADUCTOR OFFLINE JP / EN -> ES + IMPORTAR .SRT ===
        LinearLayout transBox = Ui.col(this);
        transBox.setBackground(Ui.roundedBg(this, 0xFF171D26, 10, 0x33FFFFFF, 1));
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tblp.topMargin = Ui.dp(this, 8);
        transBox.setLayoutParams(tblp);

        TextView trHead = Ui.text(this, "🌐 Traductor offline (Japonés / Inglés → Español)", 15);
        trHead.setTextColor(0xFF80CBC4);
        transBox.addView(trHead);

        transSrcSpinner = new Spinner(this);
        transSrcSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, TRANS_SRC_NAMES));
        transBox.addView(transSrcSpinner);

        bilingualBox = new CheckBox(this);
        bilingualBox.setText("Mostrar bilingüe (original + español)");
        bilingualBox.setChecked(false);
        transBox.addView(bilingualBox);

        LinearLayout trRow = Ui.row(this);
        Button transBtn = Ui.accentButton(this, "🌐 Traducir a Español (offline)", 0xFF00897B, v -> translateCurrent());
        actionViews.add(transBtn);
        trRow.addView(transBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View sp = new View(this);
        trRow.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));
        Button importSrtBtn = Ui.chipButton(this, "📄 Importar .srt", 0xFF283140, Color.WHITE, v -> pickSrt());
        actionViews.add(importSrtBtn);
        trRow.addView(importSrtBtn);
        transBox.addView(trRow);
        c.addView(transBox);

        // === EDITOR DE SUBTÍTULOS ===
        c.addView(Ui.text(this, "Subtítulos (puedes editar el texto sin cambiar las marcas de tiempo):", 13));
        edit = new EditText(this);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setSingleLine(false);
        edit.setMinLines(7);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setTypeface(Typeface.MONOSPACE);
        edit.setTextSize(13);
        c.addView(edit);

        LinearLayout row = Ui.row(this);
        Button saveBtn = Ui.accentButton(this, "💾 Guardar .srt", 0xFF37474F, v -> saveSrt());
        Button burnBtn = Ui.accentButton(this, "🔥 Quemar en el video", 0xFFE65100, v -> burn());
        actionViews.add(saveBtn);
        actionViews.add(burnBtn);
        LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp2.leftMargin = Ui.dp(this, 8);
        row.addView(saveBtn, blp1);
        row.addView(burnBtn, blp2);
        c.addView(row);

        showMode(true);
    }

    private void showMode(boolean isWhisper) {
        whisperPanel.setVisibility(isWhisper ? View.VISIBLE : View.GONE);
        ocrPanel.setVisibility(isWhisper ? View.GONE : View.VISIBLE);
        tabWhisper.setBackground(Ui.roundedBg(this, isWhisper ? 0xFF1F3B2B : 0xFF1E232C, 8, isWhisper ? 0xFF2ECC71 : 0x33FFFFFF, isWhisper ? 2 : 1));
        tabWhisper.setTextColor(isWhisper ? 0xFF2ECC71 : Color.WHITE);
        tabOcr.setBackground(Ui.roundedBg(this, !isWhisper ? 0xFF1F3B2B : 0xFF1E232C, 8, !isWhisper ? 0xFF2ECC71 : 0x33FFFFFF, !isWhisper ? 2 : 1));
        tabOcr.setTextColor(!isWhisper ? 0xFF2ECC71 : Color.WHITE);
    }

    private void pickSrt() {
        if (busy) return;
        Intent i = new Intent(this, RecentMediaPickerActivity.class);
        i.putExtra(RecentMediaPickerActivity.EXTRA_MODE, RecentMediaPickerActivity.MODE_SINGLE_SRT);
        startActivityForResult(i, REQ_PICK_SRT);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_PICK_SRT && res == RESULT_OK && data != null && data.getData() != null) {
            loadSrtUri(data.getData());
            return;
        }
        super.onActivityResult(req, res, data);
    }

    private void loadSrtUri(Uri uri) {
        setStatus("Leyendo archivo .srt…");
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new Exception("No se pudo abrir el archivo .srt");
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                String text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                List<Srt.Cue> parsed = Srt.parse(text);
                runOnUiThread(() -> {
                    edit.setText(text);
                    status.setText("✅ .srt cargado (" + parsed.size() + " subtítulos). Ahora puedes traducirlo o quemarlo.");
                });
            } catch (Exception e) {
                setStatus("❌ Error al leer .srt: " + e.getMessage());
            }
        }).start();
    }

    private void generateWhisper() {
        setBusy(true);
        final String model = base.isChecked() ? "base" : "tiny";
        final String code = LANG_CODES[Math.max(0, lang.getSelectedItemPosition())];
        final VideoInfo v = video;
        player.pause();
        new Thread(() -> {
            final boolean[] running = {false};
            try {
                if (!ModelManager.has(this, model)) setStatus("Descargando modelo de voz (solo la primera vez)…");
                File mf = ModelManager.ensure(this, model, p -> { showProgress(p); setStatus("Descargando modelo de voz… " + p + "%"); });
                showProgress(0);
                setStatus("Extrayendo audio…");
                float[] audio = AudioExtractor.extract16k(this, v.uri, p -> showProgress(p));
                if (audio.length < 1600) throw new Exception("No hay audio suficiente");
                showProgress(0);
                setStatus("Reconociendo voz en el celular… (puede tardar)");
                running[0] = true;
                h.post(new Runnable() {
                    @Override public void run() {
                        if (!running[0]) return;
                        bar.setProgress(Whisper.progress());
                        h.postDelayed(this, 500);
                    }
                });
                int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
                byte[] res = Whisper.transcribe(mf.getAbsolutePath(), audio, threads, code);
                running[0] = false;
                String out = new String(res, StandardCharsets.UTF_8);
                List<Srt.Cue> cues = new ArrayList<>();
                String detected = "?";
                for (String line : out.split("\n")) {
                    String[] p = line.split("\t", 3);
                    if (p.length >= 2 && p[0].equals("ERROR")) throw new Exception(p[1]);
                    if (p.length >= 2 && p[0].equals("LANG")) { detected = p[1]; continue; }
                    if (p.length == 3) {
                        String t = p[2].trim();
                        if (t.isEmpty()) continue;
                        cues.add(new Srt.Cue(Long.parseLong(p[0]), Long.parseLong(p[1]), t));
                    }
                }
                final String srt = Srt.format(cues);
                final String det = detected;
                final int n = cues.size();
                runOnUiThread(() -> {
                    setBusy(false);
                    bar.setProgress(100);
                    edit.setText(srt);
                    status.setText(n == 0 ? "No se reconoció voz en el video." :
                            "✅ " + n + " subtítulos detectados (idioma: " + det + "). Puedes traducirlos a español o quemarlos.");
                });
            } catch (Throwable e) {
                running[0] = false;
                runOnUiThread(() -> { setBusy(false); status.setText("❌ " + e.getMessage()); });
            }
        }).start();
    }

    private void runOcr() {
        setBusy(true);
        player.pause();
        final VideoInfo v = video;
        final boolean japanese = ocrScriptSpinner.getSelectedItemPosition() == 0;
        final long stepMs = OCR_STEP_MS[Math.max(0, ocrStepSpinner.getSelectedItemPosition())];
        final boolean bottomOnly = ocrBottomZoneBox.isChecked();
        final boolean autoTrans = ocrAutoTranslateBox.isChecked();
        final boolean bilingual = bilingualBox.isChecked();
        final long startMs = parseMinSecMs(ocrFromEt.getText().toString(), 0L);
        final long endMs = parseMinSecMs(ocrToEt.getText().toString(), v.durationMs);

        new Thread(() -> {
            try {
                showProgress(0);
                setStatus("Iniciando lectura OCR en pantalla…");
                List<Srt.Cue> cues = VideoOcrExtractor.extract(this, v, startMs, endMs, stepMs,
                        bottomOnly, japanese, (pct, msg) -> {
                            showProgress(pct);
                            setStatus(msg);
                        });
                if (cues.isEmpty()) {
                    runOnUiThread(() -> {
                        setBusy(false);
                        status.setText("No se detectó texto en pantalla en el rango seleccionado.");
                    });
                    return;
                }
                if (autoTrans) {
                    String srcCode = japanese ? "ja" : "en";
                    cues = SubtitleTranslator.translateToSpanish(cues, srcCode, bilingual,
                            new SubtitleTranslator.ProgressCallback() {
                                @Override public void onStatus(String message) { setStatus(message); }
                                @Override public void onProgress(int pct) { showProgress(pct); }
                            });
                }
                final String srt = Srt.format(cues);
                final int count = cues.size();
                runOnUiThread(() -> {
                    setBusy(false);
                    bar.setProgress(100);
                    edit.setText(srt);
                    status.setText("✅ " + count + " subtítulos leídos por OCR" + (autoTrans ? " y traducidos a español." : "."));
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    status.setText("❌ Error OCR: " + e.getMessage());
                });
            }
        }).start();
    }

    private void translateCurrent() {
        List<Srt.Cue> cues = Srt.parse(edit.getText().toString());
        if (cues.isEmpty()) {
            Ui.toast(this, "Primero genera, lee por OCR o importa un archivo .srt");
            return;
        }
        setBusy(true);
        final String srcCode = TRANS_SRC_CODES[Math.max(0, transSrcSpinner.getSelectedItemPosition())];
        final boolean bilingual = bilingualBox.isChecked();
        new Thread(() -> {
            try {
                List<Srt.Cue> translated = SubtitleTranslator.translateToSpanish(cues, srcCode, bilingual,
                        new SubtitleTranslator.ProgressCallback() {
                            @Override public void onStatus(String message) { setStatus(message); }
                            @Override public void onProgress(int pct) { showProgress(pct); }
                        });
                final String out = Srt.format(translated);
                runOnUiThread(() -> {
                    setBusy(false);
                    bar.setProgress(100);
                    edit.setText(out);
                    status.setText("✅ " + translated.size() + " subtítulos traducidos a español.");
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    status.setText("❌ Error al traducir: " + e.getMessage());
                });
            }
        }).start();
    }

    private static long parseMinSecMs(String raw, long fallback) {
        if (raw == null || raw.trim().isEmpty()) return fallback;
        String s = raw.trim();
        try {
            if (s.contains(":")) {
                String[] p = s.split(":");
                long m = Long.parseLong(p[0].trim());
                long sec = Long.parseLong(p[1].trim());
                return Math.max(0L, (m * 60L + sec) * 1000L);
            }
            return Math.max(0L, Long.parseLong(s) * 1000L);
        } catch (Exception e) {
            return fallback;
        }
    }

    private String baseName() {
        if (video == null) return "subtitulos";
        String n = video.name;
        int dot = n.lastIndexOf('.');
        if (dot > 0) n = n.substring(0, dot);
        return n.replaceAll("[^A-Za-z0-9_\\-]", "_");
    }

    private void saveSrt() {
        String text = edit.getText().toString();
        if (Srt.parse(text).isEmpty()) { Ui.toast(this, "No hay subtítulos todavía"); return; }
        try {
            Exporter.saveText(this, baseName() + "_" + System.currentTimeMillis() / 1000 + ".srt", "application/x-subrip", text);
            status.setText("✅ Archivo .srt guardado en Descargas › EditorVideo");
        } catch (Exception e) {
            status.setText("❌ No se pudo guardar: " + e.getMessage());
        }
    }

    private void burn() {
        if (video == null) { Ui.toast(this, "Primero elige un video para quemar los subtítulos"); return; }
        List<Srt.Cue> cues = Srt.parse(edit.getText().toString());
        if (cues.isEmpty()) { Ui.toast(this, "No hay subtítulos todavía"); return; }
        setBusy(true);
        bar.setProgress(0);
        SubtitleOverlay ov = new SubtitleOverlay(cues, video.displayW(), video.displayH());
        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(video.uri))
                .setEffects(new Effects(ImmutableList.<AudioProcessor>of(),
                        ImmutableList.<Effect>of(new OverlayEffect(ImmutableList.<TextureOverlay>of(ov)))))
                .build();
        exportAndShow(Exporter.single(item), "subtitulado");
    }
}
