package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import androidx.media3.effect.MatrixTransformation;
import java.util.ArrayList;
import java.util.Arrays;
import org.opencv.calib3d.Calib3d;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfFloat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;

/**
 * Estabilizador avanzado:
 * - Original (0) + 6 categorías superiores progresivas (Bajo .. Máxima/Trípode) + slider fino 0..100.
 * - Suavizado gaussiano real (sin saltos bruscos al inicio/fin ni NaN/Infinity).
 * - Modo ESCENA completa y modo REFERENCIA (Punto de referencia) con submodos Clavar fijo y Suave.
 * - Composición segura junto con ZoomTracker sin fugas de bordes negros.
 */
final class Stabilizer {
    enum Mode { ESCENA, REFERENCIA }
    enum RefSubMode { LOCK_ON, SMOOTH }

    static final String[] TIER_NAMES = {
            "Original", "1 Bajo", "2 Estándar", "3 Estable",
            "4 Muy estable", "5 Ultra estable", "6 Trípode"
    };
    static final int[] TIER_FINE = {0, 15, 32, 50, 68, 84, 100};
    private static final float[] TIER_CROP = {0.00f, 0.08f, 0.12f, 0.17f, 0.22f, 0.28f, 0.35f};
    private static final int[] TIER_RADIUS = {0, 10, 18, 28, 40, 55, 75};
    private static final float[] TIER_MAX_ROT = {0.00f, 0.035f, 0.050f, 0.065f, 0.080f, 0.090f, 0.100f};
    private static final int[] TIER_PASSES = {0, 1, 2, 2, 3, 3, 4};

    static final class Config {
        final int fineIntensity; // 0..100
        final int tier;          // 0..6
        final float cropFrac;    // 0..0.35
        final float scale;       // 1.0..1.538
        final int radius;
        final float maxRotRad;
        final int passes;

        Config(int fine, int tier, float cropFrac, int radius, float maxRotRad, int passes) {
            this.fineIntensity = fine;
            this.tier = tier;
            this.cropFrac = cropFrac;
            this.scale = cropFrac <= 0.0001f ? 1f : (1f / Math.max(0.55f, 1f - cropFrac));
            this.radius = radius;
            this.maxRotRad = maxRotRad;
            this.passes = passes;
        }

        int cropPercent() { return Math.round(cropFrac * 100f); }

        static Config fromTier(int tier) {
            int t = Math.max(0, Math.min(6, tier));
            return new Config(TIER_FINE[t], t, TIER_CROP[t], TIER_RADIUS[t], TIER_MAX_ROT[t], TIER_PASSES[t]);
        }

        static Config fromFineIntensity(int fine) {
            int f = Math.max(0, Math.min(100, fine));
            if (f == 0) return fromTier(0);
            for (int i = 1; i < TIER_FINE.length; i++) {
                if (f <= TIER_FINE[i]) {
                    int f0 = TIER_FINE[i - 1];
                    int f1 = TIER_FINE[i];
                    float u = (float) (f - f0) / Math.max(1, f1 - f0);
                    float crop = TIER_CROP[i - 1] + (TIER_CROP[i] - TIER_CROP[i - 1]) * u;
                    int rad = Math.max(4, Math.round(TIER_RADIUS[i - 1] + (TIER_RADIUS[i] - TIER_RADIUS[i - 1]) * u));
                    float rot = TIER_MAX_ROT[i - 1] + (TIER_MAX_ROT[i] - TIER_MAX_ROT[i - 1]) * u;
                    int passes = Math.max(1, TIER_PASSES[i]);
                    int nearestTier = (u >= 0.5f) ? i : Math.max(1, i - 1);
                    return new Config(f, nearestTier, crop, rad, rot, passes);
                }
            }
            return fromTier(6);
        }
    }

    long[] pts;
    float[] tx, ty, ta;
    float scale = 1f;
    int fallbackFrames = 0;

    static Stabilizer analyze(Context c, VideoInfo v, int strength1to10, FrameReader.Progress pr) throws Exception {
        int fine = Math.max(0, Math.min(100, strength1to10 * 10));
        return analyze(c, v, Config.fromFineIntensity(fine), Mode.ESCENA, RefSubMode.SMOOTH, null, pr);
    }

    static Stabilizer analyze(Context c, VideoInfo v, Config cfg, Mode mode, RefSubMode subMode,
                              RectF anchorBox, FrameReader.Progress pr) throws Exception {
        final ArrayList<Long> ptsL = new ArrayList<>();
        final ArrayList<double[]> mot = new ArrayList<>();
        final Mat[] prev = {null};
        final int[] dims = new int[2];
        final int[] fbCount = {0};

        // Rectángulo móvil en píxeles de análisis (480px) para modo Punto de referencia
        final float[] refCenter = {
                anchorBox != null ? anchorBox.centerX() : 0.5f,
                anchorBox != null ? anchorBox.centerY() : 0.5f
        };
        final float refW = anchorBox != null ? Math.max(0.08f, anchorBox.width()) : 0.25f;
        final float refH = anchorBox != null ? Math.max(0.08f, anchorBox.height()) : 0.25f;

        FrameReader.read(c, v.uri, v.rotation, 480, (g, pts, i) -> {
            ptsL.add(pts);
            if (prev[0] == null) {
                mot.add(new double[3]);
                dims[0] = g.cols();
                dims[1] = g.rows();
            } else {
                double[] step;
                if (mode == Mode.REFERENCIA && anchorBox != null) {
                    try {
                        step = estimateAnchor(prev[0], g, refCenter[0], refCenter[1], refW, refH);
                    } catch (Throwable anchorErr) {
                        step = null;
                    }
                    if (step == null) {
                        fbCount[0]++;
                        step = estimateGlobal(prev[0], g);
                    } else {
                        // Actualizar centro de búsqueda siguiendo el movimiento del punto de referencia
                        refCenter[0] = clampRange(refCenter[0] + (float) (step[0] / Math.max(1, g.cols())), 0.05f, 0.95f);
                        refCenter[1] = clampRange(refCenter[1] + (float) (step[1] / Math.max(1, g.rows())), 0.05f, 0.95f);
                    }
                } else {
                    step = estimateGlobal(prev[0], g);
                }
                mot.add(step);
                prev[0].release();
            }
            prev[0] = g.clone();
            return true;
        }, pr);
        if (prev[0] != null) prev[0].release();

        int n = ptsL.size();
        if (n < 3) throw new Exception("El video es demasiado corto");

        double[] X = new double[n], Y = new double[n], A = new double[n];
        for (int i = 1; i < n; i++) {
            double[] m = mot.get(i);
            X[i] = X[i - 1] + sanitize(m[0]);
            Y[i] = Y[i - 1] + sanitize(m[1]);
            A[i] = A[i - 1] + sanitize(m[2]);
        }

        Stabilizer s = new Stabilizer();
        s.scale = cfg.scale;
        s.fallbackFrames = fbCount[0];
        s.pts = new long[n];
        long p0 = ptsL.get(0);
        for (int i = 0; i < n; i++) s.pts[i] = ptsL.get(i) - p0;

        float[][] comp = computeCompensation(X, Y, A, Math.max(1f, dims[0]), Math.max(1f, dims[1]), cfg, mode, subMode);
        s.tx = comp[0];
        s.ty = comp[1];
        s.ta = comp[2];
        return s;
    }

    /**
     * Lógica pura (testeable en JVM) para calcular tx, ty, ta con límites estrictos anti-bordes negros.
     */
    static float[][] computeCompensation(double[] X, double[] Y, double[] A,
                                         float aw, float ah, Config cfg,
                                         Mode mode, RefSubMode subMode) {
        int n = X.length;
        float[] tx = new float[n];
        float[] ty = new float[n];
        float[] ta = new float[n];
        if (n == 0 || cfg.cropFrac <= 0.0001f) return new float[][]{tx, ty, ta};

        // Margen de seguridad extra al rotar para que nunca aparezcan esquinas negras
        float lim = Math.max(0f, (1f - 1f / cfg.scale) * 0.90f);
        float maxRot = cfg.maxRotRad;

        if (mode == Mode.REFERENCIA && subMode == RefSubMode.LOCK_ON) {
            // Clavar fijo: fijar a la posición inicial X[0], Y[0] con micro-suavizado anti-vibración subpíxel
            double[] rx = new double[n], ry = new double[n];
            for (int i = 0; i < n; i++) {
                double dx = X[0] - X[i];
                double dy = Y[0] - Y[i];
                // Zona muerta pequeña (< 0.75 px) para evitar temblor subpíxel
                rx[i] = Math.abs(dx) < 0.75 ? 0.0 : dx;
                ry[i] = Math.abs(dy) < 0.75 ? 0.0 : dy;
            }
            double[] fx = smoothGaussian(rx, 1, 1);
            double[] fy = smoothGaussian(ry, 1, 1);
            double[] sa = smoothGaussian(A, Math.max(2, cfg.radius / 2), 1);
            for (int i = 0; i < n; i++) {
                tx[i] = clamp((float) (2.0 * sanitize(fx[i]) / Math.max(1f, aw)), lim);
                ty[i] = clamp((float) (-2.0 * sanitize(fy[i]) / Math.max(1f, ah)), lim);
                ta[i] = clamp((float) sanitize(sa[i] - A[i]), maxRot * 0.6f);
            }
            return new float[][]{tx, ty, ta};
        }

        double[] SX = smoothGaussian(X, cfg.radius, cfg.passes);
        double[] SY = smoothGaussian(Y, cfg.radius, cfg.passes);
        double[] SA = smoothGaussian(A, cfg.radius, cfg.passes);
        for (int i = 0; i < n; i++) {
            tx[i] = clamp((float) (2.0 * sanitize(SX[i] - X[i]) / Math.max(1f, aw)), lim);
            ty[i] = clamp((float) (-2.0 * sanitize(SY[i] - Y[i]) / Math.max(1f, ah)), lim);
            ta[i] = clamp((float) sanitize(SA[i] - A[i]), maxRot);
        }
        return new float[][]{tx, ty, ta};
    }

    static double sanitize(double v) {
        return (Double.isNaN(v) || Double.isInfinite(v)) ? 0.0 : v;
    }

    static float clamp(float v, float lim) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return 0f;
        return Math.max(-lim, Math.min(lim, v));
    }

    static float clampRange(float v, float lo, float hi) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    /** Mantenido por compatibilidad con ZoomTracker y otros llamadores. */
    static double[] smooth(double[] x, int r) {
        return smoothGaussian(x, r, 2);
    }

    /** Suavizado gaussiano puro (convolución 1D con bordes reflejados/clamped, sin saltos ni NaN). */
    static double[] smoothGaussian(double[] x, int radius, int passes) {
        if (x == null || x.length == 0) return new double[0];
        int n = x.length;
        double[] cur = new double[n];
        for (int i = 0; i < n; i++) cur[i] = sanitize(x[i]);
        if (radius <= 0 || passes <= 0 || n < 3) return cur;

        int r = Math.min(radius, Math.max(1, n - 1));
        double sigma = Math.max(0.8, r / 2.2);
        double[] kernel = new double[2 * r + 1];
        double kSum = 0.0;
        for (int k = -r; k <= r; k++) {
            double w = Math.exp(-(k * k) / (2.0 * sigma * sigma));
            kernel[k + r] = w;
            kSum += w;
        }
        for (int k = 0; k < kernel.length; k++) kernel[k] /= kSum;

        int pCount = Math.max(1, Math.min(4, passes));
        double[] next = new double[n];
        for (int p = 0; p < pCount; p++) {
            for (int i = 0; i < n; i++) {
                double acc = 0.0;
                for (int k = -r; k <= r; k++) {
                    int idx = Math.max(0, Math.min(n - 1, i + k));
                    acc += cur[idx] * kernel[k + r];
                }
                next[i] = acc;
            }
            System.arraycopy(next, 0, cur, 0, n);
        }
        return cur;
    }

    /** Estima movimiento SOLO dentro/alrededor de la región del punto de referencia usando mediana robusta. */
    private static double[] estimateAnchor(Mat a, Mat b, float cxNorm, float cyNorm, float wNorm, float hNorm) {
        int W = a.cols(), H = a.rows();
        if (W < 8 || H < 8) return null;
        int rw = Math.max(8, Math.round(wNorm * W * 1.15f));
        int rh = Math.max(8, Math.round(hNorm * H * 1.15f));
        rw = Math.min(rw, W);
        rh = Math.min(rh, H);
        int rx = Math.round(cxNorm * W - rw / 2f);
        int ry = Math.round(cyNorm * H - rh / 2f);
        rx = Math.max(0, Math.min(W - rw, rx));
        ry = Math.max(0, Math.min(H - rh, ry));
        if (rw < 4 || rh < 4 || rx < 0 || ry < 0 || rx + rw > W || ry + rh > H) return null;

        Mat mask = Mat.zeros(H, W, CvType.CV_8UC1);
        Mat sub = mask.submat(ry, ry + rh, rx, rx + rw);
        sub.setTo(new Scalar(255));
        sub.release();

        MatOfPoint corners = new MatOfPoint();
        Imgproc.goodFeaturesToTrack(a, corners, 120, 0.01, 6, mask, 3, false, 0.04);
        mask.release();
        if (corners.rows() < 6) {
            corners.release();
            return null; // Disparará fallback limpio
        }

        MatOfPoint2f p0 = new MatOfPoint2f(corners.toArray());
        MatOfPoint2f p1 = new MatOfPoint2f();
        MatOfByte st = new MatOfByte();
        MatOfFloat err = new MatOfFloat();
        Video.calcOpticalFlowPyrLK(a, b, p0, p1, st, err);
        Point[] A = p0.toArray(), B = p1.toArray();
        byte[] S = st.toArray();

        ArrayList<Double> dxs = new ArrayList<>();
        ArrayList<Double> dys = new ArrayList<>();
        int count = Math.min(S.length, Math.min(A.length, B.length));
        for (int i = 0; i < count; i++) {
            if (S[i] != 0) {
                double dx = B[i].x - A[i].x;
                double dy = B[i].y - A[i].y;
                if (Math.hypot(dx, dy) < Math.max(W, H) * 0.25) {
                    dxs.add(dx);
                    dys.add(dy);
                }
            }
        }
        corners.release(); p0.release(); p1.release(); st.release(); err.release();

        if (dxs.size() < 6) return null;
        double medX = median(dxs);
        double medY = median(dys);
        return new double[]{medX, medY, 0.0};
    }

    private static double median(ArrayList<Double> vals) {
        double[] arr = new double[vals.size()];
        for (int i = 0; i < vals.size(); i++) arr[i] = vals.get(i);
        Arrays.sort(arr);
        int mid = arr.length / 2;
        return (arr.length % 2 == 1) ? arr[mid] : 0.5 * (arr[mid - 1] + arr[mid]);
    }

    private static double[] estimateGlobal(Mat a, Mat b) {
        double[] res = new double[3];
        MatOfPoint corners = new MatOfPoint();
        Imgproc.goodFeaturesToTrack(a, corners, 200, 0.01, 15);
        if (corners.rows() < 8) { corners.release(); return res; }
        MatOfPoint2f p0 = new MatOfPoint2f(corners.toArray());
        MatOfPoint2f p1 = new MatOfPoint2f();
        MatOfByte st = new MatOfByte();
        MatOfFloat err = new MatOfFloat();
        Video.calcOpticalFlowPyrLK(a, b, p0, p1, st, err);
        Point[] A = p0.toArray(), B = p1.toArray();
        byte[] S = st.toArray();
        double cx = a.cols() / 2.0, cy = a.rows() / 2.0;
        ArrayList<Point> la = new ArrayList<>(), lb = new ArrayList<>();
        for (int i = 0; i < Math.min(S.length, Math.min(A.length, B.length)); i++) {
            if (S[i] != 0) {
                la.add(new Point(A[i].x - cx, A[i].y - cy));
                lb.add(new Point(B[i].x - cx, B[i].y - cy));
            }
        }
        if (la.size() >= 8) {
            MatOfPoint2f fa = new MatOfPoint2f(), fb = new MatOfPoint2f();
            fa.fromList(la);
            fb.fromList(lb);
            Mat m = Calib3d.estimateAffinePartial2D(fa, fb);
            if (m != null && !m.empty()) {
                res[0] = m.get(0, 2)[0];
                res[1] = m.get(1, 2)[0];
                res[2] = Math.atan2(m.get(1, 0)[0], m.get(0, 0)[0]);
                m.release();
            }
            fa.release();
            fb.release();
        }
        corners.release(); p0.release(); p1.release(); st.release(); err.release();
        return res;
    }

    int nearest(long t) {
        if (pts == null || pts.length == 0) return 0;
        int i = Arrays.binarySearch(pts, t);
        if (i >= 0) return i;
        int ins = -i - 1;
        if (ins <= 0) return 0;
        if (ins >= pts.length) return pts.length - 1;
        return (t - pts[ins - 1] <= pts[ins] - t) ? ins - 1 : ins;
    }

    MatrixTransformation effect(final int W, final int H) {
        return presentationTimeUs -> {
            int i = nearest(presentationTimeUs);
            Matrix m = new Matrix();
            m.setScale(W / 2f, H / 2f);
            m.postRotate((float) Math.toDegrees(-ta[i]));
            m.postScale(2f / W, 2f / H);
            m.postTranslate(tx[i], ty[i]);
            m.postScale(scale, scale);
            return m;
        };
    }

    /**
     * Combina desplazamiento de estabilización + seguimiento con zoom garantizando que el resultado
     * nunca se salga del marco (cero bordes negros). Pure-Java testeable en JVM.
     */
    static float[] combineSafeTransform(float stabScale, float stabTx, float stabTy, float stabRotRad,
                                        float trackZoom, float trackPanX, float trackPanY) {
        float s = Math.max(1f, Math.max(stabScale, trackZoom));
        float lim = Math.max(0f, (1f - 1f / s) * 0.92f);
        // En ZoomTracker la traducción es (-trackPanX, -trackPanY); en Stabilizer es (+stabTx, +stabTy)
        float combinedTx = clamp(stabTx - trackPanX, lim);
        float combinedTy = clamp(stabTy - trackPanY, lim);
        float safeRot = clamp(stabRotRad, 0.08f);
        return new float[]{s, combinedTx, combinedTy, safeRot};
    }

    static MatrixTransformation combinedEffect(final Stabilizer stab, final ZoomTracker tracker, final int W, final int H) {
        return presentationTimeUs -> {
            int si = stab.nearest(presentationTimeUs);
            float[] tr = tracker.cameraTransformAt(presentationTimeUs); // [zoom, x, y]
            float[] c = combineSafeTransform(stab.scale, stab.tx[si], stab.ty[si], stab.ta[si], tr[0], tr[1], tr[2]);
            Matrix m = new Matrix();
            m.setScale(W / 2f, H / 2f);
            m.postRotate((float) Math.toDegrees(-c[3]));
            m.postScale(2f / W, 2f / H);
            m.postTranslate(c[1], c[2]);
            m.postScale(c[0], c[0]);
            return m;
        };
    }
}
