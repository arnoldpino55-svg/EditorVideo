package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import java.util.Locale;

/** Editor visual de curva de velocidad de 5 puntos (0.2x a 10x) estilo InShot. */
final class SpeedCurveView extends View {
    interface Listener {
        void onCurveChanged(float[] points, boolean finished);
    }

    private final float[] points = {1f, 1f, 1f, 1f, 1f};
    private Listener listener;
    private int draggingIdx = -1;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    SpeedCurveView(Context c) {
        super(c);
        bgPaint.setColor(0xFF161B22);
        gridPaint.setColor(0x33FFFFFF);
        gridPaint.setStrokeWidth(Ui.dp(c, 1));
        linePaint.setColor(0xFF2ECC71);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Ui.dp(c, 2.5f));
        dotPaint.setColor(Color.WHITE);
        textPaint.setColor(0xFFB0BEC5);
        textPaint.setTextSize(Ui.dp(c, 10));
    }

    void setListener(Listener l) { this.listener = l; }

    void setPoints(float[] pts) {
        if (pts == null) return;
        for (int i = 0; i < 5 && i < pts.length; i++) {
            points[i] = ProjectModel.clamp(pts[i], 0.2f, 10f);
        }
        invalidate();
    }

    // Mapeo logarítmico suave entre 0.2x y 10x para que 1x quede cómodo en el medio
    private float speedToY(float spd, float padT, float h) {
        double minL = Math.log(0.2);
        double maxL = Math.log(10.0);
        double frac = (Math.log(ProjectModel.clamp(spd, 0.2f, 10f)) - minL) / (maxL - minL);
        return padT + (float) (1.0 - frac) * h;
    }

    private float yToSpeed(float y, float padT, float h) {
        float frac = 1f - Math.max(0f, Math.min(1f, (y - padT) / Math.max(1f, h)));
        double minL = Math.log(0.2);
        double maxL = Math.log(10.0);
        return ProjectModel.clamp((float) Math.exp(minL + frac * (maxL - minL)), 0.2f, 10f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, bgPaint);

        float padL = Ui.dp(getContext(), 34);
        float padR = Ui.dp(getContext(), 16);
        float padT = Ui.dp(getContext(), 16);
        float padB = Ui.dp(getContext(), 18);
        float gw = Math.max(10f, w - padL - padR);
        float gh = Math.max(10f, h - padT - padB);

        float[] refs = {10f, 2f, 1f, 0.2f};
        for (float r : refs) {
            float ry = speedToY(r, padT, gh);
            canvas.drawLine(padL, ry, w - padR, ry, gridPaint);
            String lbl = (r == (int) r ? ((int) r) : String.format(Locale.US, "%.1f", r)) + "x";
            canvas.drawText(lbl, Ui.dp(getContext(), 4), ry + Ui.dp(getContext(), 3), textPaint);
        }

        Path path = new Path();
        for (int i = 0; i < 5; i++) {
            float px = padL + (gw * i) / 4f;
            float py = speedToY(points[i], padT, gh);
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        canvas.drawPath(path, linePaint);

        float radius = Ui.dp(getContext(), 7);
        for (int i = 0; i < 5; i++) {
            float px = padL + (gw * i) / 4f;
            float py = speedToY(points[i], padT, gh);
            dotPaint.setColor(i == draggingIdx ? 0xFF2ECC71 : Color.WHITE);
            canvas.drawCircle(px, py, radius, dotPaint);
            String val = String.format(Locale.US, "%.1fx", points[i]);
            canvas.drawText(val, px - Ui.dp(getContext(), 12), Math.max(Ui.dp(getContext(), 12), py - Ui.dp(getContext(), 10)), textPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float padL = Ui.dp(getContext(), 34);
        float padR = Ui.dp(getContext(), 16);
        float padT = Ui.dp(getContext(), 16);
        float padB = Ui.dp(getContext(), 18);
        float gw = Math.max(10f, getWidth() - padL - padR);
        float gh = Math.max(10f, getHeight() - padT - padB);

        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            int best = -1;
            float bestDist = Ui.dp(getContext(), 32);
            for (int i = 0; i < 5; i++) {
                float px = padL + (gw * i) / 4f;
                float py = speedToY(points[i], padT, gh);
                float d = (float) Math.hypot(e.getX() - px, e.getY() - py);
                if (d < bestDist) { bestDist = d; best = i; }
            }
            draggingIdx = best;
            invalidate();
            return best >= 0;
        } else if (action == MotionEvent.ACTION_MOVE && draggingIdx >= 0) {
            points[draggingIdx] = Math.round(yToSpeed(e.getY(), padT, gh) * 10f) / 10f;
            invalidate();
            if (listener != null) listener.onCurveChanged(points, false);
            return true;
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && draggingIdx >= 0) {
            draggingIdx = -1;
            getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
            if (listener != null) listener.onCurveChanged(points, true);
            return true;
        }
        return super.onTouchEvent(e);
    }
}
