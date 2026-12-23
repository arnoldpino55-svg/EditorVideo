package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
@Override
protected void onCreate(Bundle b) {
super.onCreate(b);
Exporter.cleanupOldCache(this, null);
LinearLayout root = Ui.col(this);
root.addView(Ui.text(this, "Editor de Video", 28));
TextView sub = Ui.text(this, "Todo gratis y en tu celular", 14);
sub.setTextColor(0xFFBBBBBB);
root.addView(sub);

    View topSpace = new View(this);
    topSpace.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8)));
    root.addView(topSpace);

    addCard(root, "✂️  Recortar, unir, velocidad y exportar", "Agrega uno o varios clips, recórtalos con precisión, cambia la velocidad y exporta a tu galería.", ProjectActivity.class);
    addCard(root, "🎥  Estabilizador", "Quita los temblores del video (se recorta un poco el borde).", StabilizeActivity.class);
    addCard(root, "🎯  Seguimiento con zoom", "Marca a una persona u objeto y la cámara la sigue con zoom suave.", TrackActivity.class);
    addCard(root, "💬  Subtítulos automáticos", "Reconoce la voz en el celular, edita el texto y quémalo en el video o guarda .srt.", SubtitleActivity.class);
    addCard(root, "🎵  Música / Cambiar audio", "Ponle música a un video, mezcla el sonido original y ajusta volumen o desvanecido.", MusicActivity.class);

    TextView foot = Ui.text(this, "Los videos se guardan en Galería › Movies/EditorVideo", 13);
    foot.setTextColor(0xFFAAAAAA);
    foot.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
    root.addView(foot);
    Ui.scroll(this, root);
}

private void addCard(LinearLayout root, String title, String desc, Class<?> cls) {
    LinearLayout card = Ui.col(this);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(0x1FFFFFFF);
    bg.setCornerRadius(Ui.dp(this, 10));
    bg.setStroke(Ui.dp(this, 1), 0x33FFFFFF);
    card.setBackground(bg);
    int p = Ui.dp(this, 12);
    card.setPadding(p, p, p, p);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = Ui.dp(this, 10);
    card.setLayoutParams(lp);

    Button btn = Ui.button(this, title, v -> startActivity(new Intent(this, cls)));
    card.addView(btn);

    TextView d = Ui.text(this, desc, 13);
    d.setTextColor(0xFFCCCCCC);
    card.addView(d);

    root.addView(card);
}


}
