package dev.arnold.editorvideo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BitmapOverlay;

/*

Overlay de Media3 1.4.1 que dibuja la trayectoria verde neón y la mira

en el video exportado, transformando cada punto con la misma matriz de zoom/paneo.
 */
final class TrackOverlayEffect extends BitmapOverlay {
private final ZoomTracker tracker;
private final Paint trailGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
private final Path path = new Path();
private Bitmap bmp;
private int frameW, frameH;

TrackOverlayEffect(ZoomTracker tracker) {
this.tracker = tracker;

 trailGlowPaint.setStyle(Paint.Style.STROKE);
 trailGlowPaint.setColor(0x5539FF14);
 trailGlowPaint.setStrokeCap(Paint.Cap.ROUND);
 trailGlowPaint.setStrokeJoin(Paint.Join.ROUND);

 trailPaint.setStyle(Paint.Style.STROKE);
 trailPaint.setColor(0xFF39FF14);
 trailPaint.setStrokeCap(Paint.Cap.ROUND);
 trailPaint.setStrokeJoin(Paint.Join.ROUND);

 ringPaint.setStyle(Paint.Style.STROKE);
 ringPaint.setColor(Color.WHITE);

 dotPaint.setStyle(Paint.Style.FILL);
 dotPaint.setColor(0xFF39FF14);


}

@Override
public void configure(Size videoSize) {
super.configure(videoSize);
frameW = videoSize.getWidth();
frameH = videoSize.getHeight();
}

@Override
public Bitmap getBitmap(long presentationTimeUs) throws VideoFrameProcessingException {
if (frameW <= 0 || frameH <= 0) { frameW = 2; frameH = 2; }
if (bmp == null || bmp.getWidth() != frameW || bmp.getHeight() != frameH) {
    bmp = Bitmap.createBitmap(frameW, frameH, Bitmap.Config.ARGB_8888);
}
Canvas canvas = new Canvas(bmp);
canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
if (tracker == null || tracker.pts == null || tracker.pts.length == 0) return bmp;
int w = canvas.getWidth();
int h = canvas.getHeight();
if (w <= 0 || h <= 0) return bmp;

 float baseStroke = Math.max(3f, Math.min(w, h) * 0.005f);
 trailGlowPaint.setStrokeWidth(baseStroke * 2.6f);
 trailPaint.setStrokeWidth(baseStroke);
 ringPaint.setStrokeWidth(Math.max(2f, baseStroke * 0.7f));

 int endIdx = tracker.nearest(presentationTimeUs);
 path.reset();
 boolean started = false;
 int step = Math.max(1, endIdx / 180);
 for (int i = 0; i <= endIdx; i += step) {
     float[] zp = tracker.projectToZoomedNorm(tracker.rawCx[i], tracker.rawCy[i], presentationTimeUs);
     float sx = zp[0] * w;
     float sy = zp[1] * h;
     if (!started) {
         path.moveTo(sx, sy);
         started = true;
     } else {
         path.lineTo(sx, sy);
     }
 }
 float[] cur = tracker.getSubjectPos(presentationTimeUs);
 float[] zCur = tracker.projectToZoomedNorm(cur[0], cur[1], presentationTimeUs);
 float cx = zCur[0] * w;
 float cy = zCur[1] * h;
 if (started) {
     path.lineTo(cx, cy);
     canvas.drawPath(path, trailGlowPaint);
     canvas.drawPath(path, trailPaint);
 }

 float r = Math.max(16f, Math.min(w, h) * 0.045f);
 canvas.drawCircle(cx, cy, r, ringPaint);
 canvas.drawCircle(cx, cy, Math.max(4f, baseStroke * 1.1f), dotPaint);


return bmp;
}
@Override
public void release() throws VideoFrameProcessingException {
if (bmp != null) { bmp.recycle(); bmp = null; }
super.release();
}
}
