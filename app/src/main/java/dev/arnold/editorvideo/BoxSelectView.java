package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/*

Muestra un cuadro del video con una mira circular blanca arrastrable estilo Tracket Motion.

Permite ajustar la posición tocando o arrastrando, y el tamaño desde TrackActivity.
 */
final class BoxSelectView extends View {
private Bitmap bmp;
private final RectF dst = new RectF();

// Posición normalizada 0..1 del centro de la mira y tamaño relativo (fracción del lado menor)
private float normCx = 0.5f;
private float normCy = 0.5f;
private float normSize = 0.28f; // 0.08 .. 0.75
private boolean hasSelection = true;

private final Paint imgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint centerDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
 areaPaint.setStrokeWidth(Ui.dp(c, 1.2f));
 areaPaint.setColor(0x6600E676);

 setBackgroundColor(Color.BLACK);


}

void setBitmap(Bitmap b) {
bmp = b;
normCx = 0.5f;
normCy = 0.5f;
hasSelection = (b != null);
invalidate();
}

void setBoxSizeNorm(float size) {
this.normSize = Math.max(0.08f, Math.min(0.75f, size));
invalidate();
}

float getBoxSizeNorm() {
return normSize;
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

 // Área cuadrada sutil de referencia para el tracker
 c.drawRect(cx - radius, cy - radius, cx + radius, cy + radius, areaPaint);

 // Halo sutil alrededor de la mira
 c.drawCircle(cx, cy, radius, haloPaint);

 // Círculo blanco principal
 c.drawCircle(cx, cy, radius, ringPaint);

 // Punto central
 c.drawCircle(cx, cy, Ui.dp(getContext(), 3.5f), centerDotPaint);

 // 4 flechas direccionales saliendo del círculo
 float gap = Ui.dp(getContext(), 4);
 float len = Ui.dp(getContext(), 9);
 float halfW = Ui.dp(getContext(), 4.5f);

 // Arriba
 drawArrow(c, cx, cy - radius - gap, 0, -1, len, halfW);
 // Abajo
 drawArrow(c, cx, cy + radius + gap, 0, 1, len, halfW);
 // Izquierda
 drawArrow(c, cx - radius - gap, cy, -1, 0, len, halfW);
 // Derecha
 drawArrow(c, cx + radius + gap, cy, 1, 0, len, halfW);


}

private void drawArrow(Canvas c, float bx, float by, float dx, float dy, float len, float halfW) {
float px = -dy;
float py = dx;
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
float x = Math.max(dst.left, Math.min(dst.right, e.getX()));
float y = Math.max(dst.top, Math.min(dst.bottom, e.getY()));
switch (e.getActionMasked()) {
case MotionEvent.ACTION_DOWN:
if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
normCx = (x - dst.left) / dst.width();
normCy = (y - dst.top) / dst.height();
hasSelection = true;
break;
case MotionEvent.ACTION_MOVE:
normCx = (x - dst.left) / dst.width();
normCy = (y - dst.top) / dst.height();
hasSelection = true;
break;
case MotionEvent.ACTION_UP:
case MotionEvent.ACTION_CANCEL:
normCx = (x - dst.left) / dst.width();
normCy = (y - dst.top) / dst.height();
if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
break;
default:
break;
}
invalidate();
return true;
}

/* Rectángulo normalizado 0..1 respetando el área real del video (dst). */
RectF getNormRect() {
if (!hasSelection || bmp == null || dst.width() <= 0 || dst.height() <= 0) return null;
float minSide = Math.min(dst.width(), dst.height());
float halfW = (normSize * minSide * 0.5f) / dst.width();
float halfH = (normSize * minSide * 0.5f) / dst.height();
float l = Math.max(0f, Math.min(1f, normCx - halfW));
float t = Math.max(0f, Math.min(1f, normCy - halfH));
float r = Math.max(0f, Math.min(1f, normCx + halfW));
float b = Math.max(0f, Math.min(1f, normCy + halfH));
if (r - l < 0.02f || b - t < 0.02f) return null;
return new RectF(l, t, r, b);
}
}
