package dev.arnold.editorvideo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
@Override
protected void onCreate(Bundle b) {
super.onCreate(b);
MusicComposer.AppHolder.init(getApplicationContext());
LinearLayout root = Ui.col(this);
TextView title = Ui.text(this, "Editor de Video", 28);
title.setTypeface(null, Typeface.BOLD);
root.addView(title);
root.addView(Ui.text(this, "Todo gratis y en tu celular", 14));
add(root, "✂️ Recortar, unir, velocidad y exportar", "Agrega uno o varios clips, recórtalos, cambia la velocidad y exporta a tu galería.", ProjectActivity.class);
add(root, "🎥 Estabilizador", "Quita los temblores del video (se recorta un poco el borde).", StabilizeActivity.class);
add(root, "🎯 Seguimiento con zoom", "Marca a una persona u objeto y la cámara la sigue con zoom suave.", TrackActivity.class);
add(root, "💬 Subtítulos automáticos", "Reconoce la voz en el celular, edita el texto y quémalo en el video o guarda .srt.", SubtitleActivity.class);
add(root, "🎵 Música / Cambiar audio", "Ponle música a un video y elige si dejas o silencias el sonido original.", MusicActivity.class);
root.addView(Ui.text(this, "Los videos se guardan en Galería › Movies/EditorVideo", 13));
Ui.scroll(this, root);
}

private void add(LinearLayout root, String title, String desc, Class<?> cls) {
LinearLayout card = Ui.col(this);
card.setBackgroundColor(0x22FFFFFF);
LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
lp.bottomMargin = Ui.dp(this, 10);
card.setLayoutParams(lp);
TextView t = Ui.text(this, title, 17);
t.setTypeface(null, Typeface.BOLD);
card.addView(t);
card.addView(Ui.text(this, desc, 13));
card.addView(Ui.button(this, "Abrir", v -> startActivity(new Intent(this, cls))));
root.addView(card);
}
}
