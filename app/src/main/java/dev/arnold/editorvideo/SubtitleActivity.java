package dev.arnold.editorvideo;

import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.TextureOverlay;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class SubtitleActivity extends ToolActivity {
    private static final String[] LANG_NAMES = {"Detectar automáticamente", "Español", "Inglés", "Portugués", "Francés", "Italiano", "Alemán", "Japonés", "Coreano", "Chino", "Ruso"};
    private static final String[] LANG_CODES = {"auto", "es", "en", "pt", "fr", "it", "de", "ja", "ko", "zh", "ru"};
    private Spinner lang;
    private RadioButton tiny, base;
    private EditText edit;
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override String title() { return "Subtítulos automáticos"; }

    @Override
    void buildControls(LinearLayout c) {
        c.addView(Ui.text(this, "Idioma del video:", 14));
        lang = new Spinner(this);
        lang.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, LANG_NAMES));
        c.addView(lang);
        c.addView(Ui.text(this, "Modelo de voz (se descarga una sola vez):", 14));
        RadioGroup g = new RadioGroup(this);
        tiny = new RadioButton(this);
        tiny.setText("Rápido (tiny, ~75 MB)");
        tiny.setId(1001);
        base = new RadioButton(this);
        base.setText("Más preciso (base, ~142 MB, más lento)");
        base.setId(1002);
        g.addView(tiny);
        g.addView(base);
        g.check(1001);
        c.addView(g);
        c.addView(action("💬 Generar subtítulos", v -> generate()));
        c.addView(Ui.text(this, "Subtítulos (puedes corregir el texto aquí, sin tocar las líneas de tiempo):", 14));
        edit = new EditText(this);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setSingleLine(false);
        edit.setMinLines(6);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setTypeface(Typeface.MONOSPACE);
        edit.setTextSize(13);
        c.addView(edit);
        LinearLayout row = Ui.row(this);
        row.addView(Ui.smallButton(this, "💾 Guardar .srt", v -> saveSrt()));
        actionViews.add(row.getChildAt(0));
        row.addView(Ui.smallButton(this, "🔥 Quemar en el video", v -> burn()));
        actionViews.add(row.getChildAt(1));
        c.addView(row);
    }

    private void generate() {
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
                            "✅ " + n + " subtítulos. Idioma: " + det + ". Revisa el texto y luego guarda o quema.");
                });
            } catch (Throwable e) {
                running[0] = false;
                runOnUiThread(() -> { setBusy(false); status.setText("❌ " + e.getMessage()); });
            }
        }).start();
    }

    private String baseName() {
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
        List<Srt.Cue> cues = Srt.parse(edit.getText().toString());
        if (cues.isEmpty()) { Ui.toast(this, "No hay subtítulos todavía"); return; }
        setBusy(true);
        bar.showProgress(0);
        SubtitleOverlay ov = new SubtitleOverlay(cues, video.displayW(), video.displayH());
        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(video.uri))
                .setEffects(new Effects(ImmutableList.<AudioProcessor>of(),
                        ImmutableList.<Effect>of(new OverlayEffect(ImmutableList.<TextureOverlay>of(ov)))))
                .build();
        exportAndShow(Exporter.single(item), "subtitulado");
    }
}
