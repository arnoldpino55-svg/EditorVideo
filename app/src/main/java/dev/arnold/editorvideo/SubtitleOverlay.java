package dev.arnold.editorvideo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import androidx.media3.effect.BitmapOverlay;
import androidx.media3.effect.OverlaySettings;
import java.util.List;

/** Dibuja el subtítulo actual sobre el video (texto blanco con fondo oscuro, abajo al centro). */
final class SubtitleOverlay extends BitmapOverlay {
    private final List<Srt.Cue> cues;
    private final int vw, vh;
    private final Bitmap empty = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
    private final OverlaySettings settings;
    private int lastIdx = -2;
    private Bitmap lastBmp;

    SubtitleOverlay(List<Srt.Cue> cues, int vw, int vh) {
        this.cues = cues;
        this.vw = vw;
        this.vh = vh;
        settings = new OverlaySettings.Builder()
                .setBackgroundFrameAnchor(0f, -0.9f)
                .setOverlayFrameAnchor(0f, -1f)
                .build();
    }

    private int find(long ms) {
        for (int i = 0; i < cues.size(); i++) {
            Srt.Cue c = cues.get(i);
            if (ms >= c.start && ms < c.end) return i;
        }
        return -1;
    }

    @Override
    public Bitmap getBitmap(long presentationTimeUs) {
        int idx = find(presentationTimeUs / 1000);
        if (idx < 0) return empty;
        if (idx == lastIdx && lastBmp != null) return lastBmp;
        lastIdx = idx;
        lastBmp = render(cues.get(idx).text);
        return lastBmp;
    }

    private Bitmap render(String text) {
        float size = Math.max(18f, Math.min(vw, vh) * 0.055f);
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(Color.WHITE);
        tp.setTextSize(size);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        int maxW = (int) (vw * 0.88f);
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), tp, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build();
        float lineW = 0;
        for (int i = 0; i < layout.getLineCount(); i++) lineW = Math.max(lineW, layout.getLineWidth(i));
        int pad = (int) (size * 0.4f);
        int bw = Math.max(4, (int) Math.ceil(lineW) + pad * 2);
        int bh = Math.max(4, layout.getHeight() + pad * 2);
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.argb(160, 0, 0, 0));
        c.drawRoundRect(new RectF(0, 0, bw, bh), pad, pad, bg);
        c.save();
        c.translate(pad - (maxW - lineW) / 2f, pad);
        layout.draw(c);
        c.restore();
        return b;
    }

    @Override
    public OverlaySettings getOverlaySettings(long presentationTimeUs) {
        return settings;
    }
}
