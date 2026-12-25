package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import androidx.media3.effect.MatrixTransformation;
import java.util.ArrayList;
import java.util.Arrays;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfFloat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Tracker;
import org.opencv.video.TrackerMIL;
import org.opencv.video.Video;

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

/**
 * Rectángulo seguro para TrackerMIL.init().
 * Devuelve {x, y, w, h} con tamaño mínimo, máximo 65% del cuadro y margen respecto a los 4 bordes,
 * para que generatePosSamples nunca quede vacío.
 */
static int[] sanitizeMilInitRect(int x, int y, int w, int h, int imgW, int imgH) {
    imgW = Math.max(1, imgW);
    imgH = Math.max(1, imgH);
    int margin = Math.max(8, Math.round(Math.min(imgW, imgH) * 0.04f));
    int capMargin = Math.max(0, Math.min((imgW - 2) / 4, (imgH - 2) / 4));
    if (margin > capMargin) margin = capMargin;

    int availW = Math.max(1, imgW - 2 * margin);
    int availH = Math.max(1, imgH - 2 * margin);
    int maxW = Math.min(availW, Math.max(1, Math.round(imgW * 0.65f)));
    int maxH = Math.min(availH, Math.max(1, Math.round(imgH * 0.65f)));
    int minW = Math.min(16, maxW);
    int minH = Math.min(16, maxH);

    int safeW = Math.max(1, w);
    int safeH = Math.max(1, h);
    int cx = x + safeW / 2;
    int cy = y + safeH / 2;

    int nw = Math.max(minW, Math.min(maxW, safeW));
    int nh = Math.max(minH, Math.min(maxH, safeH));

    int nx = cx - nw / 2;
    int ny = cy - nh / 2;
    int maxX = imgW - margin - nw;
    int maxY = imgH - margin - nh;
    if (maxX < margin) nx = Math.max(0, (imgW - nw) / 2);
    else nx = Math.max(margin, Math.min(maxX, nx));
    if (maxY < margin) ny = Math.max(0, (imgH - nh) / 2);
    else ny = Math.max(margin, Math.min(maxY, ny));

    if (nx < 0) nx = 0;
    if (ny < 0) ny = 0;
    if (nx + nw > imgW) nw = Math.max(1, imgW - nx);
    if (ny + nh > imgH) nh = Math.max(1, imgH - ny);
    nw = Math.max(1, Math.min(nw, imgW - nx));
    nh = Math.max(1, Math.min(nh, imgH - ny));
    return new int[]{nx, ny, nw, nh};
}

/** ROI de búsqueda alrededor del centro, expandida por areaMarginFactor y recortada al cuadro. */
static int[] searchRoi(float cxNorm, float cyNorm, float boxWNorm, float boxHNorm,
                       float factor, int imgW, int imgH) {
    float f = Math.max(1f, factor);
    float hw = Math.max(0.03f, boxWNorm) * f * 0.5f;
    float hh = Math.max(0.03f, boxHNorm) * f * 0.5f;
    int x0 = (int) Math.floor((cxNorm - hw) * imgW);
    int y0 = (int) Math.floor((cyNorm - hh) * imgH);
    int x1 = (int) Math.ceil((cxNorm + hw) * imgW);
    int y1 = (int) Math.ceil((cyNorm + hh) * imgH);
    x0 = Math.max(0, Math.min(imgW - 1, x0));
    y0 = Math.max(0, Math.min(imgH - 1, y0));
    x1 = Math.max(x0 + 1, Math.min(imgW, x1));
    y1 = Math.max(y0 + 1, Math.min(imgH, y1));
    return new int[]{x0, y0, x1 - x0, y1 - y0};
}

static ZoomTracker analyze(Context c, VideoInfo v, RectF rawBox, float areaMarginFactor, float zoom, int smooth,
                           float x1, float y1, float x2, float y2,
                           FrameReader.Progress pr) throws Exception {
    // El recuadro del usuario (rawBox) es el objetivo. areaMarginFactor solo amplía la zona de búsqueda.
    final RectF target = (rawBox != null) ? rawBox : new RectF(0.35f, 0.35f, 0.65f, 0.65f);
    final float marginFactor = Math.max(1f, areaMarginFactor);
    final ArrayList<Long> P = new ArrayList<>();
    final ArrayList<float[]> C = new ArrayList<>();
    final ArrayList<float[]> S = new ArrayList<>();
    final Tracker[] tr = {null};
    final boolean[] milOk = {false};
    final boolean[] useFallback = {false};
    final float[] last = {target.centerX(), target.centerY()};
    final float[] lastSize = {Math.max(0.04f, target.width()), Math.max(0.04f, target.height())};
    final int[] lost = {0};
    final int[] consecutiveLost = {0};
    final Mat[] prevGray = {null};
    final Mat[] templ = {null};

    FrameReader.read(c, v.uri, v.rotation, 400, (g, pts, i) -> {
        if (g == null || g.empty()) return true;
        Mat bgr = new Mat();
        Imgproc.cvtColor(g, bgr, Imgproc.COLOR_GRAY2BGR);
        int W = g.cols(), H = g.rows();
        if (P.isEmpty()) {
            int x = Math.round(target.left * W);
            int y = Math.round(target.top * H);
            int w = Math.max(1, Math.round(target.width() * W));
            int h = Math.max(1, Math.round(target.height() * H));
            int[] safe = sanitizeMilInitRect(x, y, w, h, W, H);
            if (safe[2] > 0 && safe[3] > 0) {
                try {
                    tr[0] = TrackerMIL.create();
                    tr[0].init(bgr, new Rect(safe[0], safe[1], safe[2], safe[3]));
                    milOk[0] = true;
                } catch (Throwable t) {
                    milOk[0] = false;
                    useFallback[0] = true;
                    tr[0] = null;
                }
            } else {
                useFallback[0] = true;
            }
            templ[0] = cropGray(g, target.left, target.top, target.right, target.bottom);
            last[0] = target.centerX();
            last[1] = target.centerY();
            lastSize[0] = Math.max(0.04f, target.width());
            lastSize[1] = Math.max(0.04f, target.height());
        } else {
            boolean updated = false;
            if (milOk[0] && tr[0] != null && !useFallback[0]) {
                Rect r = new Rect();
                boolean ok = false;
                try { ok = tr[0].update(bgr, r); } catch (Throwable ignored) { ok = false; }
                if (ok && r.width > 0 && r.height > 0
                        && r.x + r.width <= W + 2 && r.y + r.height <= H + 2) {
                    last[0] = clamp01((r.x + r.width / 2f) / W);
                    last[1] = clamp01((r.y + r.height / 2f) / H);
                    lastSize[0] = Math.max(0.02f, (float) r.width / W);
                    lastSize[1] = Math.max(0.02f, (float) r.height / H);
                    consecutiveLost[0] = 0;
                    updated = true;
                } else {
                    consecutiveLost[0]++;
                    if (consecutiveLost[0] >= 2) useFallback[0] = true;
                }
            }
            if (!updated) {
                boolean fb = fallbackTrack(prevGray[0], g, templ, last, lastSize, marginFactor);
                if (!fb) lost[0]++;
                else consecutiveLost[0] = 0;
                if (!fb) lost[0] += 0; // hold last position
            }
        }
        if (prevGray[0] != null) prevGray[0].release();
        prevGray[0] = g.clone();
        P.add(pts);
        C.add(new float[]{last[0], last[1]});
        S.add(new float[]{lastSize[0], lastSize[1]});
        bgr.release();
        return true;
    }, pr);

    if (prevGray[0] != null) prevGray[0].release();
    if (templ[0] != null) templ[0].release();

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

private static float clamp01(float v) {
    if (Float.isNaN(v) || Float.isInfinite(v)) return 0.5f;
    return Math.max(0f, Math.min(1f, v));
}

private static Mat cropGray(Mat g, float l, float top, float r, float b) {
    try {
        int W = g.cols(), H = g.rows();
        int x0 = Math.max(0, Math.min(W - 2, Math.round(l * W)));
        int y0 = Math.max(0, Math.min(H - 2, Math.round(top * H)));
        int x1 = Math.max(x0 + 2, Math.min(W, Math.round(r * W)));
        int y1 = Math.max(y0 + 2, Math.min(H, Math.round(b * H)));
        // Limitar plantilla para que quepa dentro de una búsqueda razonable
        int maxTw = Math.max(8, Math.round(W * 0.55f));
        int maxTh = Math.max(8, Math.round(H * 0.55f));
        if (x1 - x0 > maxTw) {
            int mid = (x0 + x1) / 2;
            x0 = Math.max(0, mid - maxTw / 2);
            x1 = Math.min(W, x0 + maxTw);
        }
        if (y1 - y0 > maxTh) {
            int mid = (y0 + y1) / 2;
            y0 = Math.max(0, mid - maxTh / 2);
            y1 = Math.min(H, y0 + maxTh);
        }
        if (x1 - x0 < 4 || y1 - y0 < 4) return null;
        return g.submat(y0, y1, x0, x1).clone();
    } catch (Throwable t) {
        return null;
    }
}

/** Flujo óptico + matchTemplate dentro del ROI expandido. Nunca lanza. Si falla, conserva la última posición. */
private static boolean fallbackTrack(Mat prev, Mat cur, Mat[] templ, float[] last, float[] lastSize, float marginFactor) {
    if (prev == null || cur == null || prev.empty() || cur.empty()) return false;
    int W = cur.cols(), H = cur.rows();
    boolean moved = false;
    try {
        int[] roi = searchRoi(last[0], last[1], lastSize[0], lastSize[1], marginFactor, W, H);
        float dx = 0f, dy = 0f;
        int votes = 0;

        Mat mask = Mat.zeros(prev.rows(), prev.cols(), CvType.CV_8UC1);
        try {
            int bx0 = Math.max(0, Math.round((last[0] - lastSize[0] * 0.5f) * W));
            int by0 = Math.max(0, Math.round((last[1] - lastSize[1] * 0.5f) * H));
            int bx1 = Math.min(W, Math.round((last[0] + lastSize[0] * 0.5f) * W));
            int by1 = Math.min(H, Math.round((last[1] + lastSize[1] * 0.5f) * H));
            if (bx1 - bx0 >= 4 && by1 - by0 >= 4 && bx1 <= mask.cols() && by1 <= mask.rows()) {
                Mat sub = mask.submat(by0, by1, bx0, bx1);
                sub.setTo(new Scalar(255));
                sub.release();
            }
            MatOfPoint corners = new MatOfPoint();
            Imgproc.goodFeaturesToTrack(prev, corners, 80, 0.01, 5, mask, 3, false, 0.04);
            if (corners.rows() >= 4) {
                MatOfPoint2f p0 = new MatOfPoint2f(corners.toArray());
                MatOfPoint2f p1 = new MatOfPoint2f();
                MatOfByte st = new MatOfByte();
                MatOfFloat err = new MatOfFloat();
                Video.calcOpticalFlowPyrLK(prev, cur, p0, p1, st, err);
                Point[] A = p0.toArray(), B = p1.toArray();
                byte[] S = st.toArray();
                ArrayList<Double> dxs = new ArrayList<>();
                ArrayList<Double> dys = new ArrayList<>();
                int count = Math.min(S.length, Math.min(A.length, B.length));
                for (int k = 0; k < count; k++) {
                    if (S[k] != 0) {
                        double ddx = B[k].x - A[k].x;
                        double ddy = B[k].y - A[k].y;
                        if (Math.hypot(ddx, ddy) < Math.max(W, H) * 0.35) {
                            dxs.add(ddx);
                            dys.add(ddy);
                        }
                    }
                }
                if (dxs.size() >= 4) {
                    dx = (float) median(dxs);
                    dy = (float) median(dys);
                    votes = dxs.size();
                }
                p0.release(); p1.release(); st.release(); err.release();
            }
            corners.release();
        } finally {
            mask.release();
        }

        if (votes >= 4) {
            last[0] = clamp01(last[0] + dx / Math.max(1, W));
            last[1] = clamp01(last[1] + dy / Math.max(1, H));
            moved = true;
        }

        Mat tp = templ[0];
        if (tp != null && !tp.empty() && tp.cols() >= 4 && tp.rows() >= 4) {
            int sx = roi[0], sy = roi[1], sw = roi[2], sh = roi[3];
            if (sw > tp.cols() + 1 && sh > tp.rows() + 1) {
                Mat search = cur.submat(sy, sy + sh, sx, sx + sw);
                Mat result = new Mat();
                try {
                    Imgproc.matchTemplate(search, tp, result, Imgproc.TM_CCOEFF_NORMED);
                    Core.MinMaxLocResult mm = Core.minMaxLoc(result);
                    if (mm != null && mm.maxVal >= 0.45) {
                        float ncx = (sx + (float) mm.maxLoc.x + tp.cols() / 2f) / W;
                        float ncy = (sy + (float) mm.maxLoc.y + tp.rows() / 2f) / H;
                        if (votes >= 4) {
                            last[0] = clamp01(last[0] * 0.45f + ncx * 0.55f);
                            last[1] = clamp01(last[1] * 0.45f + ncy * 0.55f);
                        } else {
                            last[0] = clamp01(ncx);
                            last[1] = clamp01(ncy);
                        }
                        moved = true;
                    }
                } finally {
                    search.release();
                    result.release();
                }
            }
        }
    } catch (Throwable ignored) {
        return moved;
    }
    return moved;
}

private static double median(ArrayList<Double> vals) {
    double[] arr = new double[vals.size()];
    for (int i = 0; i < vals.size(); i++) arr[i] = vals.get(i);
    Arrays.sort(arr);
    int mid = arr.length / 2;
    return (arr.length % 2 == 1) ? arr[mid] : 0.5 * (arr[mid - 1] + arr[mid]);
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
