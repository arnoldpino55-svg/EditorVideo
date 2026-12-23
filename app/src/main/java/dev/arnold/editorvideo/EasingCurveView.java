package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/*

Panel interactivo de curvas de suavizado (Bézier cúbica) en Java puro.

Incluye gráfica táctil, línea vertical roja de reproducción y 5 presets.
 */
final class EasingCurveView extends LinearLayout {
interface Listener {
void onCurveChanged(String name, float x1, float y1, float x2, float y2);
}

static final float[][] PRESETS = {
{0.00f, 0.00f, 1.00f, 1.00f}, // Lineal
{0.42f, 0.00f, 1.00f, 1.00f}, // Entrada suave
{0.00f, 0.00f, 0.58f, 1.00f}, // Salida suave
{0.42f, 0.00f, 0.58f, 1.00f}, // Suave ambos
{0.10f, 0.90f, 0.20f, 1.00f}  // Rápido
};

static final String[] PRESET_NAMES = {
"Lineal",
"Entrada suave",
"Salida suave",
"Suave ambos",
"Rápido"
};

private float x1 = 0.42f, y1 = 0.00f, x2 = 0.58f, y2 = 1.00f;
private String currentName = "Suave ambos";
private int activePreset = 3;
private float playhead = -1f; // 0..1 o -1 si no está visible
private Listener listener;

private final GraphView graph;
private final PresetButton[] presetButtons = new PresetButton[PRESET_NAMES.length];
private final Handler handler = new Handler(Looper.getMainLooper());
private long animStartMs = 0;
private boolean animating = false;
private static final long ANIM_DURATION_MS = 1200;

EasingCurveView(Context c) {
super(c);
setOrientation(VERTICAL);
setBackgroundColor(0xFF14171D);
int pad = Ui.dp(c, 10);
setPadding(pad, pad, pad, pad);

 graph = new GraphView(c);
 LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
         ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 190));
 glp.bottomMargin = Ui.dp(c, 8);
 addView(graph, glp);

 LinearLayout row = new LinearLayout(c);
 row.setOrientation(HORIZONTAL);
 row.setGravity(Gravity.CENTER_VERTICAL);
 LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
         ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
 rlp.bottomMargin = Ui.dp(c, 8);
 for (int i = 0; i < PRESET_NAMES.length; i++) {
     final int idx = i;
     PresetButton pb = new PresetButton(c, PRESET_NAMES[i], PRESETS[i]);
     LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
             0, Ui.dp(c, 54), 1f);
     if (i > 0) blp.leftMargin = Ui.dp(c, 4);
     pb.setOnClickListener(v -> applyPreset(idx, true));
     presetButtons[i] = pb;
     row.addView(pb, blp);
 }
 addView(row, rlp);

 LinearLayout btnRow = Ui.row(c);
 TextView info = Ui.text(c, "Arrastra los puntos blancos para personalizar", 12);
 info.setTextColor(0xFFAAB4C3);
 LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
 btnRow.addView(info, ilp);
 btnRow.addView(Ui.button(c, "▶ Probar curva", v -> startPreviewAnimation()));
 addView(btnRow);

 updatePresetHighlight();


}

void setListener(Listener l) {
this.listener = l;
}

String getCurveName() { return currentName; }
float getX1() { return x1; }
float getY1() { return y1; }
float getX2() { return x2; }
float getY2() { return y2; }

float[] getControlPoints() {
return new float[]{x1, y1, x2, y2};
}

void setControlPoints(float x1, float y1, float x2, float y2, String name) {
this.x1 = clamp(x1, 0f, 1f);
this.y1 = clamp(y1, -0.5f, 1.5f);
this.x2 = clamp(x2, 0f, 1f);
this.y2 = clamp(y2, -0.5f, 1.5f);
this.currentName = name != null ? name : "Personalizada";
this.activePreset = findMatchingPreset(this.x1, this.y1, this.x2, this.y2);
updatePresetHighlight();
graph.invalidate();
}

void setPlayhead(float progress) {
if (progress < 0f) {
this.playhead = -1f;
} else {
this.playhead = clamp(progress, 0f, 1f);
}
graph.invalidate();
}

void applyPreset(int idx, boolean notify) {
if (idx < 0 || idx >= PRESETS.length) return;
float[] p = PRESETS[idx];
x1 = p[0];
y1 = p[1];
x2 = p[2];
y2 = p[3];
activePreset = idx;
currentName = PRESET_NAMES[idx];
updatePresetHighlight();
graph.invalidate();
if (notify && listener != null) {
listener.onCurveChanged(currentName, x1, y1, x2, y2);
}
}

private int findMatchingPreset(float a, float b, float c, float d) {
for (int i = 0; i < PRESETS.length; i++) {
float[] p = PRESETS[i];
if (Math.abs(p[0] - a) < 0.01f && Math.abs(p[1] - b) < 0.01f
&& Math.abs(p[2] - c) < 0.01f && Math.abs(p[3] - d) < 0.01f) {
return i;
}
}
return -1;
}

private void updatePresetHighlight() {
for (int i = 0; i < presetButtons.length; i++) {
if (presetButtons[i] != null) {
presetButtons[i].setSelectedState(i == activePreset);
}
}
}

float evaluate(float u) {
return evalCubicBezier(u, x1, y1, x2, y2);
}

/* Evalúa una curva Bézier cúbica (0,0)-(x1,y1)-(x2,y2)-(1,1) para u en 0..1. */
static float evalCubicBezier(float u, float x1, float y1, float x2, float y2) {
if (u <= 0f) return 0f;
if (u >= 1f) return 1f;
// Búsqueda binaria sobre el parámetro t tal que B_x(t) == u
float lo = 0f, hi = 1f, t = u;
for (int i = 0; i < 16; i++) {
t = (lo + hi) * 0.5f;
float x = bezierComponent(t, x1, x2);
if (x < u) lo = t;
else hi = t;
}
return bezierComponent(t, y1, y2);
}

private static float bezierComponent(float t, float p1, float p2) {
float inv = 1f - t;
return 3f * inv * inv * t * p1 + 3f * inv * t * t * p2 + t * t * t;
}

private static float clamp(float v, float min, float max) {
return Math.max(min, Math.min(max, v));
}

private void startPreviewAnimation() {
animStartMs = System.currentTimeMillis();
animating = true;
handler.removeCallbacks(animRunnable);
handler.post(animRunnable);
}

private final Runnable animRunnable = new Runnable() {
@Override
public void run() {
if (!animating) return;
long elapsed = System.currentTimeMillis() - animStartMs;
float u = (float) elapsed / ANIM_DURATION_MS;
if (u >= 1f) {
playhead = 1f;
animating = false;
graph.invalidate();
return;
}
playhead = u;
graph.invalidate();
handler.postDelayed(this, 16);
}
};

@Override
protected void onDetachedFromWindow() {
animating = false;
handler.removeCallbacks(animRunnable);
super.onDetachedFromWindow();
}

private final class GraphView extends View {
private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint handleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint handleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint playheadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Path curvePath = new Path();
private final RectF box = new RectF();
private int dragging = 0; // 0 = ninguno, 1 = p1, 2 = p2
private final float hitRadius;
private final float handleRadius;

 GraphView(Context c) {
     super(c);
     hitRadius = Ui.dp(c, 28);
     handleRadius = Ui.dp(c, 8);

     gridPaint.setColor(0xFF252B36);
     gridPaint.setStrokeWidth(Ui.dp(c, 1));
     gridPaint.setStyle(Paint.Style.STROKE);

     axisPaint.setColor(0xFF3E4756);
     axisPaint.setStrokeWidth(Ui.dp(c, 1.5f));
     axisPaint.setStyle(Paint.Style.STROKE);

     guidePaint.setColor(0xFF6B7C93);
     guidePaint.setStrokeWidth(Ui.dp(c, 1.5f));
     guidePaint.setStyle(Paint.Style.STROKE);

     curvePaint.setColor(Color.WHITE);
     curvePaint.setStrokeWidth(Ui.dp(c, 2.8f));
     curvePaint.setStyle(Paint.Style.STROKE);
     curvePaint.setStrokeCap(Paint.Cap.ROUND);

     handleFill.setColor(Color.WHITE);
     handleFill.setStyle(Paint.Style.FILL);

     handleStroke.setColor(0xFF00E676);
     handleStroke.setStrokeWidth(Ui.dp(c, 2f));
     handleStroke.setStyle(Paint.Style.STROKE);

     playheadPaint.setColor(0xFFFF3B30);
     playheadPaint.setStrokeWidth(Ui.dp(c, 2f));
     playheadPaint.setStyle(Paint.Style.STROKE);

     dotPaint.setColor(0xFFFF3B30);
     dotPaint.setStyle(Paint.Style.FILL);

     setBackgroundColor(0xFF0E1116);
 }

 private void updateBox() {
     float px = Ui.dp(getContext(), 22);
     float py = Ui.dp(getContext(), 26);
     box.set(px, py, Math.max(px + 10, getWidth() - px), Math.max(py + 10, getHeight() - py));
 }

 private float toScreenX(float x) {
     return box.left + x * box.width();
 }

 private float toScreenY(float y) {
     return box.bottom - y * box.height();
 }

 @Override
 protected void onDraw(Canvas c) {
     super.onDraw(c);
     updateBox();

     // Cuadrícula 4x4
     for (int i = 0; i <= 4; i++) {
         float f = i / 4f;
         float gx = toScreenX(f);
         float gy = toScreenY(f);
         c.drawLine(gx, box.top, gx, box.bottom, (i == 0 || i == 4) ? axisPaint : gridPaint);
         c.drawLine(box.left, gy, box.right, gy, (i == 0 || i == 4) ? axisPaint : gridPaint);
     }

     // Diagonal lineal de referencia
     Paint diag = new Paint(gridPaint);
     diag.setColor(0xFF333B4A);
     c.drawLine(toScreenX(0), toScreenY(0), toScreenX(1), toScreenY(1), diag);

     // Guías desde extremos a puntos de control
     float sx0 = toScreenX(0), sy0 = toScreenY(0);
     float sx1 = toScreenX(x1), sy1 = toScreenY(y1);
     float sx2 = toScreenX(x2), sy2 = toScreenY(y2);
     float sx3 = toScreenX(1), sy3 = toScreenY(1);
     c.drawLine(sx0, sy0, sx1, sy1, guidePaint);
     c.drawLine(sx3, sy3, sx2, sy2, guidePaint);

     // Curva Bézier cúbica blanca
     curvePath.reset();
     curvePath.moveTo(sx0, sy0);
     curvePath.cubicTo(sx1, sy1, sx2, sy2, sx3, sy3);
     c.drawPath(curvePath, curvePaint);

     // Extremos fijos
     c.drawCircle(sx0, sy0, Ui.dp(getContext(), 4), handleFill);
     c.drawCircle(sx3, sy3, Ui.dp(getContext(), 4), handleFill);

     // Línea vertical roja de reproducción (playhead)
     if (playhead >= 0f && playhead <= 1f) {
         float px = toScreenX(playhead);
         c.drawLine(px, box.top - Ui.dp(getContext(), 6), px, box.bottom + Ui.dp(getContext(), 6), playheadPaint);
         float py = toScreenY(evaluate(playhead));
         c.drawCircle(px, py, Ui.dp(getContext(), 5), dotPaint);
     }

     // Puntos de control arrastrables
     c.drawCircle(sx1, sy1, handleRadius, handleFill);
     c.drawCircle(sx1, sy1, handleRadius, handleStroke);
     c.drawCircle(sx2, sy2, handleRadius, handleFill);
     c.drawCircle(sx2, sy2, handleRadius, handleStroke);
 }

 @Override
 public boolean onTouchEvent(MotionEvent e) {
     updateBox();
     float tx = e.getX(), ty = e.getY();
     switch (e.getActionMasked()) {
         case MotionEvent.ACTION_DOWN:
             if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
             float d1 = (float) Math.hypot(tx - toScreenX(x1), ty - toScreenY(y1));
             float d2 = (float) Math.hypot(tx - toScreenX(x2), ty - toScreenY(y2));
             if (d1 <= hitRadius || d2 <= hitRadius) {
                 dragging = (d1 <= d2) ? 1 : 2;
             } else {
                 dragging = (d1 <= d2) ? 1 : 2;
             }
             updateControlPoint(tx, ty);
             return true;
         case MotionEvent.ACTION_MOVE:
             if (dragging != 0) {
                 updateControlPoint(tx, ty);
             }
             return true;
         case MotionEvent.ACTION_UP:
         case MotionEvent.ACTION_CANCEL:
             dragging = 0;
             if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
             return true;
         default:
             return super.onTouchEvent(e);
     }
 }

 private void updateControlPoint(float tx, float ty) {
     if (box.width() <= 0 || box.height() <= 0) return;
     float nx = clamp((tx - box.left) / box.width(), 0f, 1f);
     float ny = clamp((box.bottom - ty) / box.height(), -0.5f, 1.5f);
     if (dragging == 1) {
         x1 = nx;
         y1 = ny;
     } else if (dragging == 2) {
         x2 = nx;
         y2 = ny;
     }
     activePreset = findMatchingPreset(x1, y1, x2, y2);
     currentName = (activePreset >= 0) ? PRESET_NAMES[activePreset] : String.format(
             Locale.US, "Personalizada (%.2f, %.2f, %.2f, %.2f)", x1, y1, x2, y2);
     updatePresetHighlight();
     invalidate();
     if (listener != null) {
         listener.onCurveChanged(currentName, x1, y1, x2, y2);
     }
 }


}

private final class PresetButton extends View {
private final String label;
private final float[] pts;
private boolean selected;
private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint curve = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Path path = new Path();

 PresetButton(Context c, String label, float[] pts) {
     super(c);
     this.label = label;
     this.pts = pts;
     bg.setStyle(Paint.Style.FILL);
     border.setStyle(Paint.Style.STROKE);
     border.setStrokeWidth(Ui.dp(c, 1.5f));
     curve.setStyle(Paint.Style.STROKE);
     curve.setStrokeWidth(Ui.dp(c, 2f));
     curve.setStrokeCap(Paint.Cap.ROUND);
     text.setTextSize(Ui.dp(c, 9.5f));
     text.setTextAlign(Paint.Align.CENTER);
 }

 void setSelectedState(boolean s) {
     this.selected = s;
     invalidate();
 }

 @Override
 protected void onDraw(Canvas c) {
     super.onDraw(c);
     float w = getWidth(), h = getHeight();
     float rad = Ui.dp(getContext(), 6);
     bg.setColor(selected ? 0xFF1F3A2C : 0xFF1C212A);
     border.setColor(selected ? 0xFF00E676 : 0xFF343C4A);
     curve.setColor(selected ? 0xFF00E676 : Color.WHITE);
     text.setColor(selected ? 0xFF00E676 : 0xFFD0D7E2);

     RectF r = new RectF(1, 1, w - 1, h - 1);
     c.drawRoundRect(r, rad, rad, bg);
     c.drawRoundRect(r, rad, rad, border);

     float gx0 = w * 0.2f, gx1 = w * 0.8f;
     float gy0 = h * 0.62f, gy1 = h * 0.16f;
     float gw = gx1 - gx0, gh = gy0 - gy1;
     path.reset();
     path.moveTo(gx0, gy0);
     path.cubicTo(
             gx0 + pts[0] * gw, gy0 - pts[1] * gh,
             gx0 + pts[2] * gw, gy0 - pts[3] * gh,
             gx1, gy1);
     c.drawPath(path, curve);

     c.drawText(label, w * 0.5f, h - Ui.dp(getContext(), 6), text);
 }


}
}
