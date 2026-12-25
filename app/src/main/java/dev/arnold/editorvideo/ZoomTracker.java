package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import androidx.media3.effect.MatrixTransformation;
import java.util.ArrayList;
import java.util.Arrays;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Tracker;
import org.opencv.video.TrackerMIL;

/* Seguimiento de un sujeto + trayectoria 2D + zoom/paneo suavizado con curva Bézier cúbica. */
final class ZoomTracker {
long[] pts;
// Trayectoria suavizada para cámara (0..1)
float[] cx, cy;
// Trayectoria cruda rastreada del sujeto (0..1)
float[] rawCx, rawCy;
// Tamaño normalizado del recuadro rastreado
float[] boxW, boxH;

float zoom;
int lostFrames;
long durationUs;

// Puntos de control de la curva Bézier cúbica
float cX1 = 0.42f, cY1 = 0.00f, cX2 = 0.58f, cY2 = 1.00f;

static ZoomTracker analyze(Context c, VideoInfo v, RectF box, float zoom, int smooth, FrameReader.Progress pr) throws Exception {
    return analyze(c, v, box, zoom, smooth, 0.42f, 0.00f, 0.58f, 1.00f, pr);
}

static ZoomTracker analyze(Context c, VideoInfo v, RectF box, float zoom, int smooth,
                           float x1, float y1, float x2, float y2,
                           FrameReader.Progress pr) throws Exception {
    return analyze(c, v, box, 1.0f, zoom, smooth, x1, y1, x2, y2, pr);
}

static ZoomTracker analyze(Context c, VideoInfo v, RectF rawBox, float areaMarginFactor, float zoom, int smooth,
                           float x1, float y1, float x2, float y2,
                           FrameReader.Progress pr) throws Exception {
    final RectF box = (areaMarginFactor > 1.01f) ? BoxSelectView.expandRectClamped(rawBox, areaMarginFactor) : rawBox;
    final ArrayList<Long> P = new ArrayList<>();
    final ArrayList<float[]> C = new ArrayList<>();
    final ArrayList<float[]> S = new ArrayList<>();
    final Tracker[] tr = {null};
    final float[] last = {box.centerX(), box.centerY()};
    final float[] lastSize = {box.width(), box.height()};
    final int[] lost = {0};

    FrameReader.read(c, v.uri, v.rotation, 400, (g, pts, i) -> {
        Mat bgr = new Mat();
        Imgproc.cvtColor(g, bgr, Imgproc.COLOR_GRAY2BGR);
        int W = g.cols(), H = g.rows();
        if (tr[0] == null) {
            int x = (int) (box.left * W), y = (int) (box.top * H);
            int w = Math.max(8, (int) (box.width() * W)), h = Math.max(8, (int) (box.height() * H));
            x = Math.max(0, Math.min(W - w, x));
            y = Math.max(0, Math.min(H - h, y));
            w = Math.min(w, W - x);
            h = Math.min(h, H - y);
            tr[0] = TrackerMIL.create();
            tr[0].init(bgr, new Rect(x, y, w, h));
        } else {
            Rect r = new Rect();
            boolean ok = false;
            try { ok = tr[0].update(bgr, r); } catch (Exception ignored) {}
            if (ok && r.width > 0 && r.height > 0) {
                last[0] = (r.x + r.width / 2f) / W;
                last[1] = (r.y + r.height / 2f) / H;
                lastSize[0] = (float) r.width / W;
                lastSize[1] = (float) r.height / H;
            } else {
                lost[0]++;
            }
        }
        P.add(pts);
        C.add(new float[]{last[0], last[1]});
        S.add(new float[]{lastSize[0], lastSize[1]});
        bgr.release();
        return true;
    }, pr);

    int n = P.size();
    if (n < 2) throw new Exception("El video es demasiado corto");
    double[] X = new double[n], Y = new double[n];
    for (int i = 0; i < n; i++) {
        X[i] = C.get(i)[0];
        Y[i] = C.get(i)[1];
    }
    double[] SX = Stabilizer.smooth(X, smooth);
    double[] SY = Stabilizer.smooth(Y, smooth);

    ZoomTracker z = new ZoomTracker();
    z.zoom = zoom;
    z.lostFrames = lost[0];
    z.pts = new long[n];
    z.cx = new float[n];
    z.cy = new float[n];
    z.rawCx = new float[n];
    z.rawCy = new float[n];
    z.boxW = new float[n];
    z.boxH = new float[n];
    z.setEasing(x1, y1, x2, y2);

    long p0 = P.get(0);
    for (int i = 0; i < n; i++) {
        z.pts[i] = P.get(i) - p0;
        z.rawCx[i] = C.get(i)[0];
        z.rawCy[i] = C.get(i)[1];
        z.boxW[i] = S.get(i)[0];
        z.boxH[i] = S.get(i)[1];
    }
    z.durationUs = z.pts[n - 1];

    z.recomputeCameraPath(SX, SY);
    return z;
}

void setEasing(float x1, float y1, float x2, float y2) {
    this.cX1 = x1;
    this.cY1 = y1;
    this.cX2 = x2;
    this.cY2 = y2;
}

/** Recalcula la curva de cámara si el usuario cambia la curva de suavizado sin re-analizar. */
void updateEasing(float x1, float y1, float x2, float y2, int smooth) {
    setEasing(x1, y1, x2, y2);
    if (rawCx == null || rawCx.length < 2) return;
    int n = rawCx.length;
    double[] X = new double[n], Y = new double[n];
    for (int i = 0; i < n; i++) {
        X[i] = rawCx[i];
        Y[i] = rawCy[i];
    }
    recomputeCameraPath(Stabilizer.smooth(X, smooth), Stabilizer.smooth(Y, smooth));
}

private void recomputeCameraPath(double[] SX, double[] SY) {
    int n = SX.length;
    int K = 8;
    int k0 = 0;
    while (k0 < n - 1) {
        int k1 = Math.min(n - 1, k0 + K);
        for (int i = k0; i <= k1; i++) {
            float u = (k1 == k0) ? 0f : (float) (i - k0) / (k1 - k0);
            float e = EasingCurveView.evalCubicBezier(u, cX1, cY1, cX2, cY2);
            cx[i] = (float) (SX[k0] + (SX[k1] - SX[k0]) * e);
            cy[i] = (float) (SY[k0] + (SY[k1] - SY[k0]) * e);
        }
        k0 = k1;
    }
    if (n == 1) {
        cx[0] = (float) SX[0];
        cy[0] = (float) SY[0];
    }
}

int nearest(long t) {
    int i = Arrays.binarySearch(pts, t);
    if (i >= 0) return i;
    int ins = -i - 1;
    if (ins <= 0) return 0;
    if (ins >= pts.length) return pts.length - 1;
    return (t - pts[ins - 1] <= pts[ins] - t) ? ins - 1 : ins;
}

/** Posición interpolada del sujeto (coordenadas normalizadas 0..1) en tiempo t (µs relativos). */
float[] getSubjectPos(long t) {
    if (pts == null || pts.length == 0) return new float[]{0.5f, 0.5f};
    if (t <= pts[0]) return new float[]{rawCx[0], rawCy[0]};
    int last = pts.length - 1;
    if (t >= pts[last]) return new float[]{rawCx[last], rawCy[last]};
    int i = Arrays.binarySearch(pts, t);
    if (i >= 0) return new float[]{rawCx[i], rawCy[i]};
    int i1 = -i - 1;
    int i0 = i1 - 1;
    long dt = pts[i1] - pts[i0];
    float f = (dt > 0) ? (float) (t - pts[i0]) / dt : 0f;
    return new float[]{
        rawCx[i0] + (rawCx[i1] - rawCx[i0]) * f,
        rawCy[i0] + (rawCy[i1] - rawCy[i0]) * f
    };
}

/** Factor de zoom en el instante t (µs) con entrada y salida suave según la curva Bézier. */
float zoomAt(long t) {
    if (zoom <= 1f || durationUs <= 0) return Math.max(1f, zoom);
    long ramp = Math.min(600_000L, durationUs / 4); // hasta 0.6 s
    if (ramp <= 0) return zoom;
    if (t < ramp) {
        float u = Math.max(0f, Math.min(1f, (float) t / ramp));
        float e = EasingCurveView.evalCubicBezier(u, cX1, cY1, cX2, cY2);
        return 1f + (zoom - 1f) * Math.max(0f, Math.min(1f, e));
    }
    if (t > durationUs - ramp) {
        float u = Math.max(0f, Math.min(1f, (float) (durationUs - t) / ramp));
        float e = EasingCurveView.evalCubicBezier(u, cX1, cY1, cX2, cY2);
        return 1f + (zoom - 1f) * Math.max(0f, Math.min(1f, e));
    }
    return zoom;
}

/** Transformación normalizada (espacio NDC -1..1) usada por effect() en el instante t. */
float[] cameraTransformAt(long presentationTimeUs) {
    int i = nearest(presentationTimeUs);
    float s = zoomAt(presentationTimeUs);
    float lim = Math.max(0f, 1f - 1f / s);
    float x = Stabilizer.clamp(2f * cx[i] - 1f, lim);
    float y = Stabilizer.clamp(1f - 2f * cy[i], lim);
    return new float[]{s, x, y};
}

/** Convierte una coordenada normalizada (0..1) al espacio normalizado (0..1) tras aplicar el zoom/paneo. */
float[] projectToZoomedNorm(float nx, float ny, long presentationTimeUs) {
    float[] tr = cameraTransformAt(presentationTimeUs);
    float s = tr[0], tx = tr[1], ty = tr[2];
    // NDC original
    float ox = 2f * nx - 1f;
    float oy = 1f - 2f * ny;
    // Tras translate(-tx, -ty) y postScale(s, s)
    float zx = (ox - tx) * s;
    float zy = (oy - ty) * s;
    return new float[]{(zx + 1f) * 0.5f, (1f - zy) * 0.5f};
}

MatrixTransformation effect() {
    return new MatrixTransformation() {
        @Override
        public Matrix getMatrix(long presentationTimeUs) {
            float[] tr = cameraTransformAt(presentationTimeUs);
            float s = tr[0], x = tr[1], y = tr[2];
            Matrix m = new Matrix();
            m.setTranslate(-x, -y);
            m.postScale(s, s);
            return m;
        }
    };
}



    MatrixTransformation effectWithStabilizer(Stabilizer stab, int W, int H) {
        if (stab == null) return effect();
        return Stabilizer.combinedEffect(stab, this, W, H);
    }
}
