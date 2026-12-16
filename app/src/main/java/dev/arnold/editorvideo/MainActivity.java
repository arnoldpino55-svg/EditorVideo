package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.col(this);
        root.addView(Ui.text(this, "Editor de Video", 28));
        root.addView(Ui.text(this, "Versión básica · todo gratis y en tu celular", 14));
        add(root, "✂️  Recortar, unir, velocidad y exportar", "Agrega uno o varios clips, recórtalos, cambia la velocidad y exporta a tu galería.", ProjectActivity.class);
        add(root, "🎥  Estabilizador", "Quita los temblores del video (se recorta un poco el borde).", StabilizeActivity.class);
        add(root, "🎯  Seguimiento con zoom", "Marca a una persona u objeto y la cámara la sigue con zoom suave.", TrackActivity.class);
        add(root, "💬  Subtítulos automáticos", "Reconoce la voz en el celular, edita el texto y quémalo en el video o guarda .srt.", SubtitleActivity.class);
        add(root, "🎵  Música / Cambiar audio", "Ponle música a un video y silencia el sonido original.", MusicActivity.class);
        root.addView(Ui.text(this, "Los videos se guardan en Galería › Movies/EditorVideo", 13));
        Ui.scroll(this, root);
    }

    private void add(LinearLayout root, String title, String desc, Class<?> cls) {
        root.addView(Ui.button(this, title, v -> startActivity(new Intent(this, cls))));
        root.addView(Ui.text(this, desc, 13));
    }
}
