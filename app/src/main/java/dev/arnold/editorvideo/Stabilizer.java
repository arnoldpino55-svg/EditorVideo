package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Matrix;
import androidx.media3.effect.MatrixTransformation;
import java.util.ArrayList;
import java.util.Arrays;
import org.opencv.calib3d.Calib3d;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfFloat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;

/** Estabilizador: seguimiento de puntos + suavizado de trayectoria + recorte (zoom). */
final class Stabilizer {
    long[] pts;
    float[] tx, ty, ta;
    float scale;

    static Stabilizer analyze(Context c, VideoInfo v, int strength, FrameReader.Progress pr) throws Exception {
        final ArrayList<Long> ptsL = new ArrayList<>();
        final ArrayList<double[]> mot = new ArrayList<>();
        final Mat[] prev = {null};
        final int[] dims = new int[2];
        FrameReader.read(c, v.uri, v.rotation, 480, (g, pts, i) -> {
            ptsL.add(pts);
            if (prev[0] == null) {
                mot.add(new double[3]);
                dims[0] = g.cols();
                dims[1] = g.rows();
            } else {
                mot.add(estimate(prev[0], g));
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
            X[i] = X[i - 1] + m[0];
            Y[i] = Y[i - 1] + m[1];
            A[i] = A[i - 1] + m[2];
        }
        int R = Math.max(3, strength * 5);
        double[] SX = smooth(X, R), SY = smooth(Y, R), SA = smooth(A, R);

        Stabilizer s = new Stabilizer();
        s.scale = 1.05f + 0.015f * strength;
        float lim = (1f - 1f / s.scale) * 0.95f;
        float aw = dims[0], ah = dims[1];
        s.pts = new long[n];
        s.tx = new float[n];
        s.ty = new float[n];
        s.ta = new float[n];
        long p0 = ptsL.get(0);
        for (int i = 0; i < n; i++) {
            s.pts[i] = ptsL.get(i) - p0;
            s.tx[i] = clamp((float) (2 * (SX[i] - X[i]) / aw), lim);
            s.ty[i] = clamp((float) (-2 * (SY[i] - Y[i]) / ah), lim);
            s.ta[i] = clamp((float) (SA[i] - A[i]), 0.06f);
        }
        return s;
    }

    static float clamp(float v, float lim) { return Math.max(-lim, Math.min(lim, v)); }

    static double[] smooth(double[] x, int r) {
        int n = x.length;
        double[] pre = new double[n + 1];
        for (int i = 0; i < n; i++) pre[i + 1] = pre[i] + x[i];
        double[] o = new double[n];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - r), b = Math.min(n - 1, i + r);
            o[i] = (pre[b + 1] - pre[a]) / (b - a + 1);
        }
        return o;
    }

    private static double[] estimate(Mat a, Mat b) {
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
        int i = Arrays.binarySearch(pts, t);
        if (i >= 0) return i;
        int ins = -i - 1;
        if (ins <= 0) return 0;
        if (ins >= pts.length) return pts.length - 1;
        return (t - pts[ins - 1] <= pts[ins] - t) ? ins - 1 : ins;
    }

    MatrixTransformation effect(final int W, final int H) {
        return new MatrixTransformation() {
            @Override
            public Matrix getMatrix(long presentationTimeUs) {
                int i = nearest(presentationTimeUs);
                Matrix m = new Matrix();
                m.setScale(W / 2f, H / 2f);
                m.postRotate((float) Math.toDegrees(-ta[i]));
                m.postScale(2f / W, 2f / H);
                m.postTranslate(tx[i], ty[i]);
                m.postScale(scale, scale);
                return m;
            }
        };
    }
}
