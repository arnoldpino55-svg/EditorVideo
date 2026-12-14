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

/** Seguimiento de un sujeto + zoom/paneo suavizado con keyframes y easing. */
final class ZoomTracker {
    long[] pts;
    float[] cx, cy;
    float zoom;
    int lostFrames;

    static ZoomTracker analyze(Context c, VideoInfo v, RectF box, float zoom, int smooth, FrameReader.Progress pr) throws Exception {
        final ArrayList<Long> P = new ArrayList<>();
        final ArrayList<float[]> C = new ArrayList<>();
        final Tracker[] tr = {null};
        final float[] last = {box.centerX(), box.centerY()};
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
                } else {
                    lost[0]++;
                }
            }
            P.add(pts);
            C.add(new float[]{last[0], last[1]});
            bgr.release();
            return true;
        }, pr);
        int n = P.size();
        if (n < 2) throw new Exception("El video es demasiado corto");
        double[] X = new double[n], Y = new double[n];
        for (int i = 0; i < n; i++) { X[i] = C.get(i)[0]; Y[i] = C.get(i)[1]; }
        double[] SX = Stabilizer.smooth(X, smooth), SY = Stabilizer.smooth(Y, smooth);
        ZoomTracker z = new ZoomTracker();
        z.zoom = zoom;
        z.lostFrames = lost[0];
        z.pts = new long[n];
        z.cx = new float[n];
        z.cy = new float[n];
        long p0 = P.get(0);
        for (int i = 0; i < n; i++) z.pts[i] = P.get(i) - p0;
        // Keyframes cada K cuadros, interpolados con easing (smoothstep)
        int K = 8;
        int k0 = 0;
        while (k0 < n - 1) {
            int k1 = Math.min(n - 1, k0 + K);
            for (int i = k0; i <= k1; i++) {
                float u = (k1 == k0) ? 0f : (float) (i - k0) / (k1 - k0);
                float e = u * u * (3 - 2 * u);
                z.cx[i] = (float) (SX[k0] + (SX[k1] - SX[k0]) * e);
                z.cy[i] = (float) (SY[k0] + (SY[k1] - SY[k0]) * e);
            }
            k0 = k1;
        }
        if (n == 1) { z.cx[0] = (float) SX[0]; z.cy[0] = (float) SY[0]; }
        return z;
    }

    int nearest(long t) {
        int i = Arrays.binarySearch(pts, t);
        if (i >= 0) return i;
        int ins = -i - 1;
        if (ins <= 0) return 0;
        if (ins >= pts.length) return pts.length - 1;
        return (t - pts[ins - 1] <= pts[ins] - t) ? ins - 1 : ins;
    }

    MatrixTransformation effect() {
        return new MatrixTransformation() {
            @Override
            public Matrix getMatrix(long presentationTimeUs) {
                int i = nearest(presentationTimeUs);
                float s = zoom;
                float lim = 1f - 1f / s;
                float x = Stabilizer.clamp(2f * cx[i] - 1f, lim);
                float y = Stabilizer.clamp(1f - 2f * cy[i], lim);
                Matrix m = new Matrix();
                m.setTranslate(-x, -y);
                m.postScale(s, s);
                return m;
            }
        };
    }
}
