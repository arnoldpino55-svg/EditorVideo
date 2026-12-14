package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Muestra un cuadro del video y deja dibujar un rectángulo con el dedo. */
final class BoxSelectView extends View {
    private Bitmap bmp;
    private final RectF dst = new RectF();
    private float x0, y0, x1, y1;
    private boolean hasBox;
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);

    BoxSelectView(Context c) {
        super(c);
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(Ui.dp(c, 3));
        box.setColor(Color.YELLOW);
        setBackgroundColor(Color.BLACK);
    }

    void setBitmap(Bitmap b) {
        bmp = b;
        hasBox = false;
        invalidate();
    }

    private void computeDst() {
        if (bmp == null) return;
        float vw = getWidth(), vh = getHeight();
        float s = Math.min(vw / bmp.getWidth(), vh / bmp.getHeight());
        float w = bmp.getWidth() * s, h = bmp.getHeight() * s;
        dst.set((vw - w) / 2, (vh - h) / 2, (vw + w) / 2, (vh + h) / 2);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (bmp == null) return;
        computeDst();
        c.drawBitmap(bmp, null, dst, img);
        if (hasBox) c.drawRect(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), box);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return false;
        computeDst();
        float x = Math.max(dst.left, Math.min(dst.right, e.getX()));
        float y = Math.max(dst.top, Math.min(dst.bottom, e.getY()));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                x0 = x1 = x; y0 = y1 = y; hasBox = true;
                break;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                x1 = x; y1 = y;
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    /** Rectángulo normalizado 0..1 o null si no hay selección válida. */
    RectF getNormRect() {
        if (!hasBox || bmp == null || dst.width() <= 0) return null;
        float l = (Math.min(x0, x1) - dst.left) / dst.width();
        float t = (Math.min(y0, y1) - dst.top) / dst.height();
        float r = (Math.max(x0, x1) - dst.left) / dst.width();
        float b = (Math.max(y0, y1) - dst.top) / dst.height();
        if (r - l < 0.02f || b - t < 0.02f) return null;
        return new RectF(l, t, r, b);
    }
}
