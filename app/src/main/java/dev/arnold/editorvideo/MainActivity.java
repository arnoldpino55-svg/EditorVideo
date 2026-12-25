package dev.arnold.editorvideo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Pantalla de inicio estilo InShot: botón grande NUEVO +, sección BORRADORES (N) >
 * y accesos directos a Estabilizador, Seguimiento con zoom, Subtítulos/Traductor JP/EN->ES y Música.
 */
public class MainActivity extends Activity {
    private static final int REQ_NEW_PROJECT = 1001;

    private LinearLayout draftsContainer;
    private TextView draftsHeader;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Exporter.cleanupOldCache(this, null);

        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(0xFF101216);

        TextView title = Ui.text(this, "Editor de Video", 26);
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = Ui.text(this, "Estilo InShot · 100% en tu celular", 13);
        sub.setTextColor(0xFF90A4AE);
        root.addView(sub);

        // Botón grande verde NUEVO +
        Button newBtn = Ui.accentButton(this, "＋  NUEVO", 0xFF2ECC71, v -> {
            Intent i = new Intent(this, RecentMediaPickerActivity.class);
            i.putExtra(RecentMediaPickerActivity.EXTRA_MODE, RecentMediaPickerActivity.MODE_MULTI_VIDEO_IMAGE);
            startActivityForResult(i, REQ_NEW_PROJECT);
        });
        newBtn.setTextSize(19);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64));
        nlp.topMargin = Ui.dp(this, 12);
        nlp.bottomMargin = Ui.dp(this, 14);
        root.addView(newBtn, nlp);

        // Sección BORRADORES (N) >
        draftsHeader = Ui.text(this, "BORRADORES (0) ›", 15);
        draftsHeader.setTextColor(0xFFE0E0E0);
        draftsHeader.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(draftsHeader);

        draftsContainer = new LinearLayout(this);
        draftsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dclp.bottomMargin = Ui.dp(this, 14);
        root.addView(draftsContainer, dclp);

        // Herramientas rápidas
        TextView toolsHeader = Ui.text(this, "HERRAMIENTAS RÁPIDAS", 14);
        toolsHeader.setTextColor(0xFF90A4AE);
        toolsHeader.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(toolsHeader);

        addToolCard(root, "🎥  Estabilizador (6 niveles + Punto de referencia)",
                "Hasta nivel Trípode, slider fino y modo Punto de referencia (Clavar fijo / Suave).", StabilizeActivity.class);
        addToolCard(root, "🎯  Seguimiento con zoom (Estabilizador + Área 150%)",
                "Selector amplio 450 dp, margen 150%, estabilizador integrado y curvas de suavizado.", TrackActivity.class);
        addToolCard(root, "💬  Subtítulos y Traductor JP / EN → ES",
                "Whisper offline, lectura OCR en pantalla, importar .srt y traducción a español.", SubtitleActivity.class);
        addToolCard(root, "🎵  Música / Cambiar audio",
                "Ponle música a un video, mezcla el sonido original y ajusta volumen o desvanecido.", MusicActivity.class);

        TextView foot = Ui.text(this, "Videos: Galería › Movies/EditorVideo  ·  Capturas: Pictures/EditorVideo", 12);
        foot.setTextColor(0xFF78909C);
        foot.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
        root.addView(foot);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF101216);
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDrafts();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_NEW_PROJECT && res == RESULT_OK && data != null) {
            ArrayList<String> uris = data.getStringArrayListExtra(RecentMediaPickerActivity.EXTRA_URIS);
            boolean[] imgs = data.getBooleanArrayExtra(RecentMediaPickerActivity.EXTRA_IS_IMAGES);
            if (uris != null && !uris.isEmpty()) {
                Intent ed = new Intent(this, ProjectActivity.class);
                ed.putStringArrayListExtra(ProjectActivity.EXTRA_INIT_URIS, uris);
                if (imgs != null) ed.putExtra(ProjectActivity.EXTRA_INIT_IS_IMAGES, imgs);
                startActivity(ed);
            }
        }
    }

    private void refreshDrafts() {
        draftsContainer.removeAllViews();
        List<ProjectModel.ProjectData> drafts = DraftStore.list(this);
        draftsHeader.setText("BORRADORES (" + drafts.size() + ") ›");

        if (drafts.isEmpty()) {
            TextView empty = Ui.text(this, "Todavía no tienes borradores guardados. Pulsa NUEVO para empezar.", 13);
            empty.setTextColor(0xFF78909C);
            empty.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
            draftsContainer.addView(empty);
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault());
        for (ProjectModel.ProjectData d : drafts) {
            LinearLayout card = Ui.row(this);
            card.setBackground(Ui.roundedBg(this, 0xFF1A1F28, 10, 0x33FFFFFF, 1));
            int p = Ui.dp(this, 10);
            card.setPadding(p, p, p, p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 6);
            card.setLayoutParams(lp);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView name = Ui.text(this, "🎬 " + d.name, 15);
            name.setTextColor(Color.WHITE);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            info.addView(name);

            String meta = d.clips.size() + (d.clips.size() == 1 ? " clip" : " clips")
                    + " · " + Ui.time(d.totalDurationMs())
                    + " · " + d.canvasAspect.label
                    + " · " + sdf.format(new Date(d.updatedAtMs));
            TextView sub = Ui.text(this, meta, 12);
            sub.setTextColor(0xFF90A4AE);
            info.addView(sub);

            card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button moreBtn = Ui.chipButton(this, "⋮", 0xFF28303D, Color.WHITE, v -> showDraftMenu(d));
            card.addView(moreBtn);

            card.setOnClickListener(v -> {
                Intent i = new Intent(this, ProjectActivity.class);
                i.putExtra(ProjectActivity.EXTRA_DRAFT_ID, d.id);
                startActivity(i);
            });
            card.setOnLongClickListener(v -> {
                showDraftMenu(d);
                return true;
            });
            draftsContainer.addView(card);
        }
    }

    private void showDraftMenu(ProjectModel.ProjectData d) {
        String[] opts = {"Abrir borrador", "Renombrar", "Eliminar"};
        new AlertDialog.Builder(this)
                .setTitle(d.name)
                .setItems(opts, (dlg, which) -> {
                    if (which == 0) {
                        Intent i = new Intent(this, ProjectActivity.class);
                        i.putExtra(ProjectActivity.EXTRA_DRAFT_ID, d.id);
                        startActivity(i);
                    } else if (which == 1) {
                        EditText et = new EditText(this);
                        et.setText(d.name);
                        new AlertDialog.Builder(this)
                                .setTitle("Renombrar borrador")
                                .setView(et)
                                .setPositiveButton("Guardar", (d2, w2) -> {
                                    DraftStore.rename(this, d.id, et.getText().toString());
                                    refreshDrafts();
                                })
                                .setNegativeButton("Cancelar", null)
                                .show();
                    } else if (which == 2) {
                        new AlertDialog.Builder(this)
                                .setTitle("Eliminar borrador")
                                .setMessage("¿Eliminar \"" + d.name + "\"? (Tus videos originales no se borran.)")
                                .setPositiveButton("Eliminar", (d2, w2) -> {
                                    DraftStore.delete(this, d.id);
                                    refreshDrafts();
                                })
                                .setNegativeButton("Cancelar", null)
                                .show();
                    }
                })
                .show();
    }

    private void addToolCard(LinearLayout root, String title, String desc, Class<?> cls) {
        LinearLayout card = Ui.col(this);
        card.setBackground(Ui.roundedBg(this, 0xFF171B22, 10, 0x28FFFFFF, 1));
        int p = Ui.dp(this, 12);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        card.setLayoutParams(lp);

        TextView t = Ui.text(this, title, 15);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t);

        TextView d = Ui.text(this, desc, 12);
        d.setTextColor(0xFFB0BEC5);
        card.addView(d);

        card.setOnClickListener(v -> startActivity(new Intent(this, cls)));
        root.addView(card);
    }
}
