package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Muestra un cuadro del video con una mira circular blanca arrastrable estilo Tracket Motion.
 * Soporta tamaño amplio (0.08..0.90) y visualización del área/margen expandido (p.ej. 150%).
 */
final class BoxSelectView extends View {
    private Bitmap bmp;
    private final RectF dst = new RectF();

    private float normCx = 0.5f;
    private float normCy = 0.5f;
    private float normSize = 0.28f; // 0.08 .. 0.90
    private float marginFactor = 1.0f; // 1.0 .. 1.8 (1.5 = 150%)
    private boolean hasSelection = true;

    private final Paint imgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marginPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowPath = new Path();

    BoxSelectView(Context c) {
        super(c);
        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeWidth(Ui.dp(c, 10));
        haloPaint.setColor(0x38FFFFFF);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Ui.dp(c, 2.5f));
        ringPaint.setColor(Color.WHITE);

        centerDotPaint.setStyle(Paint.Style.FILL);
        centerDotPaint.setColor(Color.WHITE);

        arrowPaint.setStyle(Paint.Style.FILL);
        arrowPaint.setColor(Color.WHITE);

        areaPaint.setStyle(Paint.Style.STROKE);
        areaPaint.setStrokeWidth(Ui.dp(c, 1.4f));
        areaPaint.setColor(0x8800E676);

        marginPaint.setStyle(Paint.Style.STROKE);
        marginPaint.setStrokeWidth(Ui.dp(c, 1.6f));
        marginPaint.setColor(0xBB40C4FF);
        marginPaint.setPathEffect(new DashPathEffect(new float[]{Ui.dp(c, 7), Ui.dp(c, 5)}, 0));

        setBackgroundColor(Color.BLACK);
    }

    void setBitmap(Bitmap b) {
        bmp = b;
        hasSelection = (b != null);
        invalidate();
    }

    void resetCenter() {
        normCx = 0.5f;
        normCy = 0.5f;
        invalidate();
    }

    void setBoxSizeNorm(float size) {
        this.normSize = Math.max(0.08f, Math.min(0.90f, size));
        invalidate();
    }

    float getBoxSizeNorm() {
        return normSize;
    }

    void setMarginFactor(float factor) {
        this.marginFactor = Math.max(1.0f, Math.min(1.8f, factor));
        invalidate();
    }

    float getMarginFactor() {
        return marginFactor;
    }

    /** Expande un rectángulo normalizado [l, t, r, b] por factor (p.ej. 1.5f) alrededor de su centro y lo recorta a [0, 1]. */
    static float[] expandNormalizedRect(float l, float t, float r, float b, float factor) {
        float f = Math.max(1.0f, factor);
        float cx = (l + r) * 0.5f;
        float cy = (t + b) * 0.5f;
        float hw = Math.max(0.02f, (r - l) * 0.5f * f);
        float hh = Math.max(0.02f, (b - t) * 0.5f * f);
        float nl = Math.max(0f, cx - hw);
        float nt = Math.max(0f, cy - hh);
        float nr = Math.min(1f, cx + hw);
        float nb = Math.min(1f, cy + hh);
        if (nr - nl < 0.04f) {
            nl = Math.max(0f, Math.min(0.96f, cx - 0.02f));
            nr = Math.min(1f, nl + 0.04f);
        }
        if (nb - nt < 0.04f) {
            nt = Math.max(0f, Math.min(0.96f, cy - 0.02f));
            nb = Math.min(1f, nt + 0.04f);
        }
        return new float[]{nl, nt, nr, nb};
    }

    static RectF expandRectClamped(RectF src, float factor) {
        float[] e = expandNormalizedRect(src.left, src.top, src.right, src.bottom, factor);
        return new RectF(e[0], e[1], e[2], e[3]);
    }

    private void computeDst() {
        if (bmp == null) return;
        float vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;
        float s = Math.min(vw / bmp.getWidth(), vh / bmp.getHeight());
        float w = bmp.getWidth() * s, h = bmp.getHeight() * s;
        dst.set((vw - w) / 2f, (vh - h) / 2f, (vw + w) / 2f, (vh + h) / 2f);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (bmp == null) return;
        computeDst();
        c.drawBitmap(bmp, null, dst, imgPaint);
        if (!hasSelection || dst.width() <= 0 || dst.height() <= 0) return;

        float minSide = Math.min(dst.width(), dst.height());
        float cx = dst.left + normCx * dst.width();
        float cy = dst.top + normCy * dst.height();
        float radius = (normSize * minSide) * 0.5f;

        // Marco exterior punteado mostrando el área expandida de búsqueda/encuadre (p.ej. 150%)
        if (marginFactor > 1.02f) {
            RectF base = normalizedRect();
            if (base != null) {
                RectF exp = expandRectClamped(base, marginFactor);
                c.drawRect(
                        dst.left + exp.left * dst.width(),
                        dst.top + exp.top * dst.height(),
                        dst.left + exp.right * dst.width(),
                        dst.top + exp.bottom * dst.height(),
                        marginPaint
                );
            }
        }

        // Área cuadrada del objetivo
        c.drawRect(cx - radius, cy - radius, cx + radius, cy + radius, areaPaint);

        // Halo y círculo blanco principal
        c.drawCircle(cx, cy, radius, haloPaint);
        c.drawCircle(cx, cy, radius, ringPaint);
        c.drawCircle(cx, cy, Ui.dp(getContext(), 3.5f), centerDotPaint);

        float gap = Ui.dp(getContext(), 4);
        float len = Ui.dp(getContext(), 9);
        float halfW = Ui.dp(getContext(), 4.5f);
        drawArrow(c, cx, cy - radius - gap, 0, -1, len, halfW);
        drawArrow(c, cx, cy + radius + gap, 0, 1, len, halfW);
        drawArrow(c, cx - radius - gap, cy, -1, 0, len, halfW);
        drawArrow(c, cx + radius + gap, cy, 1, 0, len, halfW);
    }

    private void drawArrow(Canvas c, float bx, float by, float dx, float dy, float len, float halfW) {
        float px = -dy, py = dx;
        arrowPath.reset();
        arrowPath.moveTo(bx + dx * len, by + dy * len);
        arrowPath.lineTo(bx + px * halfW, by + py * halfW);
        arrowPath.lineTo(bx - px * halfW, by - py * halfW);
        arrowPath.close();
        c.drawPath(arrowPath, arrowPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return false;
        computeDst();
        if (dst.width() <= 0 || dst.height() <= 0) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            updateNormFromTouch(e.getX(), e.getY());
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            updateNormFromTouch(e.getX(), e.getY());
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        return super.onTouchEvent(e);
    }

    private void updateNormFromTouch(float x, float y) {
        normCx = Math.max(0.05f, Math.min(0.95f, (x - dst.left) / dst.width()));
        normCy = Math.max(0.05f, Math.min(0.95f, (y - dst.top) / dst.height()));
        hasSelection = true;
        invalidate();
    }

    RectF normalizedRect() {
        if (bmp == null || !hasSelection) return null;
        float bw = bmp.getWidth(), bh = bmp.getHeight();
        float minSide = Math.min(bw, bh);
        float halfW = (normSize * minSide * 0.5f) / Math.max(1f, bw);
        float halfH = (normSize * minSide * 0.5f) / Math.max(1f, bh);
        float l = Math.max(0f, normCx - halfW);
        float t = Math.max(0f, normCy - halfH);
        float r = Math.min(1f, normCx + halfW);
        float b = Math.min(1f, normCy + halfH);
        return new RectF(l, t, r, b);
    }
}
