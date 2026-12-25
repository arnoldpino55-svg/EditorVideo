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
import java.util.ArrayList;
import java.util.List;

/** Quema múltiples textos con tiempo de inicio/fin, posición X/Y, tamaño, color, negrita y fondo pill. */
final class TextOverlay extends BitmapOverlay {
    private final List<ProjectModel.TextItem> items;
    private final int vw, vh;
    private final Bitmap empty;
    private final OverlaySettings settings;
    private String lastKey = "";
    private Bitmap lastBmp;

    TextOverlay(List<ProjectModel.TextItem> items, int vw, int vh) {
        this.items = new ArrayList<>();
        if (items != null) {
            for (ProjectModel.TextItem t : items) {
                if (t != null && t.text != null && !t.text.trim().isEmpty()) {
                    this.items.add(t.copy());
                }
            }
        }
        this.vw = Math.max(64, vw);
        this.vh = Math.max(64, vh);
        this.empty = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        this.settings = new OverlaySettings.Builder().build();
    }

    @Override
    public Bitmap getBitmap(long presentationTimeUs) {
        long ms = presentationTimeUs / 1000L;
        StringBuilder key = new StringBuilder();
        ArrayList<ProjectModel.TextItem> active = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            ProjectModel.TextItem t = items.get(i);
            if (ms >= t.startMs && ms < t.endMs) {
                active.add(t);
                key.append(i).append(',');
            }
        }
        if (active.isEmpty()) return empty;
        String k = key.toString();
        if (k.equals(lastKey) && lastBmp != null && !lastBmp.isRecycled()) return lastBmp;
        lastKey = k;
        lastBmp = render(active);
        return lastBmp;
    }

    private Bitmap render(List<ProjectModel.TextItem> active) {
        Bitmap bmp = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        float scale = Math.min(vw, vh) / 720f;

        for (ProjectModel.TextItem t : active) {
            float pxSize = Math.max(18f, t.sizeSp * 1.8f * scale);
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(t.color);
            tp.setTextSize(pxSize);
            tp.setTypeface(t.bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tp.setShadowLayer(Math.max(2f, pxSize * 0.08f), 0f, Math.max(1f, pxSize * 0.05f), Color.argb(180, 0, 0, 0));

            int maxW = Math.max(64, (int) (vw * 0.86f));
            String content = t.text.trim();
            StaticLayout layout = StaticLayout.Builder.obtain(content, 0, content.length(), tp, maxW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build();
            float lineW = 0f;
            for (int i = 0; i < layout.getLineCount(); i++) {
                lineW = Math.max(lineW, layout.getLineWidth(i));
            }
            float padX = pxSize * 0.45f;
            float padY = pxSize * 0.28f;
            float boxW = lineW + padX * 2f;
            float boxH = layout.getHeight() + padY * 2f;

            float cx = ProjectModel.clamp(t.xNorm, 0.05f, 0.95f) * vw;
            float cy = ProjectModel.clamp(t.yNorm, 0.05f, 0.95f) * vh;
            float left = Math.max(8f, Math.min(vw - boxW - 8f, cx - boxW / 2f));
            float top = Math.max(8f, Math.min(vh - boxH - 8f, cy - boxH / 2f));

            if (t.bgPill) {
                Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                bg.setColor(Color.argb(170, 0, 0, 0));
                canvas.drawRoundRect(new RectF(left, top, left + boxW, top + boxH), padX, padX, bg);
            }

            canvas.save();
            canvas.translate(left + padX - (maxW - lineW) / 2f, top + padY);
            layout.draw(canvas);
            canvas.restore();
        }
        return bmp;
    }

    @Override
    public OverlaySettings getOverlaySettings(long presentationTimeUs) {
        return settings;
    }
}
