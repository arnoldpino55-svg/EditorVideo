package dev.arnold.editorvideo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import androidx.media3.effect.BitmapOverlay;
import androidx.media3.effect.OverlaySettings;

/**
 * Rellena los bordes (letterbox/pillarbox) alrededor del video cuando el formato de la Lona
 * difiere de la relación de aspecto del clip, soportando color sólido, degradado o fondo difuminado.
 */
final class BackdropOverlay extends BitmapOverlay {
    private final Bitmap frame;
    private final OverlaySettings settings;

    BackdropOverlay(int outW, int outH, int contentW, int contentH,
                    ProjectModel.BgStyle style, Bitmap blurredSample) {
        int w = Math.max(64, outW);
        int h = Math.max(64, outH);
        this.frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(this.frame);

        if (style == ProjectModel.BgStyle.GRADIENT) {
            Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
            gp.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0xFF1A1B4B, 0xFF4A1942, 0xFF0F3460}, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, gp);
        } else if (style == ProjectModel.BgStyle.BLUR && blurredSample != null && !blurredSample.isRecycled()) {
            // Escalado suave desde una miniatura muy pequeña genera un efecto difuminado rápido y liviano en RAM
            Bitmap tiny = Bitmap.createScaledBitmap(blurredSample, 24, 24, true);
            Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(tiny, null, new Rect(0, 0, w, h), bp);
            tiny.recycle();
            Paint dim = new Paint();
            dim.setColor(Color.argb(70, 0, 0, 0));
            c.drawRect(0, 0, w, h, dim);
        } else {
            c.drawColor(style.color);
        }

        // Recortar el rectángulo central transparente donde se ve el video
        float videoRatio = (float) Math.max(1, contentW) / Math.max(1, contentH);
        float outRatio = (float) w / h;
        float drawW, drawH;
        if (videoRatio > outRatio) {
            drawW = w;
            drawH = w / videoRatio;
        } else {
            drawH = h;
            drawW = h * videoRatio;
        }
        float left = (w - drawW) / 2f;
        float top = (h - drawH) / 2f;

        Paint clear = new Paint();
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        c.drawRect(new RectF(left, top, left + drawW, top + drawH), clear);

        this.settings = new OverlaySettings.Builder().build();
    }

    @Override
    public Bitmap getBitmap(long presentationTimeUs) {
        return frame;
    }

    @Override
    public OverlaySettings getOverlaySettings(long presentationTimeUs) {
        return settings;
    }
}
