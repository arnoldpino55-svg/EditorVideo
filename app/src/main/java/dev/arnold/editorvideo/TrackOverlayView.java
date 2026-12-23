package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/*

Capa transparente superpuesta sobre el PlayerView para mostrar en tiempo real

la mira sobre el sujeto y la línea verde neón de trayectoria.
 */
final class TrackOverlayView extends View {
private ZoomTracker tracker;
private long currentTimeUs = 0;
private int videoW = 0, videoH = 0;

private final RectF dst = new RectF();
private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint trailGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Path trailPath = new Path();

TrackOverlayView(Context c) {
super(c);
trailGlowPaint.setStyle(Paint.Style.STROKE);
trailGlowPaint.setStrokeWidth(Ui.dp(c, 7));
trailGlowPaint.setColor(0x4439FF14);
trailGlowPaint.setStrokeCap(Paint.Cap.ROUND);
trailGlowPaint.setStrokeJoin(Paint.Join.ROUND);

 trailPaint.setStyle(Paint.Style.STROKE);
 trailPaint.setStrokeWidth(Ui.dp(c, 2.8f));
 trailPaint.setColor(0xFF39FF14);
 trailPaint.setStrokeCap(Paint.Cap.ROUND);
 trailPaint.setStrokeJoin(Paint.Join.ROUND);

 haloPaint.setStyle(Paint.Style.STROKE);
 haloPaint.setStrokeWidth(Ui.dp(c, 6));
 haloPaint.setColor(0x40FFFFFF);

 ringPaint.setStyle(Paint.Style.STROKE);
 ringPaint.setStrokeWidth(Ui.dp(c, 2f));
 ringPaint.setColor(Color.WHITE);

 dotPaint.setStyle(Paint.Style.FILL);
 dotPaint.setColor(0xFF39FF14);


}

void setData(ZoomTracker t, int vW, int vH) {
this.tracker = t;
this.videoW = vW;
this.videoH = vH;
invalidate();
}

void setTimeUs(long timeUs) {
this.currentTimeUs = timeUs;
invalidate();
}

void clear() {
this.tracker = null;
invalidate();
}

private void computeDst() {
float vw = getWidth(), vh = getHeight();
if (videoW <= 0 || videoH <= 0 || vw <= 0 || vh <= 0) {
dst.set(0, 0, vw, vh);
return;
}
float s = Math.min(vw / videoW, vh / videoH);
float w = videoW * s, h = videoH * s;
dst.set((vw - w) / 2f, (vh - h) / 2f, (vw + w) / 2f, (vh + h) / 2f);
}

@Override
protected void onDraw(Canvas c) {
super.onDraw(c);
if (tracker == null || tracker.pts == null || tracker.pts.length == 0) return;
computeDst();
if (dst.width() <= 0 || dst.height() <= 0) return;

 int endIdx = tracker.nearest(currentTimeUs);
 if (endIdx < 0) endIdx = 0;
 if (endIdx >= tracker.pts.length) endIdx = tracker.pts.length - 1;

 // Línea verde neón de trayectoria recorrida hasta el instante actual
 trailPath.reset();
 boolean started = false;
 int step = Math.max(1, endIdx / 180); // optimiza dibujo para videos largos
 for (int i = 0; i <= endIdx; i += step) {
     float sx = dst.left + tracker.rawCx[i] * dst.width();
     float sy = dst.top + tracker.rawCy[i] * dst.height();
     if (!started) {
         trailPath.moveTo(sx, sy);
         started = true;
     } else {
         trailPath.lineTo(sx, sy);
     }
 }
 float[] cur = tracker.getSubjectPos(currentTimeUs);
 float curX = dst.left + cur[0] * dst.width();
 float curY = dst.top + cur[1] * dst.height();
 if (started) {
     trailPath.lineTo(curX, curY);
     c.drawPath(trailPath, trailGlowPaint);
     c.drawPath(trailPath, trailPaint);
 }

 // Mira circular siguiendo al sujeto
 float bw = (tracker.boxW != null && tracker.boxW.length > endIdx) ? tracker.boxW[endIdx] : 0.12f;
 float r = Math.max(Ui.dp(getContext(), 12), Math.min(dst.width(), dst.height()) * bw * 0.5f);
 c.drawCircle(curX, curY, r, haloPaint);
 c.drawCircle(curX, curY, r, ringPaint);
 c.drawCircle(curX, curY, Ui.dp(getContext(), 3.5f), dotPaint);


}
}
